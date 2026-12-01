package org.persiansms.app.sms.classification

internal object CampaignText {
    private val separators = Regex("""[\p{So}&&[^\ufffc]]+""")
    private val bullets = Regex("""[•●▪▫◦]+""")
    private val horizontalSpace = Regex("""[\p{Zs}\t]+""")
    private val percentFirst = Regex("""(?<![0-9])[%٪] *([0-9]{1,3}(?:[.٫,][0-9]{1,2})?)(?![0-9])""")
    private val percentLast = Regex("""(?<![0-9])([0-9]{1,3}(?:[.٫,][0-9]{1,2})?) *(?:[%٪]|درصد(?:ی)?)(?![\p{L}\p{N}])""")
    private val shortToman = Regex("""(?<![\p{L}\p{N}])([0-9]{1,8}) *ت(?![\p{L}\p{N}])""")
    private val thousands = Regex("""(?<![0-9])[0-9]{1,3}(?:[,٬][0-9]{3}){1,4}(?![0-9])""")
    private val colloquial = listOf(
        ClassificationRules.phrase("""سبد ?خرید(?: ?(?:م|ت|ش|مون|تون|شون|مان|تان|شان))?""") to "سبدخرید",
        ClassificationRules.phrase("""پیشنهاد ?(?:مون|تون|شون)""") to "پیشنهاد",
        ClassificationRules.phrase("""هدیه ?(?:مون|تون|شون)""") to "هدیه",
        ClassificationRules.phrase("""(?:می[ -]?)?تونی (?:بگیری|دریافت کنی)|mitoni begiri""") to "می توانید دریافت کنید",
        ClassificationRules.phrase("""(?:وقتشه|vaghteshe)""") to "وقتش رسیده",
        ClassificationRules.phrase("""(?:ye|yek) sefaresh bede""") to "یه سفارش بده",
        ClassificationRules.phrase("""(?:az dastesh nadeh?|faghat emshab)""") to "فرصت محدود",
        ClassificationRules.phrase("""(?:kharid kon|kharid konid|shop now)""") to "خرید کنید",
        ClassificationRules.phrase("""(?:rezerv|reserve) (?:kon|konid|konin|now)""") to "رزرو کنید",
        ClassificationRules.phrase("""tamasha (?:kon|konid|konin)""") to "تماشا کنید",
        ClassificationRules.phrase("""nasb (?:kon|konid|konin)""") to "نصب کنید",
        ClassificationRules.phrase("""tamdid (?:kon|konid|konin)""") to "تمدید کنید",
        ClassificationRules.phrase("""دیجی[.-]کالا""") to "دیجی کالا",
        ClassificationRules.phrase("""اسنپ[.-]فود""") to "اسنپ فود",
        ClassificationRules.phrase("""فعالش (?:کن(?:ید|ین)?|کنین)|(?:faal|fa'al) kon(?:id|in)?""") to "فعالسازی کنید",
        ClassificationRules.phrase("""(?:کلیک|کلیك) (?:کنید|کنین|کن)|click here|click kon(?:id)?""") to "کلیک کنید",
        ClassificationRules.phrase("""شماره[ -]?گیری(?: کنید)?|dial now""") to "شمارهگیری",
        ClassificationRules.phrase("""بازگشت (?:وجه|پول)|برگشت (?:وجه|پول)|cash[ -]?back""") to "کشبک",
        ClassificationRules.phrase("""off|اف|sale""") to "تخفیف",
        ClassificationRules.phrase("""(?:voucher|coupon)s?""") to "کوپن",
    )

    fun normalize(text: String): String {
        val separated = horizontalSpace.replace(separators.replace(bullets.replace(text, "\n"), " "), " ")
        val numerals = thousands.replace(separated) { it.value.filter(Char::isDigit) }
        val withTrailingPercent = percentLast.replace(numerals) { "${it.groupValues[1]} درصد" }
        val percentages = percentFirst.replace(withTrailingPercent) { "${it.groupValues[1]} درصد" }
        val amounts = shortToman.replace(percentages) { "${it.groupValues[1]} تومان" }
        return colloquial.fold(amounts) { value, (pattern, replacement) -> pattern.replace(value, replacement) }
    }
}

internal class CampaignEvidence(private val message: ClassificationText) {
    enum class Route { NONE, PURCHASE, WEB }
    data class Cue(val pattern: Regex, val weight: Int)

    val text: String = message.campaignText

    fun matches(anchor: Cue, action: Cue, terms: Cue? = null, route: Route = Route.NONE): Boolean {
        if (anchor.weight + action.weight + (terms?.weight ?: 0) < PromotionRules.ARCHIVE_SCORE) return false
        return anchor.pattern.findAll(text).take(PromotionRules.MATCH_LIMIT).any { subject ->
            val start = (subject.range.first - PromotionRules.CONTEXT_DISTANCE).coerceAtLeast(0)
            val end = (subject.range.last + PromotionRules.CONTEXT_DISTANCE + 1).coerceAtMost(text.length)
            val window = text.substring(start, end)
            val subjectStart = subject.range.first - start
            val subjectEnd = subject.range.last - start
            if (!hasRoute(window, route)) return@any false
            action.pattern.findAll(window).take(PromotionRules.MATCH_LIMIT).any { cta ->
                (cta.range.last < subjectStart || cta.range.first > subjectEnd) &&
                    (terms == null || terms.pattern.findAll(window).take(PromotionRules.MATCH_LIMIT).any { term ->
                        (term.range.last < subjectStart || term.range.first > subjectEnd) && !term.overlaps(cta)
                    })
            }
        }
    }

    private fun hasRoute(window: String, route: Route): Boolean {
        if (route == Route.NONE) return true
        if (route == Route.PURCHASE && dial.containsMatchIn(window)) return true
        return ClassificationText.LINK in window && message.campaignDomains.isNotEmpty()
    }

    companion object {
        private val dial = Regex(ClassificationRules.USSD)
    }
}

