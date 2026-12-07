import argparse
import collections
import gzip
import json
import os
import re
from pathlib import Path

os.environ.update(OPENBLAS_NUM_THREADS="4", OMP_NUM_THREADS="4")

import numpy as np

from dataset import digest, json_file
from evaluation import save
from phase3_data import file_hash
from phase5_data import CONTENT_REVIEW, TRUSTED, phase5_records
from phase6_diagnostics import diagnostic_summary, export_curves
from run_phase3 import ERROR_CONTEXTS
from train_lite_v2_continuation import PortableScorer, baseline_export, input_transform

QUEUE_NAME = "PersianSMS-phase6-review-queue.json"
DEVELOPMENT = ("train", "calibration", "validation")
CONFIRMED = {"documented_review", "chatgpt_content_review"}


def coverage(dataset):
    status = {}
    for sms_id in dataset.records:
        item = dataset.chosen.get(sms_id)
        if sms_id in dataset.conflicts:
            name = "conflicting"
        elif sms_id in dataset.uncertain:
            name = "uncertain"
        elif item is None:
            name = "unlabelled"
        elif item.tier in TRUSTED:
            name = "documented_review"
        elif item.tier == CONTENT_REVIEW:
            name = "chatgpt_content_review"
        else:
            name = "heuristic_candidate"
        status[sms_id] = name
    by_label = collections.defaultdict(collections.Counter)
    for sms_id,name in status.items():
        item = dataset.chosen.get(sms_id)
        binary = name in CONFIRMED or name == "heuristic_candidate"
        by_label[name][("ham" if item.label==0 else "spam") if binary else "without_binary_label"] += 1
    return status,{"total_received":len(status),"status_counts":dict(collections.Counter(status.values())),
                   "label_counts_within_status":{name:dict(values) for name,values in by_label.items()},
                   "chatgpt_content_review_is_human_verified":False,
                   "checkpoint_retained_categorization_used_as_ground_truth":False}


def stable_families(dataset, source_sha):
    groups = collections.defaultdict(list)
    for sms_id,family in dataset.family.items():
        groups[family].append(sms_id)
    identifiers = {family:digest(f"phase6-family:{source_sha}:{min(ids)}") for family,ids in groups.items()}
    return groups,identifiers


def reserve_holdouts(dataset, groups, identifiers, status, source_sha, out):
    old_holdout = dataset.previous_holdout | {m.family for _,m in dataset.examples if m.split not in DEVELOPMENT}
    exposed = dataset.prior_exposure | {m.family for _,m in dataset.examples}
    fresh = {family:ids for family,ids in groups.items() if family not in exposed
             and all(status[i] not in CONFIRMED and status[i]!="conflicting" for i in ids)
             and any(dataset.records[i].original.strip() for i in ids)}
    order = sorted(fresh,key=lambda family:digest(f"phase6-reserve:{identifiers[family]}"))
    future = set(order[:len(order)*2//5])
    rows = []
    for family in order[:len(future)]:
        eligible = (i for i in fresh[family] if dataset.records[i].original.strip())
        selected = min(eligible,key=lambda i:digest(f"phase6-reserve-row:{source_sha}:{i}"))
        rows.append({"sms_id":selected,"family_id":identifiers[family],"body_sha256":digest(dataset.records[selected].original)})
    save(out/"private-future-holdout-manifest.json",{"source_sha256":source_sha,"frozen_before_scoring":True,
         "family_sample_space":len(fresh),"reserved_families":len(future),"labelled_count":0,
         "excluded_entire_families":True,"messages":rows})
    return old_holdout | future,exposed,old_holdout,future,len(fresh)


def load_weights(args):
    frozen_path = args.v4/"baseline"/"persiansms-lite-v2.json.gz"
    cutoff_path = args.v4/"baseline"/"recalibration.json"
    previous_path = args.v5/"persiansms-lite-v2-phase5.json.gz"
    previous_checksums = json_file(args.v5/"sha256-manifest.json")
    frozen_checksums = json_file(args.v4/"sha256-manifest.json")
    for path,expected in ((frozen_path,frozen_checksums["baseline/"+frozen_path.name]),
                          (cutoff_path,frozen_checksums["baseline/"+cutoff_path.name]),
                          (previous_path,previous_checksums[previous_path.name])):
        if file_hash(path)!=expected:
            raise ValueError("An immutable model or cutoff checksum did not match")
    with gzip.open(frozen_path,"rt",encoding="utf-8") as file:
        frozen = baseline_export(json.load(file))
    frozen["spam_threshold"] = json_file(cutoff_path)["spam_threshold"]
    with gzip.open(previous_path,"rt",encoding="utf-8") as file:
        last = json.load(file)
    return {"Lite V2 Recalibrated":frozen,"Lite V2 Phase 5":last}, {
        frozen_path.name:file_hash(frozen_path),previous_path.name:file_hash(previous_path)}


def infer(configs, records, ids):
    result = {}
    normalized = {}
    for name,config in configs.items():
        mode = config["normalizer"]
        if mode not in normalized:
            transform = input_transform(mode)
            normalized[mode] = [transform(records[i].original) for i in ids]
        scorer = PortableScorer(config)
        raw,scores = [],[]
        for start in range(0,len(ids),512):
            batch_raw,batch_scores = scorer.score(normalized[mode][start:start+512])
            raw.extend(batch_raw.tolist())
            scores.extend(batch_scores.tolist())
        result[name] = dict(zip(ids,zip(raw,scores,strict=True),strict=True))
    return result


def development_scores(dataset, configs, scores, out):
    summaries,curves = {},{}
    for cohort in ("calibration","validation"):
        samples = [(i,m) for i,m in dataset.examples if m.split==cohort]
        labels = np.array([m.label for _,m in samples])
        guard = np.array([dataset.evidence[i][2] for i,_ in samples])
        summaries[cohort],curves[cohort] = {},{}
        for name,config in configs.items():
            raw,calibrated = np.asarray([scores[name][i] for i,_ in samples]).T
            data,curve = diagnostic_summary(labels,raw,calibrated,guard,config["spam_threshold"])
            summaries[cohort][name],curves[cohort][name] = data,curve
    save(out/"score-analysis.json",{"operating_points_are_development_diagnostics":True,"models":summaries})
    export_curves(out,curves)


def review_priority(dataset, status, exposed, eligible_ids, scores, configs, out):
    old_name,last_name = configs
    old_limit = configs[old_name]["spam_threshold"]
    new_limit = configs[last_name]["spam_threshold"]
    labels = dataset.chosen
    ham = [i for i in eligible_ids if status[i] in CONFIRMED and labels[i].label==0]
    hard_ham = sorted(ham,key=lambda i:max(scores[old_name][i][1],scores[last_name][i][1]),reverse=True)
    contexts = collections.Counter()
    hard_families = set()
    for i in hard_ham:
        if len(hard_families)>=360:
            break
        family = dataset.family[i]
        if family in hard_families:
            continue
        hard_families.add(family)
        category = labels[i].category
        contexts["categories",category] += 1
        contexts["guard","protected" if dataset.evidence[i][2] else "unprotected"] += 1
        for name,cue in ERROR_CONTEXTS.items():
            if re.search(cue,labels[i].text,re.I):
                contexts["surface_cues",name] += 1
        for name,limit in ((old_name,old_limit),(last_name,new_limit)):
            if scores[name][i][1]>=limit and not dataset.evidence[i][2]:
                contexts["false_positive_at_frozen_cutoff",name] += 1
    save(out/"hard-negative-analysis.json",{"highest_score_unique_ham_families":len(hard_families),
         "evidence_is_descriptive_not_causal":True,
         "signals":{group:{key:value for (kind,key),value in contexts.items() if kind==group}
                    for group in sorted({kind for kind,_ in contexts})}})
    hard_ids = {i for i in hard_ham if dataset.family[i] in hard_families}
    missed = {i for i in eligible_ids if status[i] in CONFIRMED and labels[i].label==1
              and (scores[last_name][i][1]<new_limit or dataset.evidence[i][2])}

    lanes = collections.defaultdict(list)
    for i in eligible_ids:
        family = dataset.family[i]
        old,new = scores[old_name][i][1],scores[last_name][i][1]
        if status[i] in {"conflicting","uncertain"}:
            lane,weight = "source_disagreement",1. if status[i]=="conflicting" else 0.
        elif i in hard_ids:
            lane,weight = "hard_negative",max(old,new)
        elif i in missed:
            lane,weight = "missed_reviewed_positive",abs(old-new)+old*.25
        elif status[i] not in CONFIRMED and family not in exposed:
            lane,weight = "unseen_family",abs(old-new)+.15*(1.-abs(new-.5)*2)
        elif status[i] not in CONFIRMED:
            lane,weight = "unresolved_exposed_family",abs(old-new)+.15*(1.-abs(new-.5)*2)
        else:
            continue
        lanes[lane].append((i,weight))
    return lanes


def queue_rows(lanes, dataset, family_ids):
    names = ("source_disagreement","hard_negative","missed_reviewed_positive","unseen_family","unresolved_exposed_family")
    iterators = [iter(sorted(lanes[name],key=lambda row:(-row[1],digest(f"phase6-mix:{row[0]}")))) for name in names]
    queued,families = [],set()
    counts = collections.Counter()
    while iterators:
        available = []
        for name,rows in zip(names,iterators,strict=True):
            for i,_ in rows:
                family = dataset.family[i]
                if family in families:
                    continue
                body = dataset.records[i].original
                queued.append({"sms_id":i,"family_id":family_ids[family],"body":body,"body_sha256":digest(body)})
                families.add(family)
                counts[name] += 1
                available.append((name,rows))
                break
        names = tuple(name for name,_ in available)
        iterators = [rows for _,rows in available]
    return queued,families,dict(counts)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--downloads",type=Path,default=Path.home()/"Downloads")
    for name in ("checkpoint","cumulative","retained","audit","snapshot","device-snapshot","evidence",
                 "v1","v2","v3","v4","v5","content-review","out"):
        parser.add_argument("--"+name,type=Path,required=True)
    args = parser.parse_args()
    out = args.out.resolve()
    if out.is_relative_to(Path.cwd().resolve()):
        raise ValueError("Use a private output directory outside the repository")
    out.mkdir(parents=True,exist_ok=False)
    dataset = phase5_records(args,out)
    if dataset.summaries!=json_file(args.v5/"split-manifest.json")["splits"]:
        raise ValueError("Phase 5 frozen splits did not reproduce")
    status,summary = coverage(dataset)
    source_sha = file_hash(args.snapshot)
    groups,family_ids = stable_families(dataset,source_sha)
    withheld,exposed,old,future,fresh_count = reserve_holdouts(dataset,groups,family_ids,status,source_sha,out)
    configs,weight_hashes = load_weights(args)
    review_ids = [i for i,m in dataset.records.items() if dataset.family[i] not in withheld and m.original.strip()]
    score_ids = sorted(set(review_ids)|{i for i,m in dataset.examples if m.split in DEVELOPMENT})
    scores = infer(configs,dataset.records,score_ids)
    development_scores(dataset,configs,scores,out)
    ranked = review_priority(dataset,status,exposed,review_ids,scores,configs,out)
    queue,queued_families,counts = queue_rows(ranked,dataset,family_ids)
    if queued_families&withheld or len(queue)!=len(queued_families):
        raise ValueError("The review queue overlaps with reserved families")
    save(out/QUEUE_NAME,{"schema_version":1,"source_sha256":source_sha,"message_count":len(queue),"messages":queue})
    save(out/"private-review-exclusion-manifest.json",{"source_sha256":source_sha,
         "exclude_entire_families_from_future_test":True,"family_ids":sorted(family_ids[i] for i in queued_families)})
    save(out/"label-coverage.json",{**summary,"distinct_families":len(groups),"review_rows":len(queue),
         "priority_counts_aggregate":counts,"historical_test_families_excluded_from_queue":len(old),
         "future_holdout_families":len(future),"new_holdout_source_families":fresh_count,
         "prior_model_sha256":weight_hashes,"private_review_queue_sha256":file_hash(out/QUEUE_NAME)})
    print(f"Audited {len(status)} received messages, queued {len(queue)} families, reserved {len(future)} future families",flush=True)


if __name__ == "__main__":
    main()
