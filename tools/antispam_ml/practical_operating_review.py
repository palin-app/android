import argparse
import gzip
import json
import os
from pathlib import Path

os.environ.update(OPENBLAS_NUM_THREADS="2", OMP_NUM_THREADS="2", MKL_NUM_THREADS="2")

import numpy as np

from evaluation import outcomes, save
from phase3_data import file_hash
from run_synthetic_lite import BASELINE, CANDIDATE, LEGACY_ESSENTIAL, PRIOR, synthetic_rows
from synthetic_lite_training import APPROVED_SPAM_PRIOR, OPERATING_COSTS, OUTPUT_MODEL, practical_cost
from synthetic_regression import gates, load_benchmark, score

PRIMARY_PROFILE = "balanced"
COHORT_WEIGHTS = {"legacy_regression": .65, "fresh_synthetic_holdout": .35}


def review_population(rows, model, thresholds, critical, android_classes):
    _, probabilities, _ = score(model, [r["body"] for r in rows])
    labels = np.array([r["label"] for r in rows])
    selected = np.flatnonzero(probabilities >= min(thresholds.values()))
    veto = np.zeros(len(rows), dtype=bool)
    replayed = None
    if len(selected):
        masks, replayed = gates([rows[i]["body"] for i in selected], android_classes)
        veto[selected] = masks["union"]
    source = np.ones(len(rows), dtype=bool)
    measures = {}
    for mode, threshold in thresholds.items():
        mark = probabilities >= threshold
        guarded = mark & ~veto
        measures[mode] = {
            "threshold": threshold, "standalone": outcomes(labels, mark), "guarded": outcomes(labels, guarded),
            "critical_fp": int(sum(critical & (labels == 0) & guarded)),
            "costs": {profile: practical_cost(labels, guarded, source, critical, profile) for profile in OPERATING_COSTS},
        }
    return measures, replayed, probabilities, veto


def reference_cost(metrics):
    m = metrics["fixed_with_essential_v58"]
    essential = metrics["critical_ham_false_positive"]
    ordinary_weight, essential_weight = OPERATING_COSTS[PRIMARY_PROFILE]
    return .2 * (APPROVED_SPAM_PRIOR * m["fn"] / (m["tp"] + m["fn"])
                 + (1 - APPROVED_SPAM_PRIOR)
                 * (ordinary_weight * (m["fp"] - essential) + essential_weight * essential) / (m["fp"] + m["tn"]))


def write_recommended_errors(path, inputs, threshold, expected):
    with path.open("w", encoding="utf-8", newline="\n") as file:
        for population, (rows, p, veto) in inputs.items():
            y = np.array([r["label"] for r in rows])
            above = p >= threshold
            marked = above & ~veto
            if outcomes(y, marked) != expected[population]["guarded"]:
                raise ValueError("Recommended error export differs from the verified operating counts")
            for i in np.flatnonzero(marked != y):
                row = rows[i]
                item = {"population": population, "row": row.get("id", row.get("sms_id")),
                        "category": row["category"], "family_id": row.get("family_id"),
                        "label": int(y[i]), "candidate_probability": float(p[i]),
                        "error": "fp" if marked[i] else "fn",
                        "reason": "guard_veto" if above[i] and veto[i] else "threshold"}
                file.write(json.dumps(item, ensure_ascii=False, separators=(",", ":")) + "\n")


def main():
    parser = argparse.ArgumentParser()
    for name in ("out", "legacy-report", "legacy-test", "android-classes"):
        parser.add_argument("--" + name, type=Path, required=True)
    args = parser.parse_args()
    out = args.out
    fit = json.loads((out / "candidate-fit.json").read_bytes())
    original = json.loads((out / "comparison.json").read_bytes())
    manifest = json.loads((out / "synthetic-dataset-manifest.json").read_bytes())
    candidate_path = out / OUTPUT_MODEL
    if file_hash(candidate_path) != fit["candidate_sha256"]:
        raise ValueError("The fixed evaluation candidate changed")
    with gzip.open(candidate_path, "rt", encoding="utf-8") as file:
        model = json.load(file)
    _, legacy, complete = load_benchmark(args.legacy_report, args.legacy_test)
    if not complete:
        raise ValueError("Operating review requires the full frozen legacy benchmark")
    fresh = synthetic_rows(out, manifest, "fresh")
    thresholds = {name: details["cutoff_probability"] for name, details in fit["operating_points"].items()}
    report, runtime, scored = {}, {}, {}
    for name, rows, critical in (
        ("legacy_regression", legacy, np.array([r["label"] == 0 and r["category"] in LEGACY_ESSENTIAL for r in legacy])),
        ("fresh_synthetic_holdout", fresh, np.array([r["critical"] for r in fresh])),
    ):
        result, runtime[name], probabilities, veto = review_population(rows, model, thresholds, critical,
                                                                         args.android_classes)
        scored[name] = rows, probabilities, veto
        original_result = original["populations"][name][CANDIDATE]
        if (result[fit["chosen_operating_profile"]]["guarded"] != original_result["fixed_with_essential_v58"]
                or result[fit["chosen_operating_profile"]]["critical_fp"] != original_result["critical_ham_false_positive"]):
            raise ValueError("The originally frozen operating point did not replay")
        report[name] = result
        print(f"Pre-frozen alternatives scored for {name}", flush=True)

    scores = {
        name: sum(COHORT_WEIGHTS[cohort] * result[name]["costs"][PRIMARY_PROFILE] for cohort, result in report.items())
        for name in thresholds
    }
    reference = {
        label: sum(COHORT_WEIGHTS[cohort] * reference_cost(original["populations"][cohort][label])
                   for cohort in report)
        for label in (BASELINE, PRIOR)
    }
    selected = min(scores, key=scores.get)
    selection = {
        "profiles_fixed_before_tests": True, "operating_selection_after_benchmark_review": True,
        "original_validation_choice": fit["chosen_operating_profile"], "recommended_new_model_profile": selected,
        "recommended_threshold_probability": thresholds[selected],
        "reference_cost_profile": PRIMARY_PROFILE, "cohort_weights": COHORT_WEIGHTS,
        "new_profile_costs": scores, "immutable_reference_costs": reference, "populations": report, "gate_replay": runtime,
    }
    save(out / "practical-operating-review.json", selection)
    if selected != fit["chosen_operating_profile"]:
        previous = model["calibration"]
        from math import log
        probability = thresholds[selected]
        model["spam_threshold"] = probability
        model["raw_spam_threshold"] = (log(probability / (1. - probability)) - previous["offset"]) / previous["slope"]
        model["ham_threshold"] = min(.2, probability)
        target = out / "persiansms-lite-v2-practical-recommended.json.gz"
        with gzip.open(target, "wt", encoding="utf-8", compresslevel=6) as file:
            json.dump(model, file, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
        selection["recommended_model_sha256"] = file_hash(target)
        selection["recommended_model_file"] = target.name
    else:
        selection["recommended_model_sha256"] = fit["candidate_sha256"]
        selection["recommended_model_file"] = candidate_path.name
    selection["only_deployed_threshold_differs_from_fitted_candidate"] = selected != fit["chosen_operating_profile"]
    write_recommended_errors(out / "remaining-recommended-errors.jsonl", scored, thresholds[selected],
                             {name: result[selected] for name, result in report.items()})
    save(out / "practical-operating-review.json", selection)
    print(f"Risk-cost operating comparison completed: {selected} at {thresholds[selected]:.6f}", flush=True)


if __name__ == "__main__":
    main()
