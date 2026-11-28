import re

import context_labels as cues
from text import normalize, without_unsubscribe


CLAUSE = re.compile(r"\bzzlinezz\b|[.!?؟؛;]+")
CONDITIONAL = cues.pattern(r"اگر|در صورت|چنانچه|برای (?:خرید|فعال سازی|تمدید|ثبت نام)|جهت (?:خرید|فعال سازی|تمدید)|(?:خواهد|خواهید) شد|(?:if|unless|to activate|to renew|will be|can be|would be)")
NEGATED = cues.pattern(r"(?:ثبت|تایید|ارسال|تحویل|تمدید|فعال|انجام|واریز|برداشت) (?:نشد|نگردید|نشده)|انجام نمی شود|not (?:registered|shipped|renewed|activated|completed|transferred)|could not be|has not been")
IMPERATIVE = cues.pattern(r"(?:فعال|تمدید|ثبت نام|خرید) کنید|(?:activate|renew|register|sign up|buy) now")
TRANSFER = cues.pattern(r"واریز(?: وجه)? شد|برداشت شد|کسر شد|به حساب .*?واریز|از حساب .*?برداشت|انتقال وجه .*?انجام شد|(?:was |has been )?(?:debited|credited)|transfer (?:completed|confirmed)")
WARNING = cues.pattern(r"موجودی کافی نیست|اعتبار کافی نیست|مانده .*?کمتر|کیف پول .*?شارژ کنید|insufficient (?:funds|balance)|wallet balance .*?low|service .*?suspended")
TRACKING = cues.pattern(r"کد (?:رهگیری|پیگیری|مرسوله)|شناسه (?:پیگیری|سفارش)|tracking (?:id|number|code)|parcel (?:id|number)")
SECURITY_ACTION = cues.pattern(r"ورود .*?(?:انجام شد|شناسایی شد)|تلاش (?:ناموفق|مشکوک)|تغییر یافت|تغییر کرد|(?:detected|blocked|changed|reset|logged in)|این شما نبودید|wasn.t you")
USSD = re.compile(r"(?<!\w)\*[0-9]+(?:\*[0-9]+)*#")
BARE_CODE = re.compile(r"[0-9]{4,8}")


def raw_shapes(body):
    text = normalize(body)
    return bool(USSD.search(text)), bool(BARE_CODE.fullmatch(text.strip()))


def examine(text, shapes=(False, False)):
    ussd, bare_code = shapes
    facts = set()
    strong = set()
    offer_clauses = set()
    offer_subjects = set()
    sales_actions = set()
    completed_clauses = set()
    plain = without_unsubscribe(text)
    for index, clause in enumerate(filter(str.strip, CLAUSE.split(plain))):
        slots = bool(cues.SLOT.search(clause))
        future = bool(CONDITIONAL.search(clause))
        negative = bool(NEGATED.search(clause))
        invitation = bool(IMPERATIVE.search(clause))
        commercial_code = bool(cues.COMMERCIAL_CODE.search(clause))
        if future:
            facts.add("conditional_or_future")
        if negative:
            facts.add("negated_event")
        if commercial_code:
            facts.add("commercial_code")
        if TRACKING.search(clause):
            facts.add("tracking_identifier")
        if cues.OFFER.search(clause) or commercial_code:
            offer_subjects.add(index)
        if invitation or cues.ACTION.search(clause) or cues.INCENTIVE.search(clause):
            sales_actions.add(index)
        if index in offer_subjects and index in sales_actions:
            offer_clauses.add(index)
        if cues.AUTH.search(clause) and not commercial_code:
            facts.add("authentication_context")
            if "zzcodezz" in clause.split() or (clause.lstrip().startswith("<#>") and slots):
                strong.add("AUTHENTICATION")
        if not future and (TRANSFER.search(clause) or WARNING.search(clause)) and (slots or WARNING.search(clause)):
            if not negative or WARNING.search(clause):
                strong.add("FINANCIAL")
                facts.add("balance_warning" if WARNING.search(clause) else "confirmed_financial_event")
        if cues.SECURITY.search(clause) and not future and (
                SECURITY_ACTION.search(clause) or cues.SECURITY_DETAIL.search(clause) or slots or "zzurlzz" in clause.split()):
            strong.add("ACCOUNT_SECURITY")
            facts.add("security_event")
        if cues.SERVICE.search(clause) and not (future or negative) and (
                cues.COMPLETED.search(clause) or cues.SERVICE_INTERRUPTION.search(clause)):
            completed_clauses.add(index)
            facts.add("completed_service_event")
            if slots or cues.SERVICE_DETAIL.search(clause) or TRACKING.search(clause) or cues.SERVICE_INTERRUPTION.search(clause):
                strong.add("SERVICE")
        if TRACKING.search(clause) and (slots or "zzurlzz" in clause.split()) and not future:
            strong.add("SERVICE")
            completed_clauses.add(index)
    if ussd:
        facts.add("ussd_command")
    if bare_code:
        facts.add("short_numeric_authentication_candidate")
    if "zzurlzz" in plain.split():
        facts.add("link_placeholder")
    if not (strong or completed_clauses):
        offer_clauses.update(subject for subject in offer_subjects if
                             any(abs(subject - action) == 1 for action in sales_actions))
    if offer_clauses:
        facts.add("commercial_offer")
    mixed = bool(completed_clauses and offer_clauses)
    if mixed:
        facts.add("completed_service_with_offer")
    uncertain_auth = bare_code or ("authentication_context" in facts and "AUTHENTICATION" not in strong)
    if uncertain_auth:
        facts.add("unresolved_authentication")
    return {"facts": sorted(facts), "strong": sorted(strong), "explicit_offer": bool(offer_clauses),
            "mixed": mixed, "uncertain_auth": uncertain_auth}


def structural_text(text):
    text = without_unsubscribe(text)
    tokens = set(text.split())
    markers = (
        ("link", "zzurlzz" in tokens), ("numeric", bool(cues.SLOT.search(text))),
        ("lines", "zzlinezz" in tokens), ("conditional", bool(CONDITIONAL.search(text))),
        ("negation", bool(NEGATED.search(text))), ("question", "?" in text or "؟" in text),
        ("multipleclauses", sum(bool(clause.strip()) for clause in CLAUSE.split(text)) > 1),
    )
    return " ".join([text, *(f"zzstructure{name}zz" for name, active in markers if active)]).strip()
