import re
from collections import Counter, defaultdict
from itertools import combinations


PROMOTION = "PROMOTION"
AUTH = "AUTHENTICATION"
BANK = "FINANCIAL"
SECURITY = "ACCOUNT_SECURITY"
SERVICE = "SERVICE"
PROTECTED = {AUTH, BANK, SECURITY, SERVICE}
PROMO_WORD = re.compile(r"\b(?:تخفیف|حراج|جشنواره فروش|پیشنهاد ویژه|discounts?|sale|special offer|coupon|cashback)\b")
CTA = re.compile(r"\b(?:خرید کنید|سفارش دهید|همین حالا|ثبت نام کنید|buy now|shop now|order now|claim|redeem)\b")
AUTH_WORD = re.compile(r"\b(?:رمز|کد شما|کد تایید|کد ورود|احراز هویت|otp|passcode|verification code|login code)\b")
BANK_FIELD = re.compile(r"\b(?:موجودی|مانده|شماره حساب|کارت|مبلغ|واریز|برداشت|balance|account|amount|card|debited|credited)\b")
SECURITY_EVENT = re.compile(r"\b(?:فعالیت مشکوک|تلاش برای ورود|ورود جدید|تغییر رمز|بازنشانی رمز|new login|sign-in attempt|password reset|suspicious activity)\b")
SERVICE_FIELD = re.compile(r"\b(?:سفارش|مرسوله|قبض|فاکتور|بسته|نوبت|تیکت|order|shipment|invoice|appointment|ticket|bundle)\b")
SERVICE_STATE = re.compile(r"\b(?:ثبت شد|تایید شد|ارسال شد|تحویل شد|سررسید|تمدید شد|فعال شد|لغو شد|confirmed|shipped|delivered|renewed|activated|cancelled|due)\b")
SLOT = re.compile(r"\bzz(?:num|code|financeid|ip)zz\b")

FAMILY = {
    "desktop_context": "language", "offer_language": "language",
    "opt_out": "footer", "commercial_format": "structure", "otp_format": "structure",
    "bank_format": "structure", "security_format": "structure", "service_format": "structure",
}


def votes_for(message):
    text = message.text
    rule = message.rule_prediction or {}
    category = rule.get("category")
    slots = SLOT.findall(text)
    votes = {}
    if category in PROTECTED:
        votes["desktop_context"] = category
    elif rule.get("offer"):
        votes["desktop_context"] = PROMOTION
    if PROMO_WORD.search(text):
        votes["offer_language"] = PROMOTION
    if "zzunsubscribe11zz" in text.split():
        votes["opt_out"] = PROMOTION
    if "zzurlzz" in text.split() and CTA.search(text):
        votes["commercial_format"] = PROMOTION
    if (AUTH_WORD.search(text) and "zzcodezz" in slots) or (
        text.startswith("<#>") and any(slot in slots for slot in ("zznumzz", "zzcodezz"))
    ):
        votes["otp_format"] = AUTH
    if (len(slots) >= 2 or "zzfinanceidzz" in slots) and len(set(BANK_FIELD.findall(text))) >= 2:
        votes["bank_format"] = BANK
    if SECURITY_EVENT.search(text) and (slots or "zzlinezz" in text.split()):
        votes["security_format"] = SECURITY
    if SERVICE_FIELD.search(text) and SERVICE_STATE.search(text) and (slots or "zzlinezz" in text.split()):
        votes["service_format"] = SERVICE
    return votes


def correlation(training_votes, families, min_overlap=0.8):
    supports = defaultdict(set)
    for index, votes in enumerate(training_votes):
        for name, category in votes.items():
            supports[name, category].add(index)
    parents = {(family, category): (family, category)
               for family in families.values() for category in (*sorted(PROTECTED), PROMOTION, "PERSONAL")}

    def root(family):
        while parents[family] != family:
            family = parents[family]
        return family

    correlated = []
    for (left, category), (right, other_category) in combinations(sorted(supports), 2):
        if category != other_category or families[left] == families[right]:
            continue
        first, second = supports[left, category], supports[right, category]
        shared = len(first & second)
        overlap = shared / len(first | second)
        if shared >= 20 and overlap >= min_overlap:
            parents[root((families[right], category))] = root((families[left], category))
            correlated.append({"functions": [left, right], "category": category,
                               "shared_training_votes": shared, "jaccard": overlap})
    return {family: root(family) for family in parents}, correlated


def weak_decisions(messages, templates, campaign_groups, validation_start, test_start, debias=False, reserved=()):
    from context_labels import CONTEXT_FAMILIES, context_votes

    declared = CONTEXT_FAMILIES if debias else FAMILY
    evidence = {}
    rows = []
    for message, template, campaign in zip(messages, templates, campaign_groups, strict=True):
        if message.direction != "incoming":
            continue
        partition = int(message.date_ms >= validation_start) + int(message.date_ms >= test_start)
        votes = {}
        if message.text and not message.excluded and message.label is None:
            if debias:
                votes, guard, mixed, hard = context_votes(message)
                evidence[message.id] = (guard, mixed, hard)
            else:
                votes = votes_for(message)
        rows.append((message, template, campaign, partition, votes))

    later_groups = {campaign for _, _, campaign, partition, _ in rows if partition}
    correlation_rows = [votes for _, _, campaign, partition, votes in rows
                        if partition == 0 and campaign not in later_groups and campaign not in reserved]
    families, correlated = correlation(correlation_rows, declared, min_overlap=0.9 if debias else 0.8)
    overlaps = Counter()
    if debias:
        for votes in correlation_rows:
            for left, right in combinations(sorted(votes), 2):
                outcome = "agreement" if votes[left] == votes[right] else "disagreement"
                overlaps[f"{left}|{right}|{outcome}"] += 1
    decisions, recurrence = {}, defaultdict(Counter)
    for message, template, _, partition, votes in rows:
        by_category = defaultdict(set)
        for name, category in votes.items():
            by_category[category].add(families[declared[name], category])
        categories = set(by_category)
        guard = message.rule_prediction or {}
        protected = bool(guard.get("protection")) or guard.get("category") in {
            *PROTECTED, "POSSIBLE_AUTHENTICATION", "MIXED_SERVICE_PROMOTION"
        }
        status = "ambiguous"
        label = None
        contextual_guard, mixed, hard = evidence.get(message.id, (False, False, []))
        protected |= contextual_guard
        supported = {category for category in categories if len(by_category[category]) >= 2}
        if debias:
            supported = {category for category in supported if
                         category == "PERSONAL" or any(name.endswith("_layout") and value == category
                                                        for name, value in votes.items())}
        if debias and len(supported & PROTECTED) == 1 and not ((supported - {PROMOTION}) - PROTECTED):
            candidate = next(iter(supported & PROTECTED))
            if not ((categories - {PROMOTION, candidate}) & PROTECTED):
                if candidate == "SERVICE" and mixed:
                    categories, supported = {"MIXED_SERVICE_PROMOTION"}, {"MIXED_SERVICE_PROMOTION"}
                elif PROMOTION not in supported or candidate in {"AUTHENTICATION", "FINANCIAL", "ACCOUNT_SECURITY"}:
                    categories, supported = {candidate}, {candidate}
        if message.excluded or not message.text:
            status = "excluded"
        elif message.label is not None:
            status = "human_override" if message.label["target"] is not None else "human_unresolved"
        elif len(categories) > 1 or (PROMOTION in categories and protected):
            status = "conflict"
        elif len(categories) == 1:
            category = next(iter(categories))
            if category in supported:
                status = "accepted"
                label = {"source": "weak_supervision", "category": category, "target": category == PROMOTION}
                recurrence[partition, template][category] += 1
        decisions[message.id] = {"status": status, "votes": votes, "weak_label": label}
        if debias:
            decisions[message.id].update(hard_negative_cues=hard, context_protected=contextual_guard)

    for message, template, _, partition, _ in rows:
        decision = decisions[message.id]
        label = decision["weak_label"]
        if label is None:
            continue
        repeated = recurrence[partition, template]
        if len(repeated) > 1:
            decision.update(status="template_conflict", weak_label=None)
        else:
            decision["template_confirmations"] = repeated[label["category"]] - 1
    status_counts = Counter(row["status"] for row in decisions.values())
    votes = Counter(name for row in decisions.values() for name in row["votes"])
    eligible = sum(status_counts[status] for status in ("accepted", "ambiguous", "conflict", "template_conflict"))
    return decisions, {
        "statuses": status_counts, "eligible_for_weak_labeling": eligible,
        "accepted_coverage": status_counts["accepted"] / eligible if eligible else None,
        "accepted_by_category": Counter(row["weak_label"]["category"] for row in decisions.values() if row["weak_label"]),
        "declared_function_families": declared, "correlations": correlated,
        "function_counts": {name: {"votes": votes[name], "abstentions": eligible - votes[name]} for name in declared},
        "training_function_pair_outcomes": overlaps,
        "accepted_with_recurrence": sum(row.get("template_confirmations", 0) > 0 for row in decisions.values()),
    }
