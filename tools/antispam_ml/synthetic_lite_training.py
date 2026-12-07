import dataclasses
import gzip
import json
from time import perf_counter

import numpy as np
from sklearn.linear_model import LogisticRegression

from approved_data import SEED
from evaluation import outcomes, save
from full_lite_cv import Recipe, design, fit_linear, grouped_folds, ham_scale, mine, ranking, row_weights, scale_scores
from lite_transfer_normalization import V2_TRANSFER
from phase3_data import file_hash
from train_lite_v2_continuation import Trial, probability

OUTPUT_MODEL = "persiansms-lite-v2-practical.json.gz"
OPERATING_COSTS = {"protective": (8., 120.), "balanced": (4., 60.), "recovery": (2., 36.)}
APPROVED_SPAM_PRIOR = 1924 / 26200


@dataclasses.dataclass(frozen=True)
class Experiment:
    name: str
    recipe: Recipe
    synthetic_budget: float
    focused: bool
    essential_weight: float = 1.


def trial_blocks():
    initial = Trial("matched_v2", features=None, char=(3, 6), min_df=2, char_weight=.8)
    base = Recipe("matched_v2", initial, "char", 22., .30, .40, .30, .65, 4., 2.)
    transfer = dataclasses.replace(base, features=dataclasses.replace(
        initial, name="transfer", normalizer=V2_TRANSFER, word=(1, 3), char=(2, 5), char_weight=.9))
    boundary = dataclasses.replace(transfer, char_analyzer="char_wb", c=15., features=dataclasses.replace(
        transfer.features, name="transfer_boundary", word=(1, 2), char=(2, 5), char_weight=1.1))
    return (
        (Experiment("prior_recipe_matched_control", base, .75, False),),
        (Experiment("focused_contrast", base, .75, True),
         Experiment("focused_essential_weight", base, .75, True, 2.5)),
        (Experiment("focused_bilingual_transfer", transfer, .75, True),
         Experiment("focused_transfer_essential", dataclasses.replace(transfer, c=15., hard_ham=5.), .75, True, 2.5)),
        (Experiment("focused_boundary_essential", boundary, .75, True, 2.5),),
    )


def source_weights(corpus, real, synthetic, experiment, hard, critical=None):
    real_hard, synth_hard = hard
    real_weights = row_weights(corpus, real, experiment.recipe, real_hard)
    if critical is not None:
        real_weights[critical[real]] *= experiment.essential_weight
    if not experiment.synthetic_budget:
        if len(synthetic):
            raise ValueError("A real-only fit cannot receive synthetic rows")
        return real_weights, {}
    augmented = row_weights(corpus, synthetic, experiment.recipe, synth_hard) * .35
    if critical is not None:
        augmented[critical[synthetic]] *= experiment.essential_weight
    detail = {}
    for value, name in enumerate(("ham", "spam")):
        mask = corpus.labels[synthetic] == value
        real_mass = real_weights[corpus.labels[real] == value].sum()
        proposed = augmented[mask].sum()
        augmented[mask] *= min(1., experiment.synthetic_budget * real_mass / proposed)
        detail[name] = {"real": float(real_mass), "synthetic": float(augmented[mask].sum()),
                        "synthetic_to_real_ratio": float(augmented[mask].sum() / real_mass)}
    return np.concatenate((real_weights, augmented)), detail


def hard_masks(corpus, real, synthetic, seed, reference_count=None):
    real_hard = mine(corpus, real, seed)
    if not len(synthetic):
        return real_hard, None
    pilot = Recipe("synthetic_hard_pilot", Trial("synthetic_hard_pilot", features=None, min_df=3, char=(3, 5)),
                   "char", 9., .45, .45, .30, .65)
    a, b, _ = design(corpus, real, synthetic, pilot)
    model = fit_linear(a, corpus.labels[real], row_weights(corpus, real, pilot), pilot.c)
    scores = model.decision_function(b)
    y = corpus.labels[synthetic]
    limit = len(y) if reference_count is None else reference_count
    return real_hard, ((y == 0) & (scores >= np.quantile(scores[:limit][y[:limit] == 0], .95)),
                       (y == 1) & (scores <= np.quantile(scores[:limit][y[:limit] == 1], .30)))


def error_weights(labels, synthetic, critical, profile):
    fp, critical_fp = OPERATING_COSTS[profile]
    mass = np.zeros(len(labels))
    for source, source_weight in ((False, .8), (True, .2)):
        for label, prior in ((0, 1 - APPROVED_SPAM_PRIOR), (1, APPROVED_SPAM_PRIOR)):
            mask = (synthetic == source) & (labels == label)
            if mask.any():
                mass[mask] = source_weight * prior / np.count_nonzero(mask)
    miss = mass * (labels == 1)
    archive = mass * (labels == 0) * np.where(critical, critical_fp, fp)
    return miss, archive


def practical_cost(labels, decisions, synthetic, critical, profile="balanced"):
    miss, archive = error_weights(labels, synthetic, critical, profile)
    return float(miss[~decisions].sum() + archive[decisions].sum())


def choose_threshold(labels, scores, guard, synthetic, critical, profile="balanced"):
    miss, archive = error_weights(labels, synthetic, critical, profile)
    eligible = np.flatnonzero(~guard)
    cutoff = float(np.nextafter(scores.max(), np.inf))
    if len(eligible):
        order = eligible[np.argsort(-scores[eligible], kind="stable")]
        boundary = np.flatnonzero(np.r_[scores[order][:-1] != scores[order][1:], True])
        delta = np.cumsum(archive[order] - miss[order])
        winner = boundary[np.argmin(delta[boundary])]
        if delta[winner] < 0:
            edge = scores[order[winner]]
            lower = scores[scores < edge]
            cutoff = float((edge + lower.max()) / 2.) if len(lower) else float(edge)
    decision = (scores >= cutoff) & ~guard
    return cutoff, {
        "profile": profile, "cost": practical_cost(labels, decision, synthetic, critical, profile),
        "ordinary_ham_cost": OPERATING_COSTS[profile][0], "essential_ham_cost": OPERATING_COSTS[profile][1],
        "critical_fp": int(sum(decision & critical & (labels == 0))),
        "operating": outcomes(labels, decision),
    }


def platt(scores, labels, synthetic, c):
    model = LogisticRegression(C=c, max_iter=500).fit(scores[:, None], labels,
                                                     sample_weight=np.where(synthetic, .35, 1.))
    mapping = {"method": "platt", "slope": float(model.coef_[0, 0]), "offset": float(model.intercept_[0])}
    if mapping["slope"] <= 0:
        raise ValueError("Calibration must preserve model score ordering")
    return mapping


def evaluate_development(y, raw, guard, source, critical, cutoff, ranks):
    result = {}
    classified = (raw >= cutoff) & ~guard
    for name, mask in (("real", ~source), ("synthetic", source)):
        result[name] = {"fixed": outcomes(y[mask], classified[mask]), "ranking": ranks[name],
                        "critical_false_positive": int(sum(mask & classified & critical & (y == 0)))}
    result["balanced_cost"] = practical_cost(y, classified, source, critical)
    return result


def selection_score(metrics):
    ap = .8 * metrics["real"]["ranking"]["average_precision"] + .2 * metrics["synthetic"]["ranking"]["average_precision"]
    utility = 1. - metrics["balanced_cost"] / APPROVED_SPAM_PRIOR
    return .70 * utility + .30 * ap


def fit_candidates(corpus, real_fit, synthetic_fit, DEV, CAL, n_real, critical, prior_count, out):
    hard = hard_masks(corpus, real_fit, synthetic_fit, SEED + 630, reference_count=prior_count)
    together = np.concatenate((DEV, CAL))
    reports = {}
    winner, best_value, best_c, best_profile = None, float("-inf"), None, None
    dev_y, cal_y = corpus.labels[DEV], corpus.labels[CAL]
    dev_guard, cal_guard = corpus.protected[DEV], corpus.protected[CAL]
    dev_source, cal_source = DEV >= n_real, CAL >= n_real
    for block in trial_blocks():
        synth = synthetic_fit if block[0].focused else synthetic_fit[:prior_count]
        actual = np.concatenate((real_fit, synth))
        local_hard = hard[0], tuple(mask[:len(synth)] for mask in hard[1])
        samples, scoring, _ = design(corpus, actual, together, block[0].recipe)
        for config in block:
            weights, mass = source_weights(corpus, real_fit, synth, config, local_hard, critical)
            model = fit_linear(samples, corpus.labels[actual], weights, config.recipe.c)
            anchor = ham_scale(model.decision_function(samples)[:len(real_fit)], corpus.labels[real_fit])
            raw = scale_scores(model.decision_function(scoring), anchor)
            dev_scores, cal_scores = raw[:len(DEV)], raw[len(DEV):]
            ranks = {name: ranking(dev_y[mask], dev_scores[mask], dev_guard[mask])
                     for name, mask in (("real", ~dev_source), ("synthetic", dev_source))}
            points = {}
            for profile in OPERATING_COSTS:
                cutoff, details = choose_threshold(cal_y, cal_scores, cal_guard, cal_source, critical[CAL], profile)
                metrics = evaluate_development(dev_y, dev_scores, dev_guard, dev_source, critical[DEV], cutoff, ranks)
                points[profile] = {"threshold": cutoff, "threshold_derivation": details, "validation": metrics}
            profile = min(points, key=lambda p: points[p]["validation"]["balanced_cost"])
            metrics = points[profile]["validation"]
            calibration = {}
            for c in (1., 1000.):
                mapping = platt(cal_scores, cal_y, cal_source, c)
                p = probability(dev_scores, mapping)
                brier_real = float(np.mean((p[~dev_source] - dev_y[~dev_source]) ** 2))
                brier_synthetic = float(np.mean((p[dev_source] - dev_y[dev_source]) ** 2))
                calibration[c] = {"real_brier": brier_real, "synthetic_brier": brier_synthetic,
                                  "weighted": .8 * brier_real + .2 * brier_synthetic}
            selected_c = min(calibration, key=lambda c: calibration[c]["weighted"])
            quality = selection_score(metrics)
            reports[config.name] = {"configuration": dataclasses.asdict(config), "features": samples.shape[1],
                                    "real_training_rows": len(real_fit), "synthetic_training_rows": len(synth),
                                    "individual_source_weight_totals": mass, "validation": metrics,
                                    "operating_points": points, "selected_profile": profile,
                                    "calibration_validation": {str(k): v for k, v in calibration.items()},
                                    "calibration_c": selected_c, "selection_value": quality}
            if quality > best_value:
                winner, best_value, best_c, best_profile = config, quality, selected_c, profile
            print(f"Controlled development fit complete: {config.name} ({quality:.4f})", flush=True)
        del samples, scoring
    save(out / "development-trials.json", {"chosen_before_test": winner.name, "trials": reports,
                                           "chosen_operating_profile": best_profile,
                                           "operating_costs_fp_relative_to_fn": {k: {"ordinary": a, "essential": b}
                                                                               for k, (a, b) in OPERATING_COSTS.items()},
                                           "never_used_legacy_or_fresh_for_selection": True})
    return winner, best_c, best_profile


def final_calibration(corpus, real, synth, synth_cal, best, calibration_c, critical, profile):
    real_folds = grouped_folds(corpus.labels[real], corpus.families[real], 3, SEED + 641, attempts=4)
    if len(synth):
        synthetic_folds = grouped_folds(corpus.labels[synth], corpus.families[synth], 3, SEED + 647, attempts=3)
    else:
        synthetic_folds = [(synth, synth)] * 3
    real_oof = np.full(len(real), np.nan)
    synth_scores = []
    anchors = []
    for fold, ((a, b), (u, _)) in enumerate(zip(real_folds, synthetic_folds, strict=True), 1):
        fit_real, fit_synth = real[a], synth[u]
        train = np.concatenate((fit_real, fit_synth))
        heldout = np.concatenate((real[b], synth_cal))
        hard = hard_masks(corpus, fit_real, fit_synth, SEED + 650 + fold)
        matrix, scoring, _ = design(corpus, train, heldout, best.recipe)
        weights, _ = source_weights(corpus, fit_real, fit_synth, best, hard, critical)
        model = fit_linear(matrix, corpus.labels[train], weights, best.recipe.c)
        anchor = ham_scale(model.decision_function(matrix)[:len(fit_real)], corpus.labels[fit_real])
        raw = scale_scores(model.decision_function(scoring), anchor)
        real_oof[b] = raw[:len(b)]
        synth_scores.append(raw[len(b):])
        anchors.append({"center": anchor[0], "spread": anchor[1], "heldout_real_rows": len(b)})
        print(f"Calibration cross-fit {fold}/3 complete", flush=True)
    if not np.isfinite(real_oof).all():
        raise ValueError("Some approved calibration rows had no group-held-out score")
    syn = np.mean(synth_scores, axis=0)
    joined = np.concatenate((real, synth_cal))
    y = corpus.labels[joined]
    guards = corpus.protected[joined]
    flags = np.r_[np.zeros(len(real), dtype=bool), np.ones(len(synth_cal), dtype=bool)]
    values = np.concatenate((real_oof, syn))
    points = {}
    for mode in OPERATING_COSTS:
        value, details = choose_threshold(y, values, guards, flags, critical[joined], mode)
        points[mode] = {"cutoff": value, **details}
    mapping = platt(values, y, flags, calibration_c)
    for details in points.values():
        details["cutoff_probability"] = float(probability(np.array([details["cutoff"]]), mapping)[0])
    return mapping, points[profile]["cutoff"], anchors, points, real_oof, syn


def export_candidate(corpus, real, synth, synth_cal, best, c, profile, critical, path, portable_scores):
    started = perf_counter()
    if not best.synthetic_budget:
        synth = synth[:0]
    mapping, cutoff, anchors, points, oof, syn = final_calibration(corpus, real, synth, synth_cal, best, c, critical, profile)
    train = np.concatenate((real, synth))
    hard = hard_masks(corpus, real, synth, SEED + 674)
    matrix, _, blocks = design(corpus, train, [], best.recipe, export=True)
    weights, mass = source_weights(corpus, real, synth, best, hard, critical)
    model = fit_linear(matrix, corpus.labels[train], weights, best.recipe.c)
    raw = model.decision_function(matrix)
    anchor = ham_scale(raw[:len(real)], corpus.labels[real])
    center, spread = anchor
    calibration = {"method": "platt", "slope": mapping["slope"]/spread,
                   "offset": mapping["offset"] - mapping["slope"]*center/spread}
    raw_threshold = center + cutoff * spread
    level = float(probability(np.array([cutoff]), mapping)[0])
    config = {"format": "lite-v2-continuation-1", "trial": best.name, "representation": "vocabulary",
              "normalizer": best.recipe.features.normalizer, "norm": best.recipe.features.norm,
              "sublinear_tf": best.recipe.features.sublinear, "parts": blocks,
              "weights": model.coef_[0].tolist(), "intercept": float(model.intercept_[0]),
              "calibration": calibration, "spam_threshold": level, "raw_spam_threshold": raw_threshold,
              "ham_threshold": min(.2, level), "guard": "V58 dedicated OR V58 essential full"}
    with gzip.open(path, "wt", encoding="utf-8", compresslevel=6) as file:
        json.dump(config, file, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
    del matrix
    portable_raw, p = portable_scores(path, [corpus.texts[config["normalizer"]][i] for i in train])
    if (not np.allclose(portable_raw, raw, atol=1e-9, rtol=0.)
            or not np.array_equal(p >= level, raw >= raw_threshold)):
        raise ValueError("Portable export disagrees with final fitting inference")
    ham = corpus.labels[real] == 0
    return {
        "fitted_real_ham": int(sum(ham)), "fitted_real_spam": int(sum(~ham)),
        "fitted_synthetic_ham": int(sum(corpus.labels[synth] == 0)),
        "fitted_synthetic_spam": int(sum(corpus.labels[synth] == 1)),
        "source_weight_totals": mass, "portable_parity_rows": len(train), "features": len(config["weights"]),
        "feature_blocks": [{"analyzer": b["analyzer"], "ngram_range": b["ngram_range"], "features": len(b["idf"])} for b in blocks],
        "max_parity_logit_error": float(np.max(np.abs(portable_raw-raw))), "model_size_gzip_bytes": path.stat().st_size,
        "candidate_sha256": file_hash(path), "calibration_training_groups": "out of fold real and separate synthetic",
        "real_oof_calibration_rows": len(real), "separate_synthetic_calibration_rows": len(synth_cal),
        "calibration_inner_anchors": anchors, "operating_points": points, "chosen_operating_profile": profile,
        "cutoff_derivation": points[profile],
        "calibration_c": c, "cutoff_probability": level, "cutoff_raw_logit": raw_threshold,
        "cutoff_standardized": cutoff, "refit_score_anchor": {"center": center, "spread": spread},
        "real_ham_q999_oof_standardized": float(np.quantile(oof[ham], .999)),
        "real_ham_q999_refit_in_sample_standardized": float(np.quantile(scale_scores(raw[:len(real)], anchor)[ham], .999)),
        "synthetic_ham_q999_separate_calibration": float(np.quantile(syn[corpus.labels[synth_cal] == 0], .999)),
        "hard_real_ham": int(sum(hard[0][0])), "hard_real_spam": int(sum(hard[0][1])),
        "hard_synthetic_ham": int(sum(hard[1][0])) if hard[1] else 0,
        "hard_synthetic_spam": int(sum(hard[1][1])) if hard[1] else 0,
        "chosen": best.name, "seconds_including_calibration_and_export": perf_counter() - started,
    }
