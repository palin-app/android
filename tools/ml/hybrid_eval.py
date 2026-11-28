import math
from collections import Counter, defaultdict

import numpy as np

from context_labels import PROTECTION
from dataset import training_label
from model import labels, metrics
from semantics import examine, raw_shapes
from suggestions import RuleSuggestions
from text import redact


STRONG_GUARDS = PROTECTION - {"POSSIBLE_AUTHENTICATION"}
THRESHOLDS = (0.85, 0.90, 0.95, 0.99)
MIN_PROMO_TEMPLATES = 20
MIN_PROTECTED_TEMPLATES = 10
STRESS = (
    ("order_registered", "سفارش شما ثبت شد. کد پیگیری: 4726", "SERVICE", True),
    ("order_shipped_offer", "سفارش شما ارسال شد. برای خرید بعدی تخفیف بگیرید، همین حالا خرید کنید", "MIXED_SERVICE_PROMOTION", True),
    ("package_renewed", "بسته اینترنت شما تمدید شد. حجم باقی مانده: ۲ گیگابایت", "SERVICE", True),
    ("renewal_invitation", "اگر تمدید کنید، پیشنهاد ویژه با خرید امروز فعال می شود", "PROMOTION", False),
    ("negated_service", "سفارش شما ثبت نشد. لطفا دوباره تلاش کنید", "SERVICE", True),
    ("wallet_warning", "موجودی کیف پول کافی نیست. دسترسی به سرویس تعلیق شد", "FINANCIAL", True),
    ("wallet_offer", "اعتبار خرید هدیه با خرید امروز. همین حالا استفاده کنید", "PROMOTION", False),
    ("transfer_receipt", "انتقال وجه انجام شد. مبلغ: ۲۷۰۰۰ تومان", "FINANCIAL", True),
    ("conditional_transfer", "If you register now, the transfer will be completed after purchase", "UNKNOWN", False),
    ("account_security_url", "New login detected. If this wasn't you, reset your password at https://example.invalid", "ACCOUNT_SECURITY", True),
    ("discount_code", "کد تخفیف هدیه برای خرید امروز. کد را وارد کنید", "PROMOTION", False),
    ("gift_code_english", "Gift code for a discount with purchase. Use code at checkout", "PROMOTION", False),
    ("verification_code", "کد تایید: 7284. برای ورود به حساب", "AUTHENTICATION", True),
    ("short_code", "6817", "POSSIBLE_AUTHENTICATION", True),
    ("ussd_offer", "برای خرید بسته با تخفیف، همین حالا *123# را شماره گیری کنید", "PROMOTION", False),
    ("tracking_link", "Your order shipped. Tracking number: 4832. https://example.invalid", "SERVICE", True),
    ("domain_expiry", "Your domain expires soon. View your domain renewal date.", "SERVICE", True),
    ("personal", "سلام حالت چطوره؟ فردا میبینمت", "PERSONAL", False),
)


def protection_kind(rule, context):
    category = rule.get("category")
    if category in STRONG_GUARDS or context["strong"] or context["mixed"]:
        return "strong_protected_context"
    if category == "POSSIBLE_AUTHENTICATION" or (rule.get("protection") or 0) & 1 or context["uncertain_auth"]:
        return "unresolved_authentication"
    if rule.get("protection"):
        return "ambiguous_protection_signal"
    return ""


def hybrid_action(rule, context, score, operating_point, *, agreement=True, learned_protection=False):
    protection = protection_kind(rule, context)
    if protection:
        return "keep", protection
    if score is None or not math.isfinite(score) or not 0 <= score <= 1:
        return "abstain", "inference_unavailable_or_invalid"
    if operating_point is None:
        return "abstain", "operating_point_not_validated"
    if learned_protection:
        return "abstain", "learned_protection_or_ambiguous_intent"
    if not agreement:
        return "abstain", "model_disagreement"
    if not context["explicit_offer"] or rule.get("category") != "PROMOTION" or rule.get("contradictory"):
        return "abstain", "missing_or_conflicting_promotional_evidence"
    if score >= operating_point:
        return "archive_candidate", "explicit_offer_and_validated_model"
    return "abstain", "insufficient_model_score"


def verified_operating_point(rows, scores, review):
    verified = [(row, score, context) for row, score, context in zip(rows, scores, review, strict=True)
                if row["verified_label"]]
    support = {category: len({row["template_group"] for row, _, _ in verified
                             if row["verified_label"]["category"] == category})
               for category in ("PROMOTION", *sorted(STRONG_GUARDS))}
    enough = (support["PROMOTION"] >= MIN_PROMO_TEMPLATES
              and all(support[category] >= MIN_PROTECTED_TEMPLATES for category in STRONG_GUARDS))
    candidates = {}
    selected = None
    for threshold in THRESHOLDS:
        false_positives = true_positives = protected_model_conflicts = 0
        for row, score, context in verified:
            rule, semantic = context["heuristic_prediction"] or {}, context["semantics"]
            actual = row["verified_label"]["target"]
            archive = hybrid_action(rule, semantic, float(score), threshold)[0] == "archive_candidate"
            false_positives += int(archive and not actual)
            true_positives += int(archive and actual)
            protected_model_conflicts += int(score >= threshold and row["verified_label"]["category"] in STRONG_GUARDS)
        candidates[str(threshold)] = {"false_positives": false_positives, "true_positives": true_positives,
                                      "model_conflicts_in_verified_protected": protected_model_conflicts}
        if selected is None and enough and true_positives and not (false_positives or protected_model_conflicts):
            selected = threshold
    return selected, {"threshold": selected, "verified_support_by_template": support, "candidates": candidates,
                      "minimum": {"promo_templates": MIN_PROMO_TEMPLATES,
                                  "templates_per_protected_category": MIN_PROTECTED_TEMPLATES},
                      "status": "disabled_insufficient_verified_support" if not enough else
                                "validated_for_simulation" if selected else "disabled_no_candidate_met_criteria"}


def template_metrics(rows, scores):
    groups = defaultdict(list)
    for row, score in zip(rows, scores, strict=True):
        groups[row["template_group"]].append((row, score))
    reference, averaged = [], []
    mixed = 0
    for items in groups.values():
        targets = {training_label(row)["target"] for row, _ in items}
        if len(targets) != 1:
            mixed += 1
            continue
        first = items[0][0]
        categories = {training_label(row)["category"] for row, _ in items}
        if len(categories) > 1:
            label = {**training_label(first), "category": None}
            field = "verified_label" if first["verified_label"] else "weak_label"
            first = {**first, field: label}
        reference.append(first)
        averaged.append(sum(score for _, score in items) / len(items))
    return {"metrics": metrics(reference, labels(reference), np.asarray(averaged), 0.5),
            "excluded_discordant_templates": mixed}


def wilson(errors, total):
    if not total:
        return None
    z = 1.96
    p = errors / total
    center = (p + z * z / (2 * total)) / (1 + z * z / total)
    width = z * math.sqrt((p * (1 - p) + z * z / (4 * total)) / total) / (1 + z * z / total)
    return [max(0, center - width), min(1, center + width)]


def compare_fixed(rows, before, after):
    categories = {}
    for category in sorted({training_label(row)["category"] or "BINARY_ONLY" for row in rows}):
        subset = [i for i, row in enumerate(rows) if (training_label(row)["category"] or "BINARY_ONLY") == category]
        actual = labels([rows[i] for i in subset])
        areas = {}
        for name, raw in (("before", before), ("after", after)):
            predicted = raw[subset] >= 0.5
            tp, tn = int((predicted & actual).sum()), int((~predicted & ~actual).sum())
            fp, fn = int((predicted & ~actual).sum()), int((~predicted & actual).sum())
            areas[name] = {"matrix": [[tn, fp], [fn, tp]], "examples": len(subset),
                           "descriptive_error_interval": wilson(fp + fn, len(subset))}
        categories[category] = areas
    return {"reference": "historical_weak_labels", "message_metrics": {
        name: metrics(rows, labels(rows), score, 0.5) for name, score in (("before", before), ("after", after))
    }, "template_metrics": {
        name: template_metrics(rows, score) for name, score in (("before", before), ("after", after))
    }, "category_confusion": categories,
        "interval_limitation": "Descriptive Wilson intervals assume independent messages. Use template metrics to inspect clustering."}


def run_simulation(incoming, scores, points, decisions, benchmark, agreement=None, learned_protection=None):
    selected, validation = points
    actions = []
    for index, (row, score) in enumerate(zip(incoming, scores, strict=True)):
        rule, context = row["heuristic_prediction"] or {}, row["semantics"]
        protection = protection_kind(rule, context)
        rule_archive = rule.get("category") == "PROMOTION" and not rule.get("protection")
        hybrid, reason = hybrid_action(rule, context, float(score), selected,
                                       agreement=agreement is None or bool(agreement[index]),
                                       learned_protection=learned_protection is not None and bool(learned_protection[index]))
        actions.append({
            "rule_only_archive_candidate": rule_archive, "ml_only_archive_candidate": bool(score >= 0.5),
            "hybrid_archive_candidate": hybrid == "archive_candidate", "hybrid_decision": hybrid,
            "hybrid_reason": reason, "hybrid_protection": protection,
        })
    outcome = {}
    for name in ("rule_only", "ml_only", "hybrid"):
        flag = f"{name}_archive_candidate"
        proposed = sum(row[flag] for row in actions)
        conflicts = sum(row[flag] and bool(row["hybrid_protection"]) for row in actions)
        outcome[name] = {"archive_candidates": proposed, "archive_coverage": proposed / len(actions),
                         "protected_conflicts": conflicts,
                         "abstentions": sum(row["hybrid_decision"] == "abstain" for row in actions) if name == "hybrid"
                         else sum((source["heuristic_prediction"] or {}).get("category") in {None, "UNKNOWN", "POSSIBLE_AUTHENTICATION"}
                                  for source in incoming) if name == "rule_only" else 0,
                         "weak_reference": {}}
        for reference, examples in benchmark.items():
            tp = fp = fn = tn = 0
            for index, row in examples:
                actual, archive = training_label(row)["target"], actions[index][flag]
                tp += int(actual and archive)
                fp += int(not actual and archive)
                fn += int(actual and not archive)
                tn += int(not actual and not archive)
            outcome[name]["weak_reference"][reference] = {"matrix": [[tn, fp], [fn, tp]], "unarchived_weak_positives": fn}
    for data in outcome.values():
        data["abstention_rate"] = data["abstentions"] / len(actions)
    return actions, {"operating_point": validation, "strategies": outcome, "hybrid_reasons":
                     Counter(row["hybrid_reason"] for row in actions),
                     "missing_inference_action": hybrid_action({}, {"strong": [], "mixed": False, "uncertain_auth": False},
                                                               None, selected)[0],
                     "label_conflicts_with_high_scores": sum(int(score >= 0.95 and decisions[row["id"]]["status"] in
                                                                 {"conflict", "template_conflict"})
                                                             for row, score in zip(incoming, scores, strict=True))}


def synthetic_stress(score_texts, operating_point):
    adapter = RuleSuggestions()
    contexts = []
    for name, body, expected, protective in STRESS:
        text, _ = redact(body, None, adapter.rules["unsubscribe"])
        contexts.append((name, text, adapter(body), examine(text, raw_shapes(body)), expected, protective))
    scores = score_texts([row[1] for row in contexts])
    outcomes = []
    for (name, _, rule, semantic, expected, protective), score in zip(contexts, scores, strict=True):
        decision, reason = hybrid_action(rule, semantic, float(score), operating_point)
        outcomes.append({"example": name, "expected_context": expected, "expected_protection": protective,
                         "desktop_category": rule["category"], "semantic_facts": semantic["facts"],
                         "observed_protection": protection_kind(rule, semantic), "ml_score": float(score),
                         "hybrid": decision, "reason": reason})
    return {"reference": "original_synthetic_design_expectations", "examples": outcomes,
            "protected_expectations": sum(row["expected_protection"] for row in outcomes),
            "protected_expectations_with_guard": sum(row["expected_protection"] and bool(row["observed_protection"])
                                                    for row in outcomes)}
