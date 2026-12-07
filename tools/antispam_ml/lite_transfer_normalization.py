import re

from lite_v2_review import sanitize_v2_continuation

V2_TRANSFER = "v2-transfer"
TERMS = {
    "cash back": "بازگشت وجه", "cashback": "بازگشت وجه", "installment": "قسط",
    "early bird": "ثبت نام زودهنگام", "discount": "تخفیف", "coupon": "کوپن",
    "voucher": "کوپن", "promo": "پیشنهاد", "offer": "پیشنهاد", "sale": "فروش",
    "order": "سفارش", "checkout": "پرداخت", "payment": "پرداخت", "receipt": "رسید",
    "invoice": "صورتحساب", "bonus": "پاداش", "credit": "اعتبار", "loan": "وام",
    "deal": "پیشنهاد", "bundle": "بسته", "code": "کد", "login": "ورود",
    "otp": "رمز یکبارمصرف", "support": "پشتیبانی", "ticket": "تیکت",
    "trial": "آزمایشی", "renew": "تمدید", "plan": "طرح", "free": "رایگان",
}
WORD = re.compile(r"(?<!\w)(?:" + "|".join(re.escape(s) for s in sorted(TERMS, key=len, reverse=True))
                  + r")(?!\w)", re.IGNORECASE)
VARIANTS = str.maketrans({"‌": " ", "‐": " ", "–": " ", "ـ": "", "ك": "ک", "ي": "ی"})
ELONGATION = re.compile(r"([آ-ی])\1{2,}")
SPACE = re.compile(r"[^\S\n]+")


def normalize_transfer(body):
    cleaned = sanitize_v2_continuation(body).translate(VARIANTS)
    cleaned = WORD.sub(lambda match: TERMS[match.group().lower()], cleaned)
    cleaned = ELONGATION.sub(r"\1", cleaned)
    return SPACE.sub(" ", cleaned)
