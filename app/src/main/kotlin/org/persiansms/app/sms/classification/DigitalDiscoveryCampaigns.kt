package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object DigitalDiscoveryCampaigns {
    private const val LINK = ClassificationText.LINK
    private const val WATCH = """(?:تماشا ?کن(?:ید|ین)?|ببین(?:ید|ین)?)"""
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
    private val discoveryQuestion = Cue(phrase(
        """دید(?:ی|ید|ین)(?= *[؟?])|شنید(?:ی|ید|ین)(?= *[؟?])|تا حالا تماشا کرد(?:ی|ید|ین)|""" +
            """دنبال(?: یه| یک)? سریال (?:جدید|تازه)|از دست(?:ش)? نده(?:ید|ین)?|این قسمت را از دست ندهید""",
    ), 2)
    private val serviceTrial = Cue(phrase(
        """(?:به|در) (?:اپلیکیشن|برنامه) تماشا کنید|(?:نصب|دانلود|فعالسازی) کنید|""" +
            """(?:اپلیکیشن|برنامه)(?:ت|تان)? (?:رو|را) (?:نصب|دانلود) کنید|(?:برای|لینک) (?:نصب|دانلود|تماشا)|""" +
            """(?:تماشا|دانلود|نصب|فعالسازی) *(?:[:：][ \n]{0,8})?(?=$LINK)|try now""",
    ), 3)
    private val sportsStream = Cue(phrase(
        """پخش زنده (?:بازی|دیدار|مسابقه|فوتبال|والیبال)|(?:مسابقه|دیدار) (?:زنده|فوتبال|والیبال)|""" +
            """لیگ (?:برتر|قهرمانان)|جام جهانی""",
    ), 3)
    private val streamBenefit = Cue(phrase(
        """(?:پخش|تماشای) (?:اختصاصی|رایگان)|بدون (?:خرید )?اشتراک|(?:اینترنت|ترافیک) (?:رایگان|نیمبها)|""" +
            """از دست(?:ش)? نده(?:ید|ین)?|(?:فقط|تنها) در (?:اپلیکیشن|برنامه)|live stream exclusive""",
    ), 2)
    private val renewalSubject = Cue(phrase(
        """اشتراک(?:ت|تون|تان| شما)?|عضویت(?:ت|تون|تان)?|پلن (?:ماهانه|سالانه)|subscription""",
    ), 3)
    private val renewalAction = Cue(phrase(
        """(?:برای|لینک) تمدید|تمدید (?:کنید|بفرمایید|نمایید)|دوباره عضو شوید|""" +
            """(?:اشتراک|عضویت)(?:ت|تون|تان)? (?:رو|را) تمدید کنید|تمدید *(?:[:：][ \n]{0,8})?(?=$LINK)|renew now""",
    ), 3)
    private val renewalBenefit = Cue(phrase(
        """(?:هدیه|تخفیف) (?:برای |با )?تمدید|(?:با|همراه) تخفیف|کد تخفیف|""" +
            """[0-9]{1,3} *درصد تخفیف|[0-9]{1,2} *ماه (?:هدیه|رایگان)|قیمت (?:ویژه|کمتر)|پیشنهاد (?:ویژه|بازگشت)""",
    ), 2)
    private val expiringNudge = Cue(phrase(
        """(?:اشتراک|عضویت)(?:ت|تون|تان| شما)? (?:داره|دارد) تموم می ?ش(?:ه|ود)|""" +
            """(?:اشتراک|عضویت)(?:ت|تون|تان| شما)? رو به اتمام(?: است|ه)?""",
    ), 3)
    private val immediateRenewal = Cue(phrase(
        """اکنون تمدید کنید|تا فرصت هست تمدید کنید|تا دیر نشده تمدید کنید|همین امروز تمدید کنید""",
    ), 4)
    private val episodeRelease = Cue(phrase(
        """(?:قسمت|فصل) (?:تازه|جدید|اول|اخر) (?:منتشر شد|رسید|امد)|""" +
            """(?:فیلم|سریال) (?:جدید|تازه) (?:رسید|امد)|پیش ?نمایش|اکران انلاین|سریال عمودی""",
    ), 3)
    private val software = Cue(phrase(
        """(?:سوپر ?)?اپلیکیشن|نرم ?افزار|برنامه (?:موبایل|اندروید|ایفون)|افزونه|وردپرس|پنل پیامک|سرویس ابری|""" +
            """سرور مجازی|هاست|میزبانی وب|ابزار (?:انلاین|هوشمند)|(?:android|ios) app""",
    ), 3)
    private val softwareAcquisition = Cue(phrase(
        """(?:نصب|دانلود|امتحان|تجربه) کنید|(?:نصب|دانلود) *(?=[:：]|$LINK)|""" +
            """از (?:کافه ?بازار|مایکت|گوگل ?پلی|اپ ?استور) (?:دانلود|دریافت|نصب)|""" +
            """برای (?:نصب|دانلود)|(?:download|install|try) (?:now|for free)""",
    ), 3)
    private val appDownload = Cue(phrase(
        """(?:برای|جهت|لینک) (?:دانلود|نصب)(?= (?:اپ(?:لیکیشن)?|برنامه|نرم ?افزار))|""" +
            """(?:دانلود|نصب) *(?=[:：][ \n]{0,8}$LINK|[ \n]{1,8}$LINK)""",
    ), 4)
    private val softwarePitch = Cue(phrase(
        """(?:قابلیت(?: ?های)?|امکان(?: ?های)?|امکانات) (?:تازه|جدید)|رونمایی از|(?:افتتاح|معرفی) (?:پلتفرم|سرویس)|""" +
            """(?:نسخه|پلن|اشتراک) (?:ازمایشی|رایگان)|بدون هزینه امتحان|امکانات بیشتر|اولین نصب|""" +
            """(?:هدیه|پاداش) (?:برای |با )?نصب|(?:کد|تخفیف) اولین خرید|(?:فقط|تنها) در اپلیکیشن|free trial|new features?""",
    ), 2)
    private val appLaunch = Cue(phrase(
        """نسخه (?:جدید|تازه)|(?:جدید|تازه)(?= (?:را|رو) (?:اکنون )?(?:دانلود|نصب))|""" +
            """(?:رونمایی|معرفی) نسخه|دسترسی به امکانات تازه""",
    ), 2)
    private val appRedesign = Cue(phrase(
        """(?:تجربه|رابط|محیط) کاربری (?:متفاوت|تازه|جدید|بهتر|ساده ?تر)|""" +
            """با طراحی (?:نو|تازه|جدید|مدرن)|طراحی (?:دوباره|کاملا جدید)|نسخه (?:بازطراحی ?شده|تازه)""",
    ), 2)
    private val appDistribution = Cue(phrase(
        """لینک (?:مستقیم|نصب|دانلود)|(?:دریافت|نصب) نسخه|نصب و (?:به ?روز ?رسانی|دانلود)|""" +
            """(?:کافه ?بازار|مایکت|گوگل ?پلی|اپ ?استور) *(?=[:：]|$LINK)""",
    ), 2)
    private val jobDiscovery = Cue(phrase(
        """دسترسی به (?:جدیدترین|همه) (?:فرصت|موقعیت|اگهی)(?: ?های)? (?:شغلی|استخدامی)|""" +
            """(?:فرصت|موقعیت|اگهی)(?: ?های)? شغلی (?:به روز|جدید|منتخب)|هر روز فرصت(?: ?های)? تازه""",
    ), 4)
    private val jobDigest = Cue(phrase(
        """در [0-9]{1,5} *(?:شرکت|مجموعه|کارفرما)|چند(?:ین)? (?:شرکت|مجموعه|کارفرما)|شرکت ?های مختلف|""" +
            """(?:مشاهده|بررسی) (?:همه|تمام) (?:فرصت|موقعیت|اگهی)|لیست (?:اگهی|فرصت|موقعیت)""",
    ), 3)
    private val jobRoundup = Cue(phrase(
        """(?:[0-9]{1,5}|ده ?ها|چند(?:ین)?) *(?:فرصت|موقعیت|اگهی)(?: ?های)? (?:شغلی|استخدامی) (?:تازه|جدید|منتخب)|""" +
            """(?:جدیدترین|تازه ترین) (?:فرصت|موقعیت|اگهی)(?: ?های)? (?:شغلی|استخدامی)""",
    ), 4)
    private val jobListingScope = Cue(phrase(
        """(?:(?<=جدید )|(?<=تازه )|(?<=منتخب ))در [^.!؟؛;\n]{1,72}? از(?= [\p{L}\p{N}])""",
    ), 3)
    private val projectDiscovery = Cue(phrase(
        """(?:پروژه|درخواست همکاری)(?: ?های)? (?:جدید|تازه|منتخب)|(?:جدیدترین|تازه ترین) پروژه(?: ?ها)?""",
    ), 4)
    private val projectAudience = Cue(phrase(
        """(?:مناسب|متناسب با) (?:شما|تو|تخصص(?: ?های)? (?:شما|تان)|مهارت(?: ?های)? (?:شما|تان))|""" +
            """(?:با توجه به|بر اساس) (?:تخصص|مهارت|زمینه کاری)(?: ?های)? (?:شما|تان)""",
    ), 3)
    private val projectAccess = Cue(phrase(
        """(?:مشاهده|بررسی|دیدن) (?:جزئیات |جزییات )?(?:پروژه|درخواست همکاری)|ارسال پیشنهاد برای پروژه""",
    ), 2)
    private val training = Cue(phrase(
        """وبینار|کارگاه (?:اموزشی|تخصصی|مهارتی)|دوره (?:اموزشی|انلاین|تخصصی|مهارتی|(?:رایگان )?اموزش)|بوت ?کمپ|مستر ?کلاس|""" +
            """(?:کلاس|اموزش) (?:مکالمه|کنکور|برنامه ?نویسی|زبان|طراحی|مهارت)|سمینار|جلسه معرفی دوره""",
    ), 3)
    private val enrollment = Cue(phrase(
        """(?:برای|جهت|لینک) (?:ثبتنام|شرکت در دوره)|ثبتنام کنید|ثبتنام(?: رایگان)? *(?=[:：]|$LINK)|""" +
            """رزرو (?:صندلی|جایگاه)|اطلاعات بیشتر(?: و ثبتنام)? *(?=[:：]|$LINK)|شرکت کنید|بپیوندید|enroll now""",
    ), 3)
    private val courseTerms = Cue(phrase(
        """مهلت (?:ثبتنام|شرکت)|ظرفیت محدود|تا تکمیل ظرفیت|(?:مدرک|گواهی(?: ?نامه)?) معتبر|سرفصل(?: ?ها)?|""" +
            """(?:شرکت|اموزش|ثبتنام|دسترسی) رایگان|تخفیف|هزینه (?:دوره|ثبتنام)|پیش ثبتنام|از صفر تا صد|""" +
            """(?:به صورت|برای اولین بار) رایگان|تخفیف (?:هنرجویان|دانشجویان)|از صفر تا|ورود به بازار کار|""" +
            """بدون پیش ?نیاز|منتور(?:شیپ)?|پروژه (?:تیمی|عملی)|پرداخت (?:در )?قسطی""",
    ), 2)
    private val paidCourse = Cue(phrase(
        """(?:قیمت|هزینه) دوره|خرید دوره|(?:قیمت|هزینه) (?:ثبتنام|اموزش)|تخفیف (?:دوره|اموزش|ثبتنام)""",
    ), 3)
    private val courseAudience = Cue(phrase(
        """ویژه (?:علاقه مندان|دانشجویان|داوطلبان|هنرجویان|متقاضیان)|(?:تمرین|پروژه) عملی|""" +
            """(?:اموزش|یادگیری) از صفر|تخفیف (?:تا|ویژه)|مهلت استفاده|پس از (?:امشب|مهلت) افزایش قیمت""",
    ), 2)
    private val publicEnrollment = Cue(phrase(
        """(?:اغاز|شروع) ثبتنام|ثبتنام (?:اغاز|شروع) شد|(?:اعلام|فراخوان) پذیرش (?:دانشجو|هنرجو)|""" +
            """پذیرش (?:دانشجو|هنرجو) (?:بدون ازمون|بر اساس سوابق تحصیلی)|ثبتنام بدون ازمون""",
    ), 4)
    private val enrollmentTerms = Cue(phrase(
        """مهلت ثبتنام|ظرفیت محدود|ویژه (?:داوطلبان|متقاضیان)|بدون ازمون|شهریه (?:قسطی|تخفیف ?دار)|""" +
            """(?:سامانه|لینک) ثبتنام|اطلاعات بیشتر و ثبتنام|(?:ثبتنام|اموزش) رایگان""",
    ), 3)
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
    private const val SUBSCRIPTION_TERM = """(?:ماهانه|سالانه|(?:[0-9]{1,2}|یک|سه|شش|دوازده) ?(?:ماهه|ساله))"""
    private val paidSubscription = Cue(phrase(
        """(?:قیمت|هزینه|نرخ) (?:اشتراک|عضویت) $SUBSCRIPTION_TERM *[:=]? *${CommercialTerms.PRICE}|""" +
            """(?:اشتراک|عضویت) $SUBSCRIPTION_TERM[ :،,]{1,6}(?:فقط |از )?${CommercialTerms.PRICE}|""" +
            """(?:اشتراک|عضویت) $SUBSCRIPTION_TERM (?:با )?قیمت (?:ویژه|کمتر)|""" +
            """(?:اشتراک|عضویت) $SUBSCRIPTION_TERM با تخفیف(?: [0-9]{1,3} *درصد)?|""" +
            """(?:دوره|اشتراک) ازمایشی (?:رایگان|[0-9]{1,3} *روزه|یک ?ماهه)""",
    ), 4)
    private val startSubscription = Cue(phrase(
        """(?:برای|جهت) (?:خرید|فعالسازی) (?:اشتراک|عضویت|اقدام کنید)|""" +
            """(?:فعال|فعالسازی) (?:کنید|کنین)|(?:خرید|تهیه|فعالسازی) اشتراک *(?=[:：])|""" +
            """(?:همین حالا |اکنون )?(?:عضو شوید|ثبتنام کنید)|رایگان امتحان کنید|""" +
            """(?:دوره|نسخه) ازمایشی را شروع کنید|(?:اشتراک|عضویت)(?: را| رو)? (?:بخرید|فعال کنید)""",
    ), 3)
    private val subscriptionPurchaseRoute = Cue(phrase(
        """خرید و فعالسازی(?: (?:اشتراک|عضویت))? *(?=[:：])""",
    ), 3)

    fun hasRenewalOffer(evidence: CampaignEvidence): Boolean =
        evidence.matches(renewalSubject, renewalAction, renewalBenefit, WEB) ||
            evidence.matches(expiringNudge, immediateRenewal)

    private val releaseMedia = Cue(phrase(
        """فیلم(?:یه)?|سریال|مستند|قسمت(?:های)? (?:اول|دوم|سوم|چهارم|پنجم|ششم|هفتم|جدید|اخر|[0-9]{1,3})|""" +
            """(?:قسمت|اپیزود) (?:هشتم|نهم|دهم|پایانی|بعدی|تازه)|""" +
            """قسمت(?: ?های)? جدید|سینمای انلاین|اکران انلاین|انیمیشن|new episodes?""",
    ), 4)
    private val streamInvitation = Cue(phrase(
        """برای تماشا|تماشا ?(?:کن(?:ید|ین)?|بفرمایید)|تماشا(?:ی)?(?= (?:قسمت|در|$LINK))|""" +
            """(?:در سینمای انلاین|اکران انلاین)|(?:در|تو) [\p{L}]{2,22} رایگان تماشا|""" +
            """(?:رایگان|همین حالا|هم ?اکنون) $WATCH|بزنی (?:رو|روی) لینک|""" +
            """قسمت(?: ?های)? جدید (?:رو|را) از دست ند(?:ید|هید)|""" +
            """(?:(?<=فیلم )|(?<=سریال ))ببین(?:ید|ین)?""",
    ), 3)
    private val releaseFrame = Cue(phrase(
        """اکنون در|پرفروش ?ترین|پخش اختصاصی|تماشا بدون اشتراک|دسترسی رایگان برای مشترکین|""" +
            """(?:بدون (?:نیاز به )?خرید اشتراک|بدون هزینه اشتراک)|""" +
            """(?:منتشر|اماده پخش) شد|از امروز (?:در دسترس|روی پلتفرم)|(?:امشب|از امشب) روی انتن""",
    ), 2)
    private val linkedViewing = Cue(phrase(
        """(?:دیدن|تماشای) (?:قسمت|فیلم|سریال) *(?=[:：]|$LINK)|""" +
            """$WATCH *(?=[!؟.:：]?[ \n]{0,8}$LINK)|""" +
            """(?:از|در) (?:این لینک|طریق لینک|اپلیکیشن|پلتفرم) [^.!؟؛;\n]{0,24}?$WATCH""",
    ), 3)
    private val viewingReward = Cue(phrase(
        """(?:شانس|فرصت) (?:دریافت|بردن) (?:جایزه|هدیه)|(?:جایزه|هدیه|پاداش) (?:ببر(?:ید|ین)?|بگیر(?:ید|ین)?)|""" +
            """(?:امتیاز|اعتبار) (?:بگیر(?:ید|ین)?|جمع کن(?:ید|ین)?)|با ترافیک (?:رایگان|نیمبها)""",
    ), 2)
    private val liveEntertainment = Cue(phrase(
        """کنسرت(?: ?نمایش|ی)?|نمایش موزیکال|(?:فیلم|کمدی) جدید سینما|اجرای زنده|نمایش صحنه ?ای""",
    ), 4)
    private val ticketOffer = Cue(phrase(
        """فروش (?:بلیت|بلیط|ساعت *[0-9]{1,2})|خرید(?: اعتباری)? *(?=[:：]|$LINK)|""" +
            """بلیت (?:بخرید|بگیرید|تهیه کنید)|(?:خرید|تهیه) بلی(?:ت|ط)|فروش بلی(?:ت|ط) روزهای""",
    ), 3)
    private val liveTiming = Cue(phrase(
        """اخرین کنسرت|اولین کنسرت|[0-9]{1,2} *(?:شهریور|مهر|ابان|اذر|دی|بهمن|اسفند)|""" +
            """همین *[1-7]? *شنبه|شب تعطیل|بزرگترین سالن|(?:هتل|سالن|باشگاه) [\p{L}]{2,24}|بعد از [0-9]{1,2} ماه""",
    ), 3)
    private const val MEETING = """(?:کلاس|جلسه|جلسات)(?: ?ها)?(?:ت|تون|تان)?"""
    private val collaborationTool = Cue(phrase(
        """$MEETING (?:و $MEETING )?(?:رو |را )?انلاین|""" +
            """تالار گفت(?: ?و)? ?گو(?:ی)?|صحن مجازی|(?:بازی|مزرعه)(?: مورد علاقه(?: ?ت|تان)?)?""",
    ), 4)
    private val launchAction = Cue(phrase(
        """از امروز|برگزار کنید|به شبکه اجتماعی|(?:امد|رسید)(?= *[\n$LINK])|شبکه اجتماعی|""" +
            """نصب(?: کنید)?(?=[:： \n]{1,8}$LINK)|اکنون با""",
    ), 3)
    private val socialGrowth = Cue(phrase(
        """فالوور(?:های)?|اکسپلور ?اینستاگرام|ممبر(?: تلگرام)?|بازدید پست|لایک و بازدید""",
    ), 4)
    private val socialPitch = Cue(phrase(
        """تضمینی|کم ?ریزش|بدون ریزش|پاپ ?اپ|vip|رشد تضمینی|تحویل فوری""",
    ), 3)
    private val lesson = Cue(phrase(
        """جمع ?بندی (?:ریاضی|هندسه|ادبیات|فارسی|زبان|عربی|زیست(?: شناسی)?|شیمی|فیزیک|کنکور|دروس)|""" +
            """(?:دسترسی به|همه) [0-9]{1,6} دوره (?:اموزشی|تخصصی)|همه دوره""",
    ), 4)
    private val lessonAccess = Cue(phrase(
        """با استاد|(?:در|با) (?:مدرسه|پلتفرم|[\p{L}]{2,22} ?مدرسه)|نمره (?:کامل|[0-9]{1,2})|""" +
            """به قیمت یک دوره|خرید اشتراک|فروش قسطی|ثبتنام ترم""",
    ), 3)
    private val instructor = Cue(phrase("""استاد [\p{L}]{2,20}"""), 3)
    private val courseSale = Cue(phrase("""فروش قسطی|خرید اشتراک|پرداخت قسطی"""), 4)
    private val courseSalePitch = Cue(phrase(
        """دسترسی به (?:همه|تمام) دوره|دوره (?:اموزشی|مهارتی)|(?:دنبال|یادگیری) مهارت(?:ی)?|تا یک ?سال دسترسی""",
    ), 3)
    private val timedProgram = Cue(phrase(
        """(?:فیلم|سریال) [\p{sc=Arabic}]{2,18} (?:امشب|امروز)|(?:پخش|اکران) (?:امروز|امشب|انلاین)|""" +
            """قسمت (?:بعدی|جدید|تازه|اخر) (?:سریال|برنامه)|پخش زنده""",
    ), 4)
    private val publicViewing = Cue(phrase(
        """(?:رایگان|اختصاصی) (?:تماشا کنید|ببینید)|به تماشا بنشینید|(?:مشاهده|تماشای) (?:انلاین|رایگان)|""" +
            """لینک تماشا|در اپلیکیشن تماشا کنید|از دست ندهید|ببینید""",
    ), 3)
    private val openViewing = Cue(phrase(
        """بدون (?:نیاز به )?(?:خرید )?اشتراک|(?:همه|تمام) قسمت|دسترسی ازاد|بدون هزینه اشتراک|ویژه (?:اسفند|تعطیلات)""",
    ), 4)
    private val platformEntertainment = Cue(phrase("""فیلم|سریال|سرگرمی|تماشای برنامه|پخش زنده|بازی انلاین"""), 2)
    private val viewingPrice = Cue(phrase(
        """رایگان|نیمبها|بدون هزینه (?:اینترنت|اشتراک)|بدون (?:نیاز به )?اشتراک""",
    ), 2)
    private val viewingInvitation = Cue(phrase(
        """تماشا (?:کنید|بفرمایید)|ببینید|برای تماشا|لینک تماشا|اکران انلاین""",
    ), 3)
    private val premiereReward = Cue(phrase(
        """برنده(?: جوایز?)? شوید|برنده جوایز?|شرکت در قرعهکشی|جایزه ببرید|جوایز (?:نقدی|ارزنده)""",
    ), 2)
    private val screeningDiscount = Cue(phrase(
        """تخفیف(?: ویژه)? (?:برای |روی )?اشتراک|(?:خرید|تمدید) اشتراک با تخفیف|کد تخفیف اشتراک""",
    ), 2)
    private val entertainmentRelease = Cue(phrase(
        """(?:سریال|انیمیشن|فیلم|فصل) (?:جدید|تازه|اختصاصی)|قسمت [0-9]{1,3} (?:سریال|قسمت)|""" +
            """فصل (?:اول|دوم|سوم|[0-9]{1,2}) سریال|(?:اکران|پخش) (?:امشب|امروز|اختصاصی|انلاین)""",
    ), 3)
    private val releaseTeaser = Cue(phrase(
        """تخفیف (?:ویژه|اختصاصی)|تماشای رایگان|خرید (?:بلیت|اشتراک)|(?:در|از) [^.!؟؛;\n]{2,36} """ +
            """(?:ببینید|تماشا کنید)|(?:لینک|برای) تماشا|به تماشا بنشینید|(?:پخش|اکران) انلاین""",
    ), 4)
    private val introductoryAccess = Cue(phrase(
        """(?:اشتراک|عضویت) (?:ازمایشی|رایگان)|(?:هفته|ماه) اول رایگان|""" +
            """(?:هفته|ماه) (?:اشتراک )?رایگان|تمدید (?:با|همراه) تخفیف""",
    ), 4)
    private val accessInvitation = Cue(phrase(
        """(?:امتحان|فعالسازی|تجربه) کنید|دسترسی بگیرید|(?:خرید|فعالسازی|تمدید)(?= اشتراک *(?:[:：]|$LINK))|""" +
            """(?:برای|لینک) (?:فعال کردن|خرید|تمدید) (?:اشتراک|عضویت)|(?:برای|لینک) ثبتنام""",
    ), 3)
    private val openCourse = Cue(phrase(
        """(?:دوره|کارگاه)(?: [\p{L}]{1,14}){0,3} رایگان شد|(?:شرکت|ثبتنام) رایگان در (?:دوره|کارگاه)""",
    ), 4)
    private val platformCommunication = Cue(phrase(
        """پیام ?رسانی|تماس (?:صوتی|تصویری|با داخل و خارج)|گفت ?و ?گوی انلاین|اخبار روز|اشتراک گذاری""",
    ), 2)
    private val platformIntroduction = Cue(phrase(
        """خدمت [^.!؟؛;\n]{0,40} در اختیار(?: شما)?(?:ست| است)|همه در (?:یک|همان) (?:برنامه|اپلیکیشن)|""" +
            """معرفی (?:خدمت|امکانات)|امکانات متعدد|(?:نسخه جدید|اپلیکیشن) را نصب کنید""",
    ), 3)
    private val workflowTool = Cue(phrase("""افزونه|نرم ?افزار فروشگاهی|سامانه قیمت ?گذاری|پنل پیامک|ابزار اتوماسیون"""), 3)
    private val workflowBenefit = Cue(phrase(
        """خودکار|اتوماسیون|قیمت رقبا|جذب مشتری|مقایسه قیمت|صرفه ?جویی در زمان|تنظیم خودکار|افزایش فروش""",
    ), 2)
    private val acquisitionBySearch = Cue(phrase(
        """(?:برای )?(?:دانلود|نصب) رایگان|جست ?و ?جو کنید|گوگل کنید|(?:ادرس|نام) افزونه را پیدا کنید""",
    ), 2)

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        message.hasUnsubscribe && (
            evidence.matches(releaseMedia, streamInvitation, route = WEB) ||
                evidence.matches(releaseMedia, linkedViewing, route = WEB)
            ) ||
            evidence.matches(releaseMedia, streamInvitation, releaseFrame, WEB) ||
            evidence.matches(releaseMedia, linkedViewing, releaseFrame, WEB) ||
            evidence.matches(releaseMedia, linkedViewing, mediaAccess, WEB) ||
            evidence.matches(releaseMedia, streamInvitation, viewingReward, WEB) ||
            evidence.matches(entertainmentRelease, releaseTeaser, route = WEB) ||
            evidence.matches(timedProgram, publicViewing, route = WEB) ||
            message.hasUnsubscribe && evidence.matches(openViewing, publicViewing, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.LINKED_OFFER)
        message.hasUnsubscribe && (
            evidence.matches(platformIntroduction, platformCommunication, platformEntertainment, WEB) ||
                evidence.matches(workflowTool, workflowBenefit, acquisitionBySearch)
            ) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.LINKED_OFFER)
        evidence.matches(liveEntertainment, ticketOffer, route = WEB) ||
            message.hasUnsubscribe && evidence.matches(liveEntertainment, liveTiming, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.EVENT_INVITATION, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(collaborationTool, launchAction, route = WEB) ||
            evidence.matches(socialGrowth, socialPitch, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.LINKED_OFFER)
        evidence.matches(lesson, lessonAccess, route = WEB) ||
            message.hasUnsubscribe && evidence.matches(lesson, instructor, route = WEB) ||
            evidence.matches(courseSale, courseSalePitch, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(introductoryAccess, accessInvitation, route = WEB) ||
            evidence.matches(paidSubscription, startSubscription) ||
            evidence.matches(paidSubscription, subscriptionPurchaseRoute, route = PURCHASE) ->
            ContextualPromotions.Match(ClassificationReason.SUBSCRIPTION_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(media, viewing, mediaAccess, WEB) ||
            evidence.matches(viewingInvitation, viewingPrice, platformEntertainment, WEB) ||
            evidence.matches(screening, screeningDiscount, premiereReward, WEB) ||
            evidence.matches(screening, mediaAccess, subscriptionIncentive, WEB) ||
            evidence.matches(media, mediaAccess, subscriptionIncentive, WEB) ->
            ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.SUBSCRIPTION_OFFER)
        evidence.matches(screening, screeningVoucher, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.VOUCHER_CODE)
        evidence.matches(media, serviceTrial, discoveryQuestion, WEB) ||
            evidence.matches(sportsStream, viewing, streamBenefit, WEB) ->
            ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        evidence.matches(episodeRelease, viewing, streamBenefit, WEB) ||
            evidence.matches(episodeRelease, serviceTrial, discoveryQuestion, WEB) ->
            ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(software, appDownload, route = WEB) ||
            evidence.matches(software, softwareAcquisition, softwarePitch, WEB) ||
            evidence.matches(software, softwareAcquisition, appLaunch, WEB) ||
            evidence.matches(software, appRedesign, appDistribution, WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(jobDiscovery, softwareAcquisition, route = WEB) ||
            evidence.matches(jobRoundup, jobDigest, route = WEB) ||
            evidence.matches(jobRoundup, jobListingScope, route = WEB) ||
            message.hasUnsubscribe && evidence.matches(jobDiscovery, jobDigest, route = WEB) ||
            message.hasUnsubscribe && evidence.matches(projectDiscovery, projectAudience, route = WEB) ||
            evidence.matches(projectDiscovery, projectAudience, projectAccess, WEB) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(openCourse, accessInvitation, route = WEB) ||
            evidence.matches(publicEnrollment, enrollmentTerms, route = WEB) ||
            evidence.matches(training, enrollment, courseTerms, WEB) ||
            message.hasUnsubscribe && evidence.matches(training, courseTerms, courseSalePitch, WEB) ||
            message.hasUnsubscribe && evidence.matches(training, instructor, courseTerms, WEB) ||
            evidence.matches(paidCourse, enrollment, courseAudience, WEB) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(hiring, application, openRole, WEB) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        else -> null
    }
}
