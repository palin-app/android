package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.CONTACT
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
    private val linkedFeedback = Cue(phrase(
        """(?:از|در|از طریق) (?:این لینک|لینک زیر)|(?:در|با) (?:تکمیل|پر کردن) پرسشنامه|""" +
            """(?:نظر|دیدگاه)(?:ت|تان|تون|اتون| شما)? (?:رو|را) (?:در میان|در ?میون|به اشتراک) (?:بگذار|بذار|بزار)(?:ید|ین)?""",
    ), 2)
    private val feedbackGoal = Cue(phrase(
        """(?:ارایه|دریافت) (?:خدمت|خدمات|پشتیبانی) بهتر|(?:خدمت|خدمات) بهتر|""" +
            """(?:بهبود|ارتقای) (?:کیفیت|خدمت|خدمات|تجربه خرید)|بهتر شدن (?:خدمت|خدمات|تجربه خرید)|""" +
            """به (?:ما|خریداران دیگر|سایر خریداران) کمک کن(?:ید|ین)?|کمک به (?:بهبود|انتخاب بهتر)""",
    ), 2)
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
    private val opinionInvitation = Cue(phrase(
        """ما را از (?:نظر(?:ات)?|دیدگاه(?: ?ها)?|پیشنهاد(?:ها)?)(?: ارزشمند)?(?:تان|تون| خود| شما)?|""" +
            """نظر(?:ات)?(?: ارزشمند)?(?:تان|تون| خود| شما)? (?:را|رو) (?:به اشتراک بگذارید|ثبت کنید|بنویسید|ارسال کنید)|""" +
            """(?:شرکت|مشارکت) در نظرسنجی|به (?:پرسشنامه|سوالات نظرسنجی) پاسخ دهید|(?:تکمیل|لینک) پرسشنامه""",
    ), 4)
    private val surveyServiceContext = Cue(phrase(
        """تجربه استفاده از|کیفیت (?:ارایه )?(?:خدمت|سرویس|محصول|پشتیبانی)|""" +
            """بهبود (?:کیفیت|خدمت|پشتیبانی)|رضایت (?:شما|مشتری)|تجربه (?:خرید|کاربری|سفارش)|""" +
            """(?:ممنون|سپاسگزار) از همراهی|چند (?:ثانیه|دقیقه) از وقت|نظر ارزشمند|ثبت (?:امتیاز|دیدگاه)""",
    ), 3)
    private val promotedSupportService = Cue(phrase(
        """پشتیبانی (?:انلاین|هوشمند|کالا|مشتریان)|مرکز (?:پاسخگویی|پشتیبانی)|(?:سرویس|کانال) (?:جدید )?پشتیبانی""",
    ), 3)
    private val supportFeatures = Cue(phrase(
        """(?:پاسخ|پاسخگویی|پاسخ ?گویی) به (?:پرسش|سوال|درخواست)|ثبت (?:سوال|پرسش|درخواست) انلاین|""" +
            """پشتیبانی (?:سریع تر|شبانه ?روزی|[0-9]{1,2} *ساعته)""",
    ), 2)
    private val supportInvitation = Cue(phrase(
        """برای استفاده از (?:این )?(?:سرویس|سامانه|امکانات)|(?:از طریق|روی) لینک (?:زیر )?(?:وارد شوید|کلیک کنید)|""" +
            """استفاده از (?:این )?(?:سرویس|سامانه) از طریق|سرویس جدید را امتحان کنید""",
    ), 2)
    private val grocery = Cue(phrase(
        """میوه(?: های)? (?:تابستونی|تابستانی|تازه)|(?:میوه و )?سبزیجات دست ?چین|(?:غذا|منوی) جدید|""" +
            """گوشت و اجیل|محصول پروتیینی|فروشگاه زنجیره ?ای|هایپرمارکت|سوپرمارکت|رستوران|کترینگ|""" +
            """(?:تپسی|اسنپ) ?فود|اکالا|سفارش غذا|(?:چیکن|پیتزا) (?:خانوادگی|فامیلی)|""" +
            """کافه|فست ?فود|غذای بیرون ?بر|غذای خانگی|قنادی|بستنی فروشی|کافی ?شاپ""",
    ), 3)
    private val foodPitch = Cue(phrase(
        """شکار تخفیف|سوپر ?تخفیف|یاداوری خوشمزه|تخفیفت سر ?جاشه|بدون سقف|ارسال (?:همیشه )?رایگان|""" +
            """قسطی بگیر(?:ید)?|قسطی از|منوی (?:جدید|فصل)|تنوع (?:منو|محصول)|تا [0-9]{1,3} درصد تخفیف|""" +
            """فقط تا (?:جمعه|امشب)|(?:پیک|تحویل) رایگان|غذای دوم با تخفیف|یکی بخر[^.!؟؛;\n]{0,22} ببر""",
    ), 2)
    private val order = Cue(phrase(
        """(?:برای )?سفارش(?: انواع| تلفنی| انلاین| *[:：]? *[0-9])|سفارش (?:کنید|بدهید|بده)|خرید (?:کنید|انلاین|با ارسال)|""" +
            """(?:ثبت|مشاهده) سفارش|(?:برای|جهت) (?:خرید|سفارش)|(?:کد تخفیف|شماره سفارش|تماس) *[:：]|""" +
            """(?:کد *[0-9]{1,3} *درصد|درخواست اعتبار|از دستش نده|از (?:تپسی|اسنپ) ?فود بگیرید)|""" +
            """(?:برای|جهت) (?:رزرو میز|دیدن منو)|(?:رزرو میز|منو و سفارش) *(?=[:：]|$LINK)""",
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

    private val advisoryOffer = Cue(phrase(
        """(?:ارتقا(?:ی)?|اخذ|دریافت) (?:مدرک|گواهی ?نامه)|سفیدی مو|""" +
            """مشکل حقوقی|مشاوره حقوقی|ایمپلنت|رفع ریزش مو""",
    ), 3)
    private val advisoryPitch = Cue(phrase(
        """کوتاه ?ترین زمان|فرصت محدود|شرایط ویژه|رفع (?:دائم|دایم|قطعی)|""" +
            """درمان (?:دائم|دایم|قطعی|تضمینی)|با وکیل مشورت کنید|قسطی [0-9]{1,3} *ماه|رایگان""",
    ), 2)
    private val replyOffer = Cue(phrase(
        """مشاوره *[:：]? *[0-9]{1,3}|(?:ارسال|پیامک)(?: عدد)? *[0-9]{1,3}|""" +
            """(?:عدد *)?[0-9]{1,3} *(?:را|رو) *(?:بفرستید|ارسال کنید|پیامک کنید|بزنید)""",
    ), 2)
    private val localService = Cue(phrase(
            """کلینیک [\p{L}]{2,28}|دندان ?پزشکی|ارتودنسی|ایمپلنت|کاشت (?:مو|ابرو)|لیزر موهای زاید|""" +
            """(?:برق|سرویس) (?:اتومبیل|خودرو)|(?:چکاپ|معاینه فنی) خودرو|تعمیرگاه [\p{L}]{2,28}|""" +
            """مرکز (?:سرویس|معاینه فنی) خودرو""",
    ), 4)
    private val servicePitch = Cue(phrase(
        """(?:ویزیت|مشاوره|چکاپ|معاینه) رایگان|همراه سلامت (?:شما|تان)|قسطی (?:درستش کنید|بگیرید)|""" +
            """در شعبه جدید|ایمپلنت از واحدی|قیمت اقتصادی|رفع ناک|هزینه کمتر|""" +
            """(?:پکیج|تعرفه) ویژه|جلسه اول رایگان|مشاوره قبل از کاشت|بدون پیش ?پرداخت""",
    ), 3)
    private val healthAccess = Cue(phrase(
        """نوبت (?:پزشک|انلاین)|پذیرش انلاین|(?:چکاپ|ویزیت|ازمایش) (?:یا|و) (?:چکاپ|ویزیت|ازمایش)|""" +
            """(?:پذیرش|نوبت)(?= بگیرید)|(?:نظر|دیدگاه) خود(?:تان|تون)? (?:را |رو )?درباره (?:دکتر|پزشک)""",
    ), 4)
    private val healthInvitation = Cue(phrase(
        """فقط با (?:یه|یک) کلیک|خدمت جدید|در هر ساعت از شبانه ?روز|اکنون از|بدون معطلی|""" +
            """(?<=پذیرش )بگیرید|(?<=نوبت )بگیرید|به اشتراک (?:بگذار(?:ید|ین)|بذار(?:ید|ین))|انتخاب (?:پزشک|دکتر)""",
    ), 3)
    private val localHiring = Cue(phrase(
        """فرصت (?:استخدام|شغلی)|اگهی استخدام|استخدام(?: (?:در|نیروی))?|جذب (?:نیرو|همکار)|دعوت به همکاری|""" +
            """تکمیل کادر|به همکار نیاز داریم|نیازمندیم|همکار می ?پذیریم|کارجوی(?:ان)?""",
    ), 4)
    private val jobTerms = Cue(phrase(
        """مزایا *[:：]|درامد *[:：]|دارای (?:خودرو(?:ی)? شخصی|وسیله نقلیه|گواهی ?نامه)|""" +
            """بیمه[ ،,؛]+اموزش رایگان|به عنوان (?:سرویس ?کار|تعمیرکار|تکنسین|فروشنده|کارشناس)""",
    ), 3)
    private val productTopic = Cue(phrase(
        """فیلتر(?: (?:تصفیه|اب|هوا))?|محصول (?:مصرفی|بهداشتی|صنعتی)|مدل(?: (?:اقتصادی|جدید))?|""" +
            """قطعه(?: یدکی)?|مواد (?:اولیه|مصرفی)""",
    ), 3)
    private val productRelease = Cue(phrase(
        """با قیمت اقتصادی (?:تولید|عرضه) کردیم|مواد اولیه (?:داخلی|وارداتی)|""" +
            """نیمبها[^.!؟؛;\n]{0,20} خریدم|(?:تقلبی و بی ?کیفیت|تضمین اصالت)""",
    ), 4)
    private val trainingTopic = Cue(phrase(
        """ثبتنام [\p{L}]{2,28} ترم|ثبتنام (?:کلاس|کارگاه|دوره)|تزریقات|نسخه ?پیچی|""" +
            """(?:اموزش|دوره) (?:تخصصی|مهارتی|حرفه ?ای)""",
    ), 4)
    private val trainingPitch = Cue(phrase(
        """ترم (?:تابستان|پاییز|زمستان|بهار)(?:ی)? (?:شروع|اغاز) شد|""" +
            """مشاوره */ *ثبتنام|اموزش(?= *[:：] *0)|ظرفیت محدود|ویژه (?:هنرجویان|علاقه مندان)""",
    ), 3)
    private val broadcastDomain = Cue(phrase("""دامنه (?:ما|رسمی مجموعه) به(?= *$LINK)"""), 4)
    private val domainDetails = Cue(phrase("""تغییر (?:کرده|کرد)|نشانی[^.!؟؛;\n]{0,44} معتبر است|توضیحات مهم"""), 3)
    private val vendorService = Cue(phrase(
        """پلتفرم تبلیغاتی|ارسال انبوه پیامک|تعرفه(?:ش| های)? (?:ارسال|پیامک)|پیامک(?= از [0-9])""",
    ), 4)
    private val vendorPitch = Cue(phrase(
        """(?:لینک )?اشنایی با (?:خدمت|امکانات)|با کمترین هزینه ارسال کنید|""" +
            """واسطه (?:را|رو) حذف کرد|تعرفه(?:ش)? (?:همون|همان) نرخ""",
    ), 3)
    private val fitnessProgram = Cue(phrase(
        """فستینگ|روزه ?داری متناوب|رژیم(?: غذایی)?|برنامه (?:ورزشی|غذایی)|کاهش وزن|""" +
            """(?:دوره|برنامه|رژیم) [0-9]{1,3} *روزه|وزن کم کرد""",
    ), 3)
    private val weightBenefit = Cue(phrase(
        """(?:تا )?[0-9]{1,3} *کیلو(?:گرم)? (?:کاهش(?: وزن)?|کم کنید)|شروع سریع|""" +
            """(?:بدون |نه با )گرسنگی|گروه ورزشی|برنامه (?:غذایی|ورزشی)""",
    ), 2)
    private val publicWallet = Cue(phrase("""کیف ?پول(?: دیجیتال| الکترونیکی)?"""), 3)
    private val walletGuide = Cue(phrase("""راهنمای (?:استفاده|دسترسی)|مشاهده و مدیریت کنید|امکانات جدید"""), 2)
    private val walletAccess = Cue(phrase(
        """موجودی(?= کیف ?پول)|(?:در|از) (?:اپلیکیشن|برنامه|سامانه)|(?:مشاهده|مدیریت) کنید""",
    ), 2)
    private val siteAccess = Cue(phrase("""برای دسترسی به (?:سایت|وبسایت|وب ?سایت|سامانه)|نشانی (?:عمومی|رسمی) سایت"""), 3)
    private val accessRoute = Cue(phrase("""از (?:لینک|نشانی) زیر استفاده کنید|از طریق لینک زیر وارد شوید"""), 2)
    private val supportChannel = Cue(phrase("""(?:تلفن |شماره |راه ارتباط با )?پشتیبانی(?= *[:：])"""), 2)
    private val publicSiteAvailability = Cue(phrase(
        """(?:سایت|وب ?سایت|سامانه|درگاه)(?: و اپلیکیشن)? (?:در دسترس است|در دسترس قرار گرفت)|""" +
            """(?:امکان|نحوه) دسترسی به (?:سایت|سامانه|خدمات غیرحضوری)""",
    ), 4)
    private val publicSiteRoute = Cue(phrase(
        """از طریق (?:نشانی|ادرس|لینک)(?: زیر)?|(?:به|از) (?:نشانی|ادرس|لینک) زیر (?:مراجعه|استفاده) کنید""",
    ), 3)
    private val reviewScope = Cue(phrase(
        """(?:در ?مورد|درباره|در خصوص) (?:سفارش|خرید|اقامتگاه|سفر|خدمت|تجربه)|تجربه (?:خرید|سفارش|اقامت)""",
    ), 4)
    private val reviewRequest = Cue(phrase(
        """(?:ثبت|درج|ارسال) (?:نظر(?:ت|تان|تون)?|امتیاز|دیدگاه)|امتیاز ?دهی|در این نظرسنجی|به (?:ما|خدمت) امتیاز بدهید""",
    ), 3)
    private val reviewIncentive = Cue(phrase(
        """(?:امتیاز|پاداش|هدیه) [^.!؟؛;\n]{0,30} بگیرید|با امتیاز دادن|به انتخاب دیگران کمک کنید""",
    ), 2)
    private val marketingAdvice = Cue(phrase("""برای فروش بیشتر|چطور بیشتر بفروشم|بازاریابی پیامکی|ارسال انبوه پیامک"""), 4)
    private val tutorialAction = Cue(phrase(
        """با (?:ویدیو|فیلم) زیر|یاد بگیر(?:ید|ین)?|(?:ویدیو|راهنمای) (?:اموزشی|کامل)|برای یادگیری""",
    ), 3)
    private val businessLine = Cue(phrase("""خط (?:پیامکی|خدمت(?:ی)?)|شماره ارسال انبوه|پنل پیامک"""), 3)
    private val publicFeature = Cue(phrase("""عمومی|هدیه ویژه|(?:فعال|ارایه) کردیم"""), 2)
    private val publicLineBenefit = Cue(phrase(
        """بدون محدودیت لینک|به دست همه|(?:نگرانی از|عبور از) لیست سیاه|پیامک رایگان|[0-9]{1,6} پیامک هدیه""",
    ), 2)
    private val lineAcquisition = Cue(phrase(
        """امکان(?= (?:ارسال|فعالسازی))|تعرفه ویژه|ثبت سفارش|برای دریافت|فقط با یک پیامک""",
    ), 2)
    private val vehicleWork = Cue(phrase(
        """(?:شستشوی|تعویض) رادیاتور|تزریق گاز کولر|سازگاری با سوخت|تعمیرگاه مجهز|سرویس دوره ای خودرو""",
    ), 4)
    private val vehicleIntake = Cue(phrase(
        """در شعبه جدید|چکاپ رایگان|سرویس رایگان|با تیم حرفه ?ای|بازدید رایگان""",
    ), 3)
    private val propertyMarket = Cue(phrase(
        """(?:مشاور(?:ین)? )?املاک [\p{L}]{2,22}|(?:فروش|اجاره|رهن) (?:ملک|خانه|اپارتمان|زمین)|خانه ?دار شوید""",
    ), 4)
    private val propertyPitch = Cue(phrase(
        """با هر بودجه|با بودجه (?:کم|دلخواه)|شرایط (?:ویژه|قسطی)|پیش ?پرداخت کم|بازدید رایگان|(?:چند|[0-9]{1,2}) ماهه""",
    ), 3)
    private val quickVehicleSale = Cue(phrase(
        """فروش (?:فوری|یک ?روزه|سریع) (?:خودروی?|ماشین)|فروش (?:خودروی?|ماشین) در (?:چند|[0-9]{1,2}) ساعت|""" +
            """یک ?روزه (?:و امن )?بفروشید(?:ش)?|""" +
            """(?:خودروی?|ماشین)(?: ?(?:ت|تان|تون))? (?:رو|را) [^.!؟؛;\n]{0,42} به فروش (?:برسانید|برسون(?:ید)?)""",
    ), 4)
    private val sellerLead = Cue(phrase(
        """ثبت درخواست فروش(?: فوری)?|درخواست (?:کارشناسی|ارزیابی) رایگان|ارسال درخواست فروش|""" +
            """ثبت درخواست *(?=[:：]|[ \n]{1,8}$LINK)""",
    ), 3)
    private const val SERVICE_VALUE = CommercialTerms.VALUE
    private val careOffer = Cue(phrase(
        """ایمپلنت|ارتودنسی|بوتاکس|دندان ?پزشکی|تزریق (?:ژل|چربی)|لیزر (?:پوست|مو)|""" +
            """(?:فرم ?دهی|پیکر ?تراشی)|عمل زیبایی|خدمت دندان|کاشت (?:مو|ابرو)|""" +
            """لیزر (?:موهای زاید|تمام بدن)|مزوتراپی|میکرونیدلینگ|فیلر|پاک ?سازی پوست""",
    ), 3)
    private val careMenu = Cue(phrase(
        """بیمه تکمیلی|(?:ایمپلنت|بوتاکس|ژل|لیزر) *(?:از |هر )?$SERVICE_VALUE|""" +
            """مشاوره رایگان|قسطی|قبل (?:از )?(?:گرانی|گرونی)|متخصص (?:اطفال|ارتودنسی)|اندو|فرم ?دهی""",
    ), 4)
    private val advertisedCareRate = Cue(phrase(
        """(?:از واحدی|هر واحد|هر جلسه|به جای|فقط) *$SERVICE_VALUE|""" +
            """(?:تعرفه|هزینه) (?:ویژه|اقساطی)|(?:پرداخت|تسویه) در [0-9]{1,2} *قسط""",
    ), 4)
    private val websiteService = Cue(phrase(
        """طراحی (?:سایت|وبسایت|فروشگاه انلاین)|(?:ساخت|راه ?اندازی) (?:سایت|فروشگاه انلاین)|""" +
            """پنل پیامک|سامانه ارسال (?:انبوه |منطقه ?ای )?پیامک""",
    ), 3)
    private val customerBenefit = Cue(phrase(
        """(?:جذب|حفظ|بازگرداندن) مشتری|رشد فروش|توسعه حضور انلاین|بیشتر بفروشید|پیامک هدیه|پیامک رایگان|""" +
            """ارسال منطقه ?ای|(?:افزایش|دو برابر شدن) فروش|مدیریت قیمت(?: محصول)?""",
    ), 2)
    private val businessContact = Cue(phrase(
        """با ما در ارتباط باشید|اطلاعات بیشتر|(?:برای |جهت )?مشاوره(?: رایگان)?|تماس بگیرید|""" +
            """(?:تماس|تلفن) *(?=[:：])|ثبت درخواست|امتحان کنید|درخواست دمو|دیتابیس رایگان""",
    ), 2)
    private val localTrade = Cue(phrase(ServiceVocabulary.LOCAL_SERVICE), 3)
    private val tradeTerms = Cue(phrase(
        """(?:قیمت|تعرفه) (?:ویژه|اقتصادی|همکاری|تضمینی|مصوب)|(?:شرایط|پیشنهاد) ویژه|قسطی|بدون پیش ?پرداخت|""" +
            """(?:پکیج|بسته) (?:ویژه|اقتصادی|ترکیبی)|تخفیف (?:ویژه|اولین|نقدی|انلاین)|""" +
            """(?:تخفیف|اف) *(?:تا )?[0-9]{1,3} *درصد|[0-9]{1,3} *درصد تخفیف|""" +
            """(?:مشاوره|بازدید|ویزیت|ایاب و ذهاب|نصب|ایاب ?وذهاب|عیب ?یابی|براورد|استعلام) رایگان|""" +
            """(?:ضمانت|گارانتی) (?:کتبی|انجام کار|خدمت|اصالت)|ظرفیت محدود""",
    ), 2)
    private val tradeRate = Cue(phrase(
        """(?:از|فقط|تنها|هر|جلسه ?ای|نفری|متری|ساعتی|واحدی|شروع از) *$SERVICE_VALUE|""" +
            """(?:هزینه|قیمت|تعرفه) *[:=：]? *$SERVICE_VALUE|""" +
            """[0-9]{1,3} *درصد تخفیف|تخفیف *(?:تا )?[0-9]{1,3} *درصد|""" +
            """(?:طرح|جشنواره) (?:تخفیف|ویژه فروش)|پرداخت (?:در )?[0-9]{1,3} *قسط""",
    ), 4)
    private val tradeAction = Cue(phrase(
        """(?:برای|جهت) (?:مشاوره|رزرو|نوبت ?گیری|دریافت نوبت|گرفتن نوبت|هماهنگی|ثبت سفارش|بازدید|استعلام|درخواست)|""" +
            """(?:نوبت|وقت|مشاوره|پیش ?فاکتور) بگیرید|تماس (?:بگیرید|حاصل فرمایید)|""" +
            """(?:رزرو|درخواست|ثبت سفارش|سفارش) (?:کنید|بدهید|بفرمایید|نمایید)|""" +
            """(?:تماس|مشاوره|سفارش|استعلام|رزرو) *(?=[:：]|$LINK)|فقط با یک تماس""",
    ), 2)
    private val occupation = Cue(phrase(ServiceVocabulary.OCCUPATION), 2)
    private val applicationAction = Cue(phrase(
        """(?:ارسال|ثبت) رزومه|(?:رزومه|سوابق کاری)(?: خود(?:تان)?|تان)? (?:را |رو )?(?:بفرستید|ارسال کنید)|""" +
            """(?:ثبت|تکمیل) (?:فرم|درخواست) (?:همکاری|استخدام)|(?:برای|جهت) (?:همکاری|استخدام|ثبتنام)|""" +
            """(?:متقاضیان|داوطلبان|واجدین شرایط) (?:تماس بگیرید|تماس بگیرند|مراجعه کنید|مراجعه کنند)|""" +
            """مشاهده اگهی(?: ?های شغلی)?|(?:راه ارتباط|تماس) *(?=[:：]|$LINK)|واتساپ *(?=[:：]|$LINK)""",
    ), 2)
    private val jobBenefit = Cue(phrase(
        """حقوق (?:ثابت|توافقی|ماهانه|قانون کار)|پایه حقوق|بیمه تامین اجتماعی|بیمه و مزایا|""" +
            """پورسانت|پاره ?وقت|تمام ?وقت|دورکاری|شیفت (?:صبح|عصر|شب|چرخشی)|بدون سابقه کار|""" +
            """(?:اموزش|اسکان) رایگان|سرویس رفت و امد|نیرو(?:ی)? (?:اموزش پذیر|خانم|اقا)|همراه با بیمه""",
    ), 2)
    private val rhetoricalLocation = phrase("""معلومه(?: [\p{L}]{1,16}){0,2} کجایی""")
    private val rhetoricalHealth = phrase("""اخرین بار کی (?:به )?سلامت(?:یت|یتان|ت)? رسیدی""")

    fun isSalesRhetoric(message: ClassificationText, clause: String, cue: String): Boolean =
        message.hasUnsubscribe && when (cue) {
            "کجایی" -> rhetoricalLocation.containsMatchIn(clause) && message.storefrontCampaign != null
            "رسیدی" -> rhetoricalHealth.containsMatchIn(clause) &&
                message.serviceCampaign?.reason == ClassificationReason.COMMERCIAL_LISTING
            else -> false
        }

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(healthAccess, healthInvitation, route = WEB) ||
            evidence.matches(localService, servicePitch, route = CONTACT) ||
            message.hasUnsubscribe && (
                evidence.matches(propertyMarket, propertyPitch, route = CONTACT) ||
                    evidence.matches(quickVehicleSale, sellerLead, route = WEB) ||
                    evidence.matches(fitnessProgram, weightBenefit, replyOffer) ||
                    evidence.matches(careOffer, careMenu, route = CONTACT) ||
                    evidence.matches(careOffer, advertisedCareRate, route = CONTACT) ||
                    evidence.matches(vehicleWork, vehicleIntake, route = CONTACT) ||
                    evidence.matches(advisoryOffer, advisoryPitch, replyOffer) ||
                    evidence.matches(productTopic, productRelease, route = CONTACT)
                ) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(reviewScope, reviewRequest, route = WEB) ||
            evidence.matches(reviewRequest, reviewIncentive, customerContext, WEB) ->
            ContextualPromotions.Match(ClassificationReason.SURVEY_INVITATION, ClassificationReason.BRAND_OUTREACH)
        evidence.matches(localHiring, jobTerms, route = CONTACT) ||
            message.hasUnsubscribe && evidence.matches(trainingTopic, trainingPitch, route = CONTACT) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(siteAccess, accessRoute, supportChannel, WEB) ||
            evidence.matches(publicSiteAvailability, publicSiteRoute, route = WEB) ||
            message.hasUnsubscribe && (
                evidence.matches(publicWallet, walletGuide, walletAccess, WEB) ||
                    evidence.matches(marketingAdvice, tutorialAction, route = WEB) ||
                    evidence.matches(businessLine, publicFeature, publicLineBenefit, CONTACT) ||
                    evidence.matches(businessLine, lineAcquisition, publicLineBenefit, CONTACT) ||
                    evidence.matches(websiteService, customerBenefit, businessContact, CONTACT) ||
                    evidence.matches(broadcastDomain, domainDetails, route = WEB) ||
                    evidence.matches(vendorService, vendorPitch, route = WEB)
                ) ->
            ContextualPromotions.Match(ClassificationReason.BRAND_OUTREACH, ClassificationReason.LINKED_OFFER)
        evidence.matches(business, outreach, details, WEB) ->
            ContextualPromotions.Match(ClassificationReason.BRAND_OUTREACH, ClassificationReason.LINKED_OFFER)
        evidence.matches(feedback, customerContext, feedbackRequest, PURCHASE) ||
            evidence.matches(feedback, linkedFeedback, feedbackGoal, WEB) ||
            evidence.matches(opinionInvitation, surveyServiceContext, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.SURVEY_INVITATION, ClassificationReason.BRAND_OUTREACH)
        evidence.matches(promotedSupportService, supportFeatures, supportInvitation, WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.LINKED_OFFER)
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
        evidence.matches(tradeTerms, tradeAction, localTrade, CONTACT) ||
            message.hasUnsubscribe && (
                evidence.matches(tradeRate, localTrade, route = CONTACT) ||
                    evidence.matches(tradeTerms, replyOffer, localTrade)
                ) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(localHiring, applicationAction, occupation, CONTACT) ||
            message.hasUnsubscribe && evidence.matches(localHiring, jobBenefit, occupation, CONTACT) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        else -> null
    }
}
