package org.persiansms.app.sms.classification

internal object CampaignText {
    private val separators = Regex("""(?:[\p{So}&&[^\ufffc]]|\u20e3)+""")
    private val bullets = Regex("""[•●▪▫◦]+""")
    private val horizontalSpace = Regex("""[\p{Zs}\t]+""")
    private val percentFirst = Regex("""(?<![0-9])[%٪] *([0-9]{1,3}(?:[.٫,][0-9]{1,2})?)(?![0-9])""")
    private val percentLast = Regex(
        """(?<![0-9/])([0-9]{1,3}(?:[.٫,/][0-9]{1,2})?) *(?:[%٪](?![0-9])|درصد(?:ی)?(?![\p{L}\p{N}]))""",
    )
    private val shortToman = Regex("""(?<![\p{L}\p{N}])([0-9]{1,8}) *ت(?![\p{L}\p{N}])""")
    private val thousands = Regex("""(?<![0-9])[0-9]{1,3}(?: ?[,٬] ?[0-9]{3}){1,4}(?![0-9])""")
    private val persianHashtagSeparator = Regex("""(?<=\p{sc=Arabic})_+(?=\p{sc=Arabic})""")
    private val colloquial = listOf(
        ClassificationRules.phrase("""سبد ?خرید(?: ?(?:م|ت|ش|مون|تون|شون|مان|تان|شان))?""") to "سبدخرید",
        ClassificationRules.phrase("""پیشنهاد ?(?:مون|تون|شون)""") to "پیشنهاد",
        ClassificationRules.phrase("""هدیه ?(?:مون|تون|شون)""") to "هدیه",
        ClassificationRules.phrase("""(?:می[ -]?)?تونی (?:بگیری|دریافت کنی)|mitoni begiri""") to "می توانید دریافت کنید",
        ClassificationRules.phrase("""می[ -]?(?:تونی(?:ن|د)?|توانید)|mitoni(?:d)?|mitavanid""") to "می توانید",
        ClassificationRules.phrase("""(?:وقتشه|vaghteshe)""") to "وقتش رسیده",
        ClassificationRules.phrase("""(?:ye|yek) sefaresh bede""") to "یه سفارش بده",
        ClassificationRules.phrase("""(?:az dastesh nadeh?|faghat emshab)""") to "فرصت محدود",
        ClassificationRules.phrase("""(?:kharid kon|kharid konid|shop now)""") to "خرید کنید",
        ClassificationRules.phrase("""(?:rezerv|reserve) (?:kon|konid|konin|now)""") to "رزرو کنید",
        ClassificationRules.phrase("""tamasha (?:kon|konid|konin)""") to "تماشا کنید",
        ClassificationRules.phrase("""nasb (?:kon|konid|konin)""") to "نصب کنید",
        ClassificationRules.phrase("""tamdid (?:kon|konid|konin)""") to "تمدید کنید",
        ClassificationRules.phrase("""تمدیدش (?:کنید|کنین)|tamdid[ -]?esh kon(?:id)?""") to "تمدید کنید",
        ClassificationRules.phrase("""عضو (?:شو|شین)|ozv sho(?:id)?""") to "عضو شوید",
        ClassificationRules.phrase("""بفروش|بفروشین|befroosh(?:id)?""") to "بفروشید",
        ClassificationRules.phrase("""جا بگیر(?:ید|ین)?|ja begir(?:id)?""") to "جا بگیرید",
        ClassificationRules.phrase("""ووچر|وچر""") to "کوپن",
        ClassificationRules.phrase("""black[ -]?friday|بلک ?فرایدی|بلک ?فرای ?دی""") to "جمعه سیاه",
        ClassificationRules.phrase("""black[ -]?week|بلک ?ویک""") to "هفته سیاه",
        ClassificationRules.phrase("""cyber[ -]?monday|سایبر ?ماندی""") to "دوشنبه سایبری",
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
        val spacedTags = persianHashtagSeparator.replace(text, " ")
        val separated = horizontalSpace.replace(separators.replace(bullets.replace(spacedTags, "\n"), " "), " ")
        val numerals = thousands.replace(separated) { it.value.filter(Char::isDigit) }
        val withTrailingPercent = percentLast.replace(numerals) {
            val separator = if (numerals.getOrNull(it.range.last + 1)?.isLetter() == true) " " else ""
            it.groupValues[1].replace('/', '.') + " درصد" + separator
        }
        val percentages = percentFirst.replace(withTrailingPercent) { "${it.groupValues[1]} درصد" }
        val amounts = shortToman.replace(percentages) { "${it.groupValues[1]} تومان" }
        return colloquial.fold(amounts) { value, (pattern, replacement) -> pattern.replace(value, replacement) }
    }
}

internal class CampaignEvidence(private val message: ClassificationText) {
    enum class Route { NONE, PURCHASE, WEB, CONTACT }
    data class Cue(val pattern: Regex, val weight: Int)

    val text: String = message.campaignText
    private val hasDial by lazy(LazyThreadSafetyMode.NONE) { dial.containsMatchIn(text) }
    private val hasPhone by lazy(LazyThreadSafetyMode.NONE) { phone.containsMatchIn(text) }

    fun matches(anchor: Cue, action: Cue, terms: Cue? = null, route: Route = Route.NONE): Boolean =
        corroborates(anchor, action, terms, route, PromotionRules.CONTEXT_DISTANCE)

    fun acrossClauses(anchor: Cue, action: Cue, qualifier: Cue, route: Route = Route.NONE): Boolean =
        corroborates(anchor, action, qualifier, route, CLAUSE_DISTANCE)

    private fun corroborates(anchor: Cue, action: Cue, terms: Cue?, route: Route, distance: Int): Boolean {
        if (anchor.weight + action.weight + (terms?.weight ?: 0) < PromotionRules.ARCHIVE_SCORE) return false
        if (route != Route.NONE && !message.hasLink && when (route) {
                Route.PURCHASE -> !hasDial
                Route.CONTACT -> !hasPhone
                else -> true
            }
        ) return false
        return anchor.pattern.findAll(text).take(PromotionRules.MATCH_LIMIT).any { subject ->
            val start = (subject.range.first - distance).coerceAtLeast(0)
            val end = (subject.range.last + distance + 1).coerceAtMost(text.length)
            val window = text.substring(start, end)
            val subjectStart = subject.range.first - start
            val subjectEnd = subject.range.last - start
            if (!hasRoute(window, route)) return@any false
            val termMatches by lazy(LazyThreadSafetyMode.NONE) {
                terms?.pattern?.findAll(window)?.take(PromotionRules.MATCH_LIMIT)?.map(MatchResult::range)?.filter {
                    it.last < subjectStart || it.first > subjectEnd
                }?.toList().orEmpty()
            }
            action.pattern.findAll(window).take(PromotionRules.MATCH_LIMIT).any { cta ->
                (cta.range.last < subjectStart || cta.range.first > subjectEnd) &&
                    (terms == null || termMatches.any {
                        val gap = maxOf(cta.range.first - it.last, it.first - cta.range.last)
                        gap > 0 && (distance != CLAUSE_DISTANCE || gap <= distance)
                    })
            }
        }
    }

    private fun hasRoute(window: String, route: Route): Boolean {
        if (route == Route.NONE) return true
        if (route == Route.PURCHASE && dial.containsMatchIn(window)) return true
        if (route == Route.CONTACT && phone.containsMatchIn(window)) return true
        return ClassificationText.LINK in window && message.campaignDomains.isNotEmpty()
    }

    companion object {
        private const val CLAUSE_DISTANCE = 320
        private val dial = ClassificationRules.ussd
        private val phone = Regex(
            """(?m)(?:^|(?:تلفن|تماس|مشاوره|اموزش|ثبتنام|سفارش) *[:=：]) *""" +
                """(?:\+?98[0-9]{10}|0098[0-9]{10}|0[0-9]{7,10})(?![0-9])""",
        )
    }
}

