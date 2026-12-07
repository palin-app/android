import argparse
import collections
import gzip
import json
import os
import subprocess
import sys
from pathlib import Path
from time import perf_counter

os.environ.update(OPENBLAS_NUM_THREADS="2", OMP_NUM_THREADS="2", MKL_NUM_THREADS="2")

import numpy as np

from approved_data import SEED
from dataset import digest, read_snapshot
from evaluation import outcomes, save
from full_lite_cv import MODEL, Corpus, grouped_folds, ranking
from lite_transfer_normalization import V2_TRANSFER, normalize_transfer
from phase3_data import file_hash
from run_full_approved_lite import portable_scores, prepare
from synthetic_lite_training import OUTPUT_MODEL, export_candidate, fit_candidates, practical_cost
from synthetic_persian_data import SOURCES, signature
from synthetic_regression import by_category, gates, load_benchmark, score
from train_lite_v2_continuation import input_transform

BASELINE = "a8b9091_immutable"
PRIOR = "19d8834_immutable_candidate"
CANDIDATE = "synthetic_candidate"
LEGACY_ESSENTIAL = {"authentication", "account_security", "actual_credit", "actual_debt_reward",
                    "financial_transaction", "installment_due", "investment_transaction", "medical_results",
                    "medical_appointment", "patient_followup", "sim_change", "utility_bill",
                    "mixed_essential_with_promotion", "actual_service_expiry", "loan_followup"}


def synthetic_rows(out, manifest, split):
    path = out / f"synthetic-{split}.jsonl"
    if file_hash(path) != manifest["splits"][split]["sha256"]:
        raise ValueError(f"Synthetic split checksum mismatch: {split}")
    with path.open(encoding="utf-8") as file:
        rows = [json.loads(line) for line in file]
    if (len(rows) != manifest["splits"][split]["rows"]
            or any(r["label_source"] != SOURCES[split] or digest(r["body"]) != r["body_sha256"]
                   or type(r["label"]) is not int or r["label"] not in (0, 1)
                   or (r["critical"] and r["label"] != 0) for r in rows)):
        raise ValueError("Synthetic rows do not match their source and label contract")
    return rows


def make_fit_inputs(args, out, manifest):
    original, ids, bodies, _, _, _, _, audited_critical, _, _, real_manifest = prepare(args)
    frozen_real = args.history / "lite-v2-full-eb42f89/dataset-manifest.json"
    if real_manifest != json.loads(frozen_real.read_bytes()):
        raise ValueError("Approved messages or family assignments changed")
    splits = {name: synthetic_rows(out, manifest, name) for name in ("training", "development", "calibration")}
    previous_path = args.prior_run / "synthetic-dataset-manifest.json"
    previous = json.loads(previous_path.read_bytes())
    if file_hash(previous_path) != manifest["prior_synthetic_manifest_sha256"]:
        raise ValueError("The previous synthetic corpus manifest changed")
    prior_training = synthetic_rows(args.prior_run, previous, "training")
    prior_count = len(prior_training)
    splits["training"] = prior_training + splits["training"]
    groups = {name: {r["family_id"] for r in values} for name, values in splits.items()}
    texts = {name: {r["body_sha256"] for r in values} for name, values in splits.items()}
    if any((groups[a] & groups[b]) or (texts[a] & texts[b]) for a in splits for b in splits if a != b):
        raise ValueError("Synthetic fit and selection boundaries share a family or body")
    n_real = len(bodies)
    rows = splits["training"] + splits["development"] + splits["calibration"]
    source_text = [r["body"] for r in rows]
    guards, replay = gates(source_text[len(splits["training"]):], args.android_classes)
    y = np.r_[original.labels, np.array([r["label"] for r in rows])]
    _, synth_family = np.unique([r["family_id"] for r in rows], return_inverse=True)
    family = np.r_[original.families, original.families.max() + 1 + synth_family]
    exact = np.r_[original.exact_groups, original.exact_groups.max() + 1 + np.arange(len(rows))]
    normalized = {name: text + [input_transform(name)(b) for b in source_text] for name, text in original.texts.items()}
    normalized[V2_TRANSFER] = [normalize_transfer(body) for body in bodies + source_text]
    protected = np.r_[original.protected, np.zeros(len(splits["training"]), dtype=bool), guards["union"]]
    critical = np.r_[(np.isin(ids, sorted(audited_critical)) | original.protected) & (original.labels == 0),
                      np.array([r["critical"] for r in rows])]
    corpus = Corpus(normalized, y, family, exact, np.r_[original.conflicting, np.zeros(len(rows), dtype=bool)], protected)
    real = np.arange(n_real)
    synth = np.arange(n_real, n_real + len(splits["training"]))
    dev_synth = np.arange(synth[-1] + 1, synth[-1] + 1 + len(splits["development"]))
    cal_synth = np.arange(dev_synth[-1] + 1, len(y))
    real_folds = grouped_folds(original.labels, original.families, 7, SEED + 619, attempts=8)
    dev_real, cal_real = real_folds[0][1], real_folds[1][1]
    real_fit = np.setdiff1d(real, np.r_[dev_real, cal_real])
    if any(np.intersect1d(family[a], family[b]).size for a, b in ((real_fit, dev_real), (real_fit, cal_real), (dev_real, cal_real))):
        raise ValueError("Real development and calibration families are not separate")
    save(out / "fit-input-provenance.json", {
        "approved": real_manifest, "real_development_rows": len(dev_real), "real_calibration_rows": len(cal_real),
        "real_initial_fit_rows": len(real_fit), "synthetic_gate_replay": replay,
        "preserved_prior_synthetic_training_rows": prior_count, "new_focused_training_rows": len(synth) - prior_count,
        "real_essential_evidence_rows": int(sum(critical[:n_real])),
        "synthetic_corpora_manifest_sha256": file_hash(out / "synthetic-dataset-manifest.json"),
        "legacy_full_sha256": manifest["legacy_reference_sha256"], "fresh_unread_at_model_selection": True,
    })
    return corpus, real, synth, real_fit, np.r_[dev_real, dev_synth], np.r_[cal_real, cal_synth], cal_synth, critical, prior_count


def compare_population(rows, model_configs, guard, descriptions):
    y = np.array([r["label"] for r in rows])
    critical = np.array([bool(r.get("critical")) for r in rows])
    bodies = [r["body"] for r in rows]
    report, error_rows = {}, []
    for name, config in model_configs.items():
        raw, p, elapsed = score(config, bodies)
        classified = p >= config["spam_threshold"]
        guarded = classified & ~guard["union"]
        metrics = {
            "fixed_standalone": outcomes(y, classified),
            "fixed_with_essential_v58": outcomes(y, guarded),
            "fixed_with_dedicated_v58": outcomes(y, classified & ~guard["dedicated"]),
            "ranking_same_fpr_descriptive_only": ranking(y, raw, guard["union"]) if np.unique(y).size == 2 else None,
            "category_metrics": by_category(rows, y, guarded),
            "probability_threshold": config["spam_threshold"],
            "score_elapsed_seconds": elapsed,
            "critical_ham_count": int(sum(critical & (y == 0))),
            "critical_ham_false_positive": int(sum(critical & (y == 0) & guarded)),
            "synthetic_prior_balanced_error_cost": practical_cost(y, guarded, np.ones(len(y), dtype=bool), critical),
            "ham_recovered_by_guard": int(sum((y == 0) & classified & guard["union"])),
            "spam_vetoed_by_guard": int(sum((y == 1) & classified & guard["union"])),
        }
        report[name] = metrics
        if name == CANDIDATE:
            for i in np.flatnonzero(guarded != y):
                row = rows[i]
                error_rows.append({"population": descriptions, "row": row.get("id", row.get("sms_id")),
                                   "category": row["category"], "family_id": row.get("family_id"),
                                   "approved_synthetic_label": int(y[i]), "candidate_probability": float(p[i]),
                                   "error": "fp" if guarded[i] else "fn",
                                   "reason": "guard_veto" if classified[i] and guard["union"][i] else "threshold"})
    return report, error_rows


def validate_overlap(out, manifest, fresh, legacy_rows):
    legacy_bodies = {signature(r["body"]) for r in legacy_rows}
    fresh_bodies = {signature(r["body"]) for r in fresh}
    fresh_families = {r["family_id"] for r in fresh}
    observed = {"fresh_vs_legacy_normalized_overlap": len(fresh_bodies & legacy_bodies)}
    for split in ("training", "development", "calibration"):
        rows = synthetic_rows(out, manifest, split)
        bodies = {signature(r["body"]) for r in rows}
        observed[f"{split}_vs_legacy_overlap"] = len(bodies & legacy_bodies)
        observed[f"{split}_vs_fresh_overlap"] = len(bodies & fresh_bodies)
        observed[f"{split}_vs_fresh_family_overlap"] = len({r["family_id"] for r in rows} & fresh_families)
    if any(observed.values()):
        raise ValueError("An evaluation message or family is shared with another source")
    return observed


def verify(args, out, manifest, original_model, previous_model):
    fit = json.loads((out / "candidate-fit.json").read_bytes())
    candidate_model = out / OUTPUT_MODEL
    if file_hash(candidate_model) != fit["candidate_sha256"]:
        raise ValueError("Candidate file differs from the frozen fit")
    if manifest["splits"]["fresh"]["sha256"] != fit["fresh_sha256_frozen_before_candidate_fit"]:
        raise ValueError("The fresh test changed since model selection")
    reference, legacy, complete = load_benchmark(args.legacy_report, args.legacy_test)
    if file_hash(original_model) != reference["model_sha256"]:
        raise ValueError("The original Lite V2 model changed")
    fresh = synthetic_rows(out, manifest, "fresh")
    overlap = validate_overlap(out, manifest, fresh, legacy)
    old_manifest = json.loads((args.prior_run / "synthetic-dataset-manifest.json").read_bytes())
    old_training = synthetic_rows(args.prior_run, old_manifest, "training")
    overlap["prior_training_vs_fresh_bodies"] = len({signature(r["body"]) for r in old_training} &
                                                    {signature(r["body"]) for r in fresh})
    overlap["prior_training_vs_fresh_families"] = len({r["family_id"] for r in old_training} &
                                                      {r["family_id"] for r in fresh})
    if any(overlap.values()):
        raise ValueError("A prior training row overlaps the fresh benchmark")
    legacy = [{**r, "critical": r["label"] == 0 and r["category"] in LEGACY_ESSENTIAL} for r in legacy]
    configs = {}
    models = ((BASELINE, original_model), (PRIOR, previous_model), (CANDIDATE, candidate_model))
    for model_name, path in models:
        with gzip.open(path, "rt", encoding="utf-8") as file:
            configs[model_name] = json.load(file)
    review = json.loads(args.audit.read_bytes())
    essential = [{"id": f"v57-probe-{i}", "body": r["body"], "label": int(r["expected"] == "spam"),
                  "category": str(r.get("family", "audit_probe")), "critical": r["expected"] == "keep"}
                 for i, r in enumerate(review["synthetic_probes"])]
    snapshot = read_snapshot(args.device_snapshot)
    audited = [r["sms_id"] for r in review["reviewed_negatives"] if r.get("specific_service_case")]
    real_essential = [{"body": snapshot[i]["body"], "label": 0, "category": "real_audited_essential",
                       "critical": True} for i in audited]
    if len(real_essential) != 39:
        raise ValueError("The fixed set of real essential audit references changed")
    bodies = [r["body"] for r in legacy + fresh + essential + real_essential]
    all_gates, replay = gates(bodies, args.android_classes)
    print(f"V58 replay completed for {len(bodies)} legacy, fresh and essential rows", flush=True)
    a, b = len(legacy), len(legacy) + len(fresh)
    c = b + len(essential)
    population = {}
    errors = []
    for name, rows, bounds in (("legacy_regression", legacy, slice(0, a)), ("fresh_synthetic_holdout", fresh, slice(a, b)),
                               ("prior_essential_regression", essential, slice(b, c)),
                               ("real_essential_regression_in_sample", real_essential, slice(c, len(bodies)))):
        part_gates = {k: v[bounds] for k, v in all_gates.items()}
        result, details = compare_population(rows, configs, part_gates, name)
        population[name] = result
        if rows is not real_essential:
            errors.extend(details)
        print(f"Comparative model scoring complete: {name} ({len(rows)} rows)", flush=True)
    before = population["legacy_regression"][BASELINE]["fixed_standalone"]
    if complete and any(before[k] != reference["metrics"][k] for k in ("tp", "tn", "fp", "fn")):
        raise ValueError("Complete old standalone benchmark did not reproduce")
    save(out / "comparison.json", {"populations": population, "legacy_complete": complete,
                                   "legacy_expected_full_rows": reference["metrics"]["n"],
                                   "legacy_rows_directly_scored": len(legacy), "fresh_rows_scored": len(fresh),
                                   "guard_replay": replay, "overlap": overlap, "new_real_independent_rows_found": 0,
                                   "evaluated_operating_profile": fit["chosen_operating_profile"],
                                   "both_existing_models_preserved": True})
    with (out / "remaining-synthetic-errors.jsonl").open("w", encoding="utf-8", newline="\n") as file:
        for error in errors:
            file.write(json.dumps(error, ensure_ascii=False, separators=(",", ":")) + "\n")
    benchmark_script = Path(__file__).with_name("benchmark_full_lite.py")
    timings = {}
    for name, path in models:
        started = perf_counter()
        proc = subprocess.run([sys.executable, "-B", str(benchmark_script), str(path), str(args.device_snapshot)],
                              check=True, capture_output=True, timeout=240)
        timings[name] = json.loads(proc.stdout)
        timings[name]["process_wall_seconds"] = perf_counter() - started
        print(f"Full existing history scored in isolated process: {name}", flush=True)
    save(out / "benchmark-report.json", timings)
    if file_hash(original_model) != reference["model_sha256"]:
        raise ValueError("The original file changed")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("stage", choices=("fit", "verify"))
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    for option in ("ham", "spam", "checkpoint", "audit", "device-snapshot", "evidence", "history", "out",
                   "android-classes", "legacy-report", "prior-run"):
        parser.add_argument("--" + option, type=Path, required=True)
    parser.add_argument("--legacy-test", type=Path)
    args = parser.parse_args()
    out = args.out.resolve()
    if out.is_relative_to(Path(__file__).resolve().parents[2]):
        raise ValueError("Keep model artifacts and corpora outside Git")
    manifest = json.loads((out / "synthetic-dataset-manifest.json").read_bytes())
    original_model = args.history / "lite-v2-full-eb42f89" / MODEL
    legacy = json.loads(args.legacy_report.read_bytes())
    if file_hash(original_model) != legacy["model_sha256"]:
        raise ValueError("Baseline hash mismatch")
    previous_model = args.prior_run / "persiansms-lite-v2-synthetic-candidate.json.gz"
    previous_fit = json.loads((args.prior_run / "candidate-fit.json").read_bytes())
    if file_hash(previous_model) != previous_fit["candidate_sha256"]:
        raise ValueError("Previous candidate weights changed")
    if args.stage == "verify":
        verify(args, out, manifest, original_model, previous_model)
        return
    corpus, real, synth, real_fit, dev, cal, synth_cal, critical, prior_count = make_fit_inputs(args, out, manifest)
    best, c, profile = fit_candidates(corpus, real_fit, synth, dev, cal, len(real), critical, prior_count, out)
    print(f"Selected before synthetic test scoring: {best.name} at {profile}", flush=True)
    eligible_synth = synth if best.focused else synth[:prior_count]
    fit = export_candidate(corpus, real, eligible_synth, synth_cal, best, c, profile, critical,
                           out / OUTPUT_MODEL, portable_scores)
    fit["retained_prior_synthetic_training_rows"] = prior_count
    fit["additional_focused_synthetic_training_rows"] = len(eligible_synth) - prior_count
    fit["baseline_sha256"] = legacy["model_sha256"]
    fit["prior_candidate_sha256"] = previous_fit["candidate_sha256"]
    fit["fresh_sha256_frozen_before_candidate_fit"] = manifest["splits"]["fresh"]["sha256"]
    save(out / "candidate-fit.json", fit)
    print("Final candidate fitted and portable predictions verified", flush=True)


if __name__ == "__main__":
    main()
