import argparse
import collections
import hashlib
import os
import re
from pathlib import Path
from time import perf_counter

os.environ.update(OPENBLAS_NUM_THREADS="4", OMP_NUM_THREADS="4")

import numpy as np
from scipy.stats import beta

from dataset import json_file
from evaluation import save
from lite_inference import LiteModel
from phase3_data import file_hash
from phase5_data import CONTENT_REVIEW, SPLITS, phase5_records
from run_phase3 import ERROR_CONTEXTS
from train_lite_v2_continuation import MAX_FPR, benchmark_history
from train_phase5 import fit_phase5


def error_analysis(messages, scores, threshold, guard, baseline_scores, baseline_threshold):
    tables = {split:collections.Counter() for split in SPLITS}
    context = {split:collections.Counter() for split in SPLITS}
    for msg,score,protected,old_score in zip(messages,scores,guard,baseline_scores,strict=True):
        pred = score>=threshold and not protected
        if pred == bool(msg.label):
            continue
        kind = "fp" if pred else "fn"
        mechanism = ("guard_prevented_above_threshold_archive" if protected and score>=threshold else
                     "below_threshold" if score<threshold else "above_threshold_without_guard")
        old_pred = old_score>=baseline_threshold and not protected
        relation = "common_error" if old_pred!=bool(msg.label) else "candidate_only_error"
        tables[msg.split][(kind,msg.category,msg.tier,mechanism,relation)] += 1
        hits = [name for name,cue in ERROR_CONTEXTS.items() if re.search(cue,msg.text,re.I)]
        for feature in hits or ["no_predefined_context"]:
            context[msg.split][(kind,feature)] += 1
    return {stage:{"errors":[{"type":k,"category":c,"provenance":p,"decision_path":m,"vs_threshold_baseline":r,"count":n}
                             for (k,c,p,m,r),n in sorted(tables[stage].items())],
                   "overlapping_cues":[{"type":k,"cue":c,"count":n} for (k,c),n in sorted(context[stage].items())]}
            for stage in SPLITS}


def paired_results(messages, guard, candidate, candidate_cutoff, baseline, baseline_cutoffs):
    result = {}
    new = (candidate>=candidate_cutoff)&~guard
    labels = np.array([m.label for m in messages],dtype=bool)
    for name,value in baseline_cutoffs.items():
        old = (baseline>=value)&~guard
        result[name] = {}
        for stage in ("independent_content_test","historical","critical","critical_content"):
            split = np.array([m.split==stage for m in messages])
            result[name][stage] = {"recovered_spam":int(sum(split&labels&new&~old)),
                                   "newly_missed_spam":int(sum(split&labels&old&~new)),
                                   "avoided_false_positives":int(sum(split&~labels&old&~new)),
                                   "new_false_positives":int(sum(split&~labels&new&~old))}
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--downloads",type=Path,default=Path.home()/"Downloads")
    for path in ("checkpoint","cumulative","retained","audit","snapshot","device-snapshot","evidence",
                 "v1","v2","v3","v4","content-review","out"):
        parser.add_argument("--"+path,type=Path,required=True)
    args = parser.parse_args()
    out = args.out.resolve()
    if out.is_relative_to(Path.cwd().resolve()):
        raise ValueError("Use a private output directory outside the repository")
    out.mkdir(parents=True,exist_ok=False)
    base_path = args.v4/"baseline"/"persiansms-lite-v2.json.gz"
    starting = json_file(args.v4/"baseline"/"recalibration.json")
    v4_manifest = json_file(args.v4/"sha256-manifest.json")
    if (file_hash(base_path)!=starting["weight_sha256"] or
            file_hash(args.v4/"baseline"/"recalibration.json")!=v4_manifest["baseline/recalibration.json"]):
        raise ValueError("Frozen baseline checksum mismatch")
    baseline = LiteModel(base_path)
    dataset = phase5_records(args,out)
    examples,records,evidence = dataset.examples,dataset.records,dataset.evidence
    messages = [m for _,m in examples]
    guard = np.array([evidence[i][2] for i,_ in examples])
    started = perf_counter()
    config,path,counts,reports,trials,cutoffs,vectors,scores,old_scores = fit_phase5(
        messages,guard,baseline.config,out,starting["spam_threshold"])
    elapsed = perf_counter()-started
    test = reports["candidate"]["independent_content_test"]
    n_ham = test["fp"]+test["tn"]
    upper = float(beta.ppf(.95,test["fp"]+1,test["tn"])) if test["tn"] else None
    save(out/"model-comparison.json",{"selected_by_validation":config["trial"],"cutoffs":{**cutoffs,"candidate":config["spam_threshold"]},
        "actual_training_counts":counts,"validation_fpr_budget":MAX_FPR,"trials":trials,"reports":reports,
        "independent_content_labels":CONTENT_REVIEW,"independent_human_test":False,"release_ready":False,
        "screened_ham_count":n_ham,"screened_one_sided_95_fpr_upper":upper,
        "paired_disagreements":paired_results(messages,guard,scores,config["spam_threshold"],old_scores,cutoffs)})
    errors = error_analysis(messages,scores,config["spam_threshold"],guard,old_scores,cutoffs["user_requested_cutoff"])
    for stage in SPLITS:
        for kind in ("fp","fn"):
            if sum(row["count"] for row in errors[stage]["errors"] if row["type"]==kind)!=reports["candidate"][stage][kind]:
                raise ValueError("Error analysis did not account for every prediction error")
    save(out/"error-analysis.json",errors)
    save(out/"golden-vectors.json",vectors)
    perf = benchmark_history(baseline,(base_path,path),list(records.values()),evidence,starting["spam_threshold"])
    save(out/"benchmark-report.json",{**perf,"training_and_evaluation_seconds":elapsed})
    save(out/"model-settings.json",{k:v for k,v in config.items() if k not in {"weights","parts","intercept"}}|
         {"blocks":[{k:p[k] for k in ("analyzer","ngram_range","weight")}|{"features":len(p["idf"])} for p in config["parts"]]})
    save(out/"privacy-and-protection.json",{"weights_share_allowed":False,"lexical_terms_trained_on_private_data":True,
         "critical":reports["candidate"]["critical"],"expanded_critical":reports["candidate"]["critical_content"],
         "old_critical_without_guards":reports["candidate_without_guards"]["critical"],
         "expanded_critical_without_guards":reports["candidate_without_guards"]["critical_content"],
         "guard_errors":perf["known_guard_errors"],"inference_errors":perf["inference_errors"]})
    hashes = {p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in out.iterdir() if p.is_file()}
    save(out/"sha256-manifest.json",hashes)
    print(f"Phase 5 selected {config['trial']} on frozen validation families",flush=True)
    print(f"Independent content test: {test['tp']} TP, {test['fp']} FP, {test['fn']} FN, {test['tn']} TN",flush=True)


if __name__ == "__main__":
    main()
