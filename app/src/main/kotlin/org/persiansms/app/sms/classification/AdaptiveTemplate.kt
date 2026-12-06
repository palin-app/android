package org.persiansms.app.sms.classification

import java.security.MessageDigest

internal data class AdaptiveTemplate(
    val key: String,
    val contextKey: String?,
    val intentKey: String?,
    val reason: ClassificationReason,
    val exactKey: String? = null,
) {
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
        private val relativeDeadline = ClassificationRules.phrase(
            """(?:تا|از|در) (?:امروز|امشب|فردا|پس ?فردا|شنبه|یک ?شنبه|دو ?شنبه|سه ?شنبه|چهار ?شنبه|پنج ?شنبه|جمعه)""" +
                """(?: صبح| ظهر| عصر| شب)?""",
        )
        private val datedMonth = ClassificationRules.phrase("""[0-9]{1,2} *(?:$months)(?: [0-9]{4})?""")
        private val compactPrice = ClassificationRules.phrase(CommercialTerms.VALUE)
        private val groupedNumber = Regex("""(?<![0-9])[0-9]{1,3}(?:[.,،٬][0-9]{3}){1,4}(?![0-9])""")
        private val filler = setOf("لطفا", "همین", "حالا", "اکنون", "مستقیما", "براحتی", "راحت", "را", "رو")
        private val wordForms = mapOf(
            "کنید" to "کن", "کنین" to "کن", "کنیدش" to "کن",
            "بخرید" to "بخر", "بخرین" to "بخر",
            "بگیرید" to "بگیر", "بگیرین" to "بگیر",
            "ببینید" to "ببین", "ببینین" to "ببین",
            "بفرستید" to "بفرست", "بفرستین" to "بفرست",
        )
        private val stablePhrases = listOf(
            ClassificationRules.phrase("""ثبت ?نام""") to "ثبتنام",
            ClassificationRules.phrase("""فعال ?سازی""") to "فعالسازی",
            ClassificationRules.phrase("""نظر ?سنجی""") to "نظرسنجی",
            ClassificationRules.phrase("""قرعه ?کشی""") to "قرعهکشی",
            ClassificationRules.phrase("""ان ?لاین|اینترنتی""") to "انلاین",
            ClassificationRules.phrase("""اقساطی|قسطی""") to "اقساطی",
        )

        private val intentFiller = filler + setOf(
            "برای", "شما", "تان", "عزیز", "گرامی", "روی", "اگر", "جهت", "زیاد", "ویژه", "فقط",
            "همراه", "بیشتر", "است", "این", "دارد", "شود", "خواهد", "کنید", "بخرید", "بگیرید",
            "ببینید", "بزنید", "ارسال", "دریافت", "اکنون", "امروز", "امشب", "فردا", "عدد",
            "zznumberzz", "تومان", "ریال",
        )
        private val genericIntent = setOf(
            "تخفیف", "هدیه", "جایزه", "پاداش", "خرید", "فروش", "سفارش", "ثبتنام", "قیمت",
            "رایگان", "کشبک", "پیشنهاد", "محصول", "کالا", "فرصت", "دیگر", "استفاده",
        )
        private val equivalentSubjects = mapOf(
            "نیمبها" to "تخفیف", "ارزان" to "تخفیف", "رایگان" to "هدیه", "پاداش" to "هدیه",
            "لباس" to "پوشاک", "پکیج" to "بسته", "محصول" to "کالا",
        )
        private val recommendationFields = Regex(
            """(?m)^ *(?:نام (?:فروشگاه|برند|کالا|محصول|مشتری)|برند|شهر|فرستنده|محل فروش|کد (?:دعوت|ارجاع)) *[:：] *[^\n]{1,80}$""",
        )

        fun create(
            body: String,
            builtIn: ClassificationDecision,
            salt: String,
            normalized: ClassificationText? = null,
        ): AdaptiveTemplate? {
            if (body.length !in 24..ClassificationText.MAX_LENGTH || builtIn.protection.isNotEmpty() ||
                ClassificationReason.TOPIC_BROADCAST in builtIn.reasons ||
                builtIn.classification !in setOf(Classification.PROMOTION, Classification.UNKNOWN)
            ) return null
            val message = normalized ?: ClassificationText(body)
            val text = message.marketingText.replaceFirst(greeting, "")
            val amounts = percent.replace(price.replace(text, " zzpricezz "), " zzpercentzz ")
            val dates = date.replace(calendarDay.replace(amounts, " zzdatezz "), " zzdatezz ")
            val masked = code.replace(dates) { "${it.groupValues[1]} zzcodezz" }
            val words = token.findAll(masked).take(129).map { if (it.value[0].isDigit()) "#" else it.value }.toList()
            if (words.size > 128 || words.filter { it.length >= 3 && it !in placeholders }.toSet().size < 6) return null
            val exact = "exact:" + digest(salt, "exact-content:1", message.exactMatchText())
            val contextualReason = ContextualPromotions.adaptiveReason(message)
            val reason = if (builtIn.archive) {
                builtIn.reasons.firstOrNull { it != ClassificationReason.UNSUBSCRIBE }
            } else {
                PromotionDetector.adaptiveOffer(message) ?: contextualReason
            } ?: return AdaptiveTemplate(exact, null, null, ClassificationReason.EXACT_FEEDBACK, exact)
            val context = contextLabels(text)
            val intent = when (contextualReason) {
                null -> null
                ClassificationReason.PERSONALIZED_RECOMMENDATION -> {
                    val content = recommendationFields.replace(message.campaignText, "")
                    val recommendation = MarketLifecycleCampaigns.recommendationContext(content).replaceFirst(greeting, "")
                    intentKey(contextLabels(recommendation), contextualReason, salt)
                }
                else -> intentKey(context, contextualReason, salt)
            }
            return AdaptiveTemplate(
                digest(salt, "template:$VERSION", words.joinToString(" ")),
                contextKey(context, salt),
                intent,
                reason,
                exact,
            )
        }

        private fun contextLabels(text: String): String {
            val relative = relativeDeadline.replace(text) {
                "${it.value.substringBefore(' ')} zzdatezz"
            }
            val amounts = compactPrice.replace(percent.replace(relative, " zzpercentzz "), " zzpricezz ")
            val dates = date.replace(datedMonth.replace(amounts, " zzdatezz "), " zzdatezz ")
            return code.replace(groupedNumber.replace(dates, " zznumberzz ")) { "${it.groupValues[1]} zzcodezz" }
        }

        private fun contextKey(labels: String, salt: String): String? {
            val normalized = stablePhrases.fold(labels) { value, (pattern, replacement) -> pattern.replace(value, replacement) }
            val words = token.findAll(normalized).take(129).mapNotNull { match ->
                val value = match.value
                when {
                    value == ClassificationText.LINK.toString() || value in filler -> null
                    value[0].isDigit() -> "zznumberzz"
                    else -> wordForms[value] ?: value
                }
            }.toList()
            val contextual = words.filter { it.length >= 3 && it !in placeholders && it != "zznumberzz" }.toSet()
            if (words.size > 128 || contextual.size < 6) return null
            return digest(salt, "context:1", words.joinToString(" "))
        }

        private fun intentKey(labels: String, reason: ClassificationReason, salt: String): String? {
            val words = token.findAll(PromotionLanguage.normalize(labels)).take(129).map { it.value }.toList()
            if (words.size > 128) return null
            val terms = words.asSequence()
                .filter { it.length >= 3 && !it.first().isDigit() && it !in placeholders && it !in intentFiller }
                .map { equivalentSubjects[it] ?: it }
                .toSortedSet()
            if (terms.count { it !in genericIntent } < 6) return null
            return digest(salt, "intent:1", reason.name + " " + terms.joinToString(" "))
        }

        fun sample(body: String, salt: String, normalized: ClassificationText? = null): String {
            val text = (normalized ?: ClassificationText(body)).marketingText.replaceFirst(greeting, "")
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
