import collections
import hashlib
import re
import unicodedata
from pathlib import Path

from dataset import Message, TRANSLATION, group, identity, json_file, read_snapshot, sanitize, signature
from run_phase2 import PERSONAL_ADDRESS

NAME = r"[آ-ی][آ-ی\u200c]{1,23}"
PRIVATE_NAME = re.compile(
    rf"((?:نام(?: و نام خانوادگی)?|نام بیمار|نام پزشک|گیرنده|پرداخت کننده|صاحب حساب|بیمه شده|"
    rf"صاحب[ /]صاحبان حساب مقصد|متعلق به|به نام|پزشک معالج)\s*[:：=،]?\s*)"
    rf"(?:(?:آقای|خانم|دکتر|مهندس)\s+)?{NAME}(?:\s+{NAME}){{0,3}}"
)
TITLED_NAME = re.compile(rf"\b(?:آقای|آقاي|اقای|خانم|دکتر|مهندس)\s+{NAME}(?:[ \t]+{NAME}){{0,2}}")
GREETING_NAME = re.compile(rf"(?m)(^|[!،]\s*)(?:سلام\s+)?{NAME}(?:[ \t]+{NAME}){{0,3}}[ \t]+(?:جان|عزیز|گرامی|محترم)\b")
JOINED_NUMBER = re.compile(r"[0-9]{2,}")
PRIVATE_ALNUM = re.compile(r"(?i)(?=[a-z0-9_-]*[a-z])(?=[a-z0-9_-]*[0-9])[a-z0-9_-]{4,}")


def sanitize_v3(body):
    text = unicodedata.normalize("NFKC", body).translate(TRANSLATION)
    text = PRIVATE_NAME.sub(r"\1 PERSON_NAME ", text)
    text = TITLED_NAME.sub(" PERSON_NAME ", text)
    text = GREETING_NAME.sub(r"\1 PERSON_NAME ", text)
    text = sanitize(text)
    text = PRIVATE_ALNUM.sub(" PRIVATE_CODE ", text)
    return re.sub(r"[ \t]+", " ", JOINED_NUMBER.sub(" NUMBER ", text)).strip()


def file_hash(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read_checkpoint(checkpoint, cumulative, retained, snapshot):
    document = json_file(checkpoint)
    source_name = document.get("source_file")
    if not isinstance(source_name, str) or Path(source_name).name != source_name:
        raise ValueError("Invalid checkpoint source name")
    source = checkpoint.parent / source_name
    checksum = file_hash(source)
    if document.get("source_sha256") != checksum:
        raise ValueError("Checkpoint source checksum mismatch")
    primary = read_snapshot(source)
    incoming = {i for i, row in primary.items() if row.get("sms_type") == 1}
    ordered = document.get("reviewed")
    if (not isinstance(ordered, list) or len(ordered) != len(incoming)
            or document.get("reviewed_received") != len(incoming)):
        raise ValueError("Checkpoint does not cover its complete incoming source")
    statuses = {}
    for index, row in enumerate(ordered, 1):
        sms_id, status = row.get("sms_id"), row.get("review_status")
        if (type(sms_id) is not int or sms_id in statuses or sms_id not in incoming
                or row.get("review_index") != index or status not in {"recommended_spam", "not_recommended_spam"}
                or sms_id not in snapshot or identity(primary[sms_id]) != identity(snapshot[sms_id])):
            raise ValueError("Checkpoint record identity, ordering, or status could not be verified")
        statuses[sms_id] = status
    counts = collections.Counter(statuses.values())
    if any(document.get(status + "_count") != counts[status] for status in counts):
        raise ValueError("Checkpoint status totals differ from its verified records")

    def selection(path, expected, full):
        file = json_file(path)
        if file.get("source_file") != source_name or file.get("source_sha256") != checksum or file.get("selection") != expected:
            raise ValueError("Review selection provenance does not match checkpoint")
        rows = file.get("messages")
        if not isinstance(rows, list) or file.get("message_count") != len(rows):
            raise ValueError("Invalid message selection schema")
        found = set()
        for row in rows:
            sms_id = row.get("sms_id")
            if (sms_id in found or statuses.get(sms_id) != expected or row.get("review_status") != expected
                    or (not full and row.get("stage_14_user_policy_applied") is not True)
                    or identity(row) != identity(primary[sms_id])):
                raise ValueError("Selection contains a mismatched or duplicate record")
            found.add(sms_id)
        if full and len(found) != counts[expected]:
            raise ValueError("Cumulative spam selection does not cover the checkpoint positives")
        return found

    spam = selection(cumulative, "recommended_spam", True)
    ham = selection(retained, "not_recommended_spam", False)
    manifest = {"source_sha256": checksum, "verified_record_identities": len(statuses), "status_counts": dict(counts),
                "explicit_retained_rows": len(ham), "file_digests": {p.name: file_hash(p) for p in (checkpoint, cumulative, retained)}}
    return statuses, spam, ham, manifest


ACTUAL = r"(?:شد|گردید|گرديده|انجام شد|ثبت شد|پرداخت شد|دریافت شد|کسر شد|اضافه شد|تجویز شد|تحویل شد|موفق بود)"
OFFER = re.compile(r"تخفیف|جشنواره|حراج|قرعه.?کشی|فرصت محدود|پیشنهاد ویژه|خرید کنید|همین حالا|ارسال رایگان|فروش ویژه|قیمت همکاری")
ACTION = re.compile(r"سفارش دهید|خرید کنید|همین حالا|ثبت.?نام کنید|تماس بگیرید|فعال.?سازی کنید|دریافت کنید|ارسال کنید|لغو\s*[: ]?\s*(?:11|۱۱)")
AUTH = re.compile(r"(?:رمز(?: پویا| یک.?بار.?مصرف| ورود)|کد (?:ورود|تایید|تأیید|احراز|امنیتی|فعال.?سازی))[^\n]{0,40}\b[0-9]{4,9}\b")
AUTH_CONTEXT = re.compile(r"اعتبار (?:کد|رمز)|ورود به|در اختیار|محرمانه|منقضی|تایید هویت|به اشتراک نگذارید|ثانیه|دقیقه|یک.?بار|رمز پویا")
BANK_LABEL = re.compile(r"(?:موجودی|مانده|شماره حساب|کارت|شناسه تراکنش|شماره شبا|پرداخت)\s*[:：=]?\s*(?:[^\n]{0,13})[0-9]{3,}")
BANK_EVENT = re.compile(r"برداشت|واریز|انتقال وجه|خرید کارت|پرداخت (?:موفق|انجام)|بدهکار|بستانکار")
AMOUNT = re.compile(r"[0-9][0-9,٬. ]{1,}\s*(?:تومان|ریال)")
TRACKING = re.compile(r"(?:شماره|کد|شناسه|سریال)\s*(?:پیگیری|رهگیری|سفارش|بیمه.?نامه|تراکنش|نسخه|پرونده|دستورکار)[^\n]{0,15}[0-9]{3,}")
SUBJECT = re.compile(r"سفارش|مرسوله|پرداخت|نسخه|بسته اینترنت|اشتراک|صورت.?حساب|بیمه.?نامه|نوبت|پرونده|تراکنش")
RECIPROCAL = re.compile(r"سلام|مرسی|ممنون|رسیدم|میام|می[‌ ]رسم|دیدمت|باشه|زنگ بزن|اومدم|خبر بده|خداحافظ|خوبی")
BUSINESS = re.compile(r"اعتبار خرید|تخفیف|خرید|پرداخت|فعال.?سازی|هدیه|جایزه|لغو|فروش")
URL_OR_PHONE = re.compile(r"\b(?:URL|PHONE_NUMBER|EMAIL)\b")


def communication(rows):
    sent = collections.defaultdict(set)
    received = collections.defaultdict(set)
    for row in rows.values():
        kind, date, sender, _ = identity(row)
        if not isinstance(sender, str) or not PERSONAL_ADDRESS.fullmatch(sender):
            continue
        key = (row["thread_id"], sender[-10:])
        if kind == 2:
            sent[key].add(date // 86_400_000)
        elif kind == 1:
            received[key].add(date // 86_400_000)
    return {k for k in sent.keys() & received.keys() if len(sent[k]) >= 2 and len(received[k]) >= 2}


def content_evidence(row, clean, two_way):
    raw = unicodedata.normalize("NFKC", row["body"]).translate(TRANSLATION).replace("\u200c", " ")
    campaign = bool(OFFER.search(raw) and ACTION.search(raw))
    subject = SUBJECT.search(raw)
    recorded = re.search(ACTUAL, raw)
    dated = re.search(r"\b[0-9]{1,4}[-/:][0-9]{1,2}(?:[-/:][0-9]{1,4})?\b", raw)
    if AUTH.search(raw) and AUTH_CONTEXT.search(raw) and not campaign:
        return 0, "authentication"
    if BANK_EVENT.search(raw) and BANK_LABEL.search(raw) and (dated or AMOUNT.search(raw)) and not campaign:
        return 0, "recorded_financial"
    if subject and recorded and TRACKING.search(raw):
        return 0, "confirmed_service_with_offer" if campaign else "confirmed_service"
    if subject and recorded and dated and re.search(r"شماره|اعتبار تا|سررسید|باقی.?مانده", raw) and not campaign:
        return 0, "dated_service"
    if campaign and (URL_OR_PHONE.search(clean) or BUSINESS.search(raw)):
        return 1, "explicit_commercial_campaign"
    if ((row["thread_id"], row["address"][-10:]) in two_way and len(raw) <= 320
            and RECIPROCAL.search(raw) and not BUSINESS.search(raw) and not URL_OR_PHONE.search(clean)):
        return 0, "reciprocal_conversation"
    return None, "uncertain"


def families(messages):
    legacy = [Message(m.original, sanitize(m.original)) for m in messages]
    group(legacy)
    group(messages)
    parent = list(range(len(messages)))

    def root(i):
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    for i, (old, new) in enumerate(zip(legacy, messages, strict=True)):
        parent[root(old.family)] = root(i)
        parent[root(new.family)] = root(i)
    for i, message in enumerate(messages):
        message.family = root(i)
