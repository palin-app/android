package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object OperatorCampaigns {
    private val bundle = Cue(phrase(
        """بسته (?:همه ?چیز ?تمام|ترکیبی|دلخواه|پیشنهادی|فصلی)|""" +
            """(?:اینترنت|مکالمه) (?:همراهی|بی ?پایان|نامحدود)|بسته (?:اینترنت|مکالمه|پیامک)""",
    ), 3)
    private val allowance = Cue(phrase(
        """[0-9]{1,5} *(?:گیگ(?:ابایت)?|مگ(?:ابایت)?|دقیقه|پیامک)|مصرف منصفانه|""" +
            """(?:مکالمه|پیامک|اینترنت) (?:رایگان|نامحدود|بی ?پایان)|متناسب با (?:الگوی )?مصرف""",
    ), 2)
    private val price = Cue(phrase("""(?:قیمت|تعرفه|هزینه) *[:：]? *$VALUE|$VALUE"""), 2)
    private val bundleAction = Cue(phrase(
        """شمارهگیری|(?:خرید|فعالسازی) (?:از|با|بسته)|کد (?:خرید|دستوری|فعالسازی)|""" +
            """بسته (?:خودت|خودتو|دلخواهت|اختصاصی خود را) (?:بساز(?:ید)?|انتخاب کن(?:ید)?)|""" +
            """(?:دانلود|نصب|بروزرسانی|به ?روزرسانی) (?:اپ|برنامه|اپلیکیشن)|(?:برای|جهت) (?:خرید|فعالسازی)""",
    ), 2)
    private val network = Cue(phrase("""انتخاب (?:هوشمند )?شبکه|حالت هوشمند|شبکه هوشمند"""), 3)
    private val networkAction = Cue(phrase(
        """(?:فعالسازی|فعال ?سازی) *(?:با|از طریق|[:：])|(?:فعال|انتخاب) کن(?:ید|ین)?|شمارهگیری|""" +
            """(?:برای|جهت) (?:تغییر|انتخاب|فعالسازی)""",
    ), 2)
    private val networkBenefit = Cue(phrase(
        """(?:بهترین|قوی ترین|مناسب ترین) (?:شبکه|سیگنال|پوشش)|(?:انتن ?دهی|پوشش|اتصال) بهتر|""" +
            """(?:بسته به|با توجه به) کیفیت|(?:بدون|با کمترین) قطعی|از بین (?:سه|[0-9]) اپراتور|""" +
            """شبکه دلخواه(?:ت|تان|تون)? (?:رو|را) انتخاب""",
    ), 2)
    private val networkMode = Cue(phrase(
        """(?:انتخاب|تغییر) (?:دستی|خودکار)|(?:حالت|روش) (?:دستی|خودکار)|اپراتور دلخواه(?:ت|تان)?|""" +
            """(?:بین|از میان) (?:شبکه|اپراتور)(?: ?های)? (?:مختلف|موجود)""",
    ), 2)
    private val gifted = Cue(phrase(
        """(?:اینترنت|بسته(?: اینترنت)?) هدیه[^.!؟؛;\n]{0,42} (?:فعال شد(?:ه است)?|فعال گردید)""",
    ), 3)
    private val entertainment = Cue(phrase(
        """(?:فیلم|سریال) (?:ببین(?:ید)?|تماشا کن(?:ید)?)|(?:انلاین|ان ?لاین) بازی کن(?:ید)?|""" +
            """بازی (?:کن(?:ید)?|انلاین)|تماشای (?:فیلم|سریال)""",
    ), 2)
    private val giftPitch = Cue(phrase(
        """با خیال راحت|جشنواره|کمپین|فرصت (?:ویژه|محدود)|فقط کافیه|(?:اینترنت|مکالمه) (?:بی ?پایان|نامحدود)""",
    ), 2)
    private val giftEligibility = phrase(
        """(?:تاریخ|زمان) (?:پایان|اتمام|انقضا)|(?:حجم|مانده) اعتبار|(?:تا تاریخ|تا ساعت) [0-9]|""" +
            """[0-9]{1,4}[/.-][0-9]{1,2}[/.-][0-9]{1,4}""",
    )
    private val planStatus = phrase(
        """اعتبار بسته[^!?؟؛;\n]{0,70} تا [0-9]{1,3} *روز(?: ?اینده)? (?:است|می ?باشد)|""" +
            """(?:مهلت (?:زمانی|استفاده از)|تاریخ انقضای) بسته|""" +
            """بسته[^!?؟؛;\n]{0,95} تا تاریخ [0-9]{1,4}[/.-][0-9]{1,2}[/.-][0-9]{1,4}""" +
            """[^.!؟؛;\n]{0,22} فعال (?:شد|گردید)|""" +
            """(?:شارژ انجام شد|شارژ ثبت شد)[.\n،, ]{1,8}اعتبار ?شما""",
    )
    private val sizedBundle = Cue(phrase(
        """بسته(?: (?:اینترنت(?:ی)?|مکالمه|ترکیبی|پیشنهادی)){0,2} """ +
            """[0-9]{1,5}(?:[.٫,/][0-9]{1,3})? *(?:گیگ(?:ا ?بایت)?|مگ(?:ا ?بایت)?|دقیقه|پیامک)(?:ی)?""",
    ), 3)
    private val bundleTerms = Cue(phrase(
        """(?:قیمت|تعرفه|هزینه) *[:=]? *$VALUE|[0-9]{1,3} *درصد تخفیف|با تخفیف|""" +
            """[0-9]{1,3} *(?:روزه|ساعته|ماهه|روز|ماه)[ :،,–-]{1,6}$VALUE|فقط $VALUE""",
    ), 2)
    private val optIn = Cue(phrase(
        """(?:خرید|فعال|فعالسازی|سفارش|ثبتنام) (?:کنید|کنین|کن)|(?:برای|جهت) (?:فعالسازی|ثبتنام|خرید) *(?=[:：])|""" +
            """(?:کد (?:دستوری|خرید|فعالسازی)|شمارهگیری) *[:：]? *(?=\*)|""" +
            """(?:عدد|کد) *[0-9]{1,5} (?:را|رو) (?:بفرستید|ارسال کنید|پیامک کنید)""",
    ), 3)
    private val simConversion = Cue(phrase(
        """(?:تبدیل|مهاجرت|ارتقا)(?: خط| سیم ?کارت)?(?: از)? (?:اعتباری به (?:خط |سیم ?کارت )?دایمی|""" +
            """(?:سیم ?کارت|خط)(?: اعتباری| فعلی)?)|(?:سیم ?کارت|خط) اعتباری (?:را|رو) دایمی کنید""",
    ), 3)
    private val communicationReward = Cue(phrase(
        """(?:اینترنت|مکالمه|بسته|شارژ) (?:هدیه|رایگان)|(?:هدیه|جایزه) (?:اینترنت|مکالمه|شارژ)|""" +
            """[0-9]{1,5}(?:[.٫,/][0-9]{1,3})? *(?:دقیقه|گیگ(?:ابایت)?|مگ(?:ابایت)?) (?:هدیه|رایگان)""",
    ), 2)
    private val conditionalBundle = Cue(phrase(
        """(?:با|به ازای|پس از) (?:هر |اولین )?(?:خرید|شارژ|ثبتنام|فعالسازی) (?:بسته|اعتبار|سیم ?کارت)|""" +
            """(?:جشنواره|طرح|پیشنهاد) (?:مکالمه|اینترنت|شارژ)""",
    ), 3)

    fun hasGiftCampaign(evidence: CampaignEvidence): Boolean =
        evidence.matches(gifted, entertainment, giftPitch)

    fun isUndatedGiftActivation(clause: String, evidence: MatchResult): Boolean =
        gifted.pattern.findAll(clause).take(PromotionRules.MATCH_LIMIT).any { it.overlaps(evidence) } &&
            !giftEligibility.containsMatchIn(clause)

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? {
        if (message.hasDatedCallNotice || planStatus.containsMatchIn(evidence.text)) return null
        val packageOffer = evidence.matches(sizedBundle, optIn, bundleTerms) ||
            evidence.matches(conditionalBundle, optIn, communicationReward) ||
            evidence.matches(bundle, allowance, price, PURCHASE) ||
            evidence.matches(bundle, bundleAction, allowance, PURCHASE)
        val acquisition = !EssentialRules.completedNetworkSelection.containsMatchIn(message.lines) &&
            (evidence.matches(simConversion, optIn, communicationReward) ||
                evidence.matches(network, networkAction, networkBenefit, PURCHASE) ||
                evidence.matches(network, networkAction, networkMode, PURCHASE))
        return if (message.hasGiftCampaign || packageOffer || acquisition) {
            ContextualPromotions.Match(ClassificationReason.PACKAGE_OFFER, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        } else null
    }
}
