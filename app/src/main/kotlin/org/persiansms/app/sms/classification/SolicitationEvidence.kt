package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.CONTACT
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object SolicitationEvidence {
    private val subject = Cue(phrase(
        """${ServiceVocabulary.LOCAL_SERVICE}|فروشگاه|نمایشگاه|مراکز? خرید|تولیدی|نمایندگی|محصول|کالا|پکیج|""" +
            """اشتراک|عضویت|شبکه اجتماعی|اپلیکیشن|افزونه|پنل پیامک|سرویس ارسال|نرم ?افزار|ترید|کارگزاری|سرمایه ?گذاری|""" +
            """مشاوره|وبینار|بوت ?کمپ|کارگاه|دوره|اموزش|ثبتنام|فراخوان|فرصت شغلی|جذب نیرو|استخدام|""" +
            """کنسرت|بلیت|بلیط|فیلم|سریال|نمایش|اکران|پخش|رزرو|ویلا|اقامتگاه|هتل|پرواز|تور|مهاجرت|ویزا|""" +
            """بیمه|بسته|سیم ?کارت|شارژ|رومینگ|لوازم|دکور|مسکن|املاک|جشنواره|افتتاح|تخفیف""",
    ), 2)
    private val commercialAction = Cue(phrase(
        """بخرید|بگیرید|بیایید|بفروشید|(?:خرید|سفارش|تمدید|رزرو|نصب|ثبتنام|عضویت|فعالسازی|تماشا|معامله) (?:کنید|بزنید|بگیرید|شوید)|""" +
            """(?:ثبت|ارسال|تکمیل) (?:درخواست|رزومه|مشخصات|فرم)|درخواست خود را ثبت کنید|سفارش (?:دهید|بدهید|بدید)|""" +
            """(?:شرکت|مشارکت) کنید|(?:ثبتنام|پیشفروش|فروش بلی[تط]) (?:اغاز|شروع) شد|""" +
            """برای (?:خرید|سفارش|ثبتنام|رزرو|مشاوره|درخواست اعتبار)|(?:دریافت|درخواست) (?:پیشنهاد|اعتبار|وام|مشاوره)""",
    ), 3)
    private val response = Cue(phrase(
        """(?:ارسال|بفرستید|بفرست|بزنید) *[:=：]? *(?:عدد |کد )?[0-9]{1,5}|""" +
            """(?:عدد|کد) *[:=：]? *[0-9]{1,5} *(?:(?:را|رو) *)?(?:ارسال(?: کنید)?|بفرست(?:ید)?)|""" +
            """تماس (?:بگیرید|حاصل (?:کنید|فرمایید))|برای (?:مشاوره|اطلاعات بیشتر)|کلیک کنید""",
    ), 3)
    private val commercialBenefit = Cue(phrase(
        """تخفیف|حراج|کشبک|کوپن|قرعهکشی|جایزه|پاداش|ارسال رایگان|مشاوره رایگان|هدیه خرید|""" +
            """بدون (?:بهره|کارمزد|پیش ?پرداخت|ضامن|وثیقه|چک|اجرت)|قسطی|زیر قیمت|""" +
            """قیمت (?:ویژه|همکاری|عمده|پارسال|کمتر|بهتر)|هزینه (?:کمتر|پایین ?تر)|ارزان(?: ?تر| ?ترین)?|""" +
            """مزیت (?:ویژه|رقابتی)|فرصت (?:محدود|استثنایی)|(?:فقط|تنها) (?:امروز|امشب|تا (?:امروز|فردا|پایان))""",
    ), 2)
    private val offerTerms = Cue(phrase(
        """${CommercialTerms.PRICE}|${CommercialTerms.PERCENT}|(?:قیمت|تعرفه|هزینه)[ :=]+${CommercialTerms.VALUE}|""" +
            """[0-9]{1,3} *(?:قسط|ماهه|مرحله)|(?:اولین|حداقل) (?:خرید|پرداخت|رزرو)""",
    ), 2)
    private val availability = Cue(phrase(
        """(?:کالکشن|مجموعه|قابلیت|خدمت|محصول|قسمت|دوره|شعبه|طرح|امکان) جدید|""" +
            """عرضه (?:شد|جدید)|افتتاح|فروش ویژه|(?:به تازگی|برای اولین بار)|اکنون|""" +
            """(?:ظرفیت|موجودی) محدود|تا تکمیل ظرفیت|(?:جا|از دست) نمانید|اخرین فرصت""",
    ), 2)
    private val comparison = Cue(phrase(
        """(?:پول|هزینه)(?: [\p{L}]{1,26}){0,6} نده(?:ید|ی)?|به جای (?:پرداخت|خرید|هزینه)|""" +
            """چرا (?:بیشتر|تا این حد) (?:پول |هزینه )?(?:بدهید|بپردازید|بده)|همان (?:کیفیت|نتیجه) با هزینه کمتر""",
    ), 3)
    private val expectedBenefit = Cue(phrase(
        """(?:این|همین|همان) (?:نتیجه|کیفیت|امکانات)|(?:کاهش|صرفهجویی در) (?:هزینه|زمان)|""" +
            """(?:اثر|نتیجه) (?:ماندگار|دائمی|دایمی|بهتر|سریع)|تضمین (?:نتیجه|کیفیت|بازگشت)|""" +
            """بدون (?:محدودیت|دردسر|معطلی)|صاف|دائمی|دایمی|اقتصادی""",
    ), 2)
    private val limitedOffer = Cue(phrase(
        """حراج|پیشفروش|افتتاح|جشنواره فروش|فروش ویژه|انبار ?تکانی|(?:جمعه|هفته) سیاه|""" +
            """قبل از گرانی|قیمت شکست(?:ه)?|به قیمت پارسال|از تولید به مصرف""",
    ), 3)
    private val serviceDescription = Cue(phrase(
        """ارسال (?:کد|رمز) (?:یک ?بار ?مصرف|تایید)|پنل پیامک|درگاه پرداخت|میزبانی وب|سرور (?:مجازی|اختصاصی)|""" +
            """احراز هویت پیامکی|پرداخت امن|بسته (?:اینترنت|مکالمه)|سیم ?کارت|رومینگ|نسل پنجم|5g|فضای ابری""",
    ), 3)
    private val prospect = Cue(phrase(
        """کسب و کار|فروشنده|برای مشتری|کاربران جدید|شروع رایگان|بدون نیاز به|هزینه کمتر|با شمارهگیری|""" +
            """مشتری جذب|ارسال انبوه|افزایش فروش|(?:راه ?اندازی|طراحی) (?:وبسایت|فروشگاه)|""" +
            """رونمایی|به دنیای|(?:دسترسی|اطلاعات) (?:اسان|بیشتر)|(?:بهترین|جدیدترین) (?:قیمت|خدمت)""",
    ), 2)
    private val publicSurvey = Cue(phrase(
        """(?:نظرسنجی|نظر ?سنجی) (?:عمومی|ملی|سراسری|مردمی|انلاین)|نظر همه|شهروندان گرامی|""" +
            """(?:نظرسنجی|نظر ?سنجی) درباره (?:محصولات جدید|قابلیت های جدید|خدمت جدید)""",
    ), 4)
    private val surveyAction = Cue(phrase(
        """(?:نظر|رای|دیدگاه) (?:خود |خودتان )?(?:را )?(?:ثبت|ارسال) کنید|(?:شرکت|مشارکت) کنید|پرسشنامه را تکمیل کنید""",
    ), 3)
    private val feedbackRequest = Cue(phrase(
        """(?:تجربه|نظر|دیدگاه) (?:خرید |شخصی )?(?:خود|شما|تان)|تجربه(?: ?تان)? (?:را|رو)|""" +
            """از شما دعوت می ?کنیم|بهبود (?:کیفیت |ارایه )?خدمت""",
    ), 3)
    private val feedbackChannel = Cue(phrase(
        """(?:از طریق |روی )?لینک زیر|نظرسنجی|به اشتراک بگذارید|به (?:ما|اطلاع ما) (?:بگویید|برسانید)|""" +
            """(?:پاسخ|امتیاز) (?:دهید|بدهید)|نظر(?: ?تان|تون) (?:را|رو) (?:بگویید|ثبت کنید)""",
    ), 2)
    private val publicFeedback = Cue(phrase(
        """(?:برای|در راستای) (?:ارایه|بهبود) (?:کیفیت |سطح )?خدمت|خرید (?:انلاین|از فروشگاه)|""" +
            """(?:محصول|خدمت|امکانات) (?:جدید|بهتر)|(?:بهتر|بهترین) شدن|نظرسنجی|نظر ?سنجی""",
    ), 2)
    private val surveyTiedToEvent = phrase(
        """(?:تاریخ|مورخ) +[0-9]{2,4}[/-][0-9]{1,2}[/-][0-9]{1,2}|""" +
            """(?:شماره|کد|شناسه) (?:سفارش|درخواست|پیگیری|خرید|رزرو) *[:=：]? *[0-9]{4,24}|""" +
            """(?:درباره|در مورد) (?:سفارش|ویزیت|نوبت|خدمت دریافت شده)|از (?:خرید|سفارش|انتخاب) (?:شما|تان) (?:متشکریم|سپاسگزاریم)""",
    )
    private val dataBundle = Cue(phrase(
        """[0-9]{1,4} *(?:گیگ(?:ابایت)?|مگابایت|gb|mb)|بسته (?:اینترنت|مکالمه|ترکیبی|رومینگ)(?:ی)?""",
    ), 2)
    private val bundleActivation = Cue(phrase(
        """(?:برای|روش|اموزش|نحوه) (?:خرید و )?فعالسازی|(?:خرید|مشاهده) و (?:فعال|فعالسازی)|""" +
            """(?:خرید|فعالسازی) بسته|از طریق شمارهگیری|(?:کد|شماره) دستوری|(?:فعالسازی|خرید) از (?:طریق |بخش )?""",
    ), 3)
    private val bundlePitch = Cue(phrase(
        """${CommercialTerms.PRICE}|(?:پیشنهاد|بسته|طرح) (?:روز|امروز|ویژه|منتخب|جدید)|""" +
            """(?:نامحدود|بدون محدودیت|حجم بیشتر)|(?:خرید|تعرفه) به صرفه|(?:تخفیف|هدیه) ویژه""",
    ), 2)
    private val admission = Cue(phrase(
        """(?:تحصیل|مدرک|پذیرش|اموزش) (?:دانشگاهی|دانشگاه|تخصصی|مهارتی)|(?:ارتقا|اخذ|دریافت) مدرک|""" +
            """بدون کنکور|پذیرش (?:دانشجو|بدون ازمون)|(?:کارگاه|وبینار|دوره|بوت ?کمپ|کلاس)""",
    ), 2)
    private val enrollment = Cue(phrase(
        """(?:شروع|اغاز) (?:ثبتنام|پذیرش)|ثبتنام (?:کنید|و مشاوره)|(?:جهت|برای) (?:اطلاعات بیشتر|مشاوره|ثبتنام)|""" +
            """(?:ارتقای|ورود به) بازار کار|دریافت مدرک|شرایط (?:ثبتنام|پذیرش)|(?:اطلاعات|توضیحات) (?:ارسال|بفرست)""",
    ), 3)
    private val admissionPitch = Cue(phrase(
        """فرصت محدود|ظرفیت محدود|بازار کار|مورد تایید|قابل ترجمه|(?:کوتاه ?ترین|کمترین) زمان|پرداخت اقساطی|""" +
            """مشاوره|بدون کنکور|به صورت مجازی|شروع (?:فصل|ترم)""",
    ), 2)
    private val downloadTarget = Cue(phrase(
        """اپلیکیشن|برنامه (?:اندروید|ایفون|موبایل)|نرم افزار|نسخه جدید|اندروید|ایفون|نسخه وب|وب اپلیکیشن""",
    ), 3)
    private val downloadPrompt = Cue(phrase(
        """(?:نصب|دانلود) (?:کنید|مستقیم|رایگان|از|برای)|لینک (?:نصب|دانلود)|(?:از|برای) (?:دانلود|نصب)|""" +
            """دریافت اپلیکیشن|به ?روز ?رسانی کنید""",
    ), 4)
    private val mediaProgram = Cue(phrase(
        """فیلم|سریال|مستند|قسمت (?:بعد|جدید|اول|دوم|[0-9]{1,3})|اکران|سینمای انلاین|نمایش خانگی|""" +
            """بلیت|بلیط|کنسرت|پخش (?:زنده|انلاین)""",
    ), 2)
    private val mediaAction = Cue(phrase(
        """(?:خرید|رزرو) بلی[تط]|(?:هم اکنون |رایگان )?تماشا کنید|لینک تماشا|(?:ببینید|بخونید|تماشا)|""" +
            """فروش (?:بلیت|بلیط)|امشب (?:ببینید|تماشا کنید)|(?:از دست ندهید|تماشا را شروع کنید)""",
    ), 3)
    private val mediaDetails = Cue(phrase(
        """قسمت|پخش|اکران|سانس|ساعت [0-9]{1,2}|در (?:سینما|سالن|شبکه)|رایگان|هم اکنون|امشب|""" +
            """تاریخ (?:برگزاری|اکران)|اخر هفته|این (?:هفته|جمعه)|تمدید شد""",
    ), 2)
    private val redemptionCode = Cue(phrase(
        """(?:کد (?:تخفیف|هدیه|کوپن)|کوپن|voucher code) *[:=：]? *[a-z0-9][a-z0-9_-]{2,23}|""" +
            """(?:کد|coupon) *[:=：] *[a-z0-9][a-z0-9_-]{2,23}""",
    ), 3)
    private val redemptionCondition = Cue(phrase(
        """(?:روی|برای) (?:سبدخرید|خرید) [0-9]|(?:حداقل|کف|شرط) (?:خرید|سفارش)|""" +
            """فقط در (?:درگاه|اپلیکیشن|صفحه)|از [0-9] (?:خرید|سفارش)|(?:اولین|هر) (?:خرید|سفارش)""",
    ), 2)
    private val numericBenefit = Cue(phrase(
        """[0-9]{1,3} *درصد|[0-9]{1,7} *(?:هزار|میلیون|تومان) (?:تخفیف|هدیه|اعتبار)|""" +
            """(?:تخفیف|هدیه|اعتبار) [0-9]{1,7} *(?:هزار|میلیون|تومان)""",
    ), 2)
    private val membershipPitch = Cue(phrase(
        """باشگاه مشتری|اعتبار تولد|هدیه تولد|مزایای عضویت|خرید قسطی|پیشنهاد ویژه شما|کاربران جدید|امتیاز وفاداری""",
    ), 2)
    private val claimInstruction = Cue(phrase(
        """(?:هدیه|امتیاز|اعتبار)(?: (?:خود|شما))? (?:را|رو) (?:دریافت|فعال|خرج|مصرف) کنید|دریافت هدیه|""" +
            """(?:برای|جهت) (?:دریافت|فعالسازی) (?:هدیه|اعتبار)|(?:عضو|مشترک) شوید|معرفی (?:دوست|دوستان)""",
    ), 3)

    fun comparisonOffer(evidence: CampaignEvidence): Boolean =
        evidence.matches(comparison, response, expectedBenefit)

    fun advertisesAuthentication(evidence: CampaignEvidence): Boolean =
        evidence.matches(serviceDescription, commercialAction, commercialBenefit) ||
            evidence.matches(serviceDescription, commercialAction, prospect) ||
            evidence.matches(serviceDescription, response, commercialBenefit)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        comparisonOffer(evidence) ->
            ContextualPromotions.Match(ClassificationReason.COMPARATIVE_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(publicSurvey, surveyAction) ->
            ContextualPromotions.Match(ClassificationReason.SURVEY_INVITATION, ClassificationReason.BRAND_OUTREACH)
        !surveyTiedToEvent.containsMatchIn(evidence.text) &&
            evidence.matches(feedbackRequest, feedbackChannel, publicFeedback, WEB) ->
            ContextualPromotions.Match(ClassificationReason.SURVEY_INVITATION, ClassificationReason.BRAND_OUTREACH)
        evidence.matches(dataBundle, bundleActivation, bundlePitch, PURCHASE) ->
            ContextualPromotions.Match(ClassificationReason.PACKAGE_OFFER, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        evidence.matches(admission, enrollment, admissionPitch) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(redemptionCode, redemptionCondition, numericBenefit) ->
            ContextualPromotions.Match(ClassificationReason.CONDITIONAL_REWARD, ClassificationReason.QUALIFYING_PURCHASE)
        evidence.matches(membershipPitch, claimInstruction, commercialBenefit, PURCHASE) ->
            ContextualPromotions.Match(ClassificationReason.PURCHASE_INCENTIVE, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(mediaProgram, mediaAction, mediaDetails, WEB) ->
            ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(downloadTarget, downloadPrompt, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.PURCHASE_ACTION)
        advertisesAuthentication(evidence) ||
            evidence.matches(serviceDescription, availability, prospect, WEB) ->
            ContextualPromotions.Match(ClassificationReason.SERVICE_SOLICITATION, ClassificationReason.BRAND_OUTREACH)
        evidence.matches(subject, commercialAction, commercialBenefit) ||
            evidence.matches(RetailVocabulary.goods, commercialAction, commercialBenefit) ->
            ContextualPromotions.Match(ClassificationReason.PURCHASE_INCENTIVE, ClassificationReason.PURCHASE_ACTION, explicit = true)
        evidence.matches(subject, response, commercialBenefit) ||
            evidence.matches(subject, commercialAction, availability, WEB) ||
            evidence.matches(subject, commercialAction, offerTerms, CONTACT) ->
            ContextualPromotions.Match(ClassificationReason.SERVICE_SOLICITATION, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(limitedOffer, RetailVocabulary.goods, offerTerms) ||
            evidence.matches(limitedOffer, subject, offerTerms) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.COMMERCIAL_TERMS)
        else -> null
    }
}
