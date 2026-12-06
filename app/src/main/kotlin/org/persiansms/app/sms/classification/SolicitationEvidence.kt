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
            """خدمت|سرویس|کسب و کار|بستر دیجیتال|دفتر خدمات|شرکت|محصولات|ثبت سفارش|اعتبار خرید|فروش اقساطی|""" +
            """مشاوره|وبینار|بوت ?کمپ|کارگاه|دوره|اموزش|ثبتنام|فراخوان|فرصت شغلی|جذب نیرو|استخدام|""" +
            """کنسرت|بلیت|بلیط|فیلم|سریال|نمایش|اکران|پخش|رزرو|ویلا|اقامتگاه|هتل|پرواز|تور|مهاجرت|ویزا|""" +
            """بیمه|بسته|سیم ?کارت|شارژ|رومینگ|لوازم|دکور|مسکن|املاک|جشنواره|افتتاح|تخفیف""",
    ), 2)
    private val commercialAction = Cue(phrase(
        """بخرید|بگیرید|بیایید|بفروشید|(?:خرید|سفارش|تمدید|رزرو|نصب|ثبتنام|عضویت|فعالسازی|تماشا|معامله) (?:کنید|بزنید|بگیرید|شوید)|""" +
            """(?:ثبت|ارسال|تکمیل) (?:درخواست|رزومه|مشخصات|فرم)|درخواست خود را ثبت کنید|سفارش (?:دهید|بدهید|بدید)|""" +
            """(?:شرکت|مشارکت) کنید|(?:ثبتنام|پیشفروش|فروش بلی[تط]) (?:اغاز|شروع) شد|""" +
            """برای (?:خرید|سفارش|ثبتنام|رزرو|مشاوره|درخواست اعتبار)|(?:دریافت|درخواست) (?:پیشنهاد|اعتبار|وام|مشاوره)|""" +
            """(?:سفارش|خرید) (?:خود |شما )?(?:را |رو )?(?:ثبت|تکمیل) کنید|(?:ثبت سفارش|خرید بلی[تط]|فروش بلی[تط])|""" +
            """(?:وارد|عضو|مشترک) شوید|(?:به|در) (?:کانال|باشگاه) (?:بپیوندید|عضو شوید)""",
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
    private val businessPurpose = Cue(phrase(
        """(?:صرفه ?جویی|کاهش) (?:در )?(?:وقت|زمان|هزینه)|با (?:کیفیت|قیمت) بهتر|هزینه کمتر(?:ی)?|""" +
            """(?:انتخاب|سفارش|خرید|رزرو) (?:اسان|انلاین|راحت|سریع|بی دردسر)|""" +
            """بهترین (?:قیمت|انتخاب|گزینه|کیفیت)|(?:فرصت|شرایط|قیمت|امکان) (?:ویژه|بهتر|استثنایی)|""" +
            """(?:پرداخت|خرید) بدون (?:ضامن|بهره|کارمزد|پیش ?پرداخت)|(?:به ?صرفه|اقتصادی|مقرون به صرفه)""",
    ), 2)
    private val serviceLaunch = Cue(phrase(
        """(?:افتتاح|راه ?اندازی|رونمایی) (?:شد|شعبه|فروشگاه|سرویس|وبسایت)|(?:نسخه|سرویس|خدمت|قابلیت) (?:تازه|جدید)|""" +
            """(?:به زودی|برای نخستین بار) (?:عرضه|فروش|افتتاح)|دسترسی (?:اسان|مستقیم) به|""" +
            """(?:امکان|قابلیت) (?:جدید )?(?:خرید|پرداخت|سرمایه ?گذاری|ارسال|ثبت سفارش|رزرو|تمدید)""",
    ), 2)
    private val discoveryAction = Cue(phrase(
        """(?:مشاهده|اطلاعات|جزئیات) (?:بیشتر|کامل)|برای اشنایی|(?:همین |اکنون )?(?:ببینید|بخوانید|بشنوید)|""" +
            """(?:بروید|سر بزنید|مراجعه کنید)|(?:از طریق|روی) (?:لینک|نشانی) زیر|(?:روش|اموزش|راهنمای) فعالی?سازی""",
    ), 3)
    private val knowledgePitch = Cue(phrase(
        """درس|معلم|استاد|اموزش|دوره|سرفصل|کلاس|مدرک|کنکور|مدرسه|جمع ?بندی|تدریس|رفع اشکال|وبینار|کارگاه""",
    ), 2)
    private val courseValue = Cue(phrase(
        """(?:از صفر|از پایه|جامع|تخصصی|مهارتی|بدون پیش ?نیاز|پروژه محور|رفع اشکال|بار اول|مقدماتی|پیشرفته)|""" +
            """(?:ظرفیت|فرصت|زمان) محدود|مدرک معتبر|سوال(?:ات)? ازمون|ورود به بازار کار|فهرست دوره|ثبتنام (?:اغاز|شروع)""",
    ), 2)
    private val workListing = Cue(phrase(
        """فرصت (?:کاری|شغلی|همکاری)|جذب (?:نیرو|کاراموز|کارشناس)|استخدام|فراخوان (?:عمومی|همکاری)|""" +
            """پروژه(?: ?های)? (?:جدید|فریلنسری|فعال|برون سپاری)|اگهی (?:شغلی|استخدام|پروژه)""",
    ), 2)
    private val workEligibility = Cue(phrase(
        """(?:ارسال|ثبت) (?:رزومه|درخواست همکاری|پیشنهاد قیمت)|شرایط (?:احراز|همکاری|استخدام)|""" +
            """(?:سابقه|مهارت|مدرک) (?:کاری|مرتبط)|(?:حقوق|بیمه|مزایا)|(?:فهرست|لیست|تعداد) (?:پروژه|موقعیت|اگهی)""",
    ), 2)
    private val submitApplication = Cue(phrase(
        """(?:متقاضی(?:ان)?|علاقه مندان)|(?:ثبت|ارسال) درخواست|(?:درخواست|رزومه)(?: خود)? (?:ارسال|ثبت) کنید|""" +
            """(?:مشاهده|معرفی) (?:موقعیت|فرصت|پروژه|اگهی)|(?:ورود|دسترسی) به لینک|برای همکاری|(?:جزئیات|اطلاعات) بیشتر""",
    ), 3)
    private val publicContent = Cue(phrase(
        """تحلیل (?:تازه |جدید )?(?:بازار|بورس|روز)|(?:اخبار|خبرنامه|گزیده|بولتن) (?:روز|امروز|امشب|تازه|جدید|هفتگی)|""" +
            """سریال|مستند|قسمت(?: ?های)? (?:تازه|جدید|بعدی|اول|دوم|[0-9]{1,3})|اکران|پخش(?: (?:زنده|انلاین))?|""" +
            """شبکه (?:خبر|نمایش|سیما|[12345])|(?:خبرگزاری|رسانه) (?:رسمی|ملی)|اطلاعیه مهم""",
    ), 2)
    private val publication = Cue(phrase(
        """(?:محتوا|قسمت|تحلیل|خبر|فیلم|مستند) (?:تازه|جدید)|منتشر (?:شد|شده)|""" +
            """(?:برای شما |هم اکنون )?ارسال شد|در دسترس(?: است| قرار گرفت)|رایگان|قسمت|اکران|از دست ندهید|امشب|""" +
            """(?:خبرگزاری|رسانه ملی|روابط عمومی)|(?:ساعت|زمان پخش|روز) [0-9]{1,2}|(?:مشاهده|تماشا) از""",
    ), 2)
    private val consumption = Cue(phrase(
        """(?:برای |لینک )?(?:مشاهده|تماشا|دریافت|خواندن) (?:خبر|تحلیل|برنامه|این قسمت|فیلم|قسمت|قسمت ها)|""" +
            """(?:ببینید|بخوانید|بشنوید)|(?:مطالعه|تماشا) کنید|(?m)^(?:مشاهده|مطالعه|ببینید|تماشا)[ :：]*$""",
    ), 3)
    private val surveySubject = Cue(phrase(
        """نظر|دیدگاه|تجربه|ارزیابی|نظرسنجی|پرسشنامه|بازخورد|کیفیت خدمت|رضایت ?سنجی""",
    ), 2)
    private val shareFeedback = Cue(phrase(
        """(?:به|با) (?:ما|دیگران) [^.!؟؛;\n]{0,40}?(?:بگویید|ثبت کنید|در میان بگذارید|به اشتراک بگذارید)|""" +
            """به (?:اطلاع ما|اشتراک) (?:بگذارید|برسانید)|(?:ثبت|به اشتراک ?گذاری) (?:نظر|تجربه|دیدگاه|بازخورد)|""" +
            """(?:پاسخ|رای|امتیاز) (?:دهید|بدهید)|(?:پرسشنامه|فرم) را تکمیل کنید|شرکت (?:کنید|فرمایید)""",
    ), 3)
    private val outreachAudience = Cue(phrase(
        """(?:برای|در راستای) (?:ارایه|بهبود|ارتقا)(?: بهتر| کیفیت)? خدمت|(?:برای|به منظور) (?:شناخت|ارتقا|بهبود|ارزیابی)|""" +
            """(?:خریداران|کاربران|مشتری)(?: عزیز| گرامی)?|تجربه (?:استفاده|خرید)|از خرید شما|""" +
            """به (?:انتخاب|خرید|تصمیم) دیگران کمک|(?:از|با) (?:طریق|کلیک روی) لینک زیر""",
    ), 2)
    private val genericPortal = Cue(phrase(
        """(?:وبسایت|وب اپلیکیشن|سایت|دانلودگاه|فروشگاه برنامه|نشانی (?:سایت|وب)|نسخه (?:وب|اندروید|ایفون))""",
    ), 2)
    private val portalIntroduction = Cue(phrase(
        """(?:برای|جهت) دسترسی به|(?:دسترسی|مشاهده) از طریق|اکنون در دسترس|امکان استفاده|""" +
            """(?:از طریق|در) لینک زیر|(?:در|از) (?:بازار|فروشگاه برنامه)|(?:قابل|اماده) دانلود|ورود به سامانه""",
    ), 3)
    private val digitalPurpose = Cue(phrase(
        """(?:دسترسی|استفاده|دریافت) (?:اسان|سریع|انلاین)|(?:در|برای) (?:اندروید|ایفون|ios|android)|""" +
            """نسخه (?:وب|اندروید|ایفون)|از طریق (?:لینک|نشانی)|اطلاعات بیشتر|اپلیکیشن|خدمات (?:دیجیتال|انلاین|بانکی)""",
    ), 2)
    private val financialSubject = Cue(phrase(
        """(?:وام|تسهیلات|اعتبار خرید|سرمایه ?گذاری|خرید طلا|صندوق طلا|خرید سهام|ارز دیجیتال|سود روزانه|سود سالانه)""",
    ), 2)
    private val financialTerms = Cue(phrase(
        """(?:بدون|با کمترین) (?:کارمزد|تضمین|وثیقه|ضامن)|[0-9]{1,3} *درصد (?:سود|بازدهی)|""" +
            """سود(?: (?:تضمینی|روزشمار|روزانه|سالانه))?|(?:پایین ترین|کمترین) ریسک|قسطی|اعتبار فوری|بازپرداخت [0-9]|""" +
            """مقرون به صرفه|(?:ویژه|مختص) (?:مشتری|کاربران|شما)""",
    ), 2)
    private val financeAction = Cue(phrase(
        """(?:ثبت|ارسال) درخواست|(?:دریافت|درخواست) (?:تسهیلات|اعتبار|وام)|(?:خرید|معامله|سرمایه ?گذاری) کنید|""" +
            """(?:شروع|اغاز) (?:معامله|سرمایه ?گذاری|خرید)|(?:ثبتنام|معامله|خرید|دریافت|شرایط) *[:=：]|اطلاعات بیشتر""",
    ), 3)
    private val networkSubject = Cue(phrase(
        """رومینگ|نسل (?:چهارم|پنجم)|5g|4g|فیبر نوری|سیمکارت (?:اعتباری|دایمی|نسل جدید)|پوشش شبکه|""" +
            """بسته (?:اینترنت|مکالمه)|ارتقای سیمکارت|شارژ (?:خودکار|اضطراری)""",
    ), 2)
    private val networkPitch = Cue(phrase(
        """(?:امکان|قابلیت|پوشش|سرعت) (?:بیشتر|جدید)|پوشش (?:اینترنت|شبکه)|(?:تعویض|ارتقا|تبدیل|فعالسازی) رایگان|""" +
            """از کشور|بدون هزینه|برای استفاده|تجربه اینترنت|(?:درگاه|اپلیکیشن) (?:همراه|اپراتور)|فعالسازی رومینگ""",
    ), 2)
    private val rewardSource = Cue(phrase(
        """(?:هدیه|جایزه) (?:تولد|زادروز|عضویت|نخستین خرید)|(?:تولد|زادروز|میلاد)(?:تان|ت| شما)?|باشگاه مشتری|امتیاز (?:باشگاه|وفاداری)|""" +
            """پاداش معرفی|دعوت (?:از )?(?:دوستان|افراد جدید)|معرفی (?:دوستان|هر دوست|دوست)|اعتبار هدیه""",
    ), 2)
    private val rewardTerms = Cue(phrase(
        """(?:هدیه|پاداش|جایزه|اعتبار|امتیاز)|[0-9]{1,4} *(?:گیگ|درصد|روز)|تبدیل به|برای هر دوست|""" +
            """مطابق امتیاز|(?:به ازای|در ازای) (?:هر |اولین )?(?:دعوت|خرید|ثبتنام|معرفی)""",
    ), 2)
    private val rewardClaim = Cue(phrase(
        """(?:دریافت|گرفتن|استفاده از) (?:هدیه|پاداش|اعتبار|جایزه|امتیاز)|(?:هدیه|اعتبار|امتیاز) [^.!؟؛;\n]{0,35}?(?:بگیرید|ببرید|خرج کنید|تبدیل کنید)|""" +
            """(?:دریافت|استفاده|مشاهده) کنید|(?:بخش|لینک) (?:دعوت|باشگاه|معرفی)|(?:شروع|اغاز) دعوت|قابل دریافت|دعوت کنید|دریافت است""",
    ), 3)
    private val hostingSubject = Cue(phrase(
        """(?:سرور|میزبان) (?:مجازی|اختصاصی|ابری)|(?:هاست|میزبانی) (?:وب|وردپرس|لینوکس|ایران|ابری)|هاست""",
    ), 2)
    private val hostingSales = Cue(phrase(
        """(?:جشنواره|فروش|خرید|عرضه|پیشفروش) (?:هاست|سرور|میزبانی)|تحویل (?:فوری|انی)|ارایه سرور|فروش ویژه""",
    ), 3)
    private val hostingTerms = Cue(phrase(
        """تخفیف|ظرفیت محدود|تمدید (?:جشنواره|تخفیف)|${CommercialTerms.PRICE}|""" +
            """تعرفه ویژه|ترافیک (?:نامحدود|رایگان)|(?:تحویل|راه اندازی) فوری|(?:فقط|تنها) تا""",
    ), 2)
    private val softwareOutlet = Cue(phrase(
        """(?:از|در) (?:بازار|فروشگاه برنامه)|برای (?:کاربران )?(?:اندروید|ایفون|ios|android)|وب اپلیکیشن|نسخه وب|""" +
            """(?:لینک|نشانی) مستقیم|نسخه (?:اندروید|ایفون)|(?:دریافت|نصب) از طریق""",
    ), 2)
    private val releaseRoute = Cue(phrase(
        """(?:گرفتن|دریافت|نصب|دانلود)|(?:ویژه|پیشنهاد) برای کاربران|(?:در دسترس|منتشر) (?:شد|است)|""" +
            """(?:برای )?(?:کاربران|دارندگان) (?:گوشی|موبایل|اندروید|ایفون)|دسترسی به|بروز ?رسانی""",
    ), 3)
    private val storefrontOffer = Cue(phrase(
        """(?:فروش|سفارش) (?:ویژه|عمده|اقساطی|مستقیم|انلاین)|(?:خرید|سفارش) به قیمت|خرید مستقیم از تولید|""" +
            """(?:قیمت|تعرفه) (?:تولیدی|همکاری|عمده|کارخانه)|بهترین قیمت|خرید(?: انلاین)? و ارسال|""" +
            """ارزان(?: ?ترین)? قیمت|ارسال (?:رایگان|به سراسر)|(?:تخفیف|حراج) (?:انبوه|عمده|ویژه)|در (?:فروشگاه|نمایندگی)""",
    ), 3)
    private val productSelection = Cue(phrase(
        """(?:فهرست|لیست|مدل|کالکشن|سری|نمونه) (?:جدید|تازه|کالا|محصول|قیمت)|مجموعه (?:جدید|تازه)|""" +
            """انواع|تنوع (?:کالا|محصول|مدل)|تعداد محدود|طعم|موجود در|محصول (?:تازه|جدید)""",
    ), 2)
    private val itemPricing = Cue(phrase(
        """${CommercialTerms.PRICE}|${CommercialTerms.PERCENT}|(?:قیمت|تعرفه) *[:=：] *${CommercialTerms.VALUE}|""" +
            """(?:به ازای|از|هر|فقط) *[0-9]{2,6} *(?:هزار|میلیون|تومان)""",
    ), 2)
    private val shoppingPrompt = Cue(phrase(
        """(?:سفارش|خرید|ثبت سفارش) (?:کنید|بدهید|بزنید|انلاین|از|در)|(?:خرید|سفارش|فروش) *[:=：]|""" +
            """مشاهده و (?:خرید|سفارش)|رزرو کنید|برای خرید|بخرید|(?:تخفیف|قیمت) را ببینید""",
    ), 3)

    fun comparisonOffer(evidence: CampaignEvidence): Boolean =
        evidence.matches(comparison, response, expectedBenefit)

    fun advertisesAuthentication(evidence: CampaignEvidence): Boolean =
        evidence.matches(serviceDescription, commercialAction, commercialBenefit) ||
            evidence.matches(serviceDescription, commercialAction, prospect) ||
            evidence.matches(serviceDescription, response, commercialBenefit) ||
            evidence.acrossClauses(serviceDescription, response, businessPurpose)

    fun referralPitch(evidence: CampaignEvidence): Boolean =
        evidence.acrossClauses(rewardSource, rewardClaim, rewardTerms, WEB)

    fun hostingSale(evidence: CampaignEvidence): Boolean =
        evidence.acrossClauses(hostingSubject, hostingSales, hostingTerms)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        comparisonOffer(evidence) ->
            ContextualPromotions.Match(ClassificationReason.COMPARATIVE_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(publicSurvey, surveyAction) ->
            ContextualPromotions.Match(ClassificationReason.SURVEY_INVITATION, ClassificationReason.BRAND_OUTREACH)
        !surveyTiedToEvent.containsMatchIn(evidence.text) &&
            (evidence.matches(feedbackRequest, feedbackChannel, publicFeedback, WEB) ||
                evidence.acrossClauses(surveySubject, shareFeedback, outreachAudience, WEB)) ->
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
        evidence.acrossClauses(publicContent, consumption, publication, WEB) ->
            ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.BRAND_OUTREACH)
        evidence.matches(downloadTarget, downloadPrompt, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.PURCHASE_ACTION)
        evidence.acrossClauses(downloadTarget, releaseRoute, softwareOutlet, WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.BRAND_OUTREACH)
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
        evidence.matches(storefrontOffer, shoppingPrompt, subject) ||
            evidence.matches(storefrontOffer, itemPricing, productSelection) ||
            evidence.matches(storefrontOffer, itemPricing, RetailVocabulary.goods) ||
            evidence.matches(productSelection, shoppingPrompt, RetailVocabulary.goods, CONTACT) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        evidence.acrossClauses(knowledgePitch, enrollment, courseValue, CONTACT) ||
            evidence.matches(knowledgePitch, response, courseValue) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.acrossClauses(workListing, submitApplication, workEligibility, CONTACT) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.acrossClauses(financialSubject, financeAction, financialTerms, WEB) ->
            ContextualPromotions.Match(ClassificationReason.FINANCING_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        hostingSale(evidence) ->
            ContextualPromotions.Match(ClassificationReason.SERVICE_SOLICITATION, ClassificationReason.COMMERCIAL_TERMS)
        evidence.acrossClauses(genericPortal, portalIntroduction, digitalPurpose, WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.BRAND_OUTREACH)
        evidence.acrossClauses(networkSubject, bundleActivation, networkPitch, PURCHASE) ||
            evidence.acrossClauses(networkSubject, discoveryAction, networkPitch, PURCHASE) ->
            ContextualPromotions.Match(ClassificationReason.PACKAGE_OFFER, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        referralPitch(evidence) ->
            ContextualPromotions.Match(ClassificationReason.LOYALTY_REWARD, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.acrossClauses(subject, commercialAction, businessPurpose) ||
            evidence.acrossClauses(RetailVocabulary.goods, commercialAction, businessPurpose) ||
            evidence.acrossClauses(subject, discoveryAction, serviceLaunch, CONTACT) ||
            evidence.acrossClauses(subject, response, businessPurpose) ->
            ContextualPromotions.Match(ClassificationReason.SERVICE_SOLICITATION, ClassificationReason.COMMERCIAL_TERMS)
        else -> null
    }
}
