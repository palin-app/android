import gzip
import json
import platform
import subprocess
import sys
from pathlib import Path
from time import perf_counter
from types import SimpleNamespace

import numpy as np
import psutil

from dataset import digest, json_file
from evaluation import kotlin, outcomes, save
from full_lite_cv import MODEL, ranking
from phase3_data import file_hash
from run_approved_lite import score_chunks
from run_phase6_review import load_weights
from train_lite_v2_continuation import PortableScorer, input_transform

NEW = "Lite V2 Full Approved"
PREVIOUS = "Lite V2 Approved eb42f89"


def load_model(path):
    with gzip.open(path, "rt", encoding="utf-8") as file:
        return json.load(file)


def compare_baselines(models, scores, corpus, dedicated):
    results = {}
    y, common = corpus.labels, corpus.protected
    for name in models.keys() - {NEW}:
        raw, p = scores[name]
        above = p >= models[name]["spam_threshold"]
        results[name] = {
            "prior_exposure_possible": True,
            "original_guard_operating": outcomes(y, above & ~dedicated),
            "common_guard_operating": outcomes(y, above & ~common),
            "unguarded_operating": outcomes(y, above),
            "ranking_common_guard": ranking(y, raw, common),
            "probability_threshold": models[name]["spam_threshold"],
        }
    return results


def error_counts(corpus, decisions, above, flags):
    labels = corpus.labels
    return {
        label: {
            **outcomes(labels[mask], decisions[mask]),
            "fn_guard_veto_after_score_passed": int(sum(mask & (labels == 1) & above & ~decisions)),
            "fn_score_below_threshold": int(sum(mask & (labels == 1) & ~above)),
        } for label, mask in flags.items()
    }


def family_bootstrap(labels, decisions, families):
    _, inverse = np.unique(families, return_inverse=True)
    stats = np.column_stack([np.bincount(inverse, weights=mask) for mask in
                             ((labels == 1) & decisions, (labels == 0) & decisions, labels == 1, labels == 0)])
    rng = np.random.default_rng(20261207)
    draws = []
    for _ in range(1000):
        tp, fp, positives, negatives = stats[rng.integers(len(stats), size=len(stats))].sum(axis=0)
        if tp + fp and positives and negatives:
            draws.append((tp / (tp + fp), tp / positives, fp / negatives))
    intervals = np.quantile(draws, (.025, .975), axis=0).T
    return {"draws": len(draws), "unit": "family", **{metric: band.tolist() for metric, band in
            zip(("precision", "recall", "fpr"), intervals, strict=True)}}


def verify(args, out, prepared):
    corpus, ids, bodies, live, cached, dedicated, full, critical, keep, probes, _ = prepared
    y, guard = corpus.labels, corpus.protected
    frozen_path = out / "cross-validation-frozen.json"
    frozen = json_file(frozen_path)
    refit = json_file(out / "full-refit.json")
    if (file_hash(frozen_path) != refit["outer_report_sha256_frozen_before_refit"]
            or file_hash(out / MODEL) != refit["model_sha256"]):
        raise ValueError("Frozen CV report or exported model checksum mismatch")
    with np.load(out / "private-oof-scores.npz", allow_pickle=False) as arrays:
        nested, probabilities, decisions, fold_ids, recipe_oof = (
            arrays[name] for name in ("nested_scores", "nested_probabilities", "nested_decisions", "fold_ids",
                                      "final_recipe_oof"))
    details = frozen["outer_folds_detail"]
    cutoffs = np.array([fold["train_only_cutoff"] for fold in details])
    above = nested >= cutoffs[fold_ids - 1]
    if (not all(len(a) == len(y) for a in (nested, probabilities, decisions, fold_ids, recipe_oof))
            or set(fold_ids) != {fold["fold"] for fold in details}
            or not np.array_equal(decisions, above & ~guard)
            or outcomes(y, decisions) != frozen["nested_oof_operating"]):
        raise ValueError("Frozen nested evaluation does not reproduce")
    for group in (corpus.families, corpus.exact_groups):
        order = np.argsort(group)
        if np.any((group[order][1:] == group[order][:-1]) & (fold_ids[order][1:] != fold_ids[order][:-1])):
            raise ValueError("A stored evaluation fold overlaps a fitted family")
    for fold in details:
        mask = fold_ids == fold["fold"]
        if outcomes(y[mask], decisions[mask]) != fold["heldout_operating"]:
            raise ValueError("A frozen held-out fold does not reproduce")
    print("Frozen nested OOF coverage, decisions and family separation reproduced", flush=True)

    paths = {
        "Lite V2 Recalibrated": args.history / "experiment-v4-verified/baseline/persiansms-lite-v2.json.gz",
        "Lite V2 Phase 5": args.history / "experiment-v5-verified/persiansms-lite-v2-phase5.json.gz",
        PREVIOUS: args.history / "lite-v2-approved-fdb26ce/persiansms-lite-v2-approved.json.gz",
        NEW: out / MODEL,
    }
    models, baseline_hashes = load_weights(SimpleNamespace(v4=args.history / "experiment-v4-verified",
                                                          v5=args.history / "experiment-v5-verified"))
    prior = json_file(paths[PREVIOUS].parent / "model-settings.json")
    if file_hash(paths[PREVIOUS]) != prior["sha256"]:
        raise ValueError("Previous approved model checksum mismatch")
    models.update({name: load_model(paths[name]) for name in (PREVIOUS, NEW)})
    scores = {}
    for name, config in models.items():
        scores[name] = score_chunks(PortableScorer(config), corpus.texts[config["normalizer"]])
    for name, config in models.items():
        if not np.isfinite(scores[name][1]).all() or len(scores[name][1]) != len(y):
            raise ValueError("An approved row did not produce a valid portable score")
    final_above = scores[NEW][1] >= models[NEW]["spam_threshold"]
    final_decision = final_above & ~guard
    baseline_results = compare_baselines(models, scores, corpus, dedicated)
    save(out / "model-comparison.json", {
        "new_nested_heldout_oof": {"operating": frozen["nested_oof_operating"],
                                  "ranking": frozen["nested_oof_ranking"],
                                  "family_bootstrap_95_intervals": family_bootstrap(y, decisions, corpus.families)},
        "previous_fixed_models_on_same_approved_labels": baseline_results,
        "previous_fixed_model_evaluation_may_include_their_earlier_training_or_selection_rows": True,
        "new_fixed_model_has_no_independent_accuracy_claim_after_full_refit": True,
        "common_guard": models[NEW]["guard"],
        "previous_model_sha256": {**baseline_hashes, PREVIOUS: prior["sha256"]},
    })

    flags = {
        "all_approved": np.ones(len(y), dtype=bool),
        "exact_body_with_contradictory_approved_labels": corpus.conflicting,
        "all_other_approved_rows": ~corpus.conflicting,
        "essential_audited_39": np.array([i in critical for i in ids]),
        "audited_keep_130": np.array([i in keep for i in ids]),
        **{f"outer_fold_{fold['fold']}": fold_ids == fold["fold"] for fold in details},
    }
    save(out / "false-positive-negative.json", {
        "nested_oof": error_counts(corpus, decisions, above, flags),
        "each_row_contributes_to_one_heldout_fold": True,
        "fixed_final_fit_diagnostics_in_sample": error_counts(corpus, final_decision, final_above, flags),
        "private_oof_arrays_sha256": file_hash(out / "private-oof-scores.npz"),
    })

    start = perf_counter()
    actual = kotlin([r["body"] for r in live.values()] + [p["body"] for p in probes],
                    diagnostics=True, classes=args.android_classes)
    replay_seconds = perf_counter() - start
    live_replay, probe_replay = actual[:len(live)], actual[len(live):]
    if any((v[1], v[2], v[3], v[6], v[7]) != (c[1], c[2], c[3], c[6], c[7])
           for v, c in zip(live_replay, cached, strict=True)):
        raise ValueError("Fresh replay changes the frozen V58 essential protection")
    probe_labels = np.array([int(p["expected"] == "spam") for p in probes])
    probe_dedicated = np.array([v[2] or bool(v[7]) for v in probe_replay])
    probe_full = np.array([v[1] or bool(v[6]) for v in probe_replay])
    probe_results = {}
    for name, config in models.items():
        normalize = input_transform(config["normalizer"])
        _, p = PortableScorer(config).score([normalize(probe["body"]) for probe in probes])
        probe_results[name] = {
            "common_guard": outcomes(probe_labels, (p >= config["spam_threshold"]) & ~(probe_dedicated | probe_full)),
            "dedicated_guard": outcomes(probe_labels, (p >= config["spam_threshold"]) & ~probe_dedicated),
        }
    body_hashes = {digest(body) for body in bodies}
    mismatches = int(sum(row[6] + row[7] for row in actual))
    save(out / "essential-regression.json", {
        "prior_audited_service_cases": len(critical), "all_audited_keep": len(keep),
        "heldout_outer_folds": error_counts(corpus, decisions, above, {n: flags[n] for n in
                                           ("essential_audited_39", "audited_keep_130")}),
        "final_fit_in_sample_regression": error_counts(corpus, final_decision, final_above,
                                                       {n: flags[n] for n in
                                                        ("essential_audited_39", "audited_keep_130")}),
        "synthetic_prior_audit_regression": probe_results,
        "synthetic_exact_body_overlap_with_approved": sum(digest(p["body"]) in body_hashes for p in probes),
        "guarded_approved_rows": int(sum(guard)), "additional_rows_protected_by_full_essential_veto": int(sum(full & ~dedicated)),
        "final_protected_rows_ever_marked_spam": int(sum(final_decision & guard)),
        "replayed_history_rows": len(live_replay), "synthetic_rows": len(probe_replay),
        "v58_guard_runtime_errors": mismatches, "v58_cached_evidence_mismatches": 0,
    })
    print(f"V58 guards replayed on {len(live_replay)} local history rows plus {len(probe_replay)} synthetic cases",
          flush=True)

    benchmark_script = Path(__file__).with_name("benchmark_full_lite.py")
    timings = {}
    for name, path in paths.items():
        command = [sys.executable, "-B", str(benchmark_script), str(path), str(args.device_snapshot)]
        if name == "Lite V2 Recalibrated":
            command.append("--legacy")
        response = subprocess.run(command, capture_output=True, check=True, timeout=240)
        timings[name] = json.loads(response.stdout)
        if timings[name]["history_rows"] != len(live):
            raise ValueError("Benchmark did not use the whole existing history")
        print(f"Full-history speed and memory measured in isolation: {name}", flush=True)
    save(out / "benchmark-report.json", {
        "platform": platform.platform(), "python": platform.python_version(),
        "logical_cpus": psutil.cpu_count(), "memory_installed_bytes": psutil.virtual_memory().total,
        "benchmark_process_isolation_per_model": True, "models": timings, "v58_replay_wall_seconds": replay_seconds,
        "v58_dedicated_history_seconds": sum(row[4] for row in live_replay) / 1e9,
        "v58_full_history_seconds": sum(row[5] for row in live_replay) / 1e9,
        "elapsed_cv_seconds": frozen["seconds_before_refit"], "elapsed_final_refit_seconds": refit["seconds_including_export_parity"],
    })
