package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object DigitalDiscoveryCampaigns {
    private const val LINK = ClassificationText.LINK
    private val media = Cue(phrase(
        """سریال(?:ی)?|فیلم سینمایی|قسمت (?:جدید|تازه|اول|اخر)|انیمیشن|بازی انلاین|موسیقی|""" +
            """سانس (?:سینما|کنسرت)|(?:پخش|تماشای) انلاین|فیلم و سریال|streaming|new episodes?""",
    ), 3)
    private val viewing = Cue(phrase(
        """تماشا (?:کنید|بفرمایید)|(?:تماشا|پخش|مشاهده) *(?=[:：]|$LINK)|""" +
            """(?:این قسمت|قسمت بعد|همه قسمت(?: ها)?) را ببینید|برای تماشا|""" +
            """(?:اکنون|رایگان) ببینید|(?:را|رو) [^.!؟؛;\n]{0,32} ببینید|watch now|start streaming""",
    ), 3)
    private val mediaAccess = Cue(phrase(
        """بدون (?:نیاز به )?(?:خرید )?اشتراک|(?:با|بدون) احتساب ترافیک|اشتراک(?:ی)? (?:ماهانه|سالانه|رایگان|هدیه|ازمایشی)|""" +
            """تماشای رایگان|رایگان تماشا کنید|ترافیک (?:رایگان|نیمبها)|نیمبها|اینترنت (?:رایگان|نیمبها)|""" +
            """(?:نسخه|دوره) ازمایشی|""" +
            """(?:تخفیف|خرید) اشتراک|دسترسی نامحدود|free streaming|free trial""",
    ), 2)
    private val screening = Cue(phrase(
        """(?:پخش|اکران) (?:اختصاصی|انلاین)|(?:فیلم|سریال) اختصاصی|(?:اولین|جدیدترین) قسمت|""" +
            """فصل (?:تازه|جدید)|همه قسمت(?: ها)?|اکران خانگی""",
    ), 3)
    private val subscriptionIncentive = Cue(phrase(
        """(?:ترافیک|اینترنت) (?:رایگان|نیمبها)|بدون (?:نیاز به )?(?:خرید )?اشتراک|(?:کد|با) تخفیف|تماشای رایگان""",
    ), 2)
    private val screeningVoucher = Cue(phrase(
        """کد تخفیف (?:ویژه|اختصاصی|کاربران)|کد تخفیف *[:：] *[a-z0-9][a-z0-9_-]{2,23}""",
    ), 4)
    private val software = Cue(phrase(
        """اپلیکیشن|نرم ?افزار|برنامه (?:موبایل|اندروید|ایفون)|افزونه|وردپرس|پنل پیامک|سرویس ابری|""" +
            """سرور مجازی|هاست|میزبانی وب|ابزار (?:انلاین|هوشمند)|(?:android|ios) app""",
    ), 3)
    private val softwareAcquisition = Cue(phrase(
        """(?:نصب|دانلود|امتحان|تجربه) کنید|(?:نصب|دانلود) *(?=[:：]|$LINK)|""" +
            """از (?:کافه ?بازار|مایکت|گوگل ?پلی|اپ ?استور) (?:دانلود|دریافت|نصب)|""" +
            """برای (?:نصب|دانلود)|(?:download|install|try) (?:now|for free)""",
    ), 3)
    private val softwarePitch = Cue(phrase(
        """(?:قابلیت(?: ?های)?|امکان(?: ?های)?|امکانات) (?:تازه|جدید)|رونمایی از|(?:افتتاح|معرفی) (?:پلتفرم|سرویس)|""" +
            """(?:نسخه|پلن|اشتراک) (?:ازمایشی|رایگان)|بدون هزینه امتحان|امکانات بیشتر|اولین نصب|""" +
            """(?:هدیه|پاداش) (?:برای |با )?نصب|(?:کد|تخفیف) اولین خرید|(?:فقط|تنها) در اپلیکیشن|free trial|new features?""",
    ), 2)
    private val jobDiscovery = Cue(phrase(
        """دسترسی به (?:جدیدترین|همه) (?:فرصت|موقعیت|اگهی)(?: ?های)? (?:شغلی|استخدامی)|""" +
            """(?:فرصت|موقعیت|اگهی)(?: ?های)? شغلی (?:به روز|جدید|منتخب)|هر روز فرصت(?: ?های)? تازه""",
    ), 4)
    private val training = Cue(phrase(
        """وبینار|کارگاه (?:اموزشی|تخصصی|مهارتی)|دوره (?:اموزشی|انلاین|تخصصی|مهارتی|(?:رایگان )?اموزش)|بوت ?کمپ|مستر ?کلاس|""" +
            """(?:کلاس|اموزش) (?:مکالمه|کنکور|برنامه نویسی|زبان)|سمینار|جلسه معرفی دوره""",
    ), 3)
    private val enrollment = Cue(phrase(
        """(?:برای|جهت|لینک) (?:ثبتنام|شرکت در دوره)|ثبتنام کنید|ثبتنام(?: رایگان)? *(?=[:：]|$LINK)|""" +
            """رزرو (?:صندلی|جایگاه)|اطلاعات بیشتر *(?=[:：]|$LINK)|شرکت کنید|بپیوندید|enroll now""",
    ), 3)
    private val courseTerms = Cue(phrase(
        """مهلت (?:ثبتنام|شرکت)|ظرفیت محدود|تا تکمیل ظرفیت|(?:مدرک|گواهی(?: ?نامه)?) معتبر|سرفصل(?: ?ها)?|""" +
            """(?:شرکت|اموزش|ثبتنام) رایگان|تخفیف|هزینه (?:دوره|ثبتنام)|پیش ثبتنام|از صفر تا صد|""" +
            """(?:به صورت|برای اولین بار) رایگان|تخفیف (?:هنرجویان|دانشجویان)""",
    ), 2)
    private val paidCourse = Cue(phrase(
        """(?:قیمت|هزینه) دوره|خرید دوره|(?:قیمت|هزینه) (?:ثبتنام|اموزش)|تخفیف (?:دوره|اموزش|ثبتنام)""",
    ), 3)
    private val courseAudience = Cue(phrase(
        """ویژه (?:علاقه مندان|دانشجویان|داوطلبان|هنرجویان|متقاضیان)|(?:تمرین|پروژه) عملی|""" +
            """(?:اموزش|یادگیری) از صفر|تخفیف (?:تا|ویژه)|مهلت استفاده|پس از (?:امشب|مهلت) افزایش قیمت""",
    ), 2)
    private val hiring = Cue(phrase(
        """استخدام|جذب (?:نیرو|همکار)|فرصت(?: ?های)? (?:شغلی|استخدامی)|موقعیت(?: ?های)? شغلی|""" +
            """همکار می پذیریم|تکمیل کادر|دعوت به همکاری|کاریابی|کارجوی(?:ان)?""",
    ), 3)
    private val application = Cue(phrase(
        """ارسال رزومه|رزومه(?: ?تان)? (?:خود )?(?:را |رو )?(?:بفرستید|ارسال کنید)|ثبت درخواست همکاری|""" +
            """(?:مشاهده|دیدن) (?:همه |تمام )?(?:فرصت|موقعیت)(?: ?های)? (?:شغلی|استخدامی)|برای درخواست همکاری|apply now""",
    ), 3)
    private val openRole = Cue(phrase(
        """حقوق ثابت|بیمه تامین اجتماعی|مزایای شغلی|پورسانت|پاره ?وقت|تمام ?وقت|دورکاری|از راه دور|""" +
            """همه (?:افراد|علاقه مندان)|(?:فرصت|مهلت) ارسال|تا تکمیل ظرفیت|دعوت عمومی|بدون سابقه کار""",
    ), 2)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(media, viewing, mediaAccess, WEB) ||
            evidence.matches(screening, mediaAccess, subscriptionIncentive, WEB) ||
            evidence.matches(media, mediaAccess, subscriptionIncentive, WEB) ->
            ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.SUBSCRIPTION_OFFER)
        evidence.matches(screening, screeningVoucher, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.VOUCHER_CODE)
        evidence.matches(software, softwareAcquisition, softwarePitch, WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(jobDiscovery, softwareAcquisition, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(training, enrollment, courseTerms, WEB) ||
            evidence.matches(paidCourse, enrollment, courseAudience, WEB) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(hiring, application, openRole, WEB) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        else -> null
    }
}
