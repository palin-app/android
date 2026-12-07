import dataclasses
import gzip
import json
from time import perf_counter

import numpy as np
from sklearn.linear_model import LogisticRegression

from approved_data import SEED
from evaluation import outcomes, save
from full_lite_cv import Recipe, design, fit_linear, grouped_folds, ham_scale, mine, ranking, row_weights, scale_scores
from phase3_data import file_hash
from train_lite_v2_continuation import Trial, probability

OUTPUT_MODEL = "persiansms-lite-v2-synthetic-candidate.json.gz"
MAX_FPR = .001


@dataclasses.dataclass(frozen=True)
class Experiment:
    name: str
    recipe: Recipe
    synthetic_budget: float


def trial_blocks():
    initial = Trial("matched_v2", features=None, char=(3, 6), min_df=2, char_weight=.8)
    base = Recipe("matched_v2", initial, "char", 22., .30, .40, .30, .65, 4., 2.)
    broader = dataclasses.replace(base, features=dataclasses.replace(initial, name="broader", word=(1, 3),
                                                                    char=(2, 5), char_weight=.95))
    boundary = dataclasses.replace(base, char_analyzer="char_wb", features=dataclasses.replace(
        initial, name="boundary", char=(3, 5), char_weight=1.1))
    return (
        (Experiment("real_only_control", base, 0.), Experiment("synthetic_light", base, .20),
         Experiment("synthetic_medium", base, .45), Experiment("synthetic_high", base, .75)),
        (Experiment("broader_real_control", dataclasses.replace(broader, c=14.), 0.),
         Experiment("broader_stronger_regularization", dataclasses.replace(broader, c=9.), .45),
         Experiment("broader_medium", dataclasses.replace(broader, c=20.), .45),
         Experiment("broader_heavier_hard_examples", dataclasses.replace(broader, c=20., hard_ham=6., hard_spam=3.), .65)),
        (Experiment("boundary_medium", dataclasses.replace(boundary, c=16.), .45),
         Experiment("boundary_weaker_regularization", dataclasses.replace(boundary, c=30.), .65)),
    )


def source_weights(corpus, real, synthetic, experiment, hard):
    real_hard, synth_hard = hard
    real_weights = row_weights(corpus, real, experiment.recipe, real_hard)
    if not experiment.synthetic_budget:
        if len(synthetic):
            raise ValueError("A real-only fit cannot receive synthetic rows")
        return real_weights, {}
    augmented = row_weights(corpus, synthetic, experiment.recipe, synth_hard) * .35
    detail = {}
    for value, name in enumerate(("ham", "spam")):
        mask = corpus.labels[synthetic] == value
        real_mass = real_weights[corpus.labels[real] == value].sum()
        proposed = augmented[mask].sum()
        augmented[mask] *= min(1., experiment.synthetic_budget * real_mass / proposed)
        detail[name] = {"real": float(real_mass), "synthetic": float(augmented[mask].sum()),
                        "synthetic_to_real_ratio": float(augmented[mask].sum() / real_mass)}
    return np.concatenate((real_weights, augmented)), detail


def hard_masks(corpus, real, synthetic, seed):
    real_hard = mine(corpus, real, seed)
    if not len(synthetic):
        return real_hard, None
    pilot = Recipe("synthetic_hard_pilot", Trial("synthetic_hard_pilot", features=None, min_df=3, char=(3, 5)),
                   "char", 9., .45, .45, .30, .65)
    a, b, _ = design(corpus, real, synthetic, pilot)
    model = fit_linear(a, corpus.labels[real], row_weights(corpus, real, pilot), pilot.c)
    scores = model.decision_function(b)
    y = corpus.labels[synthetic]
    return real_hard, ((y == 0) & (scores >= np.quantile(scores[y == 0], .95)),
                       (y == 1) & (scores <= np.quantile(scores[y == 1], .30)))


def choose_threshold(labels, scores, guard, synthetic):
    allowed = np.array([int(MAX_FPR * sum((labels == 0) & (synthetic == v))) for v in (False, True)])
    indices = np.flatnonzero(~guard)
    if not len(indices):
        return float(np.nextafter(scores.max(), np.inf)), {"fallback": True, "allowed_fp": allowed.tolist()}
    order = indices[np.argsort(-scores[indices], kind="stable")]
    y, src = labels[order], synthetic[order]
    spam_real = np.cumsum((y == 1) & ~src)
    spam_synth = np.cumsum((y == 1) & src)
    ham_real = np.cumsum((y == 0) & ~src)
    ham_synth = np.cumsum((y == 0) & src)
    boundary = np.flatnonzero(np.r_[scores[order][:-1] != scores[order][1:], True])
    weight = .7 * spam_real / sum((labels == 1) & ~synthetic) + .3 * spam_synth / sum((labels == 1) & synthetic)
    legal = boundary[(ham_real[boundary] <= allowed[0]) & (ham_synth[boundary] <= allowed[1])]
    legal = legal[weight[legal] > 0]
    fallback = not len(legal)
    if fallback:
        legal = boundary[(ham_real[boundary] <= max(allowed[0], 1)) & (ham_synth[boundary] <= max(allowed[1], 1))]
        legal = legal[weight[legal] > 0]
    if not len(legal):
        return float(np.nextafter(scores.max(), np.inf)), {"fallback": True, "allowed_fp": allowed.tolist()}
    index = max(legal, key=lambda i: (weight[i], -(ham_real[i] + ham_synth[i])))
    edge = scores[order[index]]
    lower = scores[scores < edge]
    threshold = float((edge + lower.max()) / 2.) if len(lower) else float(edge)
    return threshold, {"fallback": fallback, "allowed_fp": allowed.tolist(),
                       "positive_weighted_recall": float(weight[index])}


def platt(scores, labels, synthetic, c):
    model = LogisticRegression(C=c, max_iter=500).fit(scores[:, None], labels,
                                                     sample_weight=np.where(synthetic, .35, 1.))
    mapping = {"method": "platt", "slope": float(model.coef_[0, 0]), "offset": float(model.intercept_[0])}
    if mapping["slope"] <= 0:
        raise ValueError("Calibration must preserve model score ordering")
    return mapping


def evaluate_development(y, raw, guard, source, cutoff):
    result = {}
    for name, mask in (("real", ~source), ("synthetic", source)):
        result[name] = {"fixed": outcomes(y[mask], (raw[mask] >= cutoff) & ~guard[mask]),
                        "ranking": ranking(y[mask], raw[mask], guard[mask])}
    return result


def selection_score(metrics):
    score = 0.
    for name, weight in (("real", .64), ("synthetic", .36)):
        value = metrics[name]
        rank, fixed = value["ranking"], value["fixed"]
        low = rank["recall_at_low_fpr_guarded"]
        score += weight * (.37 * low["0.001"] + .19 * low["0.0025"] + .11 * low["0.005"]
                           + .12 * fixed["recall"] + .08 * (fixed["precision"] or 0.)
                           + .08 * rank["average_precision"] + .05 * rank["partial_roc_auc_0_001_standardized"]
                           - 3. * max(0., fixed["fpr"] - MAX_FPR))
    return score


def fit_candidates(corpus, real_fit, synthetic_fit, DEV, CAL, n_real, out):
    hard = hard_masks(corpus, real_fit, synthetic_fit, SEED + 630)
    all_fit = np.concatenate((real_fit, synthetic_fit))
    together = np.concatenate((DEV, CAL))
    reports = {}
    winner, best_value, best_c = None, float("-inf"), None
    for block in trial_blocks():
        matrix, other, _ = design(corpus, all_fit, together, block[0].recipe)
        for config in block:
            synth = synthetic_fit if config.synthetic_budget else synthetic_fit[:0]
            actual = all_fit if config.synthetic_budget else real_fit
            samples, scoring = (matrix, other) if config.synthetic_budget else design(
                corpus, real_fit, together, config.recipe)[:2]
            weights, mass = source_weights(corpus, real_fit, synth, config, hard)
            model = fit_linear(samples, corpus.labels[actual], weights, config.recipe.c)
            anchor = ham_scale(model.decision_function(samples)[:len(real_fit)], corpus.labels[real_fit])
            raw = scale_scores(model.decision_function(scoring), anchor)
            dev_scores, cal_scores = raw[:len(DEV)], raw[len(DEV):]
            cutoff, cutoff_details = choose_threshold(corpus.labels[CAL], cal_scores, corpus.protected[CAL], CAL >= n_real)
            metrics = evaluate_development(corpus.labels[DEV], dev_scores, corpus.protected[DEV], DEV >= n_real, cutoff)
            calibration = {}
            for c in (1., 1000.):
                mapping = platt(cal_scores, corpus.labels[CAL], CAL >= n_real, c)
                p = probability(dev_scores, mapping)
                brier_real = float(np.mean((p[DEV < n_real] - corpus.labels[DEV[DEV < n_real]]) ** 2))
                brier_synthetic = float(np.mean((p[DEV >= n_real] - corpus.labels[DEV[DEV >= n_real]]) ** 2))
                calibration[c] = {"real_brier": brier_real, "synthetic_brier": brier_synthetic,
                                  "weighted": .8 * brier_real + .2 * brier_synthetic}
            selected_c = min(calibration, key=lambda c: calibration[c]["weighted"])
            quality = selection_score(metrics)
            reports[config.name] = {"configuration": dataclasses.asdict(config), "features": samples.shape[1],
                                    "real_training_rows": len(real_fit), "synthetic_training_rows": len(synth),
                                    "individual_source_weight_totals": mass, "validation": metrics,
                                    "threshold": cutoff, "threshold_derivation": cutoff_details,
                                    "calibration_validation": {str(k): v for k, v in calibration.items()},
                                    "calibration_c": selected_c, "selection_value": quality}
            if quality > best_value:
                winner, best_value, best_c = config, quality, selected_c
            print(f"Controlled development fit complete: {config.name} ({quality:.4f})", flush=True)
            del samples, scoring
        del matrix, other
    save(out / "development-trials.json", {"chosen_before_test": winner.name, "trials": reports,
                                           "never_used_legacy_or_fresh_for_selection": True})
    return winner, best_c


def final_calibration(corpus, real, synth, synth_cal, best, calibration_c):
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
        weights, _ = source_weights(corpus, fit_real, fit_synth, best, hard)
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
    y = corpus.labels[np.concatenate((real, synth_cal))]
    guards = corpus.protected[np.concatenate((real, synth_cal))]
    flags = np.r_[np.zeros(len(real), dtype=bool), np.ones(len(synth_cal), dtype=bool)]
    values = np.concatenate((real_oof, syn))
    cutoff, threshold_details = choose_threshold(y, values, guards, flags)
    mapping = platt(values, y, flags, calibration_c)
    return mapping, cutoff, anchors, threshold_details, real_oof, syn


def export_candidate(corpus, real, synth, synth_cal, best, c, path, portable_scores):
    started = perf_counter()
    if not best.synthetic_budget:
        synth = synth[:0]
    mapping, cutoff, anchors, threshold_details, oof, syn = final_calibration(corpus, real, synth, synth_cal, best, c)
    train = np.concatenate((real, synth))
    hard = hard_masks(corpus, real, synth, SEED + 674)
    matrix, _, blocks = design(corpus, train, [], best.recipe, export=True)
    weights, mass = source_weights(corpus, real, synth, best, hard)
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
        "calibration_inner_anchors": anchors, "cutoff_derivation": threshold_details,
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
