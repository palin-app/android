import argparse
import collections
import dataclasses
import gzip
import json
import math
from pathlib import Path
from time import perf_counter

import numpy as np
import psutil
from scipy.stats import beta
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import average_precision_score, brier_score_loss, roc_auc_score

from dataset import json_file
from evaluation import benchmark, outcomes, threshold
from phase3_data import file_hash
from phase6_diagnostics import operating_curve
from phase7_dataset import CRITICAL, DEVELOPMENT, HISTORICAL, SEED, TEST, cohort_rows, freeze_dataset, guard_results
from phase7_review import MANIFEST_NAME, checkpoint, encode, hash_outputs, private_directory, read_rows, write_json, write_rows
from run_phase6_review import load_weights
from train_lite_v2_continuation import (MAX_FPR, PortableScorer, Trial, anchored_fit, block_design, calibrated,
                                       input_transform)

MODEL_NAME = "persiansms-lite-v2-phase7.json.gz"
FPR_TARGETS = (.0005, .001, .0025, .005, .01, .02, .05)
RECALL_TARGETS = (.85, .90, .95, .97, .99)


def metrics(labels, predicted, scores):
    result = outcomes(labels, predicted)
    tp, fp, fn = (result[key] for key in ("tp", "fp", "fn"))
    denominator = 1.25 * tp + .25 * fn + fp
    result["f0_5"] = 1.25 * tp / denominator if denominator else None
    both_classes = len(np.unique(labels)) == 2
    result["pr_auc_average_precision"] = float(average_precision_score(labels, scores)) if both_classes else None
    result["roc_auc"] = float(roc_auc_score(labels, scores)) if both_classes else None
    result["brier"] = float(brier_score_loss(labels, scores)) if len(labels) else None
    bins = np.minimum((scores * 10).astype(int), 9)
    error = sum(abs(float(sum(scores[bins == i]) - sum(labels[bins == i]))) for i in range(10))
    result["calibration_error_10_bins"] = error / len(labels) if len(labels) else None
    return result


def report_metrics(labels, predicted, scores, families, repeats=300):
    result = metrics(labels, predicted, scores)
    groups = collections.defaultdict(list)
    for i, family in enumerate(families):
        groups[family].append(i)
    result["families"] = len(groups)
    keys = ("accuracy", "precision", "recall", "f1", "f0_5", "fpr", "fnr", "pr_auc_average_precision", "roc_auc",
            "brier", "calibration_error_10_bins", "tp", "tn", "fp", "fn")
    samples = collections.defaultdict(list)
    if len(groups) > 1:
        rng = np.random.default_rng(SEED)
        members = [np.asarray(indices) for indices in groups.values()]
        for drawn in rng.integers(len(members), size=(repeats, len(members))):
            subset = np.concatenate([members[i] for i in drawn])
            values = metrics(labels[subset], predicted[subset], scores[subset])
            for key in keys:
                if values[key] is not None:
                    samples[key].append(values[key])
    result["family_bootstrap_95"] = {key: np.percentile(values, [2.5, 97.5]).tolist() for key, values in samples.items()}
    fp, tn = result["fp"], result["tn"]
    one_per_family = len(groups) == len(labels)
    result["ham_fpr_one_sided_exact_95_upper"] = (
        float(beta.ppf(.95, fp + 1, tn)) if tn else 1.0 if fp else None) if one_per_family else None
    result["fpr_confidence_assumes_independent_families"] = one_per_family
    return result


def points(labels, scores, guard):
    curve = operating_curve(labels, scores, guard)
    n_ham, n_spam = int(sum(labels == 0)), int(sum(labels == 1))

    def counts(point):
        return {**point, "tn": n_ham - point["fp"], "fn": n_spam - point["tp"]}

    return {"by_fpr": [{"target": target, **counts(max((row for row in curve if row["fp"] <= math.floor(target*n_ham)),
                                                        key=lambda row: (row["tp"], -row["fp"])))} for target in FPR_TARGETS],
            "by_recall": [{"target": target, "point": next((counts(row) for row in curve if row["recall"] >= target), None)}
                          for target in RECALL_TARGETS]}


def decision_threshold(scores, labels, guard):
    cutoff = threshold(scores, labels, guard, MAX_FPR)
    below = scores[scores < cutoff]
    if cutoff <= 1. and len(below):
        cutoff = float((cutoff + max(below)) / 2.)
    return cutoff


def weights_for(rows, use_silver):
    families = collections.Counter(row["family_id"] for row in rows)
    weights = []
    for row in rows:
        tier = row["training_tier"]
        weight = {"USER_VERIFIED": 1., "DOCUMENTED_REVIEW": .95}.get(tier, .45 + .40 * row["confidence"])
        if use_silver and row["agrees_with_silver_evidence"]:
            weight += .15
        weights.append(weight / math.sqrt(families[row["family_id"]]))
    return np.asarray(weights)


def portable_config(model, trial, blocks, method, cutoff, name):
    return {"format": "lite-v2-continuation-1", "trial": name, "representation": "vocabulary",
            "normalizer": trial.normalizer, "norm": trial.norm, "sublinear_tf": trial.sublinear,
            "parts": blocks, "weights": model.coef_[0].tolist(), "intercept": float(model.intercept_[0]),
            "calibration": method, "spam_threshold": cutoff, "ham_threshold": min(.2, cutoff), "guard": "V58 dedicated"}


def fit_models(rows, evidence, baseline, dataset_sha):
    labels = np.asarray([row["label"] == "spam" for row in rows])
    guard = np.asarray([item[2] for item in evidence], dtype=bool)
    train, val, cal = (np.asarray([row["split"] == stage for row in rows]) for stage in DEVELOPMENT)
    critical = np.asarray([row["critical_service"] for row in rows]) & ~labels & val
    original = [row["body"] for row in rows]
    normalizers = {key: [input_transform(key)(body) for body in original] for key in ("v2", "v2-continuation")}
    train_rows = [row for row in rows if row["split"] == "train"]
    base = Trial("default_combined", features=None, min_df=2, c=2.)
    best = None
    trials = {}

    def score_fit(model, trial, blocks, logits, silver, mining, started):
        nonlocal best
        for method in ("platt", "isotonic"):
            scores, transform = calibrated(logits, labels, cal, method)
            cutoff = decision_threshold(scores[cal], labels[cal], guard[cal])
            unguarded = scores >= cutoff
            protected = unguarded & ~guard
            report = metrics(labels[val], protected[val], scores[val])
            minor = int(protected[critical].sum()), int(unguarded[critical].sum())
            key = (-minor[0], -minor[1], report["fpr"] <= MAX_FPR, report["recall"], report["precision"] or 0.,
                   -report["brier"])
            variant = f"{trial.name}/{method}"
            trials[variant] = {"features": dataclasses.asdict(trial), "seed": SEED, "dataset_sha256": dataset_sha,
                               "silver_agreement_weighting": silver, "train_only_hard_mining": mining,
                               "calibration": transform, "threshold_from_calibration": cutoff, "validation": report,
                               "validation_critical_fp_guarded": minor[0], "validation_critical_fp_unguarded": minor[1],
                               "seconds": perf_counter() - started}
            if best is None or key > best[0]:
                best = (key, portable_config(model, trial, blocks, transform, cutoff, variant), logits, scores)

    def retrain(trial, silver=False, mine=False):
        started = perf_counter()
        text = normalizers[trial.normalizer]
        train_text = [body for body, included in zip(text, train, strict=True) if included]
        training, scoring, blocks = block_design(text, train_text, trial)
        weights = weights_for(train_rows, silver)
        model = LogisticRegression(C=trial.c, class_weight=trial.class_weight, random_state=SEED, max_iter=800,
                                   solver="liblinear")
        model.fit(training, labels[train], sample_weight=weights)
        if mine:
            initial = model.decision_function(training)
            hard = np.where(labels[train], initial < 0., initial > 0.)
            model.fit(training, labels[train], sample_weight=weights * np.where(hard, 2.5, 1.))
        score_fit(model, trial, blocks, model.decision_function(scoring), silver, mine, started)

    retrain(base)
    retrain(dataclasses.replace(base, name="silver_agreement"), silver=True)
    retrain(dataclasses.replace(base, name="training_error_weighting"), mine=True)
    for trial in (dataclasses.replace(base, name="word_trigrams", word=(1, 3)),
                  dataclasses.replace(base, name="character_context", char=(3, 6), char_weight=.8),
                  dataclasses.replace(base, name="strong_regularization", c=.25),
                  dataclasses.replace(base, name="weak_regularization", c=12.),
                  dataclasses.replace(base, name="baseline_normalization", normalizer="v2"),
                  dataclasses.replace(base, name="linear_tf", sublinear=False),
                  dataclasses.replace(base, name="unbalanced_loss", class_weight=None),
                  dataclasses.replace(base, name="infrequent_features", min_df=1)):
        retrain(trial)
    base_matrix = PortableScorer(baseline).matrix(normalizers["v2"])
    for strength in (2., 12., 48.):
        started = perf_counter()
        trial = dataclasses.replace(base, name=f"continue_v2_{strength:g}", normalizer="v2", anchor_strength=strength)
        model = anchored_fit(base_matrix[train], labels[train], weights_for(train_rows, False), baseline, strength)
        score_fit(model, trial, baseline["parts"], base_matrix @ model.coef_[0] + model.intercept_[0], False, False, started)

    _, config, raw, scores = best
    report = {"cohort": "calibration", "unguarded": points(labels[cal], scores[cal], np.zeros(int(cal.sum()), dtype=bool)),
              "guarded": points(labels[cal], scores[cal], guard[cal]), "calibration_transform": config["calibration"],
              "chosen_threshold": config["spam_threshold"], "target_fpr": MAX_FPR}
    return config, raw, scores, normalizers[config["normalizer"]], trials, report


def lock_model(folder, rows, evidence, models, dataset_sha):
    baseline = models["Lite V2 Recalibrated"]
    config, raw, scores, normalized, trials, calibration = fit_models(rows, evidence, baseline, dataset_sha)
    path = folder / MODEL_NAME
    temporary = path.with_suffix(".tmp")
    with temporary.open("wb") as target:
        with gzip.GzipFile(filename="", mode="wb", fileobj=target, mtime=0) as compressed:
            compressed.write(encode(config).encode("utf-8"))
    temporary.replace(path)
    portable = load_export(path)
    check_raw, check_scores = PortableScorer(portable).score(normalized)
    if (not np.allclose(check_raw, raw, rtol=0., atol=1e-10) or not np.allclose(check_scores, scores, rtol=0., atol=1e-10)
            or not np.array_equal(check_scores >= config["spam_threshold"], scores >= config["spam_threshold"])):
        raise ValueError("The reloaded Lite V2 export changed development scores or decisions")
    write_json(folder / "phase7-training-experiments.json", {"seed": SEED, "dataset_sha256": dataset_sha,
               "selected_on_validation": config["trial"], "experiment_count": len(trials), "trials": trials,
               "silver_comparison": "Additional weight on semantics-confirmed training rows with agreeing Silver evidence",
               "test_scores_used_for_model_selection": False})
    write_json(folder / "phase7-calibration-report.json", calibration)
    fixtures = ["", "سفارش ثبت شد و کد پیگیری ۱۲۳۴۵۶ است", "تخفیف ۲۰٪ خرید دوره تازه", "كالا ارسال شد\nگیرنده: آزمایشی",
                "کد ورود ۵۵۷۷۲۱ را به کسی ندهید", "G-123456 is your verification code", "می‌رسیم یا می رسیم؟",
                "پرداخت ۳۵۰ هزار تومان در تاریخ ۱۴۰۵/۰۸/۲۰ ثبت شد", "https://example.invalid/x?id=8965"]
    transform = input_transform(portable["normalizer"])
    clean = [transform(text) for text in fixtures]
    logits, probabilities = PortableScorer(portable).score(clean)
    write_json(folder / "phase7-kotlin-parity-vectors.json", [
        {"fixture": text, "normalized": value, "raw_score": float(raw_score), "calibrated_score": float(p),
         "predicts_spam_without_guard": bool(p >= config["spam_threshold"])}
        for text, value, raw_score, p in zip(fixtures, clean, logits, probabilities, strict=True)])
    write_json(folder / "phase7-model-lock.json", {"sha256": file_hash(path), "frozen_dataset_sha256": dataset_sha,
               "calibration_sha256": file_hash(folder / "phase7-calibration-report.json"),
               "candidate_locked_before_final_test": True, "serialized_decisions_equal": True})
    return portable


def load_export(path):
    with gzip.open(path, "rt", encoding="utf-8") as file:
        return json.load(file)


def final_score(rows, evidence, models, folder, calibration):
    bodies = [row["body"] for row in rows]
    families = [row["family_id"] for row in rows]
    labels = np.asarray([row["label"] == "spam" for row in rows], dtype=bool)
    guard = np.asarray([item[2] for item in evidence], dtype=bool)
    split = np.asarray([row["split"] for row in rows])
    test = split == TEST
    provenance = np.asarray([row["training_tier"] for row in rows])
    report, error_rows, category_metrics = {}, {"positives": [], "negatives": []}, {}
    for model_name, config in models.items():
        normalize = input_transform(config["normalizer"])
        raw, scores = PortableScorer(config).score([normalize(body) for body in bodies])
        unguarded = scores >= config["spam_threshold"]
        modes = {"unguarded": unguarded, "with_v58_guard": unguarded & ~guard}
        report[model_name] = {}
        for mode, predicted in modes.items():
            report[model_name][mode] = {
                stage: report_metrics(labels[mask], predicted[mask], scores[mask],
                                      [families[i] for i in np.flatnonzero(mask)])
                for stage in (TEST, HISTORICAL, CRITICAL) if (mask := split == stage).any()}
        if model_name != "Lite V2 Phase 7":
            continue
        categories = np.asarray([row["category"] for row in rows])
        for mode, predicted in modes.items():
            category_metrics[mode] = {stage: {category: metrics(labels[mask], predicted[mask], scores[mask])
                                      for category in sorted(set(categories[split == stage]))
                                      if (mask := (split == stage) & (categories == category)).any()}
                                      for stage in (TEST, HISTORICAL, CRITICAL)}
            report[model_name][mode]["by_label_provenance"] = {
                stage: {source: metrics(labels[mask], predicted[mask], scores[mask])
                        for source in sorted(set(provenance[split == stage]))
                        if (mask := (split == stage) & (provenance == source)).any()}
                for stage in (TEST, HISTORICAL, CRITICAL)}
            reference = calibration["guarded" if mode == "with_v58_guard" else "unguarded"]
            report[model_name][mode][TEST]["recall_at_calibration_fpr_targets"] = [
                {"calibration_target": point["target"], "threshold": point["threshold"],
                 **outcomes(labels[test], (scores[test] >= point["threshold"]) &
                            (~guard[test] if mode == "with_v58_guard" else True))}
                if point["threshold"] is not None else {"calibration_target": point["target"], "threshold": None,
                                                        **outcomes(labels[test], np.zeros(int(test.sum()), bool))}
                for point in reference["by_fpr"]]
        guarded = modes["with_v58_guard"]
        for i in np.flatnonzero(test & ((unguarded != labels) | (guarded != labels))):
            row = rows[i]
            kind = "negatives" if labels[i] else "positives"
            cause = "v58_suppressed_spam_score" if labels[i] and unguarded[i] and guard[i] else (
                "insufficient_model_spam_score" if labels[i] else "ham_scored_above_locked_threshold")
            error_rows[kind].append({**{key: row[key] for key in ("message_id", "family_id", "body", "sender", "label",
                                      "category", "subcategory", "reason", "label_source")}, "raw_score": float(raw[i]),
                                     "calibrated_score": float(scores[i]), "threshold": config["spam_threshold"],
                                     "v58_guard_protected": bool(guard[i]), "v58_guard_reason": evidence[i][3],
                                     "unguarded_prediction": "spam" if unguarded[i] else "ham",
                                     "guarded_prediction": "spam" if guarded[i] else "ham",
                                     "family_seen_in_training": False, "observed_decision_path": cause})
    write_json(folder / "phase7-category-metrics.json", category_metrics)
    for name, items in error_rows.items():
        write_rows(folder / f"phase7-false-{name}.jsonl", items)
    leakage = json_file(folder / "phase7-data-leakage-report.json")
    leakage["candidate_model_scored"] = True
    write_json(folder / "phase7-data-leakage-report.json", leakage)
    return report


def performance(folder, rows):
    path = folder / MODEL_NAME
    process = psutil.Process()
    before = process.memory_info().rss
    started = perf_counter()
    config = load_export(path)
    normalize = input_transform(config["normalizer"])
    scorer = PortableScorer(config)
    loaded_ms = (perf_counter() - started) * 1000
    after = process.memory_info().rss
    corpus = [row["body"] for row in rows]
    sample = [corpus[i] for i in np.random.default_rng(SEED).choice(len(corpus), min(64, len(corpus)), replace=False)]

    def predict(values):
        return scorer.score([normalize(text) for text in values])

    return {"host": "Windows Python portable scorer", "device_measured": False, "model_bytes": path.stat().st_size,
            "load_ms": loaded_ms, "load_rss_delta_bytes": after - before, "latency": benchmark(predict, sample, corpus),
            "android_parity_plan": "ANDROID_INTEGRATION_PLAN.md", "device_parity_verified": False}


def write_report(intake, folder, report, manifest, state, performance_report):
    candidate = report["Lite V2 Phase 7"]["with_v58_guard"][TEST]
    plain = report["Lite V2 Phase 7"]["unguarded"][TEST]
    base = report["Lite V2 Recalibrated"]["with_v58_guard"][TEST]
    previous = report["Lite V2 Phase 5"]["with_v58_guard"][TEST]
    experiments = json_file(folder / "phase7-training-experiments.json")
    intake_stats = json_file(intake / "phase7-dataset-statistics.json")
    prior = {row["message_id"]: row for row in read_rows(intake / "phase7-prior-decisions.jsonl")}
    reviewed = read_rows(intake / "phase7-all-reviewed-messages.jsonl")
    changed = collections.Counter()
    for row in reviewed:
        label = row["label"]
        old = prior[row["message_id"]]["prior_label"]
        if label is not None and label != old:
            changed[old, label] += 1
    filters = json_file(folder / "phase7-data-leakage-report.json")["excluded_rows_by_reason"]

    def percent(value):
        return f"{100*value:.3f}٪" if value is not None else "نامعین"

    targets = candidate["recall"] >= .95 and (candidate["precision"] or 0.) >= .99 and candidate["fpr"] <= .001
    upper = candidate["ham_fpr_one_sided_exact_95_upper"]
    lines = ["# گزارش فاز ۷ PersianSMS", "", f"از {intake_stats['raw_unique_sms']} پیام یکتا بر اساس هویت، "
             f"{state['individually_reviewed']} پیام دریافتی در {len(state['completed_batch_files'])} دسته جداگانه خوانده شدند. "
             f"{intake_stats['discarded_from_review_outgoing']} پیام ارسالی از بازبینی کنار گذاشته شد.", "",
             f"مجموعه {intake_stats['families']} خانواده دارد و {intake_stats['extra_exact_body_duplicates_retained']} "
             f"تکرار دقیق متن در پوشش بازبینی حفظ شد. {state['second_review_completed']} بازبینی دوم ثبت شد. "
             f"نتیجه شامل {state['ham']} پیام سالم، {state['spam']} هرزنامه و {state['unresolved']} مورد حل‌نشده است. "
             f"{filters.get('personal_conversation', 0)} پیام شخصی از آموزش حذف شد.", "",
             f"بازبینی {changed[None, 'spam']} پیام بدون برچسب قبلی را هرزنامه تشخیص داد. "
             f"{changed['ham', 'spam']} پیام قبلا سالم و {changed['spam', 'ham']} پیام قبلا هرزنامه برچسب متفاوت گرفتند.",
             "", "مدل با مجموعه اعتبارسنجی انتخاب شد و برچسب‌های آزمون پیش از آموزش تثبیت شدند. "
             "برچسب‌های آزمون حاصل بازبینی Codex هستند و تایید انسانی ندارند.", "",
             "| مجموعه | سالم | هرزنامه | خانواده |", "| --- | ---: | ---: | ---: |"]
    lines.extend(f"| {name} | {cohort['ham']} | {cohort['spam']} | {cohort['families']} |" for name, cohort in manifest["splits"].items())
    lines += ["", f"در {experiments['experiment_count']} آزمایش، نسخه {experiments['selected_on_validation']} انتخاب شد.",
              "", "| مدل | Precision | Recall | FPR | FP | FN |", "| --- | ---: | ---: | ---: | ---: | ---: |"]
    lines.extend(f"| {name} | {percent(row['precision'])} | {percent(row['recall'])} | {percent(row['fpr'])} | {row['fp']} | {row['fn']} |"
                 for name, row in (("Lite V2 Recalibrated با محافظ", base), ("فاز ۵ با محافظ", previous),
                                   ("فاز ۷ با محافظ", candidate), ("فاز ۷ بدون محافظ", plain)))
    lines += ["", f"هر سه هدف نقطه‌ای هم‌زمان در نمونه آزمون {'به دست آمد' if targets else 'به دست نیامد'}. "
              f"کران بالای یک‌طرفه ۹۵٪ نرخ خطای پیام سالم {percent(upper)} است.", "",
              f"حجم مدل {performance_report['model_bytes']} بایت است. زمان صدک ۹۵ پردازش تک‌پیام روی رایانه "
              f"{performance_report['latency']['p95_ms']:.3f} میلی‌ثانیه بود. اندازه‌گیری روی گوشی انجام نشده است.", "",
              "مبنای ارزیابی برای جایگزینی V58 به تایید انسانی مستقل و بررسی کارایی روی دستگاه نیاز دارد."]
    (folder / "PHASE7_FINAL_REPORT_FA.md").write_text("\n".join(lines) + "\n", encoding="utf-8")


def run(args):
    intake = private_directory(args.intake)
    folder = intake / "training"
    frozen_path = folder / "phase7-split-manifest.json"
    manifest = json_file(frozen_path) if frozen_path.is_file() else freeze_dataset(intake, folder)
    dataset_sha = file_hash(frozen_path)
    original = json_file(intake / MANIFEST_NAME)
    baselines, hashes = load_weights(args)
    if hashes != original["inputs"]["baseline_models"]:
        raise ValueError("Phase 7 baseline drift")
    path = folder / MODEL_NAME
    lock_path = folder / "phase7-model-lock.json"
    if lock_path.is_file():
        lock = json_file(lock_path)
        if (lock["sha256"] != file_hash(path) or lock["frozen_dataset_sha256"] != dataset_sha
                or lock["calibration_sha256"] != file_hash(folder / "phase7-calibration-report.json")):
            raise ValueError("The locked model, data, or threshold changed")
        candidate = load_export(path)
    else:
        rows = cohort_rows(folder, manifest, DEVELOPMENT)
        guards = guard_results(rows, args.snapshot, args.evidence, original["inputs"])
        candidate = lock_model(folder, rows, guards, baselines, dataset_sha)
    rows = cohort_rows(folder, manifest, (TEST, HISTORICAL, CRITICAL))
    evidence = guard_results(rows, args.snapshot, args.evidence, original["inputs"])
    calibration = json_file(folder / "phase7-calibration-report.json")
    reports = final_score(rows, evidence, {**baselines, "Lite V2 Phase 7": candidate}, folder, calibration)
    write_json(folder / "phase7-final-metrics.json", {"candidate_locked_before_test": True, "models": reports,
               "ensemble_changed_after_test": False, "independent_test_label_source": "CODEX_SEMANTIC_REVIEW",
               "independent_test_human_verified": False, "guard_fail_closed_rows": sum(row[7] for row in evidence)})
    measured = performance(folder, rows)
    write_json(folder / "phase7-performance-report.json", measured)
    write_report(intake, folder, reports, manifest, checkpoint(intake), measured)
    hash_outputs(folder)
    return reports["Lite V2 Phase 7"]["with_v58_guard"][TEST]


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    for name in ("intake", "snapshot", "evidence", "v4", "v5"):
        parser.add_argument("--" + name, type=Path, required=True)
    result = run(parser.parse_args())
    print(f"Frozen Phase 7 test: {result['tp']} TP, {result['fp']} FP, {result['fn']} FN, {result['tn']} TN")
