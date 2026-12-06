import re
import unicodedata

from dataset import TRANSLATION, sanitize

NAME = r"[آ-ی][آ-ی‌]{1,23}"
PRIVATE_FIELD = re.compile(
    r"(?im)(?<!\w)(نام و نام خانوادگی|نام خانوادگی|نام بیمار|نام پزشک|نام و نام‌خانوادگی|"
    r"صاحب حساب|گیرنده|پرداخت کننده|صاحبان حساب مقصد|نشانی محل سکونت|آدرس منزل|"
    r"شماره پرونده پزشکی|شناسه بیمار)\s*[:：=][ \t]*[^\n؛]+"
)
GREETING = re.compile(r"(?m)(^|[.!؟،؛]\s*)(سلام)[ \t]+([^\n،؛.!؟:]{2,62})(?=$|[\n،؛.!؟:])")
PERSON_TITLE = re.compile(rf"(?<!\w)(آقای|اقای|خانم|سرکار خانم|جناب آقای)[ \t]+({NAME}(?:[ \t]+{NAME}){{0,2}})")
HONORIFIC = re.compile(rf"(?m)^({NAME}(?:[ \t]+{NAME}){{0,3}})[ \t]+(جان|عزیز|گرامی|محترم)\b")
COMMON = frozenset("ثبت نام باز است الان خرید فروش پیشنهاد مشتری کاربر همکار گرامی عزیز صبح شب به خیر وقت حال خوش شما خوبی حالت متشکرم تماس پیام خدمات بسته اعتبار پرداخت لطفا لطفاً بفروش نصب شروع تنها در و امروز کسی رسیدم چطوری خریداری شد ثبت دریافت مشتریان عزیزان ما سلام سینمای آنلاین".split())
JOINED_NUMBER = re.compile(r"\d{2,}")
TOKEN = re.compile(r"(?i)(?=[a-z0-9_-]*[a-z])(?=[a-z0-9_-]*\d)[a-z0-9_-]{4,}")


def name_like(text):
    parts = text.split()
    return (1 <= len(parts) <= 3 and all(re.fullmatch(NAME, word) and word not in COMMON for word in parts))


def sanitize_v2_continuation(body):
    text = unicodedata.normalize("NFKC", body).translate(TRANSLATION)
    text = "".join(c for c in text if unicodedata.category(c) not in {"Cf", "Cc"} or c in "\n\t‌")
    text = PRIVATE_FIELD.sub(r"\1: PRIVATE_FIELD ", text)

    def greeting(match):
        candidate = re.sub(r"\s+(?:جان|عزیز|گرامی|محترم)$", "", match[3]).strip()
        return f"{match[1]}{match[2]} PERSON_NAME" if name_like(candidate) else match[0]

    text = GREETING.sub(greeting, text)
    text = PERSON_TITLE.sub(lambda m: f"{m[1]} PERSON_NAME" if name_like(m[2]) else m[0], text)
    text = HONORIFIC.sub(lambda m: "PERSON_NAME" if name_like(m[1]) else m[0], text)
    text = sanitize(text)
    text = TOKEN.sub(" PRIVATE_CODE ", text)
    return re.sub(r"[ \t]+", " ", JOINED_NUMBER.sub(" NUMBER ", text)).strip()


def patterns(**expressions):
    return {key: re.compile(value, re.I) for key, value in expressions.items()}


CUES = patterns(
    commercial=r"تخفیف|حراج|آفر|قرعه\s*کشی|جشنواره|فروش ویژه|پیشنهاد ویژه|پول برگرد|قیمت همکاری|ارسال رایگان|سود تضمینی|جایزه|تا پایان امشب|مهلت محدود|\boff\b",
    recruitment=r"استخدام|دعوت به همکاری|جذب نیرو|ارسال رزومه|حقوق و مزایا",
    product=r"بسته اینترنت|اشتراک|سیم\s*کارت|خرید|فروش|تور|رزرو|مشاوره|درمان|دوره|ثبت\s*نام|اقساط|قسط|وام|بلیت|سمینار|وبینار|اعتبار|خدمات|کالکشن|خودرو|ملک|تتر|طلا|پوشاک|کاشت مو|لیزر|کلینیک|مبلمان",
    action=r"(?:همین حالا|از دست نده|جا نمون|بخر(?:ید)?|بگیر(?:ید)?|بزن(?:ید)?|سفارش (?:دهید|بده)|ثبت\s*نام (?:کنید|کن)|تماس (?:بگیرید|بگیر)|(?:اطلاعات بیشتر|فعال\s*سازی|مشاهده) از طریق|نصب کنید|درخواست دهید|عدد\s+\d+\s+را\s+ارسال کنید|پیشنهاد همکاری)",
    conditional=r"(?:با خرید|به شرط|با اولین|اگر |برای دریافت|شانس (?:دریافت|برنده)|می\s*توانید|می\s*تونی|به ازای|در صورت خرید|برای ثبت درخواست|برای فعال\s*سازی)",
    public=r"شهروندان|هموطنان|عموم|مردم|گزارش عمومی|پویش|فراخوان|شهروند گرامی|همشهری گرامی|به اطلاع می\s*رساند|روابط عمومی",
    advisory=r"پیشگیری|توصیه|مشارکت|دعوت|مراسم|آگاه|کلاهبرداری|رعایت کنید|هشدار عمومی|اطلاع رسانی|بهداشت|آموزش عمومی|خبر فوری",
    completed=r"پرداخت (?:شد|گردید|گرديده|انجام شد|موفق)|واریز (?:شد|گردید|گرديده)|(?:با موفقیت )?(?:ثبت|فعال|تخصیص|تایید|تأیید|ارسال|تحویل|تمدید|تجویز|دریافت|کسر|اضافه|شارژ) (?:شد|شده است|گردید|گرديده|انجام شد)|(?:تراکنش|خرید) موفق|برداشت (?:انجام شد|شد)|(?:وضعیت|نتیجه) درخواست شما",
    actual_subject=r"مرسوله|سفارش|اشتراک|بسته اینترنت|اعتبار|حساب|بدهی|قسط|صورتحساب|درخواست|پرداخت|تراکنش|بیمه|نسخه|پرونده|نوبت|سرویس|تعمیر",
    receipt_label=r"شماره (?:پیگیری|رهگیری|سفارش|تراکنش|پرونده|درخواست|نسخه|بیمه)|کد (?:پیگیری|رهگیری|مرسوله)|شناسه (?:سفارش|پرداخت|تراکنش|قبض|پرونده)|سریال دستور\s*کار",
    money=r"\d[\d,٬. ]{1,}\s*(?:تومان|تومن|ریال)|\b(?:مبلغ|واریز|برداشت|مانده|موجودی)\s*[:：]\s*[\d,٬. ]{3,}",
    ledger=r"(?:واریز|برداشت|خرید|انتقال)\s*[:：]\s*[+-]?\s*[\d,٬. ]{3,}",
    balance=r"(?:مانده|موجودی|مانده حساب)\s*[:：]\s*[+-]?\s*[\d,٬. ]{3,}",
    bank_ref=r"(?:شماره|شناسه)\s*(?:حساب|کارت|شبا|تراکنش)|\bIR\d{24}\b",
    dated=r"(?<!\d)\d{1,4}[-/:]\d{1,2}(?:[-/:]\d{1,4})?(?!\d)",
    personalized=r"سفارش شما|حساب شما|مرسوله شما|درخواست شما|بسته شما|نسخه شما|شما ثبت|برای شما ثبت|بیمه.?نامه شما|به حساب|مشترک\s+\d{8,}",
    survey=r"ثبت نظر|نظرسنجی|به تجربه خود امتیاز|نظر خود را درباره",
    security=r"(?:ورود|دسترسی) جدید|تغییر (?:رمز|شماره موبایل)|مسدود شد|دستگاه جدید|تلاش ناموفق|حساب شما مشکوک",
    security_context=r"حساب شما|نشست شما|دستگاه شما|اگر (?:شما|این ورود)|IP\s*[:：]",
    credential=r"(?:رمز (?:پویا|ورود|یک\s*بار مصرف)|کد (?:ورود|تایید|تأیید|احراز|امنیتی))\s*[:：=،-]?\s*(?:شما\s*[:：]?)?\s*\d{4,9}\b",
    auth_context=r"محرمانه|به اشتراک نگذارید|در اختیار|اعتبار کد|زمان اعتبار|ورود به حساب|یک\s*بار مصرف|رمز پویا|\d+\s*(?:دقیقه|ثانیه)",
    voucher=r"کد تخفیف|کد هدیه|کوپن|کد خرید|کد جایزه",
    money_request=r"(?:به شماره حساب|به این شماره|به شبا|به کارت|به حساب زیر)[^\n]{0,80}(?:واریز کنید|ارسال کنید|واریز نمایید)|(?:واریز کنید|پرداخت کنید|واریز نمایید)[^\n]{0,60}(?:شماره حساب|شبا|به حساب زیر)",
    conversation=r"رسیدم|میام|می\s*رسم|دیدمت|باشه|زنگ بزن|اومدم|خبر بده|بیا|خداحافظ|خوبی|کنارتم|منتظرم",
    commercial_route=r"https?://|www\.|\b[a-z0-9-]+\.(?:ir|com|net|app|me|org)/?|(?<!\d)0\d{8,10}(?!\d)|لغو\s*[:：]?\s*11\b|\*[\d*]+#",
    compact_price=r"\d[\d,.٬]{1,}\s*(?:تومن|تومان|ت|ریال|درصد|٪|%)|\d{2,}\s*[-–]\s*\d{2,}",
)


def semantic_review(row, two_way):
    text = unicodedata.normalize("NFKC", row["body"]).translate(TRANSLATION).replace("‌", " ")
    clauses = [c.strip() for c in re.split(r"[\n؛؟!]+|(?<!\d)[.](?!\w)", text) if c.strip()]
    seen = {key: tuple((i, m.span()) for i,clause in enumerate(clauses) for m in cue.finditer(clause))
            for key,cue in CUES.items()}

    def has(key):
        return bool(seen[key])

    def linked(*keys):
        if not keys:
            return False
        return any(all(any(abs(i - j) <= 1 for j,_ in seen[k]) for k in keys[1:]) for i,_ in seen[keys[0]])

    acquisition = has("action") or has("conditional") or has("commercial_route")
    offer = (has("commercial") and has("product") and acquisition
             or has("recruitment") and (has("action") or has("commercial_route"))
             or linked("product", "compact_price") and (has("action") or has("commercial")))
    if has("credential") and has("auth_context") and not (has("voucher") or offer):
        return 0, "authentication", "credential_bound_to_authentication_context"
    anchored_receipt = has("receipt_label") and any(
        re.search(r"\d{3,}", clauses[min(i + 1, len(clauses) - 1)]) or re.search(r"\d{3,}", clauses[i])
        for i,_ in seen["receipt_label"]
    )
    confirmed_event = linked("completed", "actual_subject") and (anchored_receipt or has("personalized") and has("dated"))
    recorded_money = (has("ledger") and has("balance") and (has("dated") or anchored_receipt or has("bank_ref"))
                      or linked("completed", "money") and (has("bank_ref") or has("personalized"))
                      and (has("dated") or anchored_receipt or has("balance")))
    if (confirmed_event or recorded_money) and not has("money_request"):
        return 0, "posted_finance" if recorded_money else "completed_service", "completed_event_and_concrete_reference"
    if has("security") and has("security_context") and has("dated") and not offer:
        return 0, "personal_security", "personal_account_incident_and_timestamp"
    if has("survey") and has("personalized") and (anchored_receipt or has("dated")) and not offer:
        return 0, "received_service_feedback", "feedback_tied_to_specific_event"
    if offer:
        return 1, "acquisition_or_offer", "distinct_offer_subject_and_acquisition_evidence"
    if has("public") and has("advisory") and not has("personalized") and not has("security_context"):
        return 1, "public_broadcast", "public_audience_and_broadcast_intent"
    sender = row.get("address", row.get("sender")) or ""
    if ((row.get("thread_id"), sender[-10:]) in two_way and len(text) <= 320 and has("conversation")
            and not (has("commercial") or has("action") or has("commercial_route") or has("money_request"))):
        return 0, "reciprocal_conversation", "conversation_cue_and_reciprocal_thread"
    if has("ledger") or has("money_request") or has("security") or has("credential") or has("survey"):
        return None, "unresolved_service_lookalike", "event_or_identity_not_corroborated"
    if has("action") or has("product") or has("commercial"):
        return None, "unresolved_promotional_intent", "no_independent_offer_action_pair"
    return None, "unresolved_general", "insufficient_evidence"
