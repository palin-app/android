import argparse
import collections
import dataclasses
import gzip
import json
import os
from pathlib import Path
from time import perf_counter

os.environ.update(OPENBLAS_NUM_THREADS="2", OMP_NUM_THREADS="2", MKL_NUM_THREADS="2")

import numpy as np

from approved_data import SEED
from evaluation import outcomes, save
from full_lite_cv import MODEL, evaluate_partition, grouped_folds, pick_cutoff, scale_scores
from phase3_data import file_hash
from phase6_diagnostics import operating_curve
from run_full_approved_lite import portable_scores, prepare
from train_approved_lite import MAX_FPR, best_at_budget
from train_lite_v2_continuation import probability


def exact_cutoff(scores, point):
    edge = point["threshold"]
    if edge is None:
        return float(np.nextafter(scores.max(), np.inf))
    lower = scores[scores < edge]
    return float((edge + lower.max()) / 2.) if lower.size else float(edge)


def score_quantiles(scores, mask):
    return {str(q): float(v) for q, v in zip((.5, .95, .99, .999, 1.),
            np.quantile(scores[mask], (.5, .95, .99, .999, 1.)), strict=True)}


def n_conflict(corpus, decisions, rows):
    mask = corpus.conflicting[rows]
    return outcomes(corpus.labels[rows][mask], decisions[mask])


def fold_one(corpus, frozen, arrays):
    detail = frozen["outer_folds_detail"][0]
    fold_ids = arrays["fold_ids"]
    training = np.flatnonzero(fold_ids != 1)
    heldout = np.flatnonzero(fold_ids == 1)
    y, guard = corpus.labels, corpus.protected
    from full_lite_cv import recipes
    chosen = next(recipe for block in recipes() for recipe in block if recipe.name == detail["train_only_selection"])
    inner = np.full(len(training), np.nan)
    for j, (fit, valid) in enumerate(grouped_folds(y[training], corpus.families[training], 3, SEED + 101), 1):
        output, _, _ = evaluate_partition(corpus, training[fit], training[valid], ((chosen,),), SEED + 1000 + j)
        inner[valid] = output[chosen.name]
    test, _, _ = evaluate_partition(corpus, training, heldout, ((chosen,),), SEED + 1100)
    heldout_scores = test[chosen.name]
    recorded = arrays["nested_scores"][heldout]
    if not np.allclose(heldout_scores, recorded, atol=1e-9, rtol=0.):
        raise ValueError("The original fold-one scores did not reproduce")
    cutoff, strict = pick_cutoff(y[training], inner, guard[training])
    if not np.isclose(cutoff, detail["train_only_cutoff"], atol=1e-9, rtol=0.):
        raise ValueError("The original fold-one cutoff did not reproduce")
    inner_curve = operating_curve(y[training], inner, guard[training])
    test_curve = operating_curve(y[heldout], heldout_scores, guard[heldout])
    budget = best_at_budget(inner_curve, MAX_FPR)
    budget_edge = exact_cutoff(inner, budget)
    frozen_above = heldout_scores >= cutoff
    chosen_decisions = frozen_above & ~guard[heldout]
    original = outcomes(y[heldout], chosen_decisions)
    if original != detail["heldout_operating"]:
        raise ValueError("The original fold-one decisions did not reproduce")
    compare = outcomes(y[heldout], (heldout_scores >= budget_edge) & ~guard[heldout])
    larger = [p for p in inner_curve if p["tp"] > strict["tp"] and p["fpr"] <= MAX_FPR]
    h_first = [p for p in larger if p["fp"] == min(v["fp"] for v in larger)] if larger else []
    near_cutoff = sorted((p for p in larger), key=lambda p: (-p["precision"], -p["tp"]))[:3]
    eligible_ham_inner = (y[training] == 0) & ~guard[training]
    eligible_ham_test = (y[heldout] == 0) & ~guard[heldout]
    high_ham = training[eligible_ham_inner & (inner >= budget_edge)]
    high_groups = collections.Counter(corpus.families[high_ham].tolist())
    inner_tp_drop = strict["tp"] - budget["tp"]
    return {
        "original_recipe": dataclasses.asdict(chosen), "reproduced_max_absolute_difference": float(np.max(np.abs(heldout_scores-recorded))),
        "frozen_operating": original, "frozen_standardized_threshold": cutoff,
        "inner_precision_constraint_operating_point": strict,
        "same_inner_oof_fpr_only_operating_point": budget, "same_inner_oof_fpr_only_threshold": budget_edge,
        "same_inner_oof_fpr_only_heldout_fixed_decisions": compare,
        "first_larger_recall_block_within_fpr_budget": h_first[0] if h_first else None,
        "best_precision_larger_recall_points_within_fpr_budget": near_cutoff,
        "inner_tp_difference_strict_minus_fpr_only": inner_tp_drop,
        "heldout_oracle_at_fpr_0_001_descriptive_only": best_at_budget(test_curve, MAX_FPR),
        "heldout_missed_below_score_before_veto": int(sum((y[heldout] == 1) & ~frozen_above)),
        "heldout_missed_by_veto_after_score_passed": int(sum((y[heldout] == 1) & frozen_above & guard[heldout])),
        "contradictory_exact_heldout": n_conflict(corpus, chosen_decisions, heldout),
        "remaining_heldout": outcomes(y[heldout][~corpus.conflicting[heldout]], chosen_decisions[~corpus.conflicting[heldout]]),
        "eligible_ham_quantiles_inner": score_quantiles(inner, eligible_ham_inner),
        "eligible_ham_quantiles_heldout": score_quantiles(heldout_scores, eligible_ham_test),
        "spam_quantiles_inner": score_quantiles(inner, y[training] == 1),
        "spam_quantiles_heldout": score_quantiles(heldout_scores, y[heldout] == 1),
        "inner_fpr_only_false_positive_families": len(high_groups),
        "inner_fpr_only_largest_false_positive_family_count": max(high_groups.values(), default=0),
    }


def diagnose(corpus, frozen, arrays, model_path, refit):
    if file_hash(model_path) != refit["model_sha256"]:
        raise ValueError("The existing model must remain byte-identical")
    with gzip.open(model_path, "rt", encoding="utf-8") as file:
        existing = json.load(file)
    raw, p = portable_scores(model_path, corpus.texts[existing["normalizer"]])
    y = corpus.labels
    rows = np.arange(len(y))
    above = p >= existing["spam_threshold"]
    normalized = scale_scores(raw, (
        refit["refit_score_anchor"]["center"], refit["refit_score_anchor"]["spread"]))
    if not np.array_equal(above, normalized >= frozen["final_oof_standardized_cutoff"]):
        raise ValueError("The exported probability threshold does not preserve the mapped logit decision")
    oof = arrays["final_recipe_oof"]
    oof_p = probability(oof, frozen["final_oof_platt"])
    nested_cutoffs = np.array([fold["train_only_cutoff"] for fold in frozen["outer_folds_detail"]])
    nested_before_guard = arrays["nested_scores"] >= nested_cutoffs[arrays["fold_ids"] - 1]
    same_recipe_before_guard = oof >= frozen["final_oof_standardized_cutoff"]
    return {
        "model_sha256": refit["model_sha256"],
        "full_refit_before_guard_in_sample": outcomes(y, above),
        "full_refit_contradictory_before_guard_in_sample": n_conflict(corpus, above, rows),
        "full_refit_other_before_guard_in_sample": outcomes(y[~corpus.conflicting], above[~corpus.conflicting]),
        "nested_oof_brier": frozen["nested_oof_brier"],
        "same_recipe_oof_brier_fit_on_those_oof_scores_descriptive_only": float(np.mean((oof_p-y)**2)),
        "refit_brier_in_sample": float(np.mean((p-y)**2)),
        "nested_oof_before_guard": outcomes(y, nested_before_guard),
        "same_recipe_oof_fixed_global_cutoff_before_guard_fit_on_oof_descriptive_only": outcomes(
            y, same_recipe_before_guard),
        "same_recipe_oof_fixed_global_cutoff_fit_on_oof_descriptive_only": outcomes(
            y, same_recipe_before_guard & ~corpus.protected),
        "score_geometry": refit["score_geometry"],
        "old_oof_and_refit_cutoff_standardized": frozen["final_oof_standardized_cutoff"],
        "old_refit_raw_cutoff": refit["threshold_raw"],
        "old_refit_probability_cutoff": refit["threshold_probability"],
        "rank_tightening_verified_in_sample_only": True,
        "new_independent_user_verified_external_test_rows_found": 0,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("stage", choices=("diagnose", "compare"))
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    for option in ("ham", "spam", "checkpoint", "audit", "device-snapshot", "evidence", "history", "out"):
        parser.add_argument("--" + option, type=Path, required=True)
    args = parser.parse_args()
    out = args.out.resolve()
    if out.is_relative_to(Path(__file__).resolve().parents[2]):
        raise ValueError("Keep results outside the repository")
    out.mkdir(parents=True, exist_ok=True)
    existing = args.history / "lite-v2-full-eb42f89"
    corpus, *_, manifest = prepare(args)
    if manifest != json.loads((existing / "dataset-manifest.json").read_bytes()):
        raise ValueError("The approved corpus or family assignment changed")
    frozen = json.loads((existing / "cross-validation-frozen.json").read_bytes())
    refit = json.loads((existing / "full-refit.json").read_bytes())
    if file_hash(existing / "cross-validation-frozen.json") != refit["outer_report_sha256_frozen_before_refit"]:
        raise ValueError("The previous evaluation needs its original frozen report")
    started = perf_counter()
    with np.load(existing / "private-oof-scores.npz", allow_pickle=False) as arrays:
        if args.stage == "diagnose":
            report = diagnose(corpus, frozen, arrays, existing / MODEL, refit)
            save(out / "refit-and-oof-diagnosis.json", report)
            print("Original full-refit inference and OOF scale audited", flush=True)
            detail = fold_one(corpus, frozen, arrays)
            save(out / "fold-one-diagnosis.json", detail)
            print("Original Fold 1 reproduced and threshold constraint isolated", flush=True)
        else:
            from lite_generalization_experiment import compare
            compare(corpus, arrays["fold_ids"], frozen, args.history, out)
    print(f"{args.stage} complete in {perf_counter() - started:.1f} seconds", flush=True)


if __name__ == "__main__":
    main()
