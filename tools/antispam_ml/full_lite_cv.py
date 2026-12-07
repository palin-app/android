import dataclasses
import gzip
import json
from time import perf_counter

import numpy as np
from sklearn.metrics import average_precision_score, roc_auc_score
from sklearn.model_selection import StratifiedGroupKFold

from approved_data import SEED
from evaluation import outcomes, save
from phase3_data import file_hash
from phase6_diagnostics import operating_curve
from train_approved_lite import MAX_FPR, MIN_PRECISION, best_at_budget, fit_linear
from train_lite_v2_continuation import Trial, block_design, calibrated, probability

OUTER_FOLDS = 5
INNER_FOLDS = 3
MINING_FOLDS = 2
BUDGETS = (0., .0005, .001, .0025, .005, .01)
MODEL = "persiansms-lite-v2-full-approved.json.gz"


@dataclasses.dataclass
class Corpus:
    texts: dict
    labels: np.ndarray
    families: np.ndarray
    exact_groups: np.ndarray
    conflicting: np.ndarray
    protected: np.ndarray


@dataclasses.dataclass(frozen=True)
class Recipe:
    name: str
    features: Trial
    char_analyzer: str
    c: float
    class_power: float
    family_power: float
    duplicate_power: float
    conflict_weight: float
    hard_ham: float = 1.
    hard_spam: float = 1.


def recipes():
    def block(name, word, char, analyzer, df, char_weight, sublinear, settings, norm="l2", normalizer="v2-continuation"):
        trial = Trial(name, features=None, word=word, char=char, min_df=df, char_weight=char_weight,
                      sublinear=sublinear, norm=norm, normalizer=normalizer)
        return tuple(Recipe(f"{name}_{index}", trial, analyzer, *values) for index, values in enumerate(settings, 1))

    return (
        block("word12_char25", (1, 2), (2, 5), "char", 2, 1., True,
              ((3., .85, .45, .25, .6), (14., .35, .50, .30, .65), (35., .15, .30, .35, 1.))),
        block("word12_char36", (1, 2), (3, 6), "char", 2, .8, True,
              ((7., .65, .60, .30, .6), (22., .30, .40, .30, .65), (45., .20, .30, .25, .65),
               (22., .30, .40, .30, .65, 2.5, 1.5), (22., .30, .40, .30, .65, 4., 2.),
               (45., .20, .30, .25, .65, 5., 1.5))),
        block("word13_char35", (1, 3), (3, 5), "char", 2, .7, True,
              ((6., .65, .55, .30, .65), (22., .30, .40, .35, .65, 3., 1.75))),
        block("word12_boundary36", (1, 2), (3, 6), "char_wb", 2, 1.1, True,
              ((8., .60, .45, .30, .65), (30., .20, .40, .30, .65), (30., .20, .40, .30, .65, 4., 2.))),
        block("word12_char35_df1", (1, 2), (3, 5), "char", 1, .9, True,
              ((15., .50, .45, .25, .65), (32., .30, .35, .30, .65, 3., 1.8))),
        block("word12_char26_linear", (1, 2), (2, 6), "char", 3, 1., False,
              ((10., .60, .50, .30, .65), (28., .25, .40, .35, .65, 3., 2.))),
        block("word12_char35_l1", (1, 2), (3, 5), "char", 3, 1., True,
              ((95., .50, .45, .30, .65),), norm="l1"),
        block("legacy_word12_char25", (1, 2), (2, 5), "char", 2, .8, True,
              ((20., .35, .45, .30, .65), (20., .35, .45, .30, .65, 3., 1.75)), normalizer="v2"),
    )


def grouped_folds(labels, families, count, seed, attempts=8):
    totals = np.bincount(labels, minlength=2) / count
    best, quality = None, float("inf")
    for offset in range(attempts):
        splitter = StratifiedGroupKFold(n_splits=count, shuffle=True, random_state=seed + offset)
        folds = list(splitter.split(labels, labels, families))
        counts = np.asarray([np.bincount(labels[valid], minlength=2) for _, valid in folds])
        if (counts == 0).any():
            continue
        skew = float(np.mean(((counts - totals) / totals) ** 2))
        if skew < quality:
            best, quality = folds, skew
    if best is None:
        raise ValueError("Both classes are required in each family fold")
    coverage = np.zeros(len(labels), dtype=np.int16)
    for training, heldout in best:
        coverage[heldout] += 1
        if np.intersect1d(families[training], families[heldout]).size:
            raise ValueError("Family split crossed a fit boundary")
    if not np.all(coverage == 1):
        raise ValueError("Each row must be in exactly one evaluation fold")
    return best


def row_weights(corpus, rows, recipe, hard=None):
    labels = corpus.labels[rows]
    weights = np.ones(len(rows))
    for grouping, exponent in ((corpus.families, recipe.family_power),
                               (corpus.exact_groups, recipe.duplicate_power)):
        _, inverse, counts = np.unique(np.column_stack((grouping[rows], labels)), axis=0,
                                       return_inverse=True, return_counts=True)
        weights *= counts[inverse].astype(float) ** -exponent
    weights[corpus.conflicting[rows]] *= recipe.conflict_weight
    ratio = weights[labels == 0].sum() / weights[labels == 1].sum()
    weights[labels == 1] *= ratio ** recipe.class_power
    if hard is not None:
        negatives, positives = hard
        weights[negatives] *= recipe.hard_ham
        weights[positives] *= recipe.hard_spam
    weights /= weights.mean()
    if not np.isfinite(weights).all() or np.any(weights <= 0):
        raise ValueError("Every approved row must receive finite positive weight")
    return weights


def ham_scale(raw, labels):
    median, upper = np.quantile(raw[labels == 0], (.5, .95))
    return float(median), float(max(upper - median, 1e-8))


def scale_scores(raw, anchor):
    center, spread = anchor
    return (raw - center) / spread


def design(corpus, train, heldout, recipe, export=False):
    text = corpus.texts[recipe.features.normalizer]
    return block_design([text[i] for i in heldout], [text[i] for i in train], recipe.features,
                        character_analyzer=recipe.char_analyzer, export=export)


def mine(corpus, rows, seed):
    base = Recipe("pilot", Trial("pilot", features=None, char=(3, 5), min_df=3),
                  "char", 9., .45, .45, .30, .65)
    labels = corpus.labels[rows]
    folds = grouped_folds(labels, corpus.families[rows], MINING_FOLDS, seed, attempts=3)
    scores = np.full(len(rows), np.nan)
    for train, heldout in folds:
        fit_rows = rows[train]
        matrix, scoring, _ = design(corpus, fit_rows, rows[heldout], base)
        model = fit_linear(matrix, labels[train], row_weights(corpus, fit_rows, base), base.c)
        anchor = ham_scale(model.decision_function(matrix), labels[train])
        scores[heldout] = scale_scores(model.decision_function(scoring), anchor)
    if not np.isfinite(scores).all():
        raise ValueError("Hard-example mining must score every fitting row out of family")
    negatives = (labels == 0) & (scores >= np.quantile(scores[labels == 0], .95))
    positives = (labels == 1) & (scores <= np.quantile(scores[labels == 1], .30))
    return negatives, positives


def evaluate_partition(corpus, rows, heldout, candidate_blocks, seed):
    hard = mine(corpus, rows, seed)
    scores, details = {}, {}
    labels = corpus.labels[rows]
    for block in candidate_blocks:
        matrix, scoring, _ = design(corpus, rows, heldout, block[0])
        for recipe in block:
            model = fit_linear(matrix, labels, row_weights(corpus, rows, recipe, hard), recipe.c)
            anchor = ham_scale(model.decision_function(matrix), labels)
            raw = model.decision_function(scoring)
            scores[recipe.name] = scale_scores(raw, anchor)
            details[recipe.name] = {"ham_anchor_center": anchor[0], "ham_anchor_spread": anchor[1],
                                    "raw_q99_ham": float(np.quantile(raw[corpus.labels[heldout] == 0], .99)),
                                    "feature_count": matrix.shape[1]}
        del matrix, scoring
    return scores, details, (int(sum(hard[0])), int(sum(hard[1])))


def pick_cutoff(labels, scores, guard):
    curve = operating_curve(labels, scores, guard)
    point = best_at_budget(curve, MAX_FPR, MIN_PRECISION)
    if not point["tp"]:
        point = best_at_budget(curve, MAX_FPR)
    if not point["tp"]:
        relaxed = best_at_budget(curve, .005, MIN_PRECISION)
        point = relaxed if relaxed["tp"] else best_at_budget(curve, .005)
    if point["threshold"] is None:
        if not len(curve[1:]):
            raise ValueError("No row can reach the operating threshold")
        point = max(curve[1:], key=lambda p: (p["recall"] * p["precision"], -p["fpr"]))
    edge = point["threshold"]
    lower = scores[scores < edge]
    cutoff = float((edge + lower.max()) / 2) if lower.size else float(edge)
    return cutoff, point


def ranking(labels, scores, guard):
    guarded = operating_curve(labels, scores, guard)
    raw = operating_curve(labels, scores, np.zeros(len(labels), dtype=bool))
    return {
        "roc_auc": float(roc_auc_score(labels, scores)),
        "average_precision": float(average_precision_score(labels, scores)),
        "partial_roc_auc_0_001_standardized": float(roc_auc_score(labels, scores, max_fpr=MAX_FPR)),
        "recall_at_low_fpr_guarded": {str(b): best_at_budget(guarded, b)["recall"] for b in BUDGETS},
        "recall_at_low_fpr_unguarded": {str(b): best_at_budget(raw, b)["recall"] for b in BUDGETS},
    }


def selection_metric(measures):
    stats = measures["ranking"]
    point = measures["operating"]
    guarded = stats["recall_at_low_fpr_guarded"]
    raw = stats["recall_at_low_fpr_unguarded"]
    achieved = (point["fpr"] <= MAX_FPR and (point["precision"] or 0.) >= MIN_PRECISION
                and point["recall"] >= .95)
    mix = (.35 * guarded["0.001"] + .15 * np.mean(list(guarded.values())[:5])
           + .15 * raw["0.001"] + .10 * (point["f1"] or 0.)
           + .08 * stats["partial_roc_auc_0_001_standardized"] + .07 * stats["average_precision"]
           + .04 * stats["roc_auc"] + .03 * (point["precision"] or 0.) + .03 * point["recall"]
           - 2. * max(0., point["fpr"] - MAX_FPR))
    return float(mix + int(achieved))


def assess(labels, scores, guard):
    cutoff, _ = pick_cutoff(labels, scores, guard)
    details = {"operating": outcomes(labels, (scores >= cutoff) & ~guard),
               "ranking": ranking(labels, scores, guard)}
    details["selection_metric"] = selection_metric(details)
    return cutoff, details


def fit_calibration(scores, labels):
    mask = np.ones(len(labels), dtype=bool)
    _, mapping = calibrated(scores, labels, mask, "platt")
    if mapping["slope"] <= 0. or not np.isfinite(list(mapping.values())[1:]).all():
        raise ValueError("Calibration must be finite and preserve ordering")
    return mapping


def fold_counts(corpus, rows):
    labels = corpus.labels[rows]
    return {"ham": int(sum(labels == 0)), "spam": int(sum(labels == 1)),
            "families": len(np.unique(corpus.families[rows])),
            "contradictory_exact_text_rows": int(sum(corpus.conflicting[rows]))}


def cross_validate(corpus, out):
    start = perf_counter()
    candidates = recipes()
    names = [recipe.name for block in candidates for recipe in block]
    y, guard = corpus.labels, corpus.protected
    fixed_scores = {name: np.full(len(y), np.nan) for name in names}
    raw_scores = np.full(len(y), np.nan)
    probabilities = np.full(len(y), np.nan)
    decisions = np.zeros(len(y), dtype=bool)
    fold_ids = np.zeros(len(y), dtype=np.int16)
    report = []
    outer_anchors = []
    window = grouped_folds(y, corpus.families, OUTER_FOLDS, SEED, attempts=16)
    for number, (train, evaluation) in enumerate(window, 1):
        started = perf_counter()
        inner_scores = {name: np.full(len(train), np.nan) for name in names}
        folds = grouped_folds(y[train], corpus.families[train], INNER_FOLDS, SEED + number * 101)
        inner_counts = []
        for inner, (fit, validation) in enumerate(folds, 1):
            values, _, hard_counts = evaluate_partition(corpus, train[fit], train[validation],
                                                        candidates, SEED + number * 1000 + inner)
            for name in names:
                inner_scores[name][validation] = values[name]
            inner_counts.append({"fit": fold_counts(corpus, train[fit]),
                                 "evaluation": fold_counts(corpus, train[validation]),
                                 "hard_ham": hard_counts[0], "hard_spam": hard_counts[1]})
            print(f"Outer {number}/{OUTER_FOLDS}, inner {inner}/{INNER_FOLDS} complete", flush=True)
        if not all(np.isfinite(scores).all() for scores in inner_scores.values()):
            raise ValueError("Inner evaluation coverage is incomplete")
        inner_reports = {name: assess(y[train], values, guard[train]) for name, values in inner_scores.items()}
        selected = max(names, key=lambda name: inner_reports[name][1]["selection_metric"])
        mapping = fit_calibration(inner_scores[selected], y[train])
        cutoff = inner_reports[selected][0]
        candidate_scores, geometry, hard_counts = evaluate_partition(corpus, train, evaluation, candidates,
                                                                      SEED + number * 1000 + 100)
        for name in names:
            fixed_scores[name][evaluation] = candidate_scores[name]
        result = candidate_scores[selected]
        raw_scores[evaluation] = result
        probabilities[evaluation] = probability(result, mapping)
        decisions[evaluation] = (result >= cutoff) & ~guard[evaluation]
        fold_ids[evaluation] = number
        outer_anchors.append(geometry)
        heldout = outcomes(y[evaluation], decisions[evaluation])
        report.append({"fold": number, "train": fold_counts(corpus, train), "evaluation": fold_counts(corpus, evaluation),
                       "inner_folds": inner_counts, "train_only_selection": selected,
                       "train_only_calibration": mapping, "train_only_cutoff": cutoff,
                       "inner_candidate_results": {name: detail for name, (_, detail) in inner_reports.items()},
                       "hard_ham": hard_counts[0], "hard_spam": hard_counts[1],
                       "heldout_operating": heldout, "heldout_ranking": ranking(y[evaluation], result, guard[evaluation]),
                       "seconds": perf_counter() - started})
        print(f"Outer {number} held-out: TP={heldout['tp']} FP={heldout['fp']} FN={heldout['fn']} ({selected})", flush=True)

    if not fold_ids.all() or not all(np.isfinite(a).all() for a in (*fixed_scores.values(), raw_scores, probabilities)):
        raise ValueError("Every approved record needs out-of-fold predictions")
    mean_rank = {name: float(np.mean([fold["inner_candidate_results"][name]["selection_metric"] for fold in report]))
                 for name in names}
    final_name = max(names, key=mean_rank.get)
    final_recipe = next(recipe for block in candidates for recipe in block if recipe.name == final_name)
    final_oof = fixed_scores[final_name]
    final_cutoff, final_oof_fit = assess(y, final_oof, guard)
    final_platt = fit_calibration(final_oof, y)
    frozen = {
        "outer_folds": OUTER_FOLDS, "inner_folds": INNER_FOLDS, "mining_folds": MINING_FOLDS,
        "outer_evaluation_rows": len(y), "outer_family_overlap": 0, "rows_never_outer_evaluated": 0,
        "outer_folds_detail": report, "nested_oof_operating": outcomes(y, decisions),
        "nested_oof_ranking": ranking(y, raw_scores, guard),
        "nested_oof_brier": float(np.mean((probabilities - y) ** 2)),
        "aggregate_train_side_selection_metric": mean_rank,
        "selected_recipe": dataclasses.asdict(final_recipe),
        "selected_recipe_oof_threshold_fitting_metrics_not_independent": final_oof_fit,
        "final_oof_platt": final_platt, "final_oof_standardized_cutoff": final_cutoff,
        "same_recipe_oof_score_geometry": [geometry[final_name] for geometry in outer_anchors],
        "seconds_before_refit": perf_counter() - start,
    }
    save(out / "cross-validation-frozen.json", frozen)
    np.savez_compressed(out / "private-oof-scores.npz", nested_scores=raw_scores, nested_probabilities=probabilities,
                        nested_decisions=decisions, fold_ids=fold_ids, final_recipe_oof=final_oof)
    return frozen, final_recipe, final_oof, decisions, fold_ids


def refit(corpus, out, frozen, recipe, oof, portable_scorer):
    frozen_path = out / "cross-validation-frozen.json"
    frozen_hash = file_hash(frozen_path)
    start = perf_counter()
    y = corpus.labels
    rows = np.arange(len(y))
    hard = mine(corpus, rows, SEED + 9000)
    weights = row_weights(corpus, rows, recipe, hard)
    matrix, _, blocks = design(corpus, rows, [], recipe, export=True)
    model = fit_linear(matrix, y, weights, recipe.c)
    raw = model.decision_function(matrix)
    anchor = ham_scale(raw, y)
    center, spread = anchor
    mapping = frozen["final_oof_platt"]
    cutoff = frozen["final_oof_standardized_cutoff"]
    adjusted = {"method": "platt", "slope": mapping["slope"] / spread,
                "offset": mapping["offset"] - mapping["slope"] * center / spread}
    raw_cutoff = center + spread * cutoff
    level = float(probability(np.array([cutoff]), mapping)[0])
    config = {
        "format": "lite-v2-continuation-1", "trial": recipe.name, "representation": "vocabulary",
        "normalizer": recipe.features.normalizer, "norm": recipe.features.norm,
        "sublinear_tf": recipe.features.sublinear, "parts": blocks,
        "weights": model.coef_[0].tolist(), "intercept": float(model.intercept_[0]),
        "calibration": adjusted, "spam_threshold": level, "raw_spam_threshold": raw_cutoff,
        "ham_threshold": min(.2, level), "guard": "V58 dedicated OR V58 essential full",
    }
    path = out / MODEL
    with gzip.open(path, "wt", encoding="utf-8", compresslevel=6) as file:
        json.dump(config, file, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
    del matrix
    portable_raw, portable_p = portable_scorer(path, corpus.texts[recipe.features.normalizer])
    expected = probability(scale_scores(raw, anchor), mapping)
    raw_error = float(np.max(np.abs(portable_raw - raw)))
    probability_error = float(np.max(np.abs(portable_p - expected)))
    if (raw_error > 1e-9 or probability_error > 1e-9
            or not np.array_equal(portable_p >= level, raw >= raw_cutoff)):
        raise ValueError("Portable full-data Lite V2 model differs from fitting inference")
    if file_hash(frozen_path) != frozen_hash:
        raise ValueError("The frozen cross-validation report changed during refit")
    quantiles = (.50, .95, .99, .999)
    normalized = scale_scores(raw, anchor)
    geometry = {}
    for value, name in enumerate(("ham", "spam")):
        mask = y == value
        geometry[name] = {label: [float(v) for v in np.quantile(values[mask], quantiles)] for label, values in
                          (("outer_oof_standardized", oof), ("full_refit_standardized_in_sample", normalized),
                           ("full_refit_raw_in_sample", raw))}
    report = {
        "fitted_rows": fold_counts(corpus, rows),
        "hard_ham": int(sum(hard[0])), "hard_spam": int(sum(hard[1])),
        "sample_weight_min": float(weights.min()), "sample_weight_max": float(weights.max()),
        "sample_weight_sum_ham": float(weights[y == 0].sum()), "sample_weight_sum_spam": float(weights[y == 1].sum()),
        "features": [{"analyzer": b["analyzer"], "ngram_range": b["ngram_range"], "count": len(b["idf"])} for b in blocks],
        "total_features": len(config["weights"]), "model_size_gzip_bytes": path.stat().st_size,
        "refit_score_anchor": {"center": center, "spread": spread},
        "score_quantiles": list(quantiles), "score_geometry": geometry,
        "oof_platt_transferred_to_raw": adjusted,
        "threshold_probability": level, "threshold_raw": raw_cutoff,
        "threshold_standardized_oof": cutoff, "model_sha256": file_hash(path),
        "outer_report_sha256_frozen_before_refit": frozen_hash,
        "portable_parity_rows": len(raw), "max_raw_parity_error": raw_error,
        "max_probability_parity_error": probability_error, "same_portable_decisions": True,
        "seconds_including_export_parity": perf_counter() - start,
    }
    save(out / "full-refit.json", report)
    return config, portable_p
