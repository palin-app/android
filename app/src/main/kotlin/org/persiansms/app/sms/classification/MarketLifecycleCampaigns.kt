package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object MarketLifecycleCampaigns {
    private val browsing = Cue(phrase(
        """سبدخرید(?: شما|ت|تون)?|سبد(?:ت|تون) هنوز|خرید ناتمام|انتخاب(?:تون|تان) (?:هنوز|منتظر)|""" +
            """(?:محصول|کالا)(?:یی|ی)? که (?:دیده اید|دیدید|دیدی|دیدین|مشاهده کردید)|""" +
            """(?:رو|را) که (?:دیروز|قبلا|اخیرا) (?:دیدی|دیدید|دیدین|مشاهده کردید)|""" +
            """(?:کالا|محصول) در (?:علاقه مندی|نشان شده)|بازدید اخیر|پیشنهاد(?:ی)? بر اساس (?:بازدید|جستجو|خرید)|""" +
            """recently viewed|abandoned cart|left in your cart|back in stock for you""",
    ), 4)
    private val followUp = Cue(phrase(
        """(?:سبد|خرید) (?:را |رو )?(?:تکمیل کنید|ادامه دهید)|منتظر(?:ته|تونه| شماست)|هنوز تصمیم نگرفت(?:ی|ید|ین)|""" +
            """هنوز انتخاب نکرد(?:ی|ید|ین)|دوباره موجود شد|(?:تعداد|موجودی)(?:ش|شون)? محدود (?:است|شده)|""" +
            """(?:برگرد|برگردید) و سفارش(?:ت|تان|تون)? (?:را|رو) (?:تکمیل|کامل) (?:کنید|کنین)|""" +
            """قیمت(?:ش|شان)? (?:کمتر شد|پایین امد|شکست)|(?:این بار|دوباره) به خرید برگرد(?:ید|ین)?|""" +
            """finish your purchase|complete checkout|price dropped""",
    ), 3)
    private val cartIncentive = Cue(phrase(
        """کد تخفیف|با تخفیف|(?:هدیه|کشبک|اعتبار) (?:خرید|بازگشت)|(?:ارسال|تحویل) رایگان|""" +
            """موجودی محدود|فروش ویژه|قیمت (?:ویژه|کمتر)|[0-9]{1,3} *درصد تخفیف""",
    ), 2)
    private val storefrontRoute = Cue(phrase(
        """(?:برگشت|بازگشت|ورود) به فروشگاه|(?:برای|لینک) (?:ادامه خرید|مشاهده سبدخرید)|""" +
            """(?:از|در) فروشگاه (?:انلاین|اینترنتی)""",
    ), 2)
    private val unsubmittedCheckout = Cue(phrase(
        """سبدخرید(?: شما|ت|تون|تان)? (?:هنوز )?پرداخت نشده|""" +
            """(?:سفارش|خرید|سبدخرید)(?:ت|تان|تون| شما)?(?: در [^.!؟؛;\n]{1,28}?)? """ +
            """(?:هنوز )?(?:نهایی|تکمیل) نشده|(?:کالا|محصول)(?: ?های)? در سبدخرید(?:ت|تان| شما)? باقی مانده""",
    ), 4)
    private val checkoutCompletion = Cue(phrase(
        """(?:سفارش|خرید|سبدخرید)(?:ت|تان|تون| شما| خود)? (?:را|رو) (?:نهایی|تکمیل|پرداخت) کن(?:ید|ین)?|""" +
            """(?:برای|لینک) (?:نهایی ?کردن|تکمیل|ادامه) (?:سفارش|خرید|سبدخرید)|""" +
            """(?:تکمیل|نهایی ?کردن) (?:خرید|سفارش|سبدخرید) *(?=[:：]|[ \n]{0,8}${ClassificationText.LINK})""",
    ), 3)
    private val recommendationSource = Cue(phrase(
        """(?:بر اساس|با توجه به|بنا به) (?:بازدید(?:های)?|خرید(?:های)?|جستجو(?:های)?) (?:اخیر|قبلی)(?: شما|تان)?|""" +
            """(?:بر اساس|با توجه به) (?:محصول|کالا)(?:اتی|هایی|ی)? که (?:قبلا |اخیرا )?(?:مشاهده کردید|دیدید|خریدید)|""" +
            """(?:چون|از انجایی که) [^.!؟؛;\n]{1,44} (?:خریدید|مشاهده کردید|جستجو کردید)|""" +
            """(?:از روی|با توجه به) (?:علاقه ?مندی(?:ها)?|کالاهای نشان ?شده)(?: ?تان| ?تون| شما)?|""" +
            """(?:محصول|کالا)(?:یی|هایی|ی)? که (?:بهشون |بهش )?علاقه (?:داشتی|داشتید|دارید)|""" +
            """based on (?:your )?(?:recent (?:views|searches|خرید)|what you (?:viewed|bought))|""" +
            """bar asase (?:bazdid|josteju|خرید)(?: haye)? (?:akhir|ghabli)(?: shoma)?""",
    ), 3)
    private val recommendation = Cue(phrase(
        """(?:پیشنهاد|انتخاب) (?:مخصوص|اختصاصی) (?:برای )?(?:شما|تو)|(?:به شما|برات(?:ون)?) پیشنهاد می ?کنیم|""" +
            """ممکن است (?:از|به) (?:این|محصول)|(?:گزینه|محصول|کالا)(?: ?های)? (?:مشابه|مرتبط)|""" +
            """(?:پیشنهاد|انتخاب)(?: ?های)? (?:جدید )?(?:برای شما|برات(?:ون)?) (?:داریم|اماده کردیم)|""" +
            """منتخب سلیقه (?:شما|تو)|recommended for you|you might also like|similar (?:products|items)|""" +
            """پیشنهاد (?:makhsoos|makhsus) (?:shoma|to)""",
    ), 2)
    private val discovery = Cue(phrase(
        """(?:برای|جهت) مشاهده و (?:خرید|سفارش) کلیک کنید|(?:برای|جهت) مشاهده (?:پیشنهاد|مجموعه|محصول|کالا|لیست)|(?:مجموعه|مدل|محصول|کالا)(?: ?های)? """ +
            """(?:را |رو )?(?:ببینید|بررسی کنید|امتحان کنید)|از (?:مجموعه|فروشگاه|ویترین) دیدن کنید|""" +
            """(?:مشاهده|دیدن) و (?:خرید|سفارش) *(?=[:：]|${ClassificationText.LINK})|(?:برای|لینک) دیدن (?:محصول|کالا|پیشنهاد)|""" +
            """browse (?:the |our )?(?:collection|selection)|explore (?:the |our )?(?:range|collection)|""" +
            """majmooe (?:ra|ro) ببینید""",
    ), 2)

    fun recommendationContext(text: String): String = discovery.pattern.replace(
        recommendation.pattern.replace(recommendationSource.pattern.replace(text, " "), " "),
        " ",
    )
    private val offerMoment = Cue(phrase(
        """(?:وقتشه|وقتش رسیده)|(?:واست|برات|برای شما) اماده(?: ?ست| است)|از دست(?:ش)? نده(?:ید|ین)?|""" +
            """دست خالی نمی ?ری(?:د|ن)?|مهمون (?:ما|خونه) باش(?:ید|ین)?|جدید(?:اش|اشون|هاش) رسید|""" +
            """فقط کافیه|می توانید دریافت کنید|شانس (?:استخدام|همکاری) دار(?:ی|ید|ین)|""" +
            """(?:محصول|کالای) جدید رسید|(?:پیشنهاد|انتخاب) (?:شخصی|اختصاصی|تازه)|تعداد(?:ش)? محدود|""" +
            """بخر(?:ید)? و ببر(?:ید)?|بفروش(?:ید)? و جایزه بگیر(?:ید)?|exclusive picks|limited stock|new arrivals""",
    ), 3)
    private val action = Cue(phrase(
        """(?:یه|یک) سفارش بده(?:ید|یدش)?|سفارش (?:بدید|بدهید|بده)|بخرید|خرید کنید|سفارش کنید|""" +
            """(?:فعالسازی|ثبتنام|عضویت|دانلود|نصب|تماشا|رزرو) (?:کنید|کنین)|""" +
            """(?:برای|جهت) (?:خرید|سفارش|ثبتنام|عضویت|رزرو|نصب|فعالسازی)|""" +
            """(?:ثبتنام|دانلود|خرید|رزرو)(?: انلاین)? *(?=[:：]|${ClassificationText.LINK})|""" +
            """شروع کنید|کلیک کنید|بزن بریم|book now|shop now|sign up now|try it free""",
    ), 3)
    private val incentive = Cue(phrase(
        """یه هدیه|از ما هدیه|مهمان ما|هدیه خرید|پاداش خرید|قیمت کاهش یافت|زیر قیمت|مزایای خرید|""" +
            """(?:اولین|نخستین) (?:خرید|سفر|سفارش|تراکنش|پرداخت|ورود)|ارسال رایگان|کوپن|""" +
            """(?:رایگان|نیمبها|به صرفه|محدود)|(?:خرید|اشتراک|ثبتنام) قسطی|(?:free trial|first order|cashback)""",
    ), 2)
    private val sector = Cue(phrase(
        """(?:مارکت ?پلیس|فروشگاه اینترنتی|هایپرمارکت|سوپرمارکت|دیجی ?کالا|digikala|اسنپ ?شاپ)|""" +
            """پوشاک|لباس|لوازم ارایشی|لوازم دیجیتال|گوشی (?:موبایل|کارکرده|ریفربیشد)|تجهیزات دست ?دوم|کالای استوک|""" +
            """رستوران|سفارش غذا|غذای انلاین|اسنپ ?فود|snappfood|تاکسی اینترنتی|سفر شهری|پیک موتوری|مرسوله بین شهری|حمل بار|""" +
            """بیمه (?:خودرو|شخص ثالث|بدنه)|صندوق (?:طلا|درامد ثابت)|صرافی|کارگزاری|اعتبار اقساطی|دیجی ?پی|dgpay|""" +
            """اینترنت (?:ثابت|فیبر|پرسرعت)|بسته اینترنت|اشتراک (?:ویدیو|فیلم|بازی|موسیقی)|فیلیمو|نماوا|filimo|""" +
            """هاست|میزبانی وب|سرور مجازی|دامنه|وردپرس|wordpress|صفحه ساز|افزونه|پنل پیامک|سرویس ابری|saas|""" +
            """وبینار|دوره (?:انلاین|اموزشی)|فرصت شغلی|کارگاه اموزشی|خدمات دانشگاهی|خدمات خودرو|دیتیلینگ خودرو|""" +
            """خرید ملک|سرمایه گذاری ملکی|تور(?: داخلی| خارجی)|اقامتگاه|رزرو هتل|ویزیت انلاین|کلینیک (?:زیبایی|دندان ?پزشکی)|""" +
            """خدمات منزل|تعمیر لوازم خانگی|نظافت منزل|سرویس کولر""",
    ), 3)
    private val trial = Cue(phrase(
        """(?:نسخه|اشتراک|پلن|دوره) (?:ازمایشی|رایگان)|(?:تست|امتحان) (?:رایگان|بدون هزینه)|""" +
            """(?:اولین|ماه اول) (?:ماه |هفته )?رایگان|مدت رایگان|بدون کارت بانکی|free trial|trial subscription""",
    ), 4)
    private val feature = Cue(phrase(
        """(?:قابلیت|امکان|سرویس|نسخه|قابلیت های) جدید|رونمایی از|(?:افتتاح|راه اندازی) (?:سرویس|فروشگاه|پلتفرم)|""" +
            """جدید(?:اش|اشون|هاش) رسید|(?:افتتاحیه|تولد) (?:شعبه|فروشگاه)|new feature|product launch""",
    ), 3)
    private val partnership = Cue(phrase(
        """(?:همکاری|شراکت) (?:مشترک|جدید)|فروشگاه(?: ها| های)? همکار|(?:با همکاری|ویژه کاربران)|قابل استفاده در فروشگاه همکار|""" +
            """(?:عرضه|خرید) از طریق (?:اپلیکیشن|فروشگاه) دیگر|برند همکار|partner offers?""",
    ), 2)
    private val referral = Cue(phrase(
        """کد (?:دعوت|معرفی|معرف|ارجاع)|(?:دعوت|معرفی) دوست(?:ان)?|همکاری در فروش|بازاریابی (?:معرفی|ارجاعی)|referral code""",
    ), 3)
    private val referralAction = Cue(phrase(
        """دوست(?:ان)?(?:ت|تان|تون)? را دعوت کنید|(?:دوست(?:ان)?|رفقات(?:ون)?) رو دعوت کنید|""" +
            """(?:ارسال|اشتراک ?گذاری) (?:لینک|کد) (?:دعوت|معرفی)|به دوست(?:ان)? (?:بفرستید|معرفی کنید)|invite a friend""",
    ), 3)
    private val reward = Cue(phrase(
        """پاداش|جایزه|هدیه|کشبک|اعتبار خرید|امتیاز باشگاه|ماموریت(?: ها)?|گردونه|طرح تشویقی|""" +
            """سفارش vip|سفارش ویژه|قرعهکشی|برنده شوید""",
    ), 2)
    private val driver = Cue(phrase(
        """جذب راننده|استخدام راننده|(?:کاربر|ناوگان|باشگاه) راننده(?: ها|ان)?|راننده (?:تاکسی|پیک|اسنپ|تپسی)|""" +
            """رانندگی در (?:اسنپ|تپسی|ناوگان)|snapp driver|tapsi driver""",
    ), 3)
    private val driverAction = Cue(phrase(
        """ثبتنام (?:کنید|کنین|راننده)|برای (?:ثبتنام|همکاری|رانندگی)|به ناوگان بپیوندید|شروع به رانندگی|""" +
            """تعداد سفر (?:مشخص|بیشتر)|(?:انجام|تکمیل) [0-9]{1,3} سفر|طرح تشویقی را فعال کنید""",
    ), 3)
    private val earnings = Cue(phrase(
        """درامد (?:بیشتر|تضمینی|روزانه|بالا)|بدون کمیسیون|تسویه انی|پاداش نقدی|پاداش سفر|طرح تشویقی|""" +
            """تضمین درامد|پاداش (?:بر اساس|به ازای) (?:درامد|تعداد سفر)""",
    ), 2)
    private val telecom = Cue(phrase(
        """بسته(?: [\p{L}]{1,14}){0,3} (?:اینترنت|مکالمه|ترکیبی|هدیه)|[0-9]{1,3} *گیگ(?:ابایت)? اینترنت|""" +
            """(?:اینترنت|شارژ) (?:هدیه|خودکار)|بسته پیشنهادی|اپلیکیشن (?:اپراتور|همراه)""",
    ), 3)
    private val telecomAction = Cue(phrase(
        """(?:خرید|فعالسازی) (?:بسته|شارژ خودکار)|برای خرید|(?:شمارهگیری|کد دستوری) (?:زیر|خرید|فعالسازی)|""" +
            """با اولین (?:پرداخت|تراکنش|ورود)|برای شارژ حساب|هدیه بگیرید|فعال کنید|بسته انتخاب کنید|خرید شارژ|""" +
            """(?:جهت|برای) فعالسازی|(?:به )?(?:اپلیکیشن|فروشگاه) مراجعه کنید|(?:بسته|اینترنت) دریافت کنید""",
    ), 3)
    private val telecomPitch = Cue(phrase(
        """هدیه بگیرید|رایگان هدیه|(?:اینترنت|شارژ) رایگان|پیشنهاد اختصاصی|بدون کارمزد|""" +
            """فقط (?:همین )?(?:امروز|امشب)|تخفیف بسته|(?:امتیاز|پاداش) خرید|هدیه پرداخت|اعتبار خرید|""" +
            """متناسب با (?:الگوی )?مصرف|مقرون به صرفه|(?:گزینه|بسته) (?:به صرفه|اختصاصی)|""" +
            """[0-9]{1,7} *امتیاز|رایگان|(?:اعتبار|شارژ) [^.!؟؛;\n]{0,20}(?:زیر|کمتر از) [0-9]{1,9} *تومان|""" +
            """به صورت خودکار شارژ|(?:بسته|اینترنت) (?:بر اساس|متناسب با) مصرف""",
    ), 2)
    private val telecomCatalog = Cue(phrase(
        """(?:بسته|طرح)(?: [\p{L}]{1,14}){0,3} اینترنت|طرح شارژ|شارژ خودکار""",
    ), 3)
    private val telecomEnrollment = Cue(phrase(
        """(?:می ?توانید|می ?تونید) برای خرید|برای فعالسازی|این بسته را بگیرید|(?:جهت|برای) (?:خرید|فعالسازی)(?: از طریق)?""",
    ), 3)
    private val dialing = Cue(phrase(
        """کد (?:دستوری|زیر)|(?:را|رو) شمارهگیری (?:نمایید|کنید)|شمارهگیری""",
    ), 2)
    private const val MOBILE_PLAN_PRICE = """[0-9]{1,4} *(?:گیگ(?:ابایت)?|مگ(?:ابایت)?)(?:ی)?(?: اینترنت)?[^.!؟؛;\n]{0,40} $VALUE"""
    private val singlePricedPlan = Cue(phrase(MOBILE_PLAN_PRICE), 3)
    private val pricedPlans = Cue(phrase(
        """$MOBILE_PLAN_PRICE[\s،,:;]{1,20}$MOBILE_PLAN_PRICE""",
    ), 3)
    private val planOffer = Cue(phrase(
        """پیشنهاد ویژه|بسته (?:پیشنهاد(?:ی)?|منتخب|ویژه|اختصاصی)|بسته امروز|(?:ویژه|مخصوص) شما|""" +
            """(?:پیشنهاد|انتخاب) (?:امروز|اختصاصی)|تنوع بسته""",
    ), 3)
    private val planAction = Cue(phrase(
        """(?:کد|لینک) (?:خرید|فعالسازی)|(?:جهت|برای) (?:خرید|فعالسازی)|انتخاب بسته|""" +
            """(?:خرید|فعالسازی) (?:بسته|از طریق)|مشاهده و فعالسازی|کد *[:：] *(?=${ClassificationRules.USSD})""",
    ), 2)
    private val completedPlan = phrase(
        """(?:بسته|سرویس اینترنت)[^!?؟؛;]{0,155} (?:شما|تان)[^!?؟؛;]{0,100} به (?:پایان|اتمام) """ +
            """(?:رسید|رسیده)(?: است)?""",
    )
    private val milestone = Cue(phrase(
        """سهم بازار|رکورد(?: فروش| مشارکت)?|پرمخاطب ترین|پرفروش ترین|رتبه اول|بیشترین (?:بازدید|فروش)|""" +
            """به جمع [0-9]{1,7} *هزار (?:کاربر|مشتری)""",
    ), 3)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(browsing, followUp, cartIncentive) || evidence.matches(browsing, followUp, storefrontRoute, WEB) ||
            evidence.matches(unsubmittedCheckout, checkoutCompletion, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.CHECKOUT_REMINDER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(recommendationSource, recommendation, discovery) ||
            evidence.matches(recommendationSource, recommendation, action) ->
            ContextualPromotions.Match(ClassificationReason.PERSONALIZED_RECOMMENDATION, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(driver, driverAction, earnings) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_INCENTIVE)
        !completedPlan.containsMatchIn(evidence.text) &&
            (evidence.matches(telecom, telecomAction, telecomPitch, PURCHASE) ||
                evidence.matches(pricedPlans, planOffer, planAction, PURCHASE) ||
                evidence.matches(singlePricedPlan, planOffer, telecomAction) ||
                evidence.matches(telecomCatalog, telecomEnrollment, dialing, PURCHASE)) ->
            ContextualPromotions.Match(ClassificationReason.PACKAGE_OFFER, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        evidence.matches(referral, referralAction, reward) ->
            ContextualPromotions.Match(ClassificationReason.REFERRAL, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(trial, action, sector) ->
            ContextualPromotions.Match(ClassificationReason.SUBSCRIPTION_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(milestone, action, sector, WEB) ||
            evidence.matches(feature, action, sector, WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(offerMoment, action, sector) || evidence.matches(sector, action, partnership) ||
            evidence.matches(sector, action, incentive) ->
            ContextualPromotions.Match(ClassificationReason.PURCHASE_INCENTIVE, ClassificationReason.PURCHASE_ACTION)
        else -> null
    }
}
