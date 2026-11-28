import math
import re

import numpy as np
from scipy.optimize import minimize_scalar
from sklearn.isotonic import IsotonicRegression
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import average_precision_score, f1_score, matthews_corrcoef

from dataset import training_label
from debias_model import sigmoid, stability
from hybrid_eval import template_metrics, wilson
from model import labels, metrics


def language(text):
    arabic = bool(re.search(r"[\u0600-\u06ff]", text))
    latin = bool(re.search(r"[a-z]", text))
    if arabic and latin:
        return "mixed_scripts"
    if arabic:
        if re.search(r"[پچژگ]|(?:\b(?:شما|برای|گردید|گرفتید)\b)", text):
            return "persian_cues"
        if re.search(r"\b(?:انت|حسابك|عليك|اضغط|هذا|الرجاء|تم)\b", text):
            return "arabic_cues"
        return "arabic_script_unspecified"
    if re.search(r"\b(?:emshab|takhfif|sefaresh|farda|age|bede|bekhari|salam)\b", text):
        return "finglish_cues"
    return "latin_script" if latin else "undetermined"


def measurements(rows, scores):
    actual = labels(rows)
    result = metrics(rows, actual, scores, 0.5)
    tn, fp = result["confusion_matrix"][0]
    fn, tp = result["confusion_matrix"][1]
    both = bool(actual.any() and (~actual).any())
    result.update({
        "macro_f1": float(f1_score(actual, scores >= 0.5, average="macro", labels=[False, True],
                                    zero_division=0)) if both else None,
        "balanced_accuracy": ((tp / (tp + fn)) + (tn / (tn + fp))) / 2 if both else None,
        "mcc": float(matthews_corrcoef(actual, scores >= 0.5)) if both else None,
        "average_precision_pr_auc": float(average_precision_score(actual, scores)) if both else None,
        "false_positive_rate": fp / (tn + fp) if tn + fp else None,
        "false_negative_rate": fn / (tp + fn) if tp + fn else None,
        "descriptive_error_interval_wilson": wilson(fp + fn, len(rows)),
        "reference_sources": {source: sum(training_label(row)["source"] == source for row in rows)
                              for source in sorted({training_label(row)["source"] for row in rows})},
    })
    return result


def detailed(rows, values, bodies, earlier, text_language=True):
    summary = {"all": measurements(rows, values), "template_level": template_metrics(rows, values)}
    if text_language:
        languages = [language(re.sub(r"\bzz[a-z0-9]+zz\b", "", text)) for text in bodies]
        summary["language_is_script_heuristic"] = True
    else:
        languages = []
    categories = [training_label(row)["category"] or "BINARY_ONLY" for row in rows]
    groups = {}
    for key, tag in (("sender", "sender"), ("group", "campaign"), ("template_group", "template")):
        known = {row[key] for row in earlier if row[key]}
        groups[f"unseen_{tag}"] = [bool(row[key]) and row[key] not in known for row in rows]
    groups.update({f"category:{name}": [item == name for item in categories] for name in set(categories)})
    groups.update({f"language:{name}": [item == name for item in languages] for name in set(languages)})
    for key, selection in sorted(groups.items()):
        mask = np.asarray(selection, dtype=bool)
        summary[key] = measurements([row for row, keep in zip(rows, mask, strict=True) if keep], values[mask])
    return summary


def reliability(actual, probabilities):
    if not len(actual):
        return {"count": 0, "brier": None, "ece": None, "bins": []}
    bins = []
    ece = 0.0
    for index in range(10):
        lower, upper = index / 10, (index + 1) / 10
        mask = (probabilities >= lower) & ((probabilities < upper) if index < 9 else (probabilities <= upper))
        count = int(mask.sum())
        if count:
            predicted = float(probabilities[mask].mean())
            observed = float(actual[mask].mean())
            ece += count * abs(predicted - observed) / len(actual)
            bins.append({"lower": lower, "upper": upper, "count": count, "mean_score": predicted, "positive_rate": observed})
    return {"count": len(actual), "brier": float(np.mean((actual - probabilities) ** 2)), "ece": ece, "bins": bins}


def calibration(train_rows, valid_scores, diagnostic_rows, diag_scores):
    valid, actual = labels(train_rows), labels(diagnostic_rows)
    results = {"reference": "weak-label diagnostic; no independent probability calibration",
               "validation_rows": len(valid), "validation_positive": int(valid.sum()),
               "uncalibrated": reliability(actual, diag_scores)}
    if min(int(valid.sum()), int((~valid).sum())) < 5:
        return {**results, "temperature_platt_status": "insufficient_validation_class_support"}

    def logits(scores):
        safe = np.clip(scores, 1e-6, 1 - 1e-6)
        return np.log(safe / (1 - safe))

    valid_logits, diag_logits = logits(valid_scores), logits(diag_scores)
    fit = minimize_scalar(lambda log_t: float(np.mean(np.logaddexp(0, valid_logits / math.exp(log_t))
                                                      - valid * valid_logits / math.exp(log_t))),
                          bounds=(-2.3, 2.3), method="bounded")
    temperature = math.exp(fit.x)
    platt = LogisticRegression().fit(valid_logits[:, None], valid)
    results["temperature"] = {**reliability(actual, sigmoid(diag_logits / temperature)), "temperature": temperature}
    results["platt"] = reliability(actual, platt.predict_proba(diag_logits[:, None])[:, 1])
    if min(int(valid.sum()), int((~valid).sum())) >= 30:
        isotonic = IsotonicRegression(out_of_bounds="clip").fit(valid_scores, valid)
        results["isotonic"] = reliability(actual, isotonic.predict(diag_scores))
    else:
        results["isotonic_status"] = "fewer_than_30_validation_examples_per_class"
    return results


def risk_coverage(rows, scores, agreement):
    actual = labels(rows)
    decision = scores >= 0.5
    output = []
    for minimum in (0.5, 0.6, 0.7, 0.8, 0.9, 0.95, 0.99):
        selected = (np.maximum(scores, 1 - scores) >= minimum) & agreement
        count = int(selected.sum())
        errors = int(((decision != actual) & selected).sum())
        output.append({"min_confidence": minimum, "covered": count, "coverage": count / len(rows),
                       "selective_risk": errors / count if count else None, "errors": errors})
    return output


def counterfactual_report(base_scores, scores_by_transform, changed_counts):
    return {name: {"type": "potential_intent_change" if name.startswith("append_") and name != "append_footer"
                   else "intended_meaning_preserving", "synthetic_inputs_changed_before_normalization": changed_counts[name],
                   **stability(base_scores, scores, np.ones(len(base_scores), dtype=bool))}
            for name, scores in scores_by_transform.items()}


def reliability_svg(report):
    parts = ['<svg xmlns="http://www.w3.org/2000/svg" width="560" height="420" viewBox="0 0 560 420">',
             '<rect width="560" height="420" fill="white"/>',
             '<text x="32" y="32" font-size="17" fill="#142236">Reliability against historical weak labels</text>',
             '<path d="M65 62V362H475 M65 362L475 62" fill="none" stroke="#8795a6"/>']
    for method, color in (("uncalibrated", "#275eab"), ("temperature", "#a33d14"), ("platt", "#28724d")):
        if method not in report:
            continue
        position = {"uncalibrated": 95, "temperature": 230, "platt": 355}[method]
        parts.append(f'<text x="{position}" y="400" font-size="13" fill="{color}">{method}</text>')
        for item in report[method]["bins"]:
            x, y = 65 + 410 * item["mean_score"], 362 - 300 * item["positive_rate"]
            parts.append(f'<circle cx="{x:.2f}" cy="{y:.2f}" r="4" fill="{color}"/>')
    return "".join(parts) + "</svg>"
