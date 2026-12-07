import argparse
import collections
import gzip
import json
import os
from pathlib import Path
from time import perf_counter

os.environ.update(OPENBLAS_NUM_THREADS="2", OMP_NUM_THREADS="2", MKL_NUM_THREADS="2")

import numpy as np

from approved_data import approved_rows
from dataset import digest, read_snapshot
from evaluation import outcomes, save
from lite_protection_replay import GuardDecision, replay_guard
from phase3_data import file_hash
from run_synthetic_lite import LEGACY_ESSENTIAL
from synthetic_persian_data import signature
from synthetic_regression import load_benchmark, score

EXPECTED_SHA256 = "9a3353c7fd2fff0ba163af83818ce7b1a513a5c68ffbfe74a1970e4de40d9e11"
EXPECTED_THRESHOLD = .8296217775156474
UNCHECKED = GuardDecision(False, False, False, "BELOW_MODEL_THRESHOLD", "NOT_CHECKED", False)
TARGETS = (
    "mixed_language_offer", "mixed_commercial_only", "public_security_advice", "general_site_notice",
    "public_clinical_notice", "public_health_advice", "public_cyber_warning", "public_legal_education",
    "discount_code", "casual_commercial", "credit_offer", "loan_offer", "mixed_essential_with_promotion",
    "fresh_shop_mixed", "fresh_mixed_acquisition", "fresh_civic_recruitment", "fresh_prevention_offer",
    "fresh_redeem_code", "fresh_services_contract_similar",
)


def transitions(rows, decisions, submitted_positive):
    return [{"row": r.get("id", r.get("sms_id")), "category": r["category"], "family_id": r.get("family_id"),
             "label": r["label"], "action": d.action, "v58_evidence": d.observed, "above_model_threshold": bool(p)}
            for r, d, p in zip(rows, decisions, submitted_positive, strict=True) if d.baseline != d.proposed]


def evaluate(model, rows, classes, full_replay, name):
    bodies = [r["body"] for r in rows]
    labels = np.array([r["label"] for r in rows])
    critical = np.array([bool(r.get("critical")) for r in rows])
    raw, p, elapsed = score(model, bodies)
    proposed_by_model = p >= model["spam_threshold"]
    submitted = np.arange(len(rows)) if full_replay else np.flatnonzero(proposed_by_model)
    decisions = [UNCHECKED] * len(rows)
    start = perf_counter()
    if submitted.size:
        replayed = replay_guard([bodies[i] for i in submitted], classes)
        for i, decision in zip(submitted, replayed, strict=True):
            decisions[i] = decision
    duration = perf_counter() - start
    baseline_guard = np.array([d.baseline for d in decisions])
    amended_guard = np.array([d.proposed for d in decisions])
    before = proposed_by_model & ~baseline_guard
    after = proposed_by_model & ~amended_guard
    transitions_audit = transitions(rows, decisions, proposed_by_model)
    by_category = {}
    for category in sorted({r["category"] for r in rows}):
        mask = np.array([r["category"] == category for r in rows])
        by_category[category] = {
            "standalone": outcomes(labels[mask], proposed_by_model[mask]),
            "v58": outcomes(labels[mask], before[mask]), "revised": outcomes(labels[mask], after[mask]),
            "model_below_threshold_spam": int(sum(mask & (labels == 1) & ~proposed_by_model)),
            "revised_veto_spam_after_score_passed": int(sum(mask & (labels == 1) & proposed_by_model & amended_guard)),
            "spam_median_probability": float(np.median(p[mask & (labels == 1)])) if (mask & (labels == 1)).any() else None,
        }
    aggregate = collections.Counter((t["category"], t["label"], t["action"], t["v58_evidence"])
                                    for t in transitions_audit if t["above_model_threshold"])
    print(f"{name}: {len(rows)} scored, {len(submitted)} replayed", flush=True)
    return {
        "standalone": outcomes(labels, proposed_by_model), "v58": outcomes(labels, before),
        "revised": outcomes(labels, after), "all_categories": by_category,
        "rows_scored": len(rows), "jvm_rows_replayed": len(submitted),
        "runtime_errors": sum(d.runtime_error for d in decisions),
        "v58_ham_protections_removed_in_replayed_batch": int(sum((labels == 0) & baseline_guard & ~amended_guard)),
        "new_vetoes_on_spam_above_model_threshold": int(sum((labels == 1) & proposed_by_model & ~baseline_guard & amended_guard)),
        "critical_ham": int(sum((labels == 0) & critical)),
        "v58_critical_ham_fp": int(sum((labels == 0) & critical & before)),
        "revised_critical_ham_fp": int(sum((labels == 0) & critical & after)),
        "score_seconds": elapsed, "jvm_batch_wall_seconds": duration,
        "score_plus_guard_seconds": elapsed + duration,
        "model_rows_per_second_with_replay": len(rows) / (elapsed + duration),
        "route_changes_by_category": [
            {"category": category, "label": label, "action": action, "v58_evidence": reason, "rows": count}
            for (category, label, action, reason), count in sorted(aggregate.items())],
    }, decisions, transitions_audit


def contrast_assertions(rows, decisions):
    issues = []
    for row, d in zip(rows, decisions, strict=True):
        expected = row["expected"]
        valid = (
            (expected == "KEEP_BASELINE" and d.baseline and d.proposed)
            or (expected == "NONE_OR_KEEP" and not (d.baseline and not d.proposed))
            or (expected == "NO_EXTRA" and not (not d.baseline and d.proposed))
            or (expected in {"CLEAR_ACCOUNT", "CLEAR_ORDER"} and not d.proposed)
            or expected == "NO_SAFETY_EXPECTATION"
            or expected == d.action
        )
        if not valid:
            issues.append({"id": row["id"], "expected": expected, "actual": d.action,
                           "baseline_guarded": d.baseline, "revised_guarded": d.proposed})
    return {"rows": len(rows), "families": len({r["family_id"] for r in rows}), "passed": len(rows)-len(issues),
            "issues": issues}


def read_jsonl(path):
    with path.open(encoding="utf-8") as file:
        return [json.loads(line) for line in file]


def main():
    parser = argparse.ArgumentParser()
    for name in ("model", "practical", "legacy-report", "legacy-test", "approved-ham", "approved-spam",
                 "checkpoint", "audit", "snapshot", "android-classes", "out"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--cases", type=Path, default=Path(__file__).with_name("lite_protection_cases.json"))
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    if file_hash(args.model) != EXPECTED_SHA256:
        raise ValueError("The fixed 71688a2 model does not match the recorded digest")
    with gzip.open(args.model, "rt", encoding="utf-8") as file:
        model = json.load(file)
    if model["spam_threshold"] != EXPECTED_THRESHOLD:
        raise ValueError("The fixed 71688a2 threshold changed")
    old_review = json.loads((args.practical / "practical-operating-review.json").read_bytes())
    if old_review["recommended_model_sha256"] != EXPECTED_SHA256:
        raise ValueError("The input model does not match the historical evaluation file")
    _, legacy, complete = load_benchmark(args.legacy_report, args.legacy_test)
    if not complete:
        raise ValueError("The complete legacy benchmark is required")
    old_dataset = json.loads((args.practical / "synthetic-dataset-manifest.json").read_bytes())
    fresh_path = args.practical / "synthetic-fresh.jsonl"
    if file_hash(fresh_path) != old_dataset["splits"]["fresh"]["sha256"]:
        raise ValueError("The prior 4000-row benchmark was modified")
    fresh = read_jsonl(fresh_path)
    cases = json.loads(args.cases.read_bytes())
    if len({r["id"] for r in cases}) != len(cases):
        raise ValueError("Contrast fixture identities must be unique")
    official = json.loads(args.audit.read_bytes())
    essential = {r["sms_id"] for r in official["reviewed_negatives"] if r.get("specific_service_case")}
    audited_ham = {r["sms_id"] for r in official["reviewed_negatives"] if r["expected"] == "keep"}
    approved, _, approved_manifest = approved_rows((args.approved_ham, args.approved_spam), args.checkpoint,
                                                    args.approved_ham.parent)
    if len(essential) != 39 or len(approved) != 26200 or not audited_ham <= approved.keys():
        raise ValueError("The fixed essential/approved reference records differ")
    real = [{**r, "category": "real_essential_39" if i in essential else "real_audited_keep"
             if i in audited_ham else "approved_real", "critical": i in essential} for i, r in approved.items()]
    legacy = [{**r, "critical": r["label"] == 0 and r["category"] in LEGACY_ESSENTIAL} for r in legacy]
    overlap = set(signature(r["body"]) for r in cases) & set(signature(r["body"]) for r in legacy+fresh+real)
    if overlap:
        raise ValueError("An authored contrast case repeats an existing message")
    probes = [{"id": f"previous-probe-{i}", "body": p["body"], "label": int(p["expected"] == "spam"),
               "category": str(p["family"]), "critical": p["expected"] == "keep"}
              for i, p in enumerate(official["synthetic_probes"])]
    immutable = [("legacy_regression", legacy, False), ("fresh_synthetic_holdout", fresh, True),
                 ("authored_contrasts", cases, True), ("prior_synthetic_essential", probes, True),
                 ("approved_real_regression", real, True)]
    combined, changes = {}, []
    for name, rows, full in immutable:
        output, decisions, moved = evaluate(model, rows, args.android_classes, full, name)
        combined[name] = output
        if name in old_review["populations"]:
            baseline = old_review["populations"][name][old_review["recommended_new_model_profile"]]
            if output["standalone"] != baseline["standalone"] or output["v58"] != baseline["guarded"]:
                raise ValueError(f"{name} V58/model baseline differs from the frozen review")
        if name == "authored_contrasts":
            output["expected_guard_checks"] = contrast_assertions(rows, decisions)
        if name != "approved_real_regression":
            changes.extend({"population": name, **r} for r in moved)
        if output["runtime_errors"]:
            raise ValueError(f"{name} had a guard runtime error")
    with (args.out / "synthetic-routing-changes.jsonl").open("w", encoding="utf-8", newline="\n") as file:
        for row in changes:
            file.write(json.dumps(row, ensure_ascii=False, separators=(",", ":"), allow_nan=False) + "\n")
    save(args.out / "lite-protection-comparison.json", {
        "immutable_model_sha256": EXPECTED_SHA256, "immutable_probability_threshold": EXPECTED_THRESHOLD,
        "fresh_real_external_verified_test_rows": 0, "fresh_contrasts_have_no_training_or_test_exact_overlap": True,
        "fixture_sha256": file_hash(args.cases), "real_rows_manifest": approved_manifest,
        "comparison": combined, "weak_categories": {
            name: {category: combined[name]["all_categories"][category] for category in TARGETS
                   if category in combined[name]["all_categories"]} for name in ("legacy_regression", "fresh_synthetic_holdout")
        },
    })
    if combined["approved_real_regression"]["v58_ham_protections_removed_in_replayed_batch"]:
        raise ValueError("A confirmed V58 protection was relaxed on approved real ham")
    if combined["authored_contrasts"]["expected_guard_checks"]["issues"]:
        raise ValueError("A scoped contrast guard assertion failed")

    snapshot = read_snapshot(args.snapshot)
    incoming = [row["body"] for row in snapshot.values() if row["sms_type"] == 1]
    _, p, duration = score(model, incoming)
    candidates = np.flatnonzero(p >= EXPECTED_THRESHOLD)
    bodies = [incoming[i] for i in candidates]
    start = perf_counter()
    protected = replay_guard(bodies, args.android_classes) if bodies else []
    gate_elapsed = perf_counter() - start
    if any(d.runtime_error for d in protected):
        raise ValueError("The full history benchmark had a guard runtime error")
    save(args.out / "lite-protection-benchmark.json", {
        "incoming_rows": len(incoming), "model_positive_rows_sent_to_jvm_guard": len(candidates),
        "score_preprocessing_and_predict_seconds": duration, "jvm_batch_seconds_including_startup": gate_elapsed,
        "end_to_end_seconds": duration + gate_elapsed, "end_to_end_rows_per_second": len(incoming)/(duration+gate_elapsed),
    })
    print("Fixed-checkpoint guard comparison and full history benchmark complete", flush=True)


if __name__ == "__main__":
    main()
