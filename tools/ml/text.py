import re
import unicodedata
from urllib.parse import urlsplit


NORMALIZATION_VERSION = 2
FOOTER_SENTINEL = "\ue000"
FOLDS = str.maketrans({
    "ي": "ی", "ى": "ی", "ك": "ک", "ة": "ه", "ۀ": "ه",
    "أ": "ا", "إ": "ا", "ٱ": "ا", "ـ": None, "\u200c": " ",
})
EMAIL = re.compile(r"[\w.+%-]+@[\w-]+(?:\.[\w-]+)+")
URL = re.compile(
    r"(?<![\w@])(?:[a-z][a-z0-9+.-]*://[^\s<>\"']+|"
    r"www\.[^\s<>\"']+|(?:localhost|[0-9]{1,3}(?:\.[0-9]{1,3}){3})(?::[0-9]+)?[/?#][^\s<>\"']*|"
    r"(?:[\w](?:[\w-]*[\w])?\.)+(?:[a-z]{2,63}|[\u0600-\u06ff]{2,})(?![\w-])"
    r"(?::[0-9]+)?(?:[/?#][^\s<>\"']*)?)"
)
WEB = re.compile(r"(?P<email>" + EMAIL.pattern + r")|(?P<url>" + URL.pattern + r")")
IP = re.compile(r"(?<![\w:])(?:[0-9]{1,3}(?:\.[0-9]{1,3}){3}|[a-f0-9]*:[a-f0-9:]*:[a-f0-9:]+)(?![\w:])")
HANDLE = re.compile(r"(?<!\w)@[\w.]+")
UUID = re.compile(r"\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\b")
FINANCIAL_ID = re.compile(
    r"(?<!\w)[a-z]{2}[0-9]{2}(?:[ -]?[a-z0-9]{2,4}){3,8}(?!\w)|"
    r"(?P<label>شماره\s+(?:کارت|حساب|شبا)|کارت|حساب|شبا|پایا|iban|account(?: number)?|card(?: number)?|"
    r"tracking(?: number| id)?|reference(?: number| id)?|شماره\s+پیگیری|کد\s+ملی)"
    r"\s*[:#=-]?\s*(?:"
    r"\*{2,}[0-9]{2,}|[0-9][0-9* -]{3,}[0-9*]|"
    r"(?=[a-z0-9-]*[0-9])[a-z0-9-]{4,40})(?!\w)"
)
PHONE = re.compile(
    r"(?<![0-9])(?:\+?[0-9]{1,3}[ -]?)?(?:\([0-9]{2,4}\)[ -]?)?"
    r"[0-9]{2,4}(?:[ -]?[0-9]{2,4}){2,3}(?![0-9])"
)
OTP_CONTEXT = re.compile(
    r"(?:رمز(?:\s+(?:عبور|ورود|التحقق|التاکید|الامان|الدخول))?|"
    r"کد\s*(?:تاییدیه|تایید|فعال\s*سازی|ورود|احراز|اعتبارسنجی)|"
    r"تایید\s*هویت|یک\s*بار\s*مصرف|\botp\b|\bpasscode\b|\bpin\b|"
    r"\b(?:verification|security|login|authentication|one[ -]time)\s+(?:code|password)\b)"
)
OTP_VALUE = re.compile(
    r"(?P<label>" + OTP_CONTEXT.pattern + r"(?:\s+(?:شما|your))?)"
    r"(?:\s*[:=]\s*|\s+(?:is|است)\s*[:=]?\s+|\s+(?=[a-z0-9/-]*[0-9]))"
    r"[^\W_]{3,24}(?:[-/][^\W_]{1,12})*(?!\w)"
)
TOKEN = re.compile(r"(?<!\w)[a-z0-9]+(?:[-/][a-z0-9]+)*(?!\w)")
NUMBER = re.compile(r"[0-9]+(?:[.,٬٫:/-][0-9]+)*")
PRIVATE_FIELD = re.compile(
    r"(?P<label>\b(?:full name|name|street address|address)\b|نام\s*(?:و\s*نام\s*خانوادگی|خانوادگی)?|نشانی|ادرس)"
    r"\s*[:=]\s*[^\n،,;؛.!?؟]+"
)
GREETING_NAME = re.compile(
    r"(?m)^(?P<label>(?:dear|hello|hi|سلام|درود|جناب\s+اقای|سرکار\s+خانم)\s+)"
    r"[^\n،,;؛:!?؟]{1,60}(?=[،,:;\n]|$)"
)


def normalize(value):
    value = unicodedata.normalize("NFKC", value).lower().translate(FOLDS)
    result = []
    for char in value:
        category = unicodedata.category(char)
        if char in "\r\n\v\f\u0085\u2028\u2029":
            result.append("\n")
        elif char.isspace():
            result.append(" ")
        elif category not in {"Mn", "Me", "Cf", "Cc", "Cs"}:
            result.append(str(unicodedata.decimal(char)) if char.isdecimal() else char)
    return "".join(result)


def sender_key(address):
    address = " ".join(normalize(address).split())
    if re.fullmatch(r"\+?[0-9 ().-]+", address):
        digits = "".join(char for char in address if char.isdecimal())
        if re.fullmatch(r"(?:0098|98)9[0-9]{9}", digits):
            return "0" + digits[-10:]
        if re.fullmatch(r"9[0-9]{9}", digits):
            return "0" + digits
        return digits
    return address


def private_terms(lines):
    terms = {" ".join(normalize(line).split()) for line in lines} - {""}
    if not terms:
        return None
    alternatives = [r"[ \n]+".join(map(re.escape, term.split())) for term in sorted(terms, key=lambda v: (-len(v), v))]
    return re.compile(r"(?<!\w)(?:" + "|".join(alternatives) + r")(?!\w)")


def redact(body, terms, unsubscribe):
    body = normalize(body).replace(FOOTER_SENTINEL, " zzprivatezz ")
    campaigns = set()

    def remove_web_identifier(match):
        if match.lastgroup == "email":
            return " zzemailzz "
        value = match.group().rstrip(".,;،؛!?؟)]}")
        try:
            parts = urlsplit(value if "://" in value else "//" + value)
            host = (parts.hostname or "").removeprefix("www.")
        except ValueError:
            host = ""
        if "." in host and not IP.fullmatch(host):
            campaigns.add(host)
        return " zzurlzz " + match.group()[len(value):]

    body = WEB.sub(remove_web_identifier, body)
    body = IP.sub(" zzipzz ", body)
    body = HANDLE.sub(" zzhandlezz ", body)
    body = UUID.sub(" zzprivatezz ", body)
    if terms:
        body = terms.sub(" zzprivatezz ", body)
    body = PRIVATE_FIELD.sub(r"\g<label>: zzprivatezz ", body)
    body = GREETING_NAME.sub(r"\g<label>zzprivatezz", body)
    body = unsubscribe.sub(f" {FOOTER_SENTINEL} ", body)

    def redact_line(line):
        line = FINANCIAL_ID.sub(r"\g<label> zzfinanceidzz ", line)
        if OTP_CONTEXT.search(line):
            def otp_token(match):
                value = match.group()
                if 3 <= len(value) <= 24 and any(char.isdecimal() for char in value):
                    return " zzcodezz "
                return value

            line = TOKEN.sub(otp_token, OTP_VALUE.sub(r"\g<label> zzcodezz ", line))
        if re.fullmatch(r"\s*[a-z0-9+/=-]{4,20}\s*", line) and any(char.isdecimal() for char in line):
            return "zzcodezz"
        line = PHONE.sub(
            lambda match: " zzphonezz " if 8 <= sum(c.isdecimal() for c in match.group()) <= 15 else match.group(),
            line,
        )
        return NUMBER.sub(" zznumzz ", line)

    lines = [" ".join(redact_line(line).split()) for line in body.split("\n")]
    text = " zzlinezz ".join(line for line in lines if line)
    return text.replace(FOOTER_SENTINEL, "zzunsubscribe11zz"), campaigns


def words(text):
    return re.findall(r"[^\W_]+", text)


def without_unsubscribe(text):
    return re.sub(r"\s+", " ", re.sub(r"(?:\bzzlinezz\s+)?\bzzunsubscribe11zz\b", " ", text)).strip()


def template_text(text):
    return " ".join(
        "zzslotzz" if word.startswith("zz") and word.endswith("zz") and word != "zzunsubscribe11zz" else word
        for word in words(text) if word != "zzlinezz"
    ) or text
