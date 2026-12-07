import dataclasses
import json
from time import perf_counter

import numpy as np
from scipy.sparse import csr_matrix, hstack
from sklearn.feature_extraction.text import TfidfTransformer

from approved_data import SEED
from evaluation import outcomes, save
from full_lite_cv import Recipe, fit_calibration, grouped_folds, ham_scale, mine, pick_cutoff, ranking, row_weights, scale_scores
from phase6_diagnostics import operating_curve
from train_approved_lite import MAX_FPR, best_at_budget, fit_linear
from train_lite_v2_continuation import Trial, count_block, probability

BASE = "a8b9091_preset"
PREVIOUS = "eb42f89_preset"
CANDIDATE = "family_idf"
BUDGET = "anchored_fpr"
POLICIES = ("anchored_strict", BUDGET, "raw_fpr")


def presets(frozen, history):
    current = frozen["selected_recipe"]
    a8 = Recipe(**{**current, "features": Trial(**current["features"])})
    previous = json.loads((history / "lite-v2-approved-fdb26ce/training-trials.json").read_bytes())
    winner = previous["trials"][previous["selected"]]
    old = {k: v for k, v in winner["recipe"].items() if k != "supplemental_weight"}
    old.update(name=PREVIOUS, char_analyzer="char", duplicate_power=0., conflict_weight=1.,
               hard_ham=winner["hard_examples"]["ham_multiplier"],
               hard_spam=winner["hard_examples"]["spam_multiplier"])
    old = Recipe(**{**old, "features": Trial(**old["features"])})
    a8 = dataclasses.replace(a8, name=BASE)
    return {
        preset.name: preset for preset in (
            a8, old,
            dataclasses.replace(a8, name="regularization_stronger", c=6.),
            dataclasses.replace(a8, name="regularization_weaker", c=50.),
            dataclasses.replace(a8, name="family_weight_off", family_power=0.),
            dataclasses.replace(a8, name="family_weight_stronger", family_power=.75),
            dataclasses.replace(a8, name="hard_negative_off", hard_ham=1.),
            dataclasses.replace(a8, name="hard_negative_stronger", hard_ham=7.),
            dataclasses.replace(a8, name="minimum_three_families"),
            dataclasses.replace(a8, name=CANDIDATE),
            dataclasses.replace(a8, name="short_boundary_family_idf", char_analyzer="char_wb",
                                features=dataclasses.replace(a8.features, char=(2, 4), word=(1, 2))),
        )
    }


def family_membership(groups):
    unique, inverse = np.unique(groups, return_inverse=True)
    return csr_matrix((np.ones(len(groups)), (inverse, np.arange(len(groups)))),
                      shape=(len(unique), len(groups)))


def family_support(membership, counts):
    present = membership @ counts
    return np.asarray(present.getnnz(axis=0)).reshape(-1)


def counted_blocks(corpus, fit, test, recipe):
    texts = corpus.texts[recipe.features.normalizer]
    training, validation = [texts[i] for i in fit], [texts[i] for i in test]
    member = family_membership(corpus.families[fit])
    result = []
    for analyzer, span, weight in (("word", recipe.features.word, 1.),
                                   (recipe.char_analyzer, recipe.features.char, recipe.features.char_weight)):
        vector = count_block(analyzer, span, False, min_df=recipe.features.min_df)
        seen = vector.fit_transform(training)
        other = vector.transform(validation)
        result.append((seen, other, family_support(member, seen), weight))
    return result, member.shape[0]


def weighted_design(blocks, total_families, recipe, minimum_families=1, use_family_idf=False):
    first, second, support = [], [], []
    for seen, other, counts, weight in blocks:
        if minimum_families > 1:
            keep = counts >= minimum_families
            seen, other = seen[:, keep], other[:, keep]
            counts = counts[keep]
        transform = TfidfTransformer(norm=recipe.features.norm, sublinear_tf=recipe.features.sublinear).fit(seen)
        if use_family_idf:
            transform.idf_ = np.log((1 + total_families) / (1 + counts)) + 1
        first.append(transform.transform(seen) * weight)
        second.append(transform.transform(other) * weight)
        support.append(counts)
    return hstack(first, format="csr"), hstack(second, format="csr"), np.concatenate(support)


def partition(corpus, fit, test, settings, seed, diagnostics):
    hard = mine(corpus, fit, seed)
    scores, detail = {}, {}
    labels = corpus.labels[fit]
    base = settings[BASE]
    short = settings["short_boundary_family_idf"]
    counted, count = counted_blocks(corpus, fit, test, base)
    banks = (
        ([name for name in settings if name not in {CANDIDATE, "minimum_three_families", short.name}], counted, 1, False),
        (["minimum_three_families"], counted, 3, False),
        ([CANDIDATE], counted, 3, True),
    )
    for names, blocks, minimum, use_idf in banks:
        x, other, support = weighted_design(blocks, count, base, minimum, use_idf)
        for name in names:
            score_model(corpus, fit, test, settings[name], hard, x, other, support, labels,
                        diagnostics, scores, detail)
        del x, other
    del banks, counted
    counted, count = counted_blocks(corpus, fit, test, short)
    x, other, support = weighted_design(counted, count, short, 3, True)
    score_model(corpus, fit, test, short, hard, x, other, support, labels, diagnostics, scores, detail)
    return scores, detail


def score_model(corpus, fit, test, recipe, hard, x, other, support, labels, diagnostics, scores, detail):
    model = fit_linear(x, labels, row_weights(corpus, fit, recipe, hard), recipe.c)
    train_raw, test_raw = model.decision_function(x), model.decision_function(other)
    anchor = ham_scale(train_raw, labels)
    anchored = scale_scores(test_raw, anchor)
    scores[recipe.name] = (test_raw, anchored)
    if diagnostics:
        coefficient = np.abs(model.coef_[0])
        rare = support <= 2
        total = other @ coefficient
        rare_mass = other @ (coefficient * rare)
        share = np.divide(rare_mass, total, out=np.zeros_like(total), where=total > 0)
        detail[recipe.name] = {
            "features": x.shape[1], "features_in_at_most_two_training_families": int(sum(rare)),
            "l1_coefficient_mass_from_at_most_two_families": float(coefficient[rare].sum() / coefficient.sum()),
            "heldout_median_absolute_score_contribution_share_rare_family_features": {
                key: float(np.median(share[corpus.labels[test] == label]))
                for label, key in enumerate(("ham", "spam"))},
            "training_ham_anchor_center": anchor[0], "training_ham_anchor_spread": anchor[1],
            "heldout_anchored_ham_q999": float(np.quantile(anchored[corpus.labels[test] == 0], .999)),
        }


def forced_budget_threshold(labels, scores, guard):
    best = best_at_budget(operating_curve(labels, scores, guard), MAX_FPR)
    edge = best["threshold"]
    if edge is None:
        return float(np.nextafter(scores.max(), np.inf))
    lower = scores[scores < edge]
    return float((edge + lower.max()) / 2.) if lower.size else float(edge)


def calibrated_test(inner, test, y_train, y_test, guard_train, guard_test, policy):
    if policy == "anchored_strict":
        threshold, _ = pick_cutoff(y_train, inner, guard_train)
    else:
        threshold = forced_budget_threshold(y_train, inner, guard_train)
    mapping = fit_calibration(inner, y_train)
    p = probability(test, mapping)
    decision = (test >= threshold) & ~guard_test
    return {
        "train_only_cutoff": threshold,
        "train_only_calibration": mapping,
        "inner_oof_operating": outcomes(y_train, (inner >= threshold) & ~guard_train),
        "heldout_operating": outcomes(y_test, decision),
        "heldout_brier": float(np.mean((p-y_test)**2)),
        "ham_q999_inner": float(np.quantile(inner[y_train == 0], .999)),
        "ham_q999_heldout": float(np.quantile(test[y_test == 0], .999)),
    }, decision, p


def family_paired_delta(y, group, baseline, candidate):
    _, inverse = np.unique(group, return_inverse=True)
    flags = (y == 1, y == 0, (y == 1) & candidate, (y == 1) & baseline,
             (y == 0) & candidate, (y == 0) & baseline)
    counts = np.column_stack([np.bincount(inverse, weights=flag) for flag in flags])
    rng = np.random.default_rng(SEED + 742)
    draws = []
    for _ in range(1500):
        pos, neg, cand_tp, base_tp, cand_fp, base_fp = counts[rng.integers(len(counts), size=len(counts))].sum(axis=0)
        if pos and neg:
            draws.append(((cand_tp - base_tp) / pos, (cand_fp - base_fp) / neg))
    limits = np.quantile(draws, (.025, .975), axis=0).T.tolist()
    return {"draws": len(draws), "recall_delta_interval_95": limits[0], "fpr_delta_interval_95": limits[1]}


def compare(corpus, fold_ids, frozen, history, out):
    start = perf_counter()
    settings = presets(frozen, history)
    save(out / "trial-protocol.json", {
        "prespecified_primary_candidate": CANDIDATE,
        "baseline": BASE, "eb42_preset": PREVIOUS, "labels": "approved-only",
        "outer_rows_match_frozen_a8": len(fold_ids), "inner_folds": 3,
        "mining": "same 2-family-fold train-only pilot for all settings",
        "same_veto": True, "replacement_decision": "compare held-out ranking, paired error rates and available external evidence",
        "family_idf": "log((1+training_family_count)/(1+families_containing_feature))+1",
        "presets": {k: dataclasses.asdict(v) for k, v in settings.items()},
    })
    y, guard = corpus.labels, corpus.protected
    all_p = {name: {policy: np.full(len(y), np.nan) for policy in POLICIES} for name in settings}
    all_decisions = {name: {policy: np.zeros(len(y), dtype=bool) for policy in POLICIES} for name in settings}
    all_anchored = {name: np.full(len(y), np.nan) for name in settings}
    all_fold_reports = []
    for f in range(1, 6):
        started = perf_counter()
        train, test = np.flatnonzero(fold_ids != f), np.flatnonzero(fold_ids == f)
        if np.intersect1d(corpus.families[train], corpus.families[test]).size:
            raise ValueError("A score might include the evaluation family")
        inner = {name: (np.full(len(train), np.nan), np.full(len(train), np.nan)) for name in settings}
        for j, (left, right) in enumerate(grouped_folds(y[train], corpus.families[train], 3, SEED + f * 101, attempts=4), 1):
            values, _ = partition(corpus, train[left], train[right], settings, SEED + f * 1000 + j, False)
            for name in settings:
                for kind in (0, 1):
                    inner[name][kind][right] = values[name][kind]
            print(f"Matched outer {f}/5, inner {j}/3 complete", flush=True)
        measured, detail = partition(corpus, train, test, settings, SEED + f * 1000 + 100, True)
        fold = {"fold": f, "settings": {}}
        for name in settings:
            if not all(np.isfinite(v).all() for v in inner[name]):
                raise ValueError("A train-only inner calibration row was not scored")
            all_anchored[name][test] = measured[name][1]
            result = {"heldout_ranking": ranking(y[test], measured[name][1], guard[test]),
                      "feature_and_scale": detail[name]}
            for policy in POLICIES:
                index = int(policy != "raw_fpr")
                report, decision, p = calibrated_test(inner[name][index], measured[name][index],
                                                       y[train], y[test], guard[train], guard[test], policy)
                result[policy] = report
                all_p[name][policy][test] = p
                all_decisions[name][policy][test] = decision
            fold["settings"][name] = result
        fold["seconds"] = perf_counter() - started
        all_fold_reports.append(fold)
        print(f"Matched outer {f}/5 complete", flush=True)
    overall = {}
    control = all_decisions[BASE][BUDGET]
    if not all(np.isfinite(p).all() for p in all_anchored.values()):
        raise ValueError("Missing out-of-family score")
    for name in settings:
        overall[name] = {
            "anchored_pooled_ranking": ranking(y, all_anchored[name], guard),
            "heldout_policies": {
                policy: {"operating": outcomes(y, all_decisions[name][policy]),
                         "brier": float(np.mean((all_p[name][policy]-y)**2))}
                for policy in POLICIES},
            "paired_family_delta_vs_a8_fpr_policy": family_paired_delta(y, corpus.families, control,
                                                                       all_decisions[name][BUDGET]),
        }
    save(out / "matched-ablation-results.json", {
        "reference_a8_preset": BASE, "previous_eb42_preset": PREVIOUS,
        "prespecified_candidate": CANDIDATE, "outer_family_overlap": 0, "rows": len(y),
        "outer_folds": all_fold_reports, "matched_presets": overall,
        "existing_model_replaced": False, "seconds": perf_counter() - start,
    })
