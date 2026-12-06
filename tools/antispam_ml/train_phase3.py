import gzip
import json
from time import perf_counter

import numpy as np
from scipy.sparse import hstack
from sklearn.feature_extraction.text import HashingVectorizer, TfidfTransformer
from sklearn.linear_model import LogisticRegression

from evaluation import benchmark, calibrated, outcomes, report, threshold
from phase3_data import sanitize_v3

MAX_FPR = .001
SPLITS = ("train", "validation", "independent_verified", "independent_screened", "historical", "critical")
PROFILES = {
    "trusted_only": {"GOLD": 1., "REVIEWED": 1.},
    "trusted_and_legacy_silver": {"GOLD": 1., "REVIEWED": 1., "LEGACY_SILVER": 1.},
    "weighted_legacy_silver": {"GOLD": 1., "REVIEWED": 1., "LEGACY_SILVER": .25},
    "expanded_content_review": {"GOLD": 1., "REVIEWED": 1., "CONTENT_REVIEW": .55},
}
FEATURES = {
    "word": {"analyzer": "word", "ngram_range": (1, 2), "token_pattern": r"(?u)\b\w+\b"},
    "char": {"analyzer": "char", "ngram_range": (2, 5)},
}


def encoder(part):
    return HashingVectorizer(n_features=2 ** 17, alternate_sign=False, norm=None, **FEATURES[part])


def cutoff(p, y, val, guard):
    return threshold(p[val], y[val], guard[val], MAX_FPR)


def describe(messages, scores, y, val, guard):
    level = cutoff(scores, y, val, guard)
    decisions = (scores >= level) & ~guard
    result = report(messages, decisions, scores, level, min(.2, level), SPLITS)
    for split in SPLITS[2:]:
        categories = {}
        for category in sorted({m.category for m in messages if m.split == split}):
            mask = np.array([m.split == split and m.category == category for m in messages])
            categories[category] = outcomes(y[mask], decisions[mask])
        result[split]["categories"] = categories
    return level, result


def train_lite(messages, guards, out, benchmark_samples):
    text = [m.text for m in messages]
    y = np.array([m.label for m in messages])
    val = np.array([m.split == "validation" for m in messages])
    counts = {name: encoder(name).transform(text) for name in FEATURES}
    trials = {}
    best = None
    started = perf_counter()
    for profile, weights in PROFILES.items():
        w = np.array([weights.get(m.tier, 0.) if m.split == "train" else 0. for m in messages])
        train = w > 0
        parts = {}
        matrices = {}
        for part, tokens in counts.items():
            seen = np.flatnonzero(tokens[train].getnnz(axis=0) >= 3)
            tfidf = TfidfTransformer(sublinear_tf=True).fit(tokens[train][:, seen])
            matrices[part] = tfidf.transform(tokens[:, seen])
            parts[part] = {"type": part, "indices": seen.tolist(), "idf": tfidf.idf_.tolist()}
        for variant, selected in (("word", ["word"]), ("char", ["char"]), ("combined", ["word", "char"])):
            matrix = hstack([matrices[part] for part in selected], format="csr")
            best_variant = None
            for c in (.5, 2., 8.):
                model = LogisticRegression(C=c, class_weight="balanced", max_iter=500, random_state=5821)
                model.fit(matrix[train], y[train], sample_weight=w[train])
                probabilities, calibration = calibrated(model.decision_function(matrix), y, val)
                limit = cutoff(probabilities, y, val, guards["dedicated"])
                chosen = outcomes(y[val], (probabilities[val] >= limit) & ~guards["dedicated"][val])
                key = (chosen["tp"], -chosen["fp"], -c)
                candidate = (key, c, profile, variant, model, selected, parts, probabilities, calibration,
                             {"spam": int(sum(y[train] == 1)), "ham": int(sum(y[train] == 0))})
                if best_variant is None or key > best_variant[0]:
                    best_variant = candidate
            _, c, _, _, _, _, _, scores, _, totals = best_variant
            limit, metrics = describe(messages, scores, y, val, guards["dedicated"])
            trials[f"{profile}/{variant}"] = {"c": c, "training": totals, "weights": weights,
                                             "threshold": limit, "metrics": metrics}
            if best is None or best_variant[0] > best[0]:
                best = best_variant
    _, c, profile, name, model, parts, learned, scores, calibration, counts = best
    variants = {guard: describe(messages, scores, y, val, mask) for guard, mask in guards.items()}
    config = {"format": 3, "hash_bins": 2 ** 17, "features": [learned[part] for part in parts],
              "intercept": float(model.intercept_[0]), "weights": model.coef_[0].tolist(),
              "calibration": calibration, "cutoffs": {guard: value[0] for guard, value in variants.items()},
              "variant": name, "training_profile": profile, "training": counts, "regularization": c}
    with gzip.open(out / "persiansms-lite-v3.json.gz", "wt", encoding="utf-8") as file:
        json.dump(config, file, ensure_ascii=False, separators=(",", ":"))

    def predict(values):
        return predict_export(config, values)

    if not np.allclose(predict(text), scores, atol=1e-8):
        raise RuntimeError("V3 export inference does not match training pipeline")
    fixtures = ["", "سلام خوبی؟", "سلام آزاده نمونه جان، مرسی", "شماره حساب: ۱۲۳۴۵۶۷۸۹۰",
                "کد ورود۱۲۳۴۵۶؛ محرمانه", "کد نمونهX948Z رسید", "خرید اقساطی با تخفیف ویژه",
                "می‌خرم و دوباره می‌فرستم", "كالا را تحويل گرفتم", "روز خوبی داشته باشید\nفردا ساعت ۹:۰۰ میام",
                "https://example.invalid/offer بسته نمونه", "متن آزمایشی بلند " * 650]
    normalized = [sanitize_v3(value) for value in fixtures]
    golden = [{"fixture": value, "normalized": clean, "probability": float(p)}
              for value, clean, p in zip(fixtures, normalized, predict(normalized), strict=True)]
    return config, trials, dict(variants), golden, benchmark(predict, benchmark_samples), perf_counter() - started


def exported_part(text, part):
    from sklearn.preprocessing import normalize

    matrix = encoder(part["type"]).transform(text)[:, part["indices"]].astype(float)
    np.log(matrix.data, out=matrix.data)
    matrix.data += 1.
    return normalize(matrix.multiply(np.asarray(part["idf"])), norm="l2")


def predict_export(config, normalized_texts):
    matrix = hstack([exported_part(normalized_texts, part) for part in config["features"]], format="csr")
    raw = matrix @ np.asarray(config["weights"]) + config["intercept"]
    scaled = scale(raw, config["calibration"])
    if not np.all(np.isfinite(scaled)):
        raise RuntimeError("Non-finite model prediction")
    return scaled


def scale(raw, calibration):
    return 1. / (1. + np.exp(-np.clip(raw * calibration["slope"] + calibration["offset"], -60, 60)))
