import dataclasses
import gzip
import json
from time import perf_counter

import numpy as np
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import average_precision_score, roc_auc_score
from sklearn.model_selection import StratifiedGroupKFold

from approved_data import APPROVED, SEED
from evaluation import outcomes
from phase6_diagnostics import operating_curve
from train_lite_v2_continuation import Trial, block_design, calibrated, probability

MAX_FPR = .001
MIN_PRECISION = .99
MIN_RECALL = .95
BUDGETS = (0., .0005, .001, .0025, .005, .01, .02)


@dataclasses.dataclass(frozen=True)
class Recipe:
    features: Trial
    c: float
    class_power: float
    family_power: float
    supplemental_weight: float


def family_weights(labels, families, tiers, recipe):
    _, group_indices, group_counts = np.unique(
        np.column_stack((families, labels)), axis=0, return_inverse=True, return_counts=True)
    family_scale = group_counts[group_indices].astype(float) ** -recipe.family_power
    trust = np.array([1. if t == APPROVED else .9 if t == "EXPLICIT_DEVICE"
                      else recipe.supplemental_weight for t in tiers])
    weights = family_scale * trust
    ratio = weights[labels == 0].sum() / weights[labels == 1].sum()
    weights[labels == 1] *= ratio ** recipe.class_power
    return weights / weights.mean()


def fit_linear(matrix, labels, weights, c):
    model = LogisticRegression(solver="liblinear", C=c, max_iter=350, tol=1e-5, random_state=SEED)
    model.fit(matrix, labels, sample_weight=weights)
    if (model.n_iter_.max() >= model.max_iter or not np.isfinite(model.coef_).all()
            or not np.isfinite(model.intercept_).all()):
        raise RuntimeError("The Lite V2 fit did not converge to finite coefficients")
    return model


def best_at_budget(curve, budget, min_precision=0.):
    return max((point for point in curve if point["fpr"] <= budget and point["precision"] >= min_precision),
               key=lambda point: (point["tp"], -point["fp"]))


def summarize(labels, raw, guard, include_curves=False):
    clear = np.zeros(len(labels), dtype=bool)
    unguarded = operating_curve(labels, raw, clear)
    guarded = operating_curve(labels, raw, guard)
    optimum = best_at_budget(guarded, MAX_FPR, MIN_PRECISION)
    if not optimum["tp"]:
        optimum = best_at_budget(guarded, MAX_FPR)
    if optimum["threshold"] is None:
        optimum = best_at_budget(guarded, .005, MIN_PRECISION)
    if optimum["threshold"] is None:
        optimum = max(guarded[1:], key=lambda p: (p["recall"] * p["precision"], -p["fpr"]))
    rank_stats = {
        "raw_auc": float(roc_auc_score(labels, raw)),
        "raw_pr_auc": float(average_precision_score(labels, raw)),
        "guarded_at_budgets": {str(b): best_at_budget(guarded, b) for b in BUDGETS},
        "unguarded_at_budgets": {str(b): best_at_budget(unguarded, b) for b in BUDGETS},
    }
    if include_curves:
        rank_stats["curves"] = {"raw_unguarded": unguarded, "raw_guarded": guarded}
    return optimum, rank_stats


def selection_key(result):
    point = result["validation_operating_point"]
    stats = result["ranking"]
    guarded = stats["guarded_at_budgets"]
    unguarded = stats["unguarded_at_budgets"]
    operating_recall = guarded["0.001"]["recall"]
    near_budget = sum(guarded[str(b)]["recall"] for b in (.0, .0005, .001, .0025, .005)) / 5
    raw_low_fpr = sum(unguarded[str(b)]["recall"] for b in (.0, .0005, .001, .0025, .005)) / 5
    meets_operating_constraints = point["fpr"] <= MAX_FPR and point["precision"] >= MIN_PRECISION
    meets_all_goals = meets_operating_constraints and point["recall"] >= MIN_RECALL
    return (meets_all_goals, meets_operating_constraints,
            .50 * operating_recall + .30 * near_budget + .20 * raw_low_fpr,
            point["precision"], -point["fpr"], stats["raw_pr_auc"], stats["raw_auc"])


def hard_examples(texts, labels, families, tiers, recipe):
    raw = np.full(len(labels), np.nan)
    folds = StratifiedGroupKFold(n_splits=4, shuffle=True, random_state=SEED + 1)
    for training, holdout in folds.split(labels, labels, families):
        training_text = [texts[i] for i in training]
        holdout_text = [texts[i] for i in holdout]
        matrix, scoring, _ = block_design(holdout_text, training_text, recipe.features)
        model = fit_linear(matrix, labels[training], family_weights(labels[training], families[training],
                           tiers[training], recipe), recipe.c)
        raw[holdout] = model.decision_function(scoring)
    if not np.isfinite(raw).all():
        raise ValueError("Missing out-of-fold Lite V2 scores")
    trusted = tiers == APPROVED
    ham, spam = (raw[trusted & (labels == label)] for label in (0, 1))
    negatives = trusted & (labels == 0) & (raw >= np.quantile(ham, .95))
    positives = trusted & (labels == 1) & (raw <= np.quantile(spam, .30))
    return negatives, positives


def feature_trials():
    def spec(name, **settings):
        return Trial(name, features=None, **settings)

    return (
        (spec("word12_char25", min_df=2), ((2., .55, .50, .55), (12., .20, .50, .55), (36., 0., .25, .35))),
        (spec("word12_char36", char=(3, 6), min_df=2, char_weight=.8),
         ((3., 1., .50, .55), (16., .40, .65, .35), (45., .25, .30, .65))),
        (spec("word13_char35", word=(1, 3), char=(3, 5), min_df=2, char_weight=.7),
         ((2., 1., .70, .35), (12., .40, .50, .55), (32., .25, .40, .75))),
        (spec("word12_char26_linear", char=(2, 6), min_df=3, sublinear=False, char_weight=1.2),
         ((3., .80, .50, .55), (18., .25, .45, .45))),
        (spec("word13_char36_l1", word=(1, 3), char=(3, 6), min_df=2, norm="l1", char_weight=1.),
         ((24., .80, .55, .55), (80., .40, .45, .55))),
        (spec("word12_char36_dense", char=(3, 6), min_df=4, char_weight=1.4),
         ((6., .65, .40, .80), (26., .15, .55, .50))),
        (spec("legacy_normalization", normalizer="v2", char=(2, 5), min_df=2, char_weight=.8),
         ((5., .60, .40, .55), (24., .20, .50, .55))),
    )


def train(samples, dedicated, old_text, destination):
    training = [j for j, (_, m) in enumerate(samples) if m.split == "train"]
    development = [j for j, (_, m) in enumerate(samples) if m.split in {"validation", "calibration"}]
    y = np.array([m.label for _, m in samples], dtype=int)
    train_y, dev_y = y[training], y[development]
    families = np.array([samples[j][1].family for j in training])
    tiers = np.array([samples[j][1].tier for j in training])
    validation = np.array([samples[j][1].split == "validation" and samples[j][1].tier == APPROVED for j in development])
    calibration = np.array([samples[j][1].split == "calibration" and samples[j][1].tier == APPROVED for j in development])
    guard = dedicated[development][validation]
    inputs = {
        "v2": [old_text(samples[j][1].original) for j in training],
        "v2-continuation": [samples[j][1].text for j in training],
    }
    dev_text = {
        "v2": [old_text(samples[j][1].original) for j in development],
        "v2-continuation": [samples[j][1].text for j in development],
    }
    results, winning = {}, None

    def evaluate(recipe, name, matrix, scoring, blocks, hard=None):
        nonlocal winning
        started = perf_counter()
        weights = family_weights(train_y, families, tiers, recipe)
        mining = None
        if hard is not None:
            negatives, positives, neg_boost, pos_boost = hard
            weights[negatives] *= neg_boost
            weights[positives] *= pos_boost
            weights /= weights.mean()
            mining = {"oof_folds": 4, "ham_rows": int(negatives.sum()), "spam_rows": int(positives.sum()),
                      "ham_multiplier": neg_boost, "spam_multiplier": pos_boost}
        model = fit_linear(matrix, train_y, weights, recipe.c)
        raw = model.decision_function(scoring)
        point, rank = summarize(dev_y[validation], raw[validation], guard)
        result = {
            "recipe": dataclasses.asdict(recipe), "hard_examples": mining, "validation_operating_point": point,
            "validation": outcomes(dev_y[validation], (raw[validation] >= point["threshold"]) & ~guard),
            "ranking": rank, "features": sum(len(b["idf"]) for b in blocks),
            "weights_per_class": {"ham": float(weights[train_y == 0].sum()),
                                  "spam": float(weights[train_y == 1].sum())},
            "fit_and_validation_seconds": perf_counter() - started,
        }
        results[name] = result
        key = selection_key(result)
        if winning is None or key > winning[0]:
            winning = (key, name, recipe, model, blocks, raw)
        print(f"{name}: recall {point['recall']:.3%}, precision {point['precision']:.3%}, FPR {point['fpr']:.3%}",
              flush=True)

    for specs, settings in feature_trials():
        matrix, scoring, blocks = block_design(dev_text[specs.normalizer], inputs[specs.normalizer], specs)
        for index, parameters in enumerate(settings, 1):
            evaluate(Recipe(specs, *parameters), f"{specs.name}_{index}", matrix, scoring, blocks)
        del matrix, scoring, blocks

    _, starting_name, recipe, _, _, _ = winning
    specs = recipe.features
    negatives, positives = hard_examples(inputs[specs.normalizer], train_y, families, tiers, recipe)
    matrix, scoring, blocks = block_design(dev_text[specs.normalizer], inputs[specs.normalizer], specs)
    for neg_boost, pos_boost in ((2., 1.5), (4., 1.5), (6., 2.5), (2., 3.)):
        evaluate(recipe, f"hard_{neg_boost:g}_{pos_boost:g}", matrix, scoring, blocks,
                 (negatives, positives, neg_boost, pos_boost))

    _, name, recipe, model, blocks, raw = winning
    specs = recipe.features
    probabilities, mapping = calibrated(raw, dev_y, calibration, "platt")
    if mapping["slope"] <= 0:
        raise ValueError("Calibration did not preserve the trained ranking")
    edge = results[name]["validation_operating_point"]["threshold"]
    lower_scores = raw[validation & (raw < edge)]
    cutoff_raw = float((edge + lower_scores.max()) / 2) if lower_scores.size else edge
    cutoff = float(probability(np.array([cutoff_raw]), mapping)[0])
    if not np.array_equal(probabilities[validation] >= cutoff, raw[validation] >= cutoff_raw):
        raise ValueError("Calibrated cutoff changes the validated decisions")
    config = {
        "format": "lite-v2-continuation-1", "trial": name, "representation": "vocabulary",
        "normalizer": specs.normalizer, "norm": specs.norm, "sublinear_tf": specs.sublinear,
        "parts": blocks, "weights": model.coef_[0].tolist(), "intercept": float(model.intercept_[0]),
        "calibration": mapping, "spam_threshold": cutoff, "raw_spam_threshold": cutoff_raw,
        "ham_threshold": min(.2, cutoff), "guard": "V58 dedicated",
    }
    with gzip.open(destination, "wt", encoding="utf-8", compresslevel=6) as file:
        json.dump(config, file, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
    return config, {
        "selected": name, "base_recipe_for_hard_learning": starting_name,
        "train_rows": len(training), "calibration_rows_user_approved": int(calibration.sum()),
        "validation_rows_user_approved": int(validation.sum()),
        "hard_mined_training_rows": {"ham": int(negatives.sum()), "spam": int(positives.sum())},
        "trials": results,
    }, development, raw, probabilities
