package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.PERCENT
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object SeasonalCampaigns {
    private const val NEAR = """[^.!؟؛;\n]{0,48}?"""
    private val occasion = phrase(
        """(?:شب )?(?:یلدا(?:یی|تون|تان|ی شما)?|چله)|نوروز(?:ی|تون|تان)?|(?:عید )?سال نو|(?:شب|خرید) عید|""" +
            """هفت ?سین|چهار ?شنبه ?سوری|چهارشنبه اخر سال|سیزده ?بدر|روز طبیعت|جشن سده|مهرگان|تیرگان|""" +
            """سپندارمذگان|اسفندگان|جشن (?:ابانگان|اذرگان|بهمن ?گان|خردادگان|امردادگان|شهریورگان|فروردینگان|دیگان)|""" +
            """گلاب ?گیری|جشن (?:انار|برداشت|بهار|شکوفه ?ها)|جشنواره(?: ?های)? (?:محلی|فصلی|بهاره|تابستانه|پاییزه|زمستانه)|""" +
            """روز (?:مادر(?:ان)?|پدر(?:ان)?|زن(?:ان)?|مرد(?:ان)?|دختر(?:ان)?|پسر(?:ان)?|کودک|نوجوان|خانواده|جوان|""" +
            """معلم|دانش ?اموز|دانشجو|پرستار|پزشک|مهندس|کارگر|خبرنگار|کارمند|برنامه ?نویس|فناوری اطلاعات|کتاب|صنایع دستی|فرش)|""" +
            """اغاز سال تحصیلی|بازگشایی مدارس|بازگشت به مدرسه|هفته(?: ی)? (?:کتاب|معلم|دانش ?اموز|پژوهش|سلامت|دولت)|""" +
            """ماه (?:مبارک )?رمضان|عید(?: سعید)? (?:فطر|قربان|غدیر(?: خم)?)|مبعث|نیمه شعبان|دهه (?:کرامت|فجر|ولایت)|""" +
            """تاسوعا|عاشورا|اربعین|محرم|ولادت (?:حضرت|امام|پیامبر)$NEAR|""" +
            """بلک ?(?:فرای ?دی|فرایدای|بیوتی)|جمعه(?: ی)? سیاه|جمعه حراج|جمعه خرید|جمعه طلایی|""" +
            """سایبر ?ماندی|دوشنبه سایبری|بلک ویک|هفته سیاه|حراج [0-9]{1,2}[./][0-9]{1,2}|""" +
            """ولنتاین|روز عشق|هالووین|کریسمس|سال نو میلادی|black[ -]friday|cyber[ -]monday|singles[ '’-]*day|valentine(?:s)?|nowruz|yalda""",
    )
    private val season = phrase(
        """حراج(?: ی)? (?:پایان|اخر) فصل|فروش (?:پایان|اخر) سال|(?:حراج|فروش|جشنواره) (?:بهاره|تابستانه|پاییزه|زمستانه|فصلی|مناسبتی)|""" +
            """سالگرد (?:تاسیس|فعالیت|فروشگاه)|سالروز (?:تاسیس|افتتاح)|تولد(?: چند سالگی)? (?:فروشگاه|برند)|""" +
            """ویژه افتتاحیه|جشن افتتاحیه|افتتاح(?:یه)? شعبه(?: ی)? جدید|حراج انبار|حراج جمع ?کردن انبار|""" +
            """(?:جشنواره|کمپین|حراج) (?:فروش|خرید|تخفیف)|(?:به مناسبت|به بهانه) [\p{L}\p{M}]{2,20}""",
    )
    private val saleBenefit = phrase(
        """تخفیف(?:ات| ?های)? (?:ویژه|انحصاری|استثنایی|مناسبتی|فصلی|پلکانی)|(?:کد|کوپن|بن|اعتبار) تخفیف|""" +
            """(?:فروش|حراج) (?:ویژه|فوق العاده|استثنایی)|قیمت (?:ویژه|همکاری|افتتاحیه)|زیر قیمت (?:بازار|کشتارگاه)|""" +
            """(?:ارسال|تحویل|اشتراک|نسخه) رایگان|بدون (?:هیچ )?کارمزد(?:ی)?|تخفیف(?:ات)? گسترده|""" +
            """هدیه (?:خرید|ویژه|رایگان)|دریافت هدیه|هدیه بگیر(?:ید)?|بازگشت (?:وجه|پول)|کش ?بک|""" +
            """اعتبار خرید|قرعه ?کشی|جایزه(?: ?ها(?:ی)?)?|برنده بش(?:ید|ی)|""" +
            """(?:بخر|خرید) و (?:جایزه|هدیه) بگیر|(?:تا )?$PERCENT *تخفیف|تخفیف *(?:تا *)?$PERCENT|سوپر ?تخفیف""",
    )
    private val percentOnly = phrase(PERCENT)
    private val timeLimit = phrase(
        """(?:اخرین|مهلت|پایان) (?:فرصت|خرید|تخفیف|فروش|ثبت ?نام)|فقط (?:امروز|امشب|تا|[0-9]{1,3} *ساعت)|""" +
            """[0-9]{1,3} *ساعت (?:اخر|باقی ?مانده)|(?:اغاز|شروع) (?:شد|می ?شود)|(?:تا|تا پایان) [0-9]{1,2} *(?:روز|ماه|فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|ابان|اذر|دی|بهمن|اسفند)""",
    )
    private val participation = phrase(
        """شرکت در (?:بازی|جشنواره|قرعه ?کشی|مسابقه)|(?:گردونه|شانس(?:ت|تان)?)(?: را| رو)? (?:بچرخان|امتحان کن)|""" +
            """(?:دریافت|گرفتن) (?:جایزه|هدیه|کوپن)|جایزه(?: ?تو| ?ت)? (?:رو |را )?دریافت کن(?:ید)?|""" +
            """(?:ثبت ?نام|خرید|سفارش|مشاهده)(?: و خرید)? *[:：]|سفارش (?:بده(?:ید)?|دهید)|حضور شما|بیا (?:خرید|فروشگاه)""",
    )
    private val retailer = phrase(
        """(?:سوپر ?|هایپر ?)?مارکت|فروشگاه(?: ?های)?(?: زنجیره ?ای)?|شعب(?:ه| ?های)?|خواروبار|محصولات(?: غذایی)?|تشک|""" +
            """قالب(?: ?ها)?|افزونه|پلتفرم|خدمات (?:دیجیتال|فروش)|اکانت|شارژ (?:تبلیغات|گوگل)|اموزشگاه""",
    )
    private val venue = phrase("""نشانی|تقاطع|بلوار|پلاک|پاساژ|طبقه|شعبه|ساعت *[0-9]{1,2}[:：]""")
    private val greeting = phrase(
        """(?:مبارک|خجسته|تبریک)(?: باد| عرض می ?کنیم| می ?گوییم)?|شادباش""",
    )
    private val businessGreeting = phrase(
        """پلتفرم (?:برنامه ?نویسی|اموزش|خرید)|فروشگاه (?:ان ?لاین|اینترنتی|زنجیره ?ای)|""" +
            """(?:همراه|مشتری)(?: ?ان)? (?:همیشگی|وفادار|عزیز)|(?:کسب و کار|باشگاه مشتریان)""",
    )
    private val phone = Regex("""(?<![0-9])(?:\+98|0098|0)[ -]?(?:[0-9][ -]?){5,9}[0-9](?![0-9])""")
    private val creditPrize = phrase("""$VALUE اعتبار$NEAR منتظرته|حتی بدون خرید$NEAR برنده|بدون خرید در قرعه ?کشی""")
    private val broadCampaign = phrase("""جشنواره|کمپین|جشن بزرگ|فروش ویژه|حراج""")
    private val specialOffer = phrase("""پیشنهاد(?: ?های|ات)? (?:ویژه|استثنایی|انحصاری)|اخرین تخفیف(?: سال)?""")
    private val offerTerms = phrase("""کف خرید|اعتبار خرید|حداقل سفارش|$VALUE|$PERCENT""")
    private val catalogOffer = phrase(
        """(?:مگا|سوپر|بزرگترین) ?(?:حراج|تخفیف)|تخفیف(?:ات| ?های)? (?:نجومی|اختصاصی|باورنکردنی|لحظه ای)|""" +
            """(?:حراج|فروش) (?:شبانه|لحظه ای|خصوصی|تضمینی|بدون سود)|قیمت(?: ?های)? (?:شکسته|باورنکردنی)|""" +
            """(?:فروش|خرید) (?:بدون پیش پرداخت|مستقیم کارخانه)|پیش ?فروش ویژه|زیر قیمت بازار|""" +
            """بخر(?:ید)? [0-9]+ (?:هم )?ببر(?:ید)?|یکی بخر(?:ید)?[^.!؟؛;\n]{0,20}(?:هدیه|رایگان)|""" +
            """flash[ -]sale|final[ -]sale|clearance[ -]sale|free[ -]shipping|buy[ -]one[ -]get[ -]one""",
    )
    private val response = phrase(
        """(?:ارسال|بفرستید|پیامک کنید) *(?:عدد *)?[0-9]{1,6}|عدد [0-9]{1,6} را (?:بفرستید|ارسال کنید)|""" +
            """(?:همین حالا|امروز) (?:بخر(?:ید)?|سفارش بده(?:ید)?|ثبت ?نام کن(?:ید)?|رزرو کن(?:ید)?)|""" +
            """shop[ -]now|order[ -]now|join[ -]now|claim[ -]now""",
    )

    fun match(message: ClassificationText): ClassificationReason? {
        val text = message.marketingText
        val link = ClassificationText.LINK in text
        val footer = message.hasUnsubscribe
        if (!link && !footer) return null
        val named = occasion.containsMatchIn(text)
        val campaign = season.containsMatchIn(text)
        val offer = saleBenefit.containsMatchIn(text)
        return when {
            (named || campaign) && offer && (link || phone.containsMatchIn(text) ||
                (footer && (timeLimit.containsMatchIn(text) || participation.containsMatchIn(text) || venue.containsMatchIn(text)))) ->
                ClassificationReason.CAMPAIGN
            (named || campaign) && footer && percentOnly.containsMatchIn(text) &&
                ((link || phone.containsMatchIn(text)) || (retailer.containsMatchIn(text) && venue.containsMatchIn(text))) ->
                ClassificationReason.CAMPAIGN
            campaign && footer && retailer.containsMatchIn(text) && venue.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            link && footer && named && greeting.containsMatchIn(text) && businessGreeting.containsMatchIn(text) ->
                ClassificationReason.BRAND_OUTREACH
            link && broadCampaign.containsMatchIn(text) && creditPrize.containsMatchIn(text) -> ClassificationReason.SWEEPSTAKES
            broadCampaign.containsMatchIn(text) && offer &&
                ((link && (timeLimit.containsMatchIn(text) || participation.containsMatchIn(text))) ||
                    (footer && retailer.containsMatchIn(text) && (venue.containsMatchIn(text) || percentOnly.containsMatchIn(text)))) ->
                ClassificationReason.CAMPAIGN
            link && specialOffer.containsMatchIn(text) && offerTerms.containsMatchIn(text) &&
                (timeLimit.containsMatchIn(text) || participation.containsMatchIn(text)) -> ClassificationReason.CAMPAIGN
            else -> vocabularyCampaign(message, link, footer)
                ?: vocabularyGreeting(message, link, footer)
        }
    }

    private fun vocabularyCampaign(message: ClassificationText, link: Boolean, footer: Boolean): ClassificationReason? {
        val text = message.marketingText
        val offer = saleBenefit.find(text) ?: specialOffer.find(text) ?: catalogOffer.find(text) ?: return null
        val action = response.findAll(text).firstOrNull { !it.overlaps(offer) }
            ?: participation.findAll(text).firstOrNull { !it.overlaps(offer) }
        val deadline = timeLimit.findAll(text).firstOrNull { !it.overlaps(offer) }
        val contactRoute = link || (footer && (action != null || phone.containsMatchIn(text) ||
            (retailer.containsMatchIn(text) && venue.containsMatchIn(text))))
        if (!contactRoute) return null

        if (ContextualVocabulary.occasions.hasMatchOutside(message.contextTokens, offer.range)) {
            return ClassificationReason.CAMPAIGN
        }
        val corroboration = action ?: deadline ?: return null
        return ClassificationReason.CAMPAIGN.takeIf {
            ContextualVocabulary.commercial.hasMatchOutside(message.contextTokens, offer.range, corroboration.range)
        }
    }

    private fun vocabularyGreeting(message: ClassificationText, link: Boolean, footer: Boolean): ClassificationReason? {
        if (!link || !footer) return null
        val salutation = greeting.find(message.marketingText) ?: return null
        val signature = businessGreeting.find(message.marketingText) ?: return null
        return ClassificationReason.BRAND_OUTREACH.takeIf {
            ContextualVocabulary.occasions.hasMatchOutside(message.contextTokens, salutation.range, signature.range)
        }
    }
}
