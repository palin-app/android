import gzip
import json

import numpy as np
from scipy.sparse import hstack
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.linear_model import LogisticRegression

from dataset import sanitize
from evaluation import benchmark, calibrated, outcomes, report, save, threshold
from lite_inference import LiteModel


def vectors(vectorizer):
    return {"analyzer": vectorizer.analyzer, "ngram_range": vectorizer.ngram_range,
            "token_pattern": vectorizer.token_pattern, "idf": vectorizer.idf_.tolist(),
            "vocabulary": {term: int(index) for term, index in vectorizer.vocabulary_.items()}}


def variant(name):
    parts = {
        "word": dict(analyzer="word", ngram_range=(1, 2), token_pattern=r"(?u)\b\w+\b"),
        "char": dict(analyzer="char", ngram_range=(2, 5)),
    }
    return [TfidfVectorizer(min_df=3, max_features=18000, sublinear_tf=True, **parts[p])
            for p in (("word", "char") if name == "combined" else (name,))]


def run(messages, corpus, out, guards, benchmark_samples, version=1, max_fpr=0.1):
    texts = [m.text for m in messages]
    y = np.array([m.label for m in messages])
    train = np.array([m.split == "train" for m in messages])
    val = np.array([m.split == "validation" for m in messages])
    configs = []
    for name in ("word", "char", "combined"):
        vec = variant(name)
        for v in vec:
            v.fit([t for t, selected in zip(texts, train) if selected])
        matrix = hstack([v.transform(texts) for v in vec], format="csr")
        for c in (0.5, 2.0, 8.0):
            lr = LogisticRegression(C=c, class_weight="balanced", max_iter=500, random_state=5821)
            lr.fit(matrix[train], y[train])
            raw = lr.decision_function(matrix)
            p, calibrator = calibrated(raw, y, val)
            level = threshold(p[val], y[val], guards[val], max_fpr)
            validation = outcomes(y[val], (p[val] >= level) & ~guards[val])
            configs.append((validation["tp"], -validation["fp"], -c, name, vec, lr, p, calibrator, level))
    winner = max(configs, key=lambda x: x[:4])
    results = {}
    for name in ("word", "char", "combined"):
        _, _, c, _, _, _, p, cal, _ = max((x for x in configs if x[3] == name), key=lambda x: x[:3])
        level = threshold(p[val], y[val], np.zeros(int(sum(val)), dtype=bool), max_fpr)
        low = min(level, 0.2)
        results[name] = {"c": -c, "threshold": level, "calibration": cal,
                         "metrics": report(messages, p >= level, p, level, low)}
    _, _, c, name, vec, lr, p, cal, level = winner
    low = min(level, 0.2)
    payload = {"format": 1, "type": "linear-tfidf", "name": name, "c": -c,
               "intercept": float(lr.intercept_[0]), "weights": lr.coef_[0].tolist(),
               "parts": [vectors(v) for v in vec], "calibration": cal,
               "spam_threshold": level, "ham_threshold": low,
               "formula": "l2-normalize each TF-IDF block; concatenate; logistic on calibrated linear score"}
    model_path = out / f"persiansms-lite-v{version}.json.gz"
    staging = model_path.with_suffix(".tmp")
    with gzip.open(staging, "wt", encoding="utf-8") as file:
        json.dump(payload, file, ensure_ascii=False, separators=(",", ":"))
    staging.replace(model_path)

    def predict(values):
        return lr.decision_function(hstack([v.transform(values) for v in vec], format="csr"))

    model = LiteModel(model_path)
    fixtures = ["خرید کتاب با تخفیف ویژه", "بسته اینترنت شما فعال شد. شماره پیگیری: ABC9831", "سلام، خوبی؟"]
    if version >= 2:
        fixtures += ["", "واژگان‌ساختگی نامتعارف", "مي‌خرم، باشه؟", "قیمت ٢٣٤ تومان\n تماس بگیرید",
                     "سلام!\nامروز ۱۲:۳۰ بیام؟", "کد ورود: ۱۲۳۴۵۶", "پیام آزمایشی بلند " * 512,
                     "Wi-Fi رو روشن كن 🙂", "شماره حساب: ۱۱۱۱۱۱۱۱۱۱"]
    sample = [sanitize(fixture) for fixture in fixtures]
    expected = predict(sample)
    observed = [model.score(value) for value in sample]
    if not np.allclose(expected, observed, atol=1e-10):
        raise ValueError("Portable Lite inference does not match the trainer")
    save(out / "lite-golden-vectors.json", [
        {"fixture": fixture, "normalized": value, "logit": score,
         "probability": model.predict(value)[0], "decision": model.predict(value)[1]}
        for fixture, value, score in zip(fixtures, sample, observed)
    ])
    timings = benchmark(predict, benchmark_samples, corpus)
    return results, p, (p >= level) & ~guards, level, timings, name
