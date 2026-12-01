package org.persiansms.app.sms.classification

import java.security.MessageDigest

internal data class AdaptiveTemplate(val key: String, val reason: ClassificationReason) {
    companion object {
        const val VERSION = 1
        private val token = Regex("""[\p{L}\p{M}]{1,48}|[0-9]{1,16}|\ufffc""")
        private val date = Regex("""(?<![0-9])[0-9]{1,4}(?:\s*[/.-]\s*[0-9]{1,4}){1,2}(?![0-9])""")
        private val price = ClassificationRules.phrase(CommercialTerms.PRICE)
        private val percent = ClassificationRules.phrase(CommercialTerms.PERCENT)
        private val code = Regex(
            """(?<![\p{L}\p{N}])((?:کد (?:تخفیف|هدیه|جایزه)|کد|coupon|code)) *[:=]? *""" +
                """(?=[a-z0-9_-]{0,23}[a-z])[a-z0-9][a-z0-9_-]{2,23}(?![a-z0-9_-])""",
        )
        private val greeting = Regex(
            """^(?:(?:کاربر|مشتری|مشترک|عضو) (?:عزیز|گرامی)|سلام(?: [\p{L}]{2,20}){0,3} (?:عزیز|گرامی))[ !،:]*\n""",
        )
        private val months = """فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|ابان|اذر|دی|بهمن|اسفند"""
        private val calendarDay = ClassificationRules.phrase("""[0-9]{1,2} *(?:$months)""")
        private val placeholders = setOf("zzpricezz", "zzdatezz", "zzpercentzz", "zzcodezz", "#", ClassificationText.LINK.toString())

        fun create(body: String, builtIn: ClassificationDecision, salt: String): AdaptiveTemplate? {
            if (body.length !in 24..ClassificationText.MAX_LENGTH || builtIn.protection.isNotEmpty() ||
                ClassificationReason.TOPIC_BROADCAST in builtIn.reasons ||
                builtIn.classification !in setOf(Classification.PROMOTION, Classification.UNKNOWN)
            ) return null
            val text = ClassificationText(body).marketingText
            val reason = if (builtIn.archive) {
                builtIn.reasons.firstOrNull { it != ClassificationReason.UNSUBSCRIBE }
            } else {
                PromotionDetector.adaptiveOffer(text)
            } ?: return null
            val amounts = percent.replace(price.replace(text.replaceFirst(greeting, ""), " zzpricezz "), " zzpercentzz ")
            val dates = date.replace(calendarDay.replace(amounts, " zzdatezz "), " zzdatezz ")
            val masked = code.replace(dates) { "${it.groupValues[1]} zzcodezz" }
            val words = token.findAll(masked).take(129).map { if (it.value[0].isDigit()) "#" else it.value }.toList()
            if (words.size > 128 || words.filter { it.length >= 3 && it !in placeholders }.toSet().size < 6) return null
            return AdaptiveTemplate(digest(salt, "template:$VERSION", words.joinToString(" ")), reason)
        }

        fun sample(body: String, salt: String): String {
            val text = ClassificationText(body).marketingText.replaceFirst(greeting, "")
            return digest(salt, "example:$VERSION", token.findAll(text).joinToString(" ") { it.value })
        }

        private fun digest(salt: String, domain: String, value: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest("$salt\u0000$domain\u0000$value".toByteArray(Charsets.UTF_8))
            val hex = "0123456789abcdef"
            return buildString(bytes.size * 2) {
                for (byte in bytes) {
                    val number = byte.toInt() and 0xff
                    append(hex[number ushr 4])
                    append(hex[number and 0x0f])
                }
            }
        }
    }
}
