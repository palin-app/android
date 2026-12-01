package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object ServiceMarketing {
    private const val LINK = ClassificationText.LINK
    private val business = Cue(phrase(
        """مراکز (?:فروش|خدمت(?: رسانی)?)|شعب(?:ه| های)? (?:فروش|فعال)|دفاتر (?:فروش|خدمت|نمایندگی)|""" +
            """نمایندگی(?: های)? (?:فروش|رسمی|خدمت)|خدمت (?:شرکت|فروشگاه|کارگزاری)|روابط عمومی|رتبه (?:یک|اول) بازار""",
    ), 3)
    private val outreach = Cue(phrase(
        """در این روزهای سخت|کنار شما هستیم|با هدف خدمت ?رسانی|مثل همیشه در دسترس|هیچ ?کس تنها نیست|""" +
            """در خدمت شما هستیم|(?:ساعت|ساعات) (?:کاری|فعالیت|پاسخ ?گویی)|(?:لیست|فهرست|نشانی|ادرس) (?:دفاتر|مراکز|شعب|نمایندگی)""",
    ), 2)
    private val details = Cue(phrase(
        """(?:مشاهده|دریافت) (?:لیست|فهرست|ادرس|نشانی|اطلاعات|جزئیات)|بیشتر بدانید|اطلاعات بیشتر|""" +
            """در (?:وب ?سایت|سایت|لینک) (?:زیر|رسمی)|از طریق لینک|در لینک زیر|برای (?:اطلاع|مشاهده)|""" +
            """مراجعه (?:کنید|به)|نشانی *[:：]|ادرس *[:：]|ساعت (?:کاری|فعالیت|پاسخ ?گویی)|مشاهده *[:：]""",
    ), 2)
    private val feedback = Cue(phrase(
        """نظرسنجی|(?:ثبت|درج|ارسال) (?:نظر|امتیاز|دیدگاه)|رضایت ?سنجی|ارزیابی (?:کیفیت|تجربه)|""" +
            """(?:اقامتگاه|سفر|سفارش|تجربه)(?:ت|تان|تون| شما)? چطور بود""",
    ), 3)
    private val customerContext = Cue(phrase(
        """(?:کیفیت|بهبود|رضایت از) (?:خدمت|سرویس|رویداد)|مشتری (?:بعدی|دیگر)|رضایت (?:شما|مشتری)|""" +
            """تجربه (?:سفر|خرید|اقامت|سفارش)|(?:اقامتگاه|سفر|سفارش)(?:تان|تون| شما)|""" +
            """(?:پس|بعد) از (?:خرید|تحویل|اقامت|سفر)|زمان ارزشمند(?:تان)?|وقت ارزشمند|شرکت ?کننده عزیز|""" +
            """بهبود عملکرد مجموعه|ارایه خدمت بهتر|کیفیت پوشش|عنوان خدمت دریافت شده""",
    ), 2)
    private val feedbackRequest = Cue(phrase(
        """(?:نظر|دیدگاه|امتیاز)(?:تان|تون| شما| خود)? (?:را|رو) (?:ثبت|ارسال|اعلام) (?:کنید|کنین)|""" +
            """(?:از شما )?دعوت می ?کنیم|نظر شما ارزشمند است|چراغ راه|برای (?:ثبت|شرکت در)|چند دقیقه از وقت|""" +
            """ممنون می ?شیم|اختصاص زمان|شرکت (?:کنید|فرمایید|نمایید|نموده)|با شرکت در|""" +
            """ثبت (?:امتیاز|نظر) *(?=[:：]|${LINK})""",
    ), 2)
    private val grocery = Cue(phrase(
        """میوه(?: های)? (?:تابستونی|تابستانی|تازه)|(?:میوه و )?سبزیجات دست ?چین|(?:غذا|منوی) جدید|""" +
            """گوشت و اجیل|محصول پروتیینی|فروشگاه زنجیره ?ای|هایپرمارکت|سوپرمارکت|رستوران|کترینگ|""" +
            """(?:تپسی|اسنپ) ?فود|اکالا|سفارش غذا|(?:چیکن|پیتزا) (?:خانوادگی|فامیلی)""",
    ), 3)
    private val foodPitch = Cue(phrase(
        """شکار تخفیف|سوپر ?تخفیف|یاداوری خوشمزه|تخفیفت سر ?جاشه|بدون سقف|ارسال (?:همیشه )?رایگان|""" +
            """قسطی بگیر(?:ید)?|قسطی از|منوی جدید|تنوع (?:منو|محصول)|تا [0-9]{1,3} درصد تخفیف|فقط تا (?:جمعه|امشب)""",
    ), 2)
    private val order = Cue(phrase(
        """(?:برای )?سفارش(?: انواع| تلفنی| انلاین| *[:：]? *[0-9])|سفارش (?:کنید|بدهید|بده)|خرید (?:کنید|انلاین|با ارسال)|""" +
            """(?:ثبت|مشاهده) سفارش|(?:برای|جهت) (?:خرید|سفارش)|(?:کد تخفیف|شماره سفارش|تماس) *[:：]|""" +
            """(?:کد *[0-9]{1,3} *درصد|درخواست اعتبار|از دستش نده|از (?:تپسی|اسنپ) ?فود بگیرید)""",
    ), 2)
    private val travel = Cue(phrase(
        """هتل(?: های)?(?: پرطرفدار| دلخواه)?|اقامتگاه(?: های)?|ویلا(?:های)?|رزرو بلی(?:ط|ت) داخلی|""" +
            """(?:تور|سفر) (?:زیارتی|تفریحی)|ایرلاین|پرواز [\p{L}]{2,18} *[-–]|قطار (?:مسافری|گردشگری)""",
    ), 3)
    private val availability = Cue(phrase(
        """زودتر پر می ?شو(?:ند|ن)|در حال پر شدن|قبل از تکمیل ظرفیت|هنوز فرصت هست|""" +
            """بهترین اقامتگاه|انتخاب متنوع|تنوع (?:در|تاریخ|ایرلاین|قیمت|مقصد)|با خیال راحت|ظرفیت محدود|""" +
            """ویژه (?:نوروز|تعطیلات|شهریور)|لیست کامل هتل|به موقع""",
    ), 2)
    private val bookingAction = Cue(phrase(
        """رزرو (?:کن(?:ید|ین)?|انلاین)|(?:برای|جهت) رزرو|رزرو (?:هتل|اقامتگاه|بلیت|بلیط)(?: دلخواه(?:ت|تان)?)?|""" +
            """مقصد(?:ت|تان|تون)? (?:را|رو) انتخاب (?:کنید|کن)|مشاهده (?:اقامتگاه|هتل|مقاصد)|""" +
            """جا بگیرید|جستجوی (?:هتل|پرواز|بلیط|بلیت)""",
    ), 2)
    private val digital = Cue(phrase(
        """وردپرس|wordpress|سئو|seo|طراحی سایت|سرعت سایت(?:ت|تان)?|میزبانی وب|هاست|دامنه|تبلیغات دیجیتال|""" +
            """(?:کانال|ربات) (?:تلگرام|اموزشی)|(?:اشتراک|طرح) سالانه|پلتفرم (?:اموزشی|دیجیتال)|جامعه یادگیری""",
    ), 3)
    private val acquisition = Cue(phrase(
        """چک ?لیست رایگان|اموزش رایگان|ضبط جدید|دوره جامع|درامد (?:طراحی|سئو)|دسترسی نامحدود|""" +
            """دوست هم ?مسیر|تخفیف اشتراک|خبر خوب|قابلیت جدید|(?:افزایش|بالا بردن) سرعت|حیف نیست|""" +
            """(?:اشتراک|دوره) (?:ویژه|رایگان|ازمایشی)|(?:سرویس|ربات) (?:جدید|برای شما فعال شد)|""" +
            """(?:اخرین|بنر) تخفیف|تخفیف (?:داره|دارد)""",
    ), 2)
    private val digitalAction = Cue(phrase(
        """(?:دانلود|دریافت|مشاهده) (?:رایگان|چک ?لیست|دوره|سرفصل|اموزش)|(?:همین حالا )?(?:عضو|مشترک) شوید|""" +
            """بزن بریم|کلیک کنید|شروع کنید|(?:کانال|ربات|راهنما) *[:：]|ثبتنام (?:کنید|دوره)|""" +
            """(?:برای|جهت) (?:شروع|عضویت|دانلود)|بخوانید|ببینید|سرفصل(?: ها)? *[:：]|چک ?لیست و سرفصل(?: ها)?|""" +
            """کانال تلگرام|در تلگرام|تلگرام [\p{L}]{2,18}|(?:اموزش|راهنمای) رایگان""",
    ), 2)
    private val healthClaim = Cue(phrase(
        """تقویتی ویژه|حتی (?:دیابتی|فشارخونی)(?: ها|ها)?|(?:علاج|درمان) (?:تضمینی|قطعی)|""" +
            """(?:مکمل|محصول) (?:تقویتی|لاغری|پوست و مو)|(?:پاکسازی|جوان ?سازی) پوست|""" +
            """(?:سفید کردن|لمینت|ایمپلنت) دندان|لیزر (?:مو|پوست)|تناسب اندام|خدمات زیبایی""",
    ), 4)
    private val consult = Cue(phrase(
        """مشاوره (?:رایگان|تخصصی)|(?:مشاوره|تماس|رزرو) *(?=[:：]|[0-9])|""" +
            """(?:مناسب|بی خطر) برای (?:دیابتی|فشارخونی)(?: ها|ها)?|(?:بدون|کمترین) عوارض""",
    ), 3)
    private val tel = Cue(phrase("""(?:\+?98|0)[0-9]{9,10}"""), 2)
    private val play = Cue(phrase(
        """قرعهکشی(?: هفتگی| ماهانه)?|مسابقه (?:بزرگ +)?[«"]?(?:سریال|تلویزیونی|هفتگی)|(?:تعداد )?برندگان(?: تا الان)?|""" +
            """[0-9]{1,7} *امین نفر(?:ی)?|[0-9]{1,7} *برنده|جشنواره سود دو نفره|گردونه شانس|جشنواره تابستانی|""" +
            """امتیاز ?گیری در باشگاه|طلات [0-9]{1,6} برابر می ?ش(?:ه|ود)""",
    ), 3)
    private val prize = Cue(phrase(
        """(?:جایزه|جوایز|جوائز) ارزنده|(?:ایفون|گوشی|طلا) جایزه|[0-9]{1,3} درصد (?:تخفیف(?:ه)?|در زنگ تخفیف(?:ه)?)|""" +
            """برنده گوشی|نفر بعدی تویی|شانس (?:چند|دو|سه|[0-9]{1,6}) برابر|""" +
            """(?:طلات|امتیازت|امتیاز(?:تان|تون)?)[^.!؟؛;\n]{0,20} برابر|(?:برنده|جایزه) (?:شو(?:ید)?|ببر(?:ید)?)""",
    ), 2)
    private val enter = Cue(phrase(
        """(?:برای|جهت) شرکت|(?:با|به ازای|پس از) (?:هر (?:بار )?|اولین )?(?:دعوت|خرید|شارژ کیف پول|عضویت)|""" +
            """(?:هر|[0-9]{1,4}) دعوت|فعالسازی +اهنگ پیشواز|""" +
            """(?:دوست(?:ان)?|رفقات(?:ون)?) (?:را|رو) دعوت|در (?:مسابقه|قرعهکشی) شرکت (?:کنید|کن)|""" +
            """(?:دعوت|عضویت|ثبتنام) *(?=[:：]|${LINK})|به خانواده بزرگ [^.!؟؛;\n]{2,28} بپیوندید|شمارهگیری""",
    ), 2)
    private val contestRecap = Cue(phrase("""[0-9]{1,7} *برنده|تعداد برندگان|برندگان تا الان"""), 2)
    private val viewerOrdinal = Cue(phrase("""[0-9]{1,7} *امین نفر(?:ی)?"""), 4)
    private val giveawayResult = Cue(phrase("""تعداد برندگان *[0-9]{1,3} درصد"""), 3)
    private val dealRound = Cue(phrase("""تا [0-9]{1,3} درصد در زنگ تخفیف(?:ه)?"""), 4)
    private val winnerCount = Cue(phrase("""[0-9]{1,7} *برنده تا الان"""), 3)
    private val ringbackDraw = Cue(phrase("""قرعهکشی (?:هفتگی|ماهانه) *[«"]?پیشواز"""), 4)
    private val ringbackAction = Cue(phrase(
        """ارسال کد ?به *[0-9]{3,8}|با ?فعالسازی +اهنگ پیشواز""",
    ), 3)
    private val release = Cue(phrase("""ضبط جدید|قسمت جدید|چک ?لیست رایگان|درامد (?:طراحی|سئو)"""), 3)
    private val directLink = Cue(phrase("""${LINK}"""), 2)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(business, outreach, details, WEB) ->
            ContextualPromotions.Match(ClassificationReason.BRAND_OUTREACH, ClassificationReason.LINKED_OFFER)
        evidence.matches(feedback, customerContext, feedbackRequest, PURCHASE) ->
            ContextualPromotions.Match(ClassificationReason.SURVEY_INVITATION, ClassificationReason.BRAND_OUTREACH)
        evidence.matches(grocery, foodPitch, order) ->
            ContextualPromotions.Match(ClassificationReason.DELIVERY_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(travel, availability, bookingAction, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(digital, acquisition, digitalAction, WEB) || evidence.matches(digital, release, directLink) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.LINKED_OFFER)
        evidence.matches(healthClaim, consult, tel) || evidence.matches(healthClaim, consult, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(prize, play, enter) || evidence.matches(play, contestRecap, prize, WEB) ||
            evidence.matches(viewerOrdinal, giveawayResult, route = WEB) ||
            evidence.matches(dealRound, winnerCount, route = WEB) || evidence.matches(ringbackDraw, ringbackAction) ->
            ContextualPromotions.Match(ClassificationReason.SWEEPSTAKES, ClassificationReason.QUALIFYING_PURCHASE)
        else -> null
    }
}
