package org.persiansms.app.sms.classification

import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern

internal object PalinText {
    private const val WORD = "[\\p{L}\\p{N}_]"
    private const val SPACE = "[\\p{Z}\\s\\x{001c}-\\x{001f}\\x{0085}]"
    private const val BOUNDARY = "(?:(?<!$WORD)(?=$WORD)|(?<=$WORD)(?!$WORD))"
    private const val NAME = "[آ-ی][آ-ی‌]{1,23}"

    val words = Regex(WORD + "+")
    private val charWhitespace = Regex(SPACE + "{2,}")
    private val trimWhitespace = Regex("^$SPACE+|$SPACE+\\z")
    private val controls = Regex("[\\p{Cf}\\p{Cc}&&[^\\n\\t‌]]")
    private val horizontal = Regex("[ \\t]+")
    private val transferSpace = Regex("(?!\\n)$SPACE(?:(?!\\n)$SPACE)*")
    private val variants = Regex("[‌‐–]")
    private val elongation = Regex("([آ-ی])\\1{2,}")
    private val joinedNumber = expression("\\d{2,}")
    private val privateToken = expression("(?=[a-z0-9_-]*[a-z])(?=[a-z0-9_-]*\\d)[a-z0-9_-]{4,}", true)
    private val privateField = expression(
        "(?<!\\w)(نام و نام خانوادگی|نام خانوادگی|نام بیمار|نام پزشک|نام و نام‌خانوادگی|" +
            "صاحب حساب|گیرنده|پرداخت کننده|صاحبان حساب مقصد|نشانی محل سکونت|آدرس منزل|" +
            "شماره پرونده پزشکی|شناسه بیمار)\\s*[:：=][ \\t]*[^\\n؛]+", true,
    )
    private val greetings = expression("(^|[.!؟،؛]\\s*)(سلام)[ \\t]+([^\\n،؛.!؟:]{2,62})(?=$|[\\n،؛.!؟:])")
    private val title = expression("(?<!\\w)(آقای|اقای|خانم|سرکار خانم|جناب آقای)[ \\t]+($NAME(?:[ \\t]+$NAME){0,2})")
    private val honorific = expression("^($NAME(?:[ \\t]+$NAME){0,3})[ \\t]+(جان|عزیز|گرامی|محترم)\\b")
    private val salutation = expression("\\s+(?:جان|عزیز|گرامی|محترم)$")
    private val nameWord = Regex(NAME)
    private val nameSeparator = Regex(SPACE + "+")
    private val common = ("ثبت نام باز است الان خرید فروش پیشنهاد مشتری کاربر همکار گرامی عزیز صبح شب به خیر وقت حال خوش " +
        "شما خوبی حالت متشکرم تماس پیام خدمات بسته اعتبار پرداخت لطفا لطفاً بفروش نصب شروع تنها در و امروز کسی رسیدم چطوری " +
        "خریداری شد ثبت دریافت مشتریان عزیزان ما سلام سینمای آنلاین").split(" ").toSet()
    private val termMap = mapOf(
        "cash back" to "بازگشت وجه", "cashback" to "بازگشت وجه", "installment" to "قسط",
        "early bird" to "ثبت نام زودهنگام", "discount" to "تخفیف", "coupon" to "کوپن", "voucher" to "کوپن",
        "promo" to "پیشنهاد", "offer" to "پیشنهاد", "sale" to "فروش", "order" to "سفارش",
        "checkout" to "پرداخت", "payment" to "پرداخت", "receipt" to "رسید", "invoice" to "صورتحساب",
        "bonus" to "پاداش", "credit" to "اعتبار", "loan" to "وام", "deal" to "پیشنهاد", "bundle" to "بسته",
        "code" to "کد", "login" to "ورود", "otp" to "رمز یکبارمصرف", "support" to "پشتیبانی", "ticket" to "تیکت",
        "trial" to "آزمایشی", "renew" to "تمدید", "plan" to "طرح", "free" to "رایگان",
    )
    private val terms = expression("(?<!\\w)(?:${termMap.keys.sortedByDescending { it.length }.joinToString("|")})(?!\\w)", true)
    private val masks = listOf(
        """(?:https?://|www\.)[^\s<>]+|(?<![@\w])(?:[a-z0-9-]+\.)+[a-z]{2,18}(?:/[^\s<>]*)?""" to " URL ",
        """[\w.+-]+@[\w.-]+\.[a-z]{2,18}""" to " EMAIL ",
        """\bIR[\d -]{24,35}\b""" to " IBAN ",
        """(?<!\d)(?:\d{4}[ -]?){4}(?!\d)""" to " CARD_NUMBER ",
        """(?:\+98|0098|0)?9\d{9}\b|(?<!\d)0\d{8,10}\b""" to " PHONE_NUMBER ",
        """(کد (?:ملی|ورود|تایید|تأیید|پیگیری|رهگیری|تخفیف)|رمز(?: یک ?بار ?مصرف| پویا| عبور)?|شماره (?:حساب|سفارش)|شناسه (?:پرداخت|سفارش))\s*[:=،]?\s*(?:شما\s*[:=،]?\s*)?([a-z0-9_-]{3,30})""" to "$1 PRIVATE_CODE ",
        """(?<!\d)\d{2,4}[-/.]\d{1,2}[-/.]\d{1,4}(?!\d)""" to " DATE ",
        """(?<!\d)\d{1,2}:\d{2}(?::\d{2})?""" to " TIME ",
        """\b\d[\d.,،٬ ]{0,26}\s*(?:هزار |میلیون |میلیارد )?(ریال|تومان|تومن)\b""" to " AMOUNT $1 ",
        """(?<!\d)\d{1,3}\s*(?:درصد|[%٪])""" to " PERCENT ",
        """(?:^|\n)(آدرس|ادرس|نشانی|نام و نام خانوادگی|نام بیمار|صاحب حساب|گیرنده)\s*[:：=].*""" to "\n$1 PRIVATE_FIELD ",
        """^(?:خانم|آقای|اقای|جناب آقای|سرکار خانم)\s+[^\n،:!]{2,72}(?=[\n،:!]|$)""" to " PERSON_NAME ",
        """^(?!کاربر|مشتری|مشترک|هموطن|شهروند|عضو|همکار|سلام)[\w‌]+(?: [\w‌]+){0,4}\s+(?=عزیز|گرامی|جان|محترم)""" to "PERSON_NAME ",
        """\b(?=[a-z0-9_-]*\d)(?=[a-z0-9_-]*[a-z])[a-z0-9_-]{5,}\b""" to " PRIVATE_CODE ",
        """(?<!\w)\d[\d.,،٬-]*(?!\w)""" to " NUMBER ",
    ).map { (pattern, replacement) -> expression(pattern, true) to replacement }

    private fun expression(source: String, ignoreCase: Boolean = false): Regex {
        val translated = source
            .replace("[^\\s<>]", "[^\\p{Z}\\t-\\r \\x{001c}-\\x{001f}\\x{0085}<>]")
            .replace("[@\\w]", "[@\\p{L}\\p{N}_]")
            .replace("[\\w", "[\\p{L}\\p{N}_")
            .replace("\\w", WORD)
            .replace("\\d", "\\p{Nd}")
            .replace("\\b", BOUNDARY)
            .replace("\\s", "[\\p{Z}\\t-\\r \\x{001c}-\\x{001f}\\x{0085}]")
        val flags = Pattern.MULTILINE or Pattern.UNIX_LINES or
            (if (ignoreCase) Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE else 0)
        return Pattern.compile(translated, flags).toRegex()
    }

    private fun canonical(input: String): String = controls.replace(buildString(input.length) {
        for (c in Normalizer.normalize(input, Normalizer.Form.NFKC)) append(when (c) {
            in '۰'..'۹' -> '0' + (c - '۰')
            in '٠'..'٩' -> '0' + (c - '٠')
            'ي' -> 'ی'
            'ك' -> 'ک'
            'ـ' -> ' '
            else -> c
        })
    }, "")

    private fun nameLike(input: String): Boolean {
        val parts = input.split(nameSeparator)
        return parts.size in 1..3 && parts.all { it !in common && nameWord.matches(it) }
    }

    fun normalize(input: String): String {
        var text = privateField.replace(canonical(input), "$1: PRIVATE_FIELD ")
        text = greetings.replace(text) { match ->
            val (prefix, hello, name) = match.destructured
            if (nameLike(trimWhitespace.replace(salutation.replace(name, ""), ""))) "$prefix$hello PERSON_NAME" else match.value
        }
        text = title.replace(text) { match ->
            val (prefix, name) = match.destructured
            if (nameLike(name)) "$prefix PERSON_NAME" else match.value
        }
        text = honorific.replace(text) { match -> if (nameLike(match.groupValues[1])) "PERSON_NAME" else match.value }
        text = canonical(text)
        for ((pattern, replacement) in masks) text = pattern.replace(text, replacement)
        text = trimWhitespace.replace(horizontal.replace(text, " "), "")
        text = privateToken.replace(text, " PRIVATE_CODE ")
        text = trimWhitespace.replace(horizontal.replace(joinedNumber.replace(text, " NUMBER "), " "), "")
        text = terms.replace(variants.replace(text, " ")) { match ->
            termMap.getValue(match.value.lowercase(Locale.ROOT))
        }
        return transferSpace.replace(elongation.replace(text, "$1"), " ")
    }

    fun characters(lowered: String): String = charWhitespace.replace(lowered, " ")
}
