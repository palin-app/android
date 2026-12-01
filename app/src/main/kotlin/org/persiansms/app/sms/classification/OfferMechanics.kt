package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object OfferMechanics {
    private const val COUNT = """(?:[1-9][0-9]?|یک|یه|دو|سه|چهار|پنج|شش|هفت|هشت|نه|ده)"""
    private const val PIECE = """(?:تا|عدد|قلم|محصول)"""
    private const val SPACE = """[ \n،,؛;.!؟:–-]{1,14}"""
    private val words = mapOf("یک" to 1, "یه" to 1, "دو" to 2, "سه" to 3, "چهار" to 4, "پنج" to 5,
        "شش" to 6, "هفت" to 7, "هشت" to 8, "نه" to 9, "ده" to 10)
    private val reducedPayment = phrase(
        """($COUNT) *$PIECE *(?:انتخاب *(?:کن(?:ید|ین)?)?|بردار(?:ید|ین)?|ببر(?:ید|ین)?|بگیر(?:ید|ین)?)""" +
            """$SPACE(?:فقط |تنها )?(?:پول |هزینه )?($COUNT) *$PIECE(?:شو|شون|ش|یشو)? *""" +
            """(?:(?:رو|را) *)?(?:پرداخت *(?:کن(?:ید|ین)?)?|بده(?:ید|ین)?)""",
    )
    private val fixedRatio = phrase(
        """$COUNT(?: *$PIECE)? *بخر(?:ید|ین)?$SPACE(?:و +)?$COUNT(?: *$PIECE)? *""" +
            """(?:ببر(?:ید|ین)?|هدیه(?: بگیر(?:ید|ین)?)?|رایگان بگیر(?:ید|ین)?)|""" +
            """(?:یک|یه) خرید و (?:یک|یه) هدیه""",
    )
    private val ratio = Cue(phrase("""[1-9][0-9]? *\+ *[1-9][0-9]?"""), 3)
    private val retail = Cue(phrase(
        """خرید|فروشگاه|فروش (?:افتتاحیه|ویژه|قسطی)|حراج|پوشاک|لباس|کفش|لوازم (?:خانگی|دیجیتال)|""" +
            """طلا و جواهر|لوازم (?:ارایشی|بهداشتی)|سوپرمارکت|رستوران|کالا(?:های)? پرطرفدار|فرش|پتو|سرویس خواب""",
    ), 3)
    private val campaign = Cue(phrase(
        """پیشنهاد(?: ویژه)?|فروش ویژه|جشنواره|فقط تا|فقط یک بار|عیدی فروشگاه|حراج|""" +
            """تخفیف(?:ت|تون|تون سر جاشه)?|به مناسبت افتتاح|تا پایان موجودی""",
    ), 2)
    private val historicPrice = Cue(phrase(
        """(?:با )?قیمت (?:پارسال|سال (?:قبل|گذشته)|(?:$COUNT) سال (?:قبل|پیش)|قدیم)|""" +
            """قیمت نقدی (?:با|اما با) پرداخت اقساطی|عجب تخفیفی|فروش ویژه منطقه ازاد""",
    ), 4)
    private val paymentTerms = Cue(phrase(
        """اقساط *[0-9]{1,3} *ماهه|[0-9]{1,2} *قسطه|ماهی *$VALUE|(?:بدون|با) پیش ?پرداخت|""" +
            """(?:خرید|سفارش) (?:اعتباری|اقساطی|قسطی)|تسویه (?:در )?اخر ماه|(?:با|به) قیمت نقدی""",
    ), 3)
    private val order = Cue(phrase(
        """بخر(?:ید|ین)?|(?:خرید|سفارش) کنید|سفارش تلفنی|(?:برای|جهت) (?:سفارش|خرید)|""" +
            """لیست (?:قیمت|محصولات)|(?:تماس|پیام|واتساپ) *[:：]|(?:ادرس|نشانی) *[:：]|""" +
            """(?:تماس|خرید) حضوری|[0-9]{10,13}""",
    ), 3)
    private val deferredPurchase = Cue(phrase(
        """(?:الان|همین حالا|امروز) (?:بخر(?:ید|ین)?|خرید کن(?:ید|ین)?|سفارش بده(?:ید|ین)?)""",
    ), 4)
    private val deferredPayment = Cue(phrase(
        """(?:اخر|پایان) (?:این )?ماه (?:پول(?:ش|شو)? (?:رو |را )?)?(?:بده(?:ید|ین)?|پرداخت کن(?:ید|ین)?|تسویه کن(?:ید|ین)?)|""" +
            """(?:پرداخت|تسویه) (?:در )?(?:اخر|پایان) (?:این )?ماه""",
    ), 3)
    private val creditSignUp = Cue(phrase(
        """(?:درخواست اعتبار|احراز هویت|اعتبارسنجی) (?:کنید|برای دریافت|برای خرید)|""" +
            """(?:برای|جهت) (?:دریافت اعتبار|احراز هویت|خرید اعتباری)|اعتبار (?:خرید|فصلی) تا""",
    ), 4)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        fixedRatio.containsMatchIn(evidence.text) ||
            reducedPayment.findAll(evidence.text).take(PromotionRules.MATCH_LIMIT).any {
                count(it.groupValues[1]) > count(it.groupValues[2])
            } || evidence.matches(ratio, retail, campaign) ->
            ContextualPromotions.Match(ClassificationReason.PURCHASE_INCENTIVE, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(deferredPurchase, deferredPayment) || evidence.matches(creditSignUp, paymentTerms, route = PURCHASE) ||
            evidence.matches(retail, paymentTerms, order) ->
            ContextualPromotions.Match(ClassificationReason.FINANCING_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(historicPrice, retail, order) || evidence.matches(historicPrice, retail, campaign) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.COMMERCIAL_TERMS)
        else -> null
    }

    private fun count(value: String): Int = value.toIntOrNull() ?: words.getValue(value)
}
