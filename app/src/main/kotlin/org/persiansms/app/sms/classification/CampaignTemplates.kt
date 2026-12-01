package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.PromotionPart.ACTION
import org.persiansms.app.sms.classification.PromotionPart.DEADLINE
import org.persiansms.app.sms.classification.PromotionPart.OFFER
import org.persiansms.app.sms.classification.PromotionPart.TERMS

internal object CampaignTemplates {
    private const val LINK = ClassificationText.LINK
    private const val BULLETS = """[\p{P}\p{S} ]{0,8}"""
    private const val HEADLINE_MAX_LENGTH = 160
    private val shortSale = Regex(
        """$BULLETS(?:فروش (?:فوق العاده|ویژه|استثنایی)|حراج (?:ویژه|بزرگ)) (?:انواع )?""" +
            """(?:پوشاک|لباس|کفش|کیف|عطر|عینک|لوازم(?: خانگی| دیجیتال)?|طلا|جواهرات|مبلمان|فرش|خودرو|ملک|کالای دیجیتال)""" +
            """(?: [\p{L}\p{M}]{2,18}){0,3}$BULLETS""",
    )
    private val guaranteedInvestment = Regex(
        """$BULLETS(?:فرصت|پیشنهاد|طرح) (?:استثنایی|ویژه|انحصاری) (?:برای |جهت )?""" +
            """سرمایه گذاری با سود (?:تضمینی|تضمین شده)(?: [0-9]{1,3} *درصد)?$BULLETS""",
    )
    private val serviceSale = Regex(
        """$BULLETS(?:تخفیف(?:ات)? (?:ویژه|استثنایی)|حراج ویژه) (?:خدمات|پکیج|دوره) """ +
            """(?:زیبایی|لیزر|ورزشی|ارایشی|اموزشی|دندان ?پزشکی)(?: و [\p{L} ]{2,24})?$BULLETS""",
    )
    private val siteAvailability = Regex(
        """(?:[\p{L}\p{M}\p{S} ]{2,32}(?:عزیز|گرامی)[!،: ]{0,4}\n *)?""" +
            """(?:سایت|وب ?سایت|فروشگاه اینترنتی) (?:هم ?اکنون|اکنون|حالا|از امروز) در دسترس (?:است|قرار گرفت)""" +
            """[ :.!،]*(?:\n *){0,3}(?:${CommercialTerms.LINK_POINTER} *)?$LINK""",
    )
    private val timedPrice = Regex(
        """[^\n$LINK]{2,48} (?:[0-9]{1,12}|صد|دویست|پانصد|هزار|یک|دو|سه|پنج|ده) *(?:هزار|میلیون)? *""" +
            """(?:تومانی|تومنی)[،, ]{1,5}(?:راس|ساعت|فقط تا) [0-9]{1,2}(?::[0-9]{2})?""" +
            """$BULLETS(?:\n *){0,3}$LINK""",
    )

    private val fingerprints = setOf(
        listOf(OFFER, ACTION),
        listOf(ACTION, OFFER),
        listOf(OFFER, DEADLINE),
        listOf(DEADLINE, OFFER),
        listOf(OFFER, TERMS),
        listOf(TERMS, OFFER),
        listOf(OFFER, DEADLINE, ACTION),
        listOf(DEADLINE, OFFER, ACTION),
        listOf(OFFER, ACTION, DEADLINE),
        listOf(ACTION, OFFER, DEADLINE),
        listOf(OFFER, TERMS, ACTION),
        listOf(TERMS, OFFER, ACTION),
        listOf(OFFER, TERMS, DEADLINE),
    )

    private val serviceNumber = Regex("""(?:[0-9]{3,8}|[0-9]{12,18})""")
    private val senderLabel = Regex("""[\p{L}\p{N}][\p{L}\p{N} ._-]{1,20}""")
    private val senderSeparators = Regex("""[ .()-]""")

    fun matches(parts: List<PromotionPart>): Boolean = parts in fingerprints

    fun headline(text: String, hasUnsubscribe: Boolean): ClassificationReason? {
        if (text.length > HEADLINE_MAX_LENGTH) return null
        val headline = text.trim()
        return when {
            guaranteedInvestment.matches(headline) -> ClassificationReason.FINANCING_OFFER
            hasUnsubscribe && (shortSale.matches(headline) || serviceSale.matches(headline)) -> ClassificationReason.CAMPAIGN
            hasUnsubscribe && siteAvailability.matches(headline) -> ClassificationReason.CAMPAIGN
            hasUnsubscribe && timedPrice.matches(headline) -> ClassificationReason.COMMERCIAL_LISTING
            else -> null
        }
    }

    fun broadcastAddress(sender: String): Boolean {
        if (sender.length > 32) return false
        val address = sender.trim()
        val digits = senderSeparators.replace(address, "")
        val local = digits.removePrefix("+").removePrefix("00")
        val mobile = local.length == 12 && local.startsWith("989")
        return (!mobile && serviceNumber.matches(digits)) ||
            (address.any(Char::isLetter) && senderLabel.matches(address))
    }
}
