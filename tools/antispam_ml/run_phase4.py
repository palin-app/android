import argparse
import collections
import dataclasses
import os
import shutil
from pathlib import Path

os.environ.update(OPENBLAS_NUM_THREADS="4", OMP_NUM_THREADS="4")

import numpy as np

from dataset import digest, group, json_file, Message, read_snapshot, reviewed_records, sanitize, signature
from evaluation import report, save, threshold
from lite_inference import LiteModel
from lite_v2_review import semantic_review, sanitize_v2_continuation
from phase3_data import communication, file_hash
from run_phase3 import ERROR_CONTEXTS, load, partition
from train_lite_v2_continuation import MAX_FPR, SPLITS, fit, portable_evaluate, benchmark_history


def freeze_baseline(args, out, phase3, evidence):
    source = args.v2 / "persiansms-lite-v2.json.gz"
    original_manifest = json_file(args.v2 / "sha256-manifest.json")
    if file_hash(source) != original_manifest[source.name]:
        raise ValueError("Phase two Lite weight checksum does not match")
    model = LiteModel(source)
    probability = np.array([model.predict(sanitize(m.original))[0] for _,m in phase3])
    guard = np.array([evidence[i][2] for i,_ in phase3])
    val = np.array([m.split == "validation" for _,m in phase3])
    labels = np.array([m.label for _,m in phase3])
    cutoff = threshold(probability[val], labels[val], guard[val], MAX_FPR)
    decisions = (probability >= cutoff) & ~guard
    observed = report([m for _,m in phase3], decisions, probability, cutoff, min(.2, cutoff),
                      ("validation", "independent_screened", "historical", "critical"))
    original_report = json_file(args.v3 / "previous-models.json")["lite_v2_same_budget"]
    for split, result in observed.items():
        if split != "test_categories" and any(result[k] != original_report[split][k] for k in ("tp", "fp", "tn", "fn")):
            raise ValueError("Frozen baseline did not reproduce phase three")
    target = out / "baseline"
    target.mkdir()
    stored = target / source.name
    shutil.copyfile(source, stored)
    if file_hash(stored) != file_hash(source):
        raise ValueError("Baseline weight copy failed integrity check")
    save(target / "recalibration.json", {"spam_threshold": cutoff, "ham_threshold": min(.2, cutoff),
                                         "calibration": model.config["calibration"], "guard": "V58 dedicated",
                                         "weight_sha256": file_hash(stored), "v3_validation_fpr_budget": MAX_FPR,
                                         "v3_validation_split_sha256": json_file(args.v3 / "split-manifest.json")["splits"]["validation"]["sha256"]})
    v2_normalization = args.v2 / "normalization-config.json"
    if file_hash(v2_normalization) != original_manifest[v2_normalization.name]:
        raise ValueError("Baseline normalization checksum mismatch")
    shutil.copyfile(v2_normalization, target / v2_normalization.name)
    save(out / "baseline-regression.json", observed)
    return model, cutoff, observed, probability, decisions


def review_errors(phase3, evidence, reviews, probability, decisions, cutoff):
    import re

    results = {}
    for split in ("independent_screened", "historical"):
        counts = collections.Counter()
        patterns = collections.Counter()
        for (i,m),p,predicted in zip(phase3, probability, decisions, strict=True):
            if m.split != split or predicted == bool(m.label):
                continue
            label, family, _ = reviews[i]
            kind = "fn" if m.label else "fp"
            driver = ("guard_above_threshold" if p >= cutoff and evidence[i][2] else
                      "score_below_threshold" if p < cutoff else "above_threshold_without_guard")
            support = "rubric_agrees" if label == m.label else "rubric_abstains" if label is None else "rubric_disagrees"
            counts[(kind, driver, family, support)] += 1
            for name, cue in ERROR_CONTEXTS.items():
                if re.search(cue, m.text, re.I):
                    patterns[(kind, name)] += 1
            if p < cutoff and p >= cutoff - .07:
                patterns[(kind, "close_to_cutoff")]+=1
        results[split] = {"findings": [{"type": kind, "decision_path": driver, "review_family": family,
                                        "new_rubric": support, "count": n}
                                       for (kind,driver,family,support),n in sorted(counts.items())],
                          "overlapping_features": [{"type": kind,"context": name,"count": n}
                                                   for (kind,name),n in sorted(patterns.items())]}
    return results


def pool(records, phase3, p2, exposed, unknown, reviews, excluded):
    new_text = {i: sanitize_v2_continuation(m.original) for i,m in records.items()}
    normalized = [Message(m.original,new_text[i]) for i,m in records.items()]
    group(normalized)
    parent = list(range(len(records)))

    def root(i):
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    for position, (m,fresh) in enumerate(zip(records.values(), normalized, strict=True)):
        parent[root(m.family)] = root(position)
        parent[root(fresh.family)] = root(position)
    family = {i:root(j) for j,i in enumerate(records)}
    old_exposed = {family[i] for i,m in records.items() if i in p2 or m.original in exposed}
    old_exposed.update(family[i] for i,_ in phase3)
    reserved = {family[i] for i,_ in phase3 if _.split != "train"} | {family[i] for i in unknown}
    summary = collections.Counter()
    old_test = {"independent_screened":"screened_regression", "historical":"historical", "critical":"critical"}
    data = [(i,dataclasses.replace(m, text=new_text[i], family=family[i], split=old_test[m.split]))
            for i,m in phase3 if m.split in old_test]
    unknown_families = set()
    for i in unknown:
        label, category, _ = reviews[i]
        if i in excluded or label is None or not signature(new_text[i]):
            summary["still_uncertain"] += 1
            continue
        if family[i] in old_exposed or family[i] in unknown_families:
            summary["family_crosscheck_excluded"] += 1
            continue
        unknown_families.add(family[i])
        summary["screened_ham" if label == 0 else "screened_spam"] += 1
        data.append((i, Message(records[i].original,new_text[i], label, category, "PHASE4_SCREENED", False, family[i], "screened_new")))
    validation_families = {family[i] for i,m in phase3 if m.split == "validation"}
    test_families = {m.family for _,m in data}
    temporary = collections.defaultdict(list)
    for i, old in records.items():
        if i in excluded or family[i] in test_families or (family[i] in reserved and family[i] not in validation_families):
            continue
        text = new_text[i]
        if not signature(text) or len(old.original) > 16384:
            continue
        label, category, _ = reviews[i]
        if old.tier in {"GOLD", "REVIEWED"}:
            label, category, tier = old.label, old.category, old.tier
        elif label is not None:
            tier = "SILVER"
        else:
            continue
        stage = "train"
        if family[i] in validation_families or int(digest(f"v2-continuation-val:{family[i]}")[:8],16) % 10 == 0:
            stage = "calibration" if int(digest(f"calibration:{family[i]}")[:8],16) % 2 == 0 else "validation"
        temporary[(stage, signature(text))].append((i, Message(old.original,text,label,category,tier,False,family[i],stage)))
    family_use = collections.Counter()
    for key, candidates in temporary.items():
        reliable = [(i,m) for i,m in candidates if m.tier in {"GOLD", "REVIEWED"}]
        finalists = reliable or candidates
        if len({m.label for _,m in finalists}) != 1:
            summary["contradictory_normalized_group"] += 1
            continue
        i,m = finalists[0]
        bound = 6 if reliable else 3
        if family_use[(m.split,m.family,m.label)] < bound:
            data.append((i,m))
            family_use[(m.split,m.family,m.label)] += 1
    prepared = {stage: [m for _,m in data if m.split == stage] for stage in SPLITS}
    fit_families = [{m.family for m in prepared[k]} for k in ("train", "calibration", "validation")]
    if any(s & test_families for s in fit_families) or any(a & b for j,a in enumerate(fit_families) for b in fit_families[j+1:]):
        raise ValueError("Phase four training or model selection family overlap")
    if unknown_families & old_exposed:
        raise ValueError("Previously scored family in new screen")
    manifest = {stage:{"ham":sum(m.label==0 for m in entries), "spam":sum(m.label==1 for m in entries),
                        "tiers":dict(collections.Counter(m.tier for m in entries)),
                        "families":len({m.family for m in entries}),
                        "sha256":digest("\n".join(sorted(f"{m.label}:{digest(m.text)}" for m in entries)))}
                for stage,entries in prepared.items()}
    return data, manifest, dict(summary)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--downloads", type=Path, default=Path.home()/"Downloads")
    paths = ("checkpoint", "cumulative", "retained", "audit", "snapshot", "device-snapshot", "v1", "v2", "v3", "out", "evidence")
    for name in paths:
        parser.add_argument("--"+name,type=Path,required=True)
    args = parser.parse_args()
    out = args.out.resolve()
    if out.is_relative_to(Path.cwd().resolve()):
        raise ValueError("Use a private output directory outside the repository")
    out.mkdir(parents=True,exist_ok=False)
    records,evidence,p2,old,exposed,excluded = load(args,out)
    unknown = []
    previous,splits,notes = partition(records,p2,old,exposed,excluded,unlabelled=unknown)
    original = json_file(args.v3 / "split-manifest.json")
    if original["splits"] != splits or original["notes"] != dict(notes) or len(unknown) != 4763:
        raise ValueError("Phase three frozen cohorts did not reproduce")
    baseline, cutoff, _, p, decisions = freeze_baseline(args,out,previous,evidence)
    print(f"Reproduced original Lite V2 Recalibrated cutoff and {len(unknown)} unscreened prior families",flush=True)
    rows = read_snapshot(args.device_snapshot)
    two_way = communication(rows)
    reviews = {i:semantic_review(rows[i],two_way) if len(m.original) <= 16384 else (None,"over_limit","bounded_input")
               for i,m in records.items()}
    checkpoint = json_file(args.checkpoint)
    not_spam = {r["sms_id"] for r in checkpoint["reviewed"] if r["review_status"]=="not_recommended_spam"}
    reviewed = json_file(out / "dataset-manifest.json")
    extra_conflicts = {i for i,m in records.items() if m.label < 0 and type(rows[i].get("manual_spam")) is bool
                       and m.split == ""}
    verified, *_ = reviewed_records(args.downloads,include_latest=False)
    extra_conflicts = {i for i in extra_conflicts if i in verified and rows[i]["manual_spam"] != bool(verified[i].label)}
    excluded |= extra_conflicts
    data, split_info, coverage = pool(records,previous,p2,exposed,unknown,reviews,excluded)
    save(out / "split-manifest.json",{"frozen_before_fit":True,"splits":split_info,"verified_independent":0,
                                      "unknown_legacy_families":len(unknown),"unknown_coverage":coverage})
    save(out / "label-quality.json", {"checkpoint_not_recommended_screened":len(not_spam),
         "checkpoint_content_categories":dict(collections.Counter(reviews[i][1] for i in not_spam)),
         "all_incoming_reviewed":len(reviews),"prior_unknown_screened":len(unknown),
         "prior_unknown_categories":dict(collections.Counter(reviews[i][1] for i in unknown)),
         "device_review_conflicts_withheld":len(excluded),"archive_folder_is_label":False,
         "heuristic_labels_are_verified":False,"source_manifest":reviewed})
    save(out / "baseline-error-analysis.json",review_errors(previous,evidence,reviews,p,decisions,cutoff))
    print(f"Froze phase four splits. Newly screenable families: {coverage.get('screened_ham',0)+coverage.get('screened_spam',0)}",flush=True)
    messages = [m for _,m in data]
    guards = np.array([evidence[i][2] for i,_ in data])
    full = np.array([evidence[i][1] for i,_ in data])
    baseline_scores = np.array([baseline.predict(sanitize(m.original))[0] for m in messages])
    baseline_report = report(messages,(baseline_scores>=cutoff)&~guards,baseline_scores,cutoff,min(.2,cutoff),SPLITS)
    labels = np.array([m.label for m in messages])
    validation = np.array([m.split=="validation" for m in messages])
    trusted = np.array([m.tier in {"GOLD","REVIEWED"} for m in messages])
    fixed_weight_cutoff = max(threshold(baseline_scores[selected],labels[selected],guards[selected],MAX_FPR)
                              for selected in (validation,validation & trusted))
    cutoff_control = report(messages,(baseline_scores>=fixed_weight_cutoff)&~guards,baseline_scores,
                            fixed_weight_cutoff,min(.2,fixed_weight_cutoff),SPLITS)
    config, trials, result, vectors = fit(messages,guards,full,{**baseline.config,"recalibrated_cutoff":cutoff},out)
    save(out / "model-comparison.json",{"baseline":baseline_report,"candidate":result,"trials":trials,
         "baseline_weights_with_phase4_validation_cutoff":{"threshold":fixed_weight_cutoff,"metrics":cutoff_control},
         "selected_from_validation":config["trial"],"verification_gate_passed":False,
         "routing_replacement":False,"cause":"No independently verified reference cohort for adoption"})
    save(out / "golden-vectors.json",vectors)
    paths = (out/"baseline"/"persiansms-lite-v2.json.gz",out/"persiansms-lite-v2-continuation.json.gz")
    perf = benchmark_history(baseline,paths,list(records.values()),evidence,cutoff)
    save(out / "benchmark-report.json",perf)
    save(out / "privacy-report.json",{"candidate_representation":config["representation"],
         "baseline_and_candidate_share_allowed":False,"known_limits":["Open-ended personal names cannot be cleared by a deterministic mask",
         "Lexical weights and hash buckets may reveal associations with private training content"],
         "raw_text_saved_to_reports":False,"synthetic_vector_rows":len(vectors)})
    print("Lite V2 continuation trained, exported, and evaluated",flush=True)


if __name__ == "__main__":
    main()
