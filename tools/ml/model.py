import hashlib
import json
import struct

import numpy as np
from sklearn.feature_extraction.text import HashingVectorizer, TfidfTransformer
from sklearn.linear_model import LogisticRegression
from sklearn.naive_bayes import MultinomialNB
from sklearn.pipeline import FeatureUnion, make_pipeline
from sklearn.preprocessing import normalize
from sklearn.utils.class_weight import compute_sample_weight

from dataset import encoded, PipelineError, read_dataset, training_label, write_private
from text import NORMALIZATION_VERSION, without_unsubscribe, words


BUCKETS = 65536
MODEL_VERSION = 1
MAX_MODEL_BYTES = 2_000_000
LOW_THRESHOLD = 0.05
HIGH_THRESHOLDS = (0.99, 0.995, 0.999, 0.9995, 0.9999)
PROTECTED_CATEGORIES = {"otp": "AUTHENTICATION", "banking": "FINANCIAL",
                        "security": "ACCOUNT_SECURITY", "service": "SERVICE"}
MIN_VALIDATION_POSITIVE_GROUPS = 20
MIN_VALIDATION_PROTECTED_GROUPS = 5


def character_ngrams(text):
    for length in range(3, 6):
        for index in range(len(text) - length + 1):
            yield text[index:index + length]


def word_ngrams(text):
    tokens = words(text)
    yield from tokens
    for left, right in zip(tokens, tokens[1:]):
        yield left + " " + right


def channel(analyzer):
    return make_pipeline(
        HashingVectorizer(analyzer=analyzer, n_features=BUCKETS, alternate_sign=False, norm=None),
        TfidfTransformer(norm="l2", use_idf=True, smooth_idf=True, sublinear_tf=False),
    )


def review_priorities(path, candidates):
    prefix = struct.Struct("<8sII")
    with path.open("rb") as stream:
        contents = stream.read(MAX_MODEL_BYTES + 1)
    if not prefix.size <= len(contents) < MAX_MODEL_BYTES:
        raise PipelineError("Invalid active-learning model size.")
    magic, version, header_length = prefix.unpack_from(contents)
    tables_offset = prefix.size + header_length
    if (magic != b"PSMSML\0\0" or version != MODEL_VERSION
            or tables_offset + 16 * BUCKETS != len(contents)):
        raise PipelineError("Invalid active-learning model format.")
    header = json.loads(contents[prefix.size:tables_offset])
    intercept = header.get("intercept")
    if (header.get("normalization_version") != NORMALIZATION_VERSION or header.get("buckets_per_channel") != BUCKETS
            or type(intercept) not in {float, int} or not np.isfinite(intercept)):
        raise PipelineError("The active-learning model is incompatible with current preprocessing.")
    tables = np.frombuffer(contents, dtype="<f4", offset=tables_offset).reshape(4, BUCKETS)
    if not np.isfinite(tables).all() or not (tables[::2] > 0).all():
        raise PipelineError("Invalid active-learning model weights.")
    vectorizers = [channel(analyzer).named_steps["hashingvectorizer"]
                   for analyzer in (character_ngrams, word_ngrams)]
    priorities = {}
    for start in range(0, len(candidates), 512):
        batch = candidates[start:start + 512]
        if header.get("structural_features") == 1:
            from semantics import structural_text

            texts = [structural_text(message.text) for message in batch]
        else:
            texts = [without_unsubscribe(message.text) if header.get("exclude_unsubscribe_footer") else message.text
                     for message in batch]
        logits = np.full(len(batch), intercept, dtype=np.float64)
        for vectorizer, idf, weights in zip(vectorizers, tables[::2], tables[1::2], strict=True):
            logits += normalize(vectorizer.transform(texts).multiply(idf), norm="l2") @ weights
        probabilities = 1 / (1 + np.exp(-np.clip(logits, -700, 700)))
        for message, score in zip(batch, probabilities, strict=True):
            priority = 1 - 2 * abs(score - 0.5)
            prediction = (message.prediction or {}).get("category")
            if prediction not in {None, "UNKNOWN", "POSSIBLE_AUTHENTICATION"}:
                disagreement = 1 - score if prediction == "PROMOTION" else score
                priority = max(priority, disagreement)
            priorities[message.id] = float(priority)
    return priorities


def labels(rows):
    return np.asarray([training_label(row)["target"] for row in rows], dtype=bool)


def ratio(numerator, denominator):
    return numerator / denominator if denominator else None


def metrics(rows, actual, scores, threshold, low=None):
    positive = (scores >= threshold) if threshold is not None else np.zeros(len(rows), dtype=bool)
    abstained = (scores > low) & ~positive if low is not None else np.zeros(len(rows), dtype=bool)
    tp = int((actual & positive).sum())
    fp = int((~actual & positive).sum())
    fn = int((actual & ~positive).sum())
    tn = int((~actual & ~positive).sum())
    protected = {}
    for name, category in PROTECTED_CATEGORIES.items():
        mask = np.asarray([training_label(row)["category"] == category for row in rows], dtype=bool) & ~actual
        count = int(mask.sum())
        errors = int((positive & mask).sum())
        groups = {row["group"] for row, included in zip(rows, mask) if included}
        protected[name] = {
            "examples": count, "groups": len(groups), "false_positives": errors, "rate": ratio(errors, count),
        }
    return {
        "examples": len(rows), "groups": len({row["group"] for row in rows}),
        "precision": ratio(tp, tp + fp), "recall": ratio(tp, tp + fn), "f1": ratio(2 * tp, 2 * tp + fp + fn),
        "confusion_matrix": [[tn, fp], [fn, tp]], "false_positives": fp, "false_negatives": fn,
        "abstentions": int(abstained.sum()), "coverage": ratio(len(rows) - int(abstained.sum()), len(rows)),
        "protected_false_positive_rates": protected,
    }


def choose_threshold(rows, actual, scores):
    evaluated = []
    for threshold in HIGH_THRESHOLDS:
        result = metrics(rows, actual, scores, threshold, LOW_THRESHOLD)
        positive_groups = {row["group"] for row, score in zip(rows, scores) if score >= threshold}
        evaluated.append({"threshold": threshold, "positive_groups": len(positive_groups), **result})
        if (result["false_positives"] == 0 and len(positive_groups) >= MIN_VALIDATION_POSITIVE_GROUPS
                and all(result["protected_false_positive_rates"][name]["groups"] >= MIN_VALIDATION_PROTECTED_GROUPS
                        for name in ("otp", "banking"))):
            return threshold, evaluated
    return None, evaluated


def evaluate(rows, scores, threshold, earlier):
    actual = labels(rows)
    senders = {row["sender"] for row in earlier if row["sender"]}
    groups = {row["group"] for row in earlier}
    slices = {
        "all": [True] * len(rows),
        "unseen_senders": [bool(row["sender"]) and row["sender"] not in senders for row in rows],
        "seen_senders": [row["sender"] in senders for row in rows],
        "missing_sender": [not row["sender"] for row in rows],
        "unseen_templates": [row["group"] not in groups for row in rows],
    }
    report = {}
    for name, included in slices.items():
        mask = np.asarray(included, dtype=bool)
        selected = [row for row, keep in zip(rows, included) if keep]
        report[name] = {
            "baseline_at_0_5": metrics(selected, actual[mask], scores[mask], 0.5),
            "threshold_policy_without_android_guard": metrics(
                selected, actual[mask], scores[mask], threshold, LOW_THRESHOLD
            ),
        }
    return report


def export_model(vectorizer, model, high, experimental=False):
    idfs = [pipe.named_steps["tfidftransformer"].idf_ for _, pipe in vectorizer.transformer_list]
    weights = np.split(model.coef_[0], 2)
    return export_arrays(idfs, weights, model.intercept_[0], high, experimental)


def export_arrays(idfs, weights, intercept, high, experimental, **metadata):
    header = encoded({
        "normalization_version": NORMALIZATION_VERSION,
        "buckets_per_channel": BUCKETS,
        "intercept": float(intercept),
        "low_threshold": LOW_THRESHOLD,
        "promotion_threshold": high,
        "requires_existing_unprotected_promotion": True,
        "automatic_archive": False,
        "experimental": experimental,
        **metadata,
    })
    arrays = [part for pair in zip(idfs, weights) for part in pair]
    contents = struct.pack("<8sII", b"PSMSML\0\0", MODEL_VERSION, len(header)) + header
    contents += b"".join(np.asarray(array, dtype="<f4").tobytes() for array in arrays)
    if len(contents) >= MAX_MODEL_BYTES:
        raise PipelineError("Model exceeds the export size budget.")
    return contents


def train(work, weak=False):
    dataset, data_hash = read_dataset(work, weak)
    splits = dataset["splits"]
    train_rows, validation_rows, test_rows = (splits[name] for name in ("train", "validation", "test"))
    vectorizer = FeatureUnion([("characters", channel(character_ngrams)), ("words", channel(word_ngrams))])
    train_text = [row["text"] for row in train_rows]
    vectorizer.fit(train_text)
    for _, pipe in vectorizer.transformer_list:
        tfidf = pipe.named_steps["tfidftransformer"]
        tfidf.idf_ = tfidf.idf_.astype(np.float32).astype(np.float64)
    x_train = vectorizer.transform(train_text)
    x_validation = vectorizer.transform([row["text"] for row in validation_rows])
    x_test = vectorizer.transform([row["text"] for row in test_rows])
    y_train, y_validation = labels(train_rows), labels(validation_rows)
    weights = compute_sample_weight("balanced", y_train) if weak else None
    classifiers = {
        "logistic_regression": LogisticRegression(solver="liblinear", max_iter=1000, random_state=0),
        "multinomial_naive_bayes": MultinomialNB(alpha=1.0),
    }
    results = {}
    for name, model in classifiers.items():
        model.fit(x_train, y_train, sample_weight=weights)
        if name == "logistic_regression":
            model.coef_ = model.coef_.astype(np.float32).astype(np.float64)
        if weak:
            high, evaluated = None, []
        else:
            high, evaluated = choose_threshold(validation_rows, y_validation, model.predict_proba(x_validation)[:, 1])
        scores = model.predict_proba(x_test)[:, 1]
        results[name] = {
            "promotion_threshold": high,
            "validation_thresholds": evaluated,
            "test": evaluate(test_rows, scores, high, train_rows + validation_rows),
        }
        if weak:
            references = {"held_out_weak": "weak_label", "held_out_human": "verified_label"}
            for reference, field in references.items():
                mask = np.asarray([row.get(field) is not None for row in test_rows], dtype=bool)
                subset = [row for row, keep in zip(test_rows, mask, strict=True) if keep]
                results[name][reference] = evaluate(subset, scores[mask], None, train_rows + validation_rows)

    model = export_model(
        vectorizer, classifiers["logistic_regression"], results["logistic_regression"]["promotion_threshold"], weak
    )
    report = {
        "dataset_sha256": data_hash,
        "validation_start": dataset["validation_start"], "test_start": dataset["test_start"],
        "split_examples": {name: len(rows) for name, rows in splits.items()},
        "purged_examples": dataset["purged"],
        "matrix_order": ["non_promotion", "promotion"], "low_threshold": LOW_THRESHOLD,
        "min_validation_positive_groups": MIN_VALIDATION_POSITIVE_GROUPS,
        "min_validation_groups_per_protected_category": MIN_VALIDATION_PROTECTED_GROUPS,
        "export": {"version": MODEL_VERSION, "bytes": len(model), "sha256": hashlib.sha256(model).hexdigest()},
        "classifiers": results,
    }
    if weak:
        report["reference"] = "weak_supervision_and_separate_human_subset"
        report["limitation"] = "Held-out weak agreement measures reproduction of labeling rules, not real-world accuracy."
        report["weak_statistics"] = dataset["weak_statistics"]
        report["training_weights"] = "balanced_by_binary_class"
    prefix = "sms-weak" if weak else "sms"
    write_private(work / f"{prefix}-model.psml", (model,))
    write_private(work / f"{prefix}-report.json", (encoded(report), b"\n"))
    print("Wrote the offline evaluation report and logistic regression model.")
