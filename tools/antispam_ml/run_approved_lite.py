import argparse
import collections
import csv
import gzip
import json
import os
import platform
from pathlib import Path
from time import perf_counter

os.environ.update(OPENBLAS_NUM_THREADS="2", OMP_NUM_THREADS="2", MKL_NUM_THREADS="2")

import numpy as np
import psutil
from scipy.stats import beta
from sklearn.metrics import roc_auc_score

from approved_data import APPROVED, SPLITS, prepare, verified_file
from dataset import json_file, sanitize
from evaluation import benchmark, kotlin, outcomes, save
from phase3_data import file_hash
from run_phase6_review import load_weights
from train_approved_lite import summarize, train
from train_lite_v2_continuation import PortableScorer, input_transform, probability

NEW = "Lite V2 Approved"
MODEL_NAME = "persiansms-lite-v2-approved.json.gz"
BATCH = 384


def score_chunks(scorer, normalized):
    chunks = [scorer.score(normalized[start:start + BATCH]) for start in range(0, len(normalized), BATCH)]
    return tuple(np.concatenate(values) for values in zip(*chunks, strict=True))


def compare(samples, models, scores, dedicated, full, representatives, essential, probes, probe_guards):
    y = np.array([m.label for _, m in samples])
    approved = np.array([m.tier == APPROVED for _, m in samples])
    validation = np.array([m.split == "validation" for _, m in samples]) & approved
    masks = {s: np.array([m.split == s for _, m in samples]) for s in SPLITS}
    masks.update({s + "_approved": masks[s] & approved for s in ("train", "calibration", "validation", "test")})
    masks["audited_keep"] = np.array([m.critical for _, m in samples])
    masks["audited_essential"] = np.array([i in essential for i, _ in samples])
    masks["independent_representatives"] = np.array([i in representatives for i, _ in samples])
    result, curves = {}, {}
    probe_labels = np.array([1 if p["expected"] == "spam" else 0 for p in probes])
    for name, config in models.items():
        raw, calibrated = scores[name]
        point, _ = summarize(y[validation], raw[validation], dedicated[validation])
        equal_budget_threshold = point["threshold"]
        fixed = calibrated >= config["spam_threshold"]
        decisions = fixed & ~dedicated
        equal_budget = (raw >= equal_budget_threshold) & ~dedicated
        cohorts = {}
        for cohort, mask in masks.items():
            labels = y[mask]
            fixed_result = outcomes(labels, decisions[mask])
            details = {
                "fixed_guarded": fixed_result,
                "same_validation_budget": outcomes(labels, equal_budget[mask]),
                "fixed_full_guard": outcomes(labels, (fixed & ~full)[mask]),
                "fixed_unguarded": outcomes(labels, fixed[mask]),
                "brier": float(np.mean((labels - calibrated[mask]) ** 2)) if mask.any() else None,
            }
            if np.unique(labels).size == 2:
                _, ranking = summarize(labels, raw[mask], dedicated[mask], include_curves=cohort in
                                       {"validation_approved", "test_approved", "test"})
                if "curves" in ranking:
                    curves[(cohort, name)] = ranking.pop("curves")
                details["ranking_analysis_only"] = {
                    **ranking, "raw_standardized_partial_roc_auc_at_fpr_0_001":
                    float(roc_auc_score(labels, raw[mask], max_fpr=.001)),
                }
            negatives = fixed_result["fp"] + fixed_result["tn"]
            if cohort == "independent_representatives" and negatives:
                fp, tn = fixed_result["fp"], fixed_result["tn"]
                details["fpr_one_sided_95_upper"] = float(beta.ppf(.95, fp + 1, tn)) if tn else 1.
            cohorts[cohort] = details
        _, probe_scores = PortableScorer(config).score([input_transform(config["normalizer"])(p["body"]) for p in probes])
        probe_fixed = probe_scores >= config["spam_threshold"]
        result[name] = {
            "fixed_probability_threshold": config["spam_threshold"],
            "equal_budget_logit_threshold": equal_budget_threshold,
            "equal_budget_probability_threshold": float(probability(np.array([equal_budget_threshold]), config["calibration"])[0]),
            "cohorts": cohorts,
            "synthetic_audit_probes": {
                "dedicated_guard": outcomes(probe_labels, probe_fixed & ~probe_guards),
                "unguarded": outcomes(probe_labels, probe_fixed),
            },
        }

    new_decision = (scores[NEW][1] >= models[NEW]["spam_threshold"]) & ~dedicated
    errors, changes = {}, {}
    for cohort, mask in masks.items():
        failures = collections.Counter()
        for j in np.flatnonzero(mask & (new_decision != (y == 1))):
            i, msg = samples[j]
            kind = "fp" if msg.label == 0 else "fn"
            cause = ("guard_blocked" if dedicated[j] and scores[NEW][1][j] >= models[NEW]["spam_threshold"]
                     else "score_below_cutoff" if kind == "fn" else "score_above_cutoff")
            category = "audited_essential" if i in essential else "audited_keep" if msg.critical else msg.category
            failures[kind, cause, msg.tier, category] += 1
        errors[cohort] = [{"kind": kind, "mechanism": cause, "label_source": tier, "prior_category": category, "count": n}
                          for (kind, cause, tier, category), n in sorted(failures.items())]
        expected = result[NEW]["cohorts"][cohort]["fixed_guarded"]
        if sum(failures.values()) != expected["fp"] + expected["fn"]:
            raise ValueError("An evaluation error was not accounted for")
        changes[cohort] = {}
        for name in models.keys() - {NEW}:
            old_decision = (scores[name][1] >= models[name]["spam_threshold"]) & ~dedicated
            changes[cohort][name] = {
                "ham_fixed": int(sum(mask & (y == 0) & old_decision & ~new_decision)),
                "ham_new_errors": int(sum(mask & (y == 0) & ~old_decision & new_decision)),
                "spam_recovered": int(sum(mask & (y == 1) & ~old_decision & new_decision)),
                "spam_new_misses": int(sum(mask & (y == 1) & old_decision & ~new_decision)),
            }
    return result, errors, changes, curves


def curves_csv(path, curves):
    with path.open("w", encoding="utf-8", newline="") as file:
        fields = ("cohort", "model", "curve", "threshold", "tp", "fp", "recall", "fpr", "precision")
        writer = csv.DictWriter(file, fieldnames=fields)
        writer.writeheader()
        for (cohort, name), variants in curves.items():
            for kind, rows in variants.items():
                writer.writerows({"cohort": cohort, "model": name, "curve": kind, **row} for row in rows)


def benchmark_models(models, model_paths, live):
    bodies = [r["body"] for r in live.values()]
    sample = [bodies[i] for i in np.linspace(0, len(bodies) - 1, 128, dtype=int)]
    data = {}
    process = psutil.Process()
    for name, path in model_paths.items():
        started = perf_counter()
        rss = process.memory_info().rss
        with gzip.open(path, "rt", encoding="utf-8") as file:
            config = json.load(file)
        scorer = PortableScorer(config if name != "Lite V2 Recalibrated" else models[name])
        initialized = perf_counter()
        load_rss = process.memory_info().rss - rss
        normalize = input_transform(models[name]["normalizer"])

        def score(raw_bodies):
            return scorer.score([normalize(body) for body in raw_bodies])

        end_to_end = benchmark(score, sample)
        normalized_sample = [normalize(body) for body in sample]
        inference = benchmark(scorer.score, normalized_sample)
        started_norm = perf_counter()
        normalized = [normalize(body) for body in bodies]
        norm_time = perf_counter() - started_norm
        started_score = perf_counter()
        raw, probabilities = score_chunks(scorer, normalized)
        score_time = perf_counter() - started_score
        if len(raw) != len(bodies) or not np.isfinite(probabilities).all():
            raise ValueError("Full-history benchmark did not complete")
        data[name] = {"model_bytes_gzip": path.stat().st_size, "load_and_init_ms": (initialized - started) * 1000,
                      "load_rss_delta_bytes": load_rss, "end_to_end_latency": end_to_end, "inference_latency": inference,
                      "history_normalization_seconds": norm_time, "history_inference_seconds": score_time,
                      "full_history_seconds": norm_time + score_time, "history_rows_per_second": len(bodies) / (norm_time + score_time),
                      "inference_errors": 0}
        print(f"Benchmarked {name} on {len(bodies)} messages", flush=True)
    return {"platform": platform.platform(), "machine": platform.machine(), "logical_cpus": psutil.cpu_count(),
            "host_memory_bytes": psutil.virtual_memory().total, "history_rows": len(bodies), "batch_size": BATCH,
            "runtime": platform.python_version(), "models": data}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    for option in ("ham", "spam", "checkpoint", "audit", "content-review", "device-snapshot", "evidence",
                   "history", "v4", "v5", "android-classes", "out"):
        parser.add_argument("--" + option, type=Path, required=True)
    args = parser.parse_args()
    out = args.out.resolve()
    repo = Path(__file__).resolve().parents[2]
    if out.is_relative_to(repo):
        raise ValueError("Keep model artifacts and reports outside the repository")
    out.mkdir(parents=True, exist_ok=False)
    models, baseline_hashes = load_weights(args)
    live, samples, representatives, essential, probes, manifest, split = prepare(args, baseline_hashes)
    save(out / "dataset-manifest.json", manifest)
    save(out / "split-manifest.json", split)
    old_evidence = json_file(args.evidence)
    if old_evidence["snapshot_sha256"] != manifest["snapshot_sha256"]:
        raise ValueError("The cached V58 guard evidence comes from another archive")
    previous = json_file(args.history / "phase7-review/phase7-labeling-manifest.json")
    verified_file(args.evidence, previous["inputs"]["evidence"])
    by_id = dict(zip(live, old_evidence["rows"], strict=True))
    guards = np.array([bool(by_id[i][2]) or bool(by_id[i][7]) for i, _ in samples])
    full_guards = np.array([bool(by_id[i][1]) or bool(by_id[i][6]) for i, _ in samples])
    print(f"Frozen family splits for {len(samples)} labelled messages", flush=True)
    start = perf_counter()
    config, trials, dev_rows, logits, probabilities = train(samples, guards, sanitize, out / MODEL_NAME)
    train_seconds = perf_counter() - start
    models[NEW] = config
    save(out / "training-trials.json", trials)
    with gzip.open(out / MODEL_NAME, "rt", encoding="utf-8") as file:
        exported = json.load(file)
    models[NEW] = exported

    scores = {}
    for name, model in models.items():
        preprocess = input_transform(model["normalizer"])
        normalized = [preprocess(m.original) for _, m in samples]
        scores[name] = score_chunks(PortableScorer(model), normalized)
    if not (np.allclose(scores[NEW][0][dev_rows], logits, atol=1e-10, rtol=0)
            and np.allclose(scores[NEW][1][dev_rows], probabilities, atol=1e-10, rtol=0)
            and np.array_equal(scores[NEW][1][dev_rows] >= exported["spam_threshold"],
                               probabilities >= exported["spam_threshold"])):
        raise ValueError("Exported Lite V2 inference differs from fitting")
    print("Selected model serialized and checked against fitting scores", flush=True)
    evaluate_run(args, out, live, samples, representatives, essential, probes, models, scores,
                 old_evidence["rows"], guards, full_guards, trials, baseline_hashes, train_seconds)


def evaluate_run(args, out, live, samples, representatives, essential, probes, models, scores,
                 cached_guards, guards, full_guards, trials, baseline_hashes, train_seconds):
    started = perf_counter()
    actual = kotlin([r["body"] for r in live.values()] + [p["body"] for p in probes],
                    diagnostics=True, classes=args.android_classes)
    replay_seconds = perf_counter() - started
    live_replay, probe_replay = actual[:len(live)], actual[len(live):]
    if any((v[1], v[2], v[3], v[6], v[7]) != (c[1], c[2], c[3], c[6], c[7])
           for v, c in zip(live_replay, cached_guards, strict=True)):
        raise ValueError("Fresh V58 guard replay differs from the frozen evidence")
    probe_guards = np.array([v[2] or bool(v[7]) for v in probe_replay])
    comparisons, errors, changes, curves = compare(
        samples, models, scores, guards, full_guards, representatives, essential, probes, probe_guards)
    save(out / "model-comparison.json", {
        "selected": trials["selected"], "test_prior_development_exposure": True,
        "independent_labels_user_approved": True, "models": comparisons,
        "fixed_cutoff_pairwise_changes": changes, "baseline_weight_sha256": baseline_hashes,
    })
    save(out / "remaining-errors.json", errors)
    curves_csv(out / "precision-recall.csv", curves)
    save(out / "model-settings.json", {
        **{k: v for k, v in models[NEW].items() if k not in {"parts", "weights", "intercept"}},
        "parts": [{k: p[k] for k in ("analyzer", "ngram_range", "weight")} | {"features": len(p["idf"])}
                  for p in models[NEW]["parts"]],
        "sha256": file_hash(out / MODEL_NAME),
    })
    perf = benchmark_models(models, {
        "Lite V2 Recalibrated": args.v4 / "baseline/persiansms-lite-v2.json.gz",
        "Lite V2 Phase 5": args.v5 / "persiansms-lite-v2-phase5.json.gz",
        NEW: out / MODEL_NAME,
    }, live)
    perf["training_seconds"] = train_seconds
    perf["v58_replay"] = {"history_rows": len(live_replay), "synthetic_rows": len(probe_replay),
                          "wall_seconds_including_jvm_and_transfer": replay_seconds,
                          "dedicated_history_seconds": sum(row[4] for row in live_replay) / 1e9,
                          "full_history_seconds": sum(row[5] for row in live_replay) / 1e9,
                          "guard_errors": sum(row[6] + row[7] for row in actual), "cached_guard_mismatches": 0}
    save(out / "benchmark-report.json", perf)
    print("Completed offline Lite V2 training, replay, comparison and benchmarks", flush=True)


if __name__ == "__main__":
    main()
