import re


def pattern(source):
    return re.compile(r"(?<!\w)(?:" + source + r")(?!\w)")


AUTH = pattern(r"کد (?:ورود|تایید|احراز هویت|فعال سازی|شما)|رمز (?:پویا|ورود|موقت)|verify your account|verification code|login code|sign.in code|otp|passcode")
COMMERCIAL_CODE = pattern(r"کد (?:تخفیف|هدیه|دعوت|معرفی)|(?:gift|discount|coupon|promo|referral) code")
OFFER = pattern(r"تخفیف|حراج|فروش ویژه|جشنواره|هدیه|اعتبار خرید|پیشنهاد ویژه|cashback|discount|sale|gift|coupon|special offer")
INCENTIVE = pattern(r"با (?:هر )?خرید|خرید بالای|تا پایان|فقط امروز|فرصت محدود|جایزه بگیرید|رایگان|با کد|برای خرید|with purchase|orders? over|today only|limited time|until midnight|free shipping|cashback on")
ACTION = pattern(r"همین حالا|فرصت خرید|خرید کنید|بخرید|سفارش دهید|خرید از|کد را وارد کنید|استفاده کنید|به فروشگاه|buy now|shop now|claim|redeem|use code|order now|sign up now|open an account")
BANK = pattern(r"واریز|برداشت|موجودی|مانده|تراکنش|کیف پول|انتقال وجه|account balance|wallet balance|available balance|debited|credited|deposit|withdrawal|transaction")
BANK_FIELD = pattern(r"مبلغ|حساب|کارت|موجودی|مانده|برداشت|واریز|کیف پول|ریال|تومان|amount|balance|account|card|wallet|debited|credited|irr")
BANK_EVENT = pattern(r"(?:واریز|برداشت|کسر|پرداخت|منتقل|ثبت) (?:شد|گردید)|واریز وجه|برداشت وجه|موجودی (?:حساب|کافی نیست|کیف پول)|مانده (?:حساب|کارت|کیف پول)|اعتبار کافی نیست|insufficient (?:funds|balance)|debited|credited|payment (?:failed|received|confirmed)|available balance")
SECURITY = pattern(r"ورود (?:جدید|مشکوک|ناموفق)|تلاش برای ورود|فعالیت مشکوک|دسترسی غیر مجاز|رمز (?:شما )?(?:تغییر کرد|تغییر یافت)|(?:تغییر|بازنشانی) رمز .*?(?:شد|گردید)|new login|suspicious activity|unauthorized access|login attempt|password (?:was |has been )?(?:changed|reset)")
SECURITY_DETAIL = pattern(r"حساب شما|اکانت شما|دستگاه|مرورگر|مکان|ای پی|این شما نبودید|your account|your password|device|browser|location|ip address|wasn.t you")
SERVICE = pattern(r"سفارش(?:تان| شما)?|مرسوله|رهگیری|پیگیری|قبض|فاکتور|تیکت|اشتراک|بسته (?:اینترنت|شما)|بسته تان|اینترنت|سرویس|دامنه|هاست|میزبانی|order|shipment|parcel|tracking|invoice|ticket|subscription|bundle|package|domain|hosting|service")
COMPLETED = pattern(r"ثبت (?:شد|گردید|شده)|تایید (?:شد|گردید)|ارسال (?:شد|گردید|شده)|تحویل (?:شد|داده شد)|فعال (?:شد|گردید|شده)|تمدید (?:شد|گردید|شده)|خریداری (?:شد|شده)|در مسیر|در حال ارسال|اماده (?:ارسال|تحویل)|منقضی (?:شد|می شود)|به پایان (?:رسید|می رسد)|حجم باقی مانده|سررسید|registered|placed|confirmed|shipped|dispatched|delivered|out for delivery|activated|renewed|expired|expires|due date|ready for delivery|in transit")
SERVICE_DETAIL = pattern(r"سفارش شما|کد (?:رهگیری|پیگیری)|شناسه (?:سفارش|قبض)|وضعیت ارسال|پاسخ تیکت|بسته شما|بسته اینترنت|تمدید (?:بسته|دامنه)|حجم (?:باقی|مانده)|تاریخ انقضا|your (?:order|package|subscription|bundle|ticket|domain|service)|tracking (?:code|number)|order (?:number|id)|mobile data|mobile package")
SERVICE_INTERRUPTION = pattern(r"(?:سرویس|خدمات|دسترسی|اینترنت|اشتراک) .*?(?:قطع|تعلیق|غیرفعال)|(?:service|subscription|access) (?:was |has been )?(?:suspended|interrupted|disconnected)")
PERSONAL = pattern(r"حالت چطوره|خوبی|چه خبر|کجایی|میای|زنگ بزن|دلم تنگ|how are you|are you coming|call me|miss you|see you")
PERSONAL_TURN = pattern(r"سلام|فردا|امشب|خونه|دوست دارم|میام|میبینمت|hello|hey|tomorrow|tonight|home|love you")
SLOT = pattern(r"zz(?:num|financeid|code|ip)zz")
FOOTER = "zzunsubscribe11zz"
PROTECTION = {"AUTHENTICATION", "POSSIBLE_AUTHENTICATION", "FINANCIAL",
              "ACCOUNT_SECURITY", "SERVICE", "MIXED_SERVICE_PROMOTION"}

CONTEXT_FAMILIES = {
    "desktop_context": "desktop_rules", "commercial_language": "intent", "protected_language": "intent",
    "conversation": "intent", "offer_layout": "structure", "authentication_layout": "structure",
    "banking_layout": "structure", "security_layout": "structure", "service_layout": "structure",
    "personal_turn": "structure",
}


def context_votes(message):
    text = message.text
    tokens = set(text.split())
    rule = message.rule_prediction or {}
    desktop = rule.get("category")
    footer = FOOTER in tokens
    link = "zzurlzz" in tokens
    slots = SLOT.findall(text)
    auth = bool(AUTH.search(text))
    commercial_code = bool(COMMERCIAL_CODE.search(text))
    bank = bool(BANK.search(text) and BANK_EVENT.search(text))
    security = bool(SECURITY.search(text))
    service = bool(SERVICE.search(text) and (COMPLETED.search(text) or SERVICE_INTERRUPTION.search(text)))
    offer = bool((OFFER.search(text) or commercial_code) and (ACTION.search(text) or INCENTIVE.search(text)))
    votes = {}
    if desktop in PROTECTION - {"POSSIBLE_AUTHENTICATION", "MIXED_SERVICE_PROMOTION"}:
        votes["desktop_context"] = desktop
    elif desktop == "PROMOTION" or (rule.get("offer") and offer):
        votes["desktop_context"] = "PROMOTION"
    if OFFER.search(text) or commercial_code:
        votes["commercial_language"] = "PROMOTION"
    if (offer and (link or INCENTIVE.search(text))) or (commercial_code and ACTION.search(text)):
        votes["offer_layout"] = "PROMOTION"

    protected = []
    if auth and not commercial_code:
        protected.append("AUTHENTICATION")
        if "zzcodezz" in tokens or (slots and (len(tokens) <= 10 or text.startswith("<#>"))):
            votes["authentication_layout"] = "AUTHENTICATION"
    if bank:
        protected.append("FINANCIAL")
        if len(set(BANK_FIELD.findall(text))) >= 2 and (slots or SERVICE_INTERRUPTION.search(text) or
                                                          "کافی نیست" in text or "insufficient" in text):
            votes["banking_layout"] = "FINANCIAL"
    if security:
        protected.append("ACCOUNT_SECURITY")
        if SECURITY_DETAIL.search(text) or slots or link:
            votes["security_layout"] = "ACCOUNT_SECURITY"
    if service:
        protected.append("SERVICE")
        if SERVICE_DETAIL.search(text) or slots or SERVICE_INTERRUPTION.search(text):
            votes["service_layout"] = "SERVICE"
    if len(protected) == 1:
        votes["protected_language"] = protected[0]
    guard = bool(rule.get("protection")) or desktop in PROTECTION or bool(protected)
    if PERSONAL.search(text) and not guard and not (votes or link or slots or footer):
        votes["conversation"] = "PERSONAL"
        if "?" in text or "؟" in text or PERSONAL_TURN.search(text):
            votes["personal_turn"] = "PERSONAL"

    semantics = message.semantics
    if semantics is not None:
        facts = set(semantics["facts"])
        strong = set(semantics["strong"])
        protected_layout = {"AUTHENTICATION": "authentication_layout", "FINANCIAL": "banking_layout",
                            "ACCOUNT_SECURITY": "security_layout", "SERVICE": "service_layout"}
        if len(strong) == 1:
            category = next(iter(strong))
            votes[protected_layout[category]] = category
            if category in protected or desktop == category or (
                category == "FINANCIAL" and "balance_warning" in facts and BANK.search(text)
                and (SERVICE_INTERRUPTION.search(text) or len(set(BANK_FIELD.findall(text))) >= 2)
            ):
                votes["protected_language"] = category
        if "conditional_or_future" in facts or "negated_event" in facts:
            for category in ("FINANCIAL", "SERVICE"):
                if category not in strong:
                    votes.pop(protected_layout[category], None)
        if not semantics["explicit_offer"]:
            votes.pop("offer_layout", None)
        guard = guard or bool(strong) or semantics["uncertain_auth"] or semantics["mixed"]
        service = service or "SERVICE" in strong
        offer = semantics["explicit_offer"]

    layouts = {name for name in votes if name.endswith("_layout")}
    hard = []
    for active, reason in (
        (footer and (auth or desktop in {"AUTHENTICATION", "POSSIBLE_AUTHENTICATION"}), "otp_with_footer"),
        (bank and bool(OFFER.search(text)), "banking_with_commercial_terms"),
        (service and link, "transaction_with_link"), (security and link, "security_with_link"),
        (service and bool(OFFER.search(text)), "transaction_with_discount_or_offer"),
        (service and offer, "completed_service_with_offer"),
        (auth and len(tokens) <= 10, "short_authentication"),
        (bank and bool(SERVICE_INTERRUPTION.search(text) or "کافی نیست" in text or "insufficient" in text), "balance_or_interruption_warning"),
    ):
        if active:
            hard.append(reason)
    if semantics is not None:
        if "commercial_code" in facts and desktop == "POSSIBLE_AUTHENTICATION":
            hard.append("commercial_code_with_authentication_rule")
        if "tracking_identifier" in facts and desktop == "POSSIBLE_AUTHENTICATION":
            hard.append("tracking_with_authentication_rule")
        if "ussd_command" in facts:
            hard.append("ussd_command")
        if "short_numeric_authentication_candidate" in facts:
            hard.append("bare_numeric_authentication_candidate")
        if footer and ("confirmed_financial_event" in facts or "completed_service_event" in facts):
            hard.append("completed_transaction_with_footer")
        return votes, guard, semantics["mixed"] and "service_layout" in layouts, hard
    return votes, guard, service and "service_layout" in layouts and offer, hard
