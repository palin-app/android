package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.PERCENT
import org.persiansms.app.sms.classification.CommercialTerms.PRICE
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object OutboundCampaigns {
    private const val NEAR = """[^.!؟؛;\n]{0,48}?"""
    private const val AMOUNT = CommercialTerms.MONEY
    private val catalogTerms = phrase(
        """کف قیمت|کالا ?برگ|حراج|طوفان تخفیف(?:ات)?|لیست (?:قیمت|تخفیف)|قیمت(?: ?های)? (?:عمده|استثنایی)|ایام فروش""",
    )
    private val catalogPriceLine = Regex(
        """(?m)^[ \p{S}•]{0,8}[\p{sc=Arabic}][^\n]{1,39}? *(?:$AMOUNT *(?:تومن|تومان|ریال)?|""" +
            """${CommercialTerms.PERCENT})[ !،.]{0,5}$""",
    )
    private val shortDeadline = phrase("""[0-9]{1,2} *(?:روز|ساعت)(?: فرصت| مهلت)?|(?:مدت|زمان) محدود""")
    private val retailLocation = phrase("""تقاطع|بلوار|پلاک|پاساژ|طبقه|شعبه""")
    private val marketBranch = phrase("""سوپر ?مارکت|هایپر ?مارکت|مارکت|فروشگاه زنجیره ?ای|شعب(?:ه| ?های)?""")
    private val marketPeriod = phrase(
        """[0-9]{1,2} *روز|فقط (?:امروز|فردا|تا|[0-9]{1,2} *(?:مهر|ابان|اذر|دی|بهمن|اسفند|شهریور))|کالا ?برگ""",
    )
    private val contactAction = Regex(
        """(?<![0-9])(?:\+98|0098|0)[ -]?(?:[0-9][ -]?){5,9}[0-9](?![0-9])|""" +
            """(?<![\p{L}\p{N}])(?:ارسال|پیامک) *(?:عدد *)?[0-9]{1,4}(?![\p{L}\p{N}])""",
    )
    private val salesTerms = phrase("""(?:ماهی(?:انه)? *$AMOUNT|بدون (?:چک|ضامن)|قسطی|اقساطی|تحویل فوری|کف قیمت)""")
    private val localService = phrase(
        """قالی ?شویی|خشک ?شویی|مبل ?شویی|ایمپلنت|کاشت دندان|کلینیک زیبایی|شست ?شوی فرش""",
    )
    private val convenience = phrase(
        """تحویل (?:در|درب) منزل|سفارش انلاین|(?:خشک ?شویی|قالی ?شویی) انلاین|کد (?:سورپرایز|تخفیف|هدیه)""",
    )
    private val enrollment = phrase(
        """ثبت ?نام (?:دانشگاه|بدون کنکور|دوره|کارگاه)|(?:دوره (?:جامع|تخصصی|مهارتی)|اموزش مربی)""",
    )
    private val admissionsTerms = phrase(
        """ویژه شاغلین|بدون کنکور|(?:کاردانی|کارشناسی)(?: ناپیوسته)?|دکترا|""" +
            """(?:مدرک|گواهی ?نامه) *(?:[+➕]|و) *(?:شغل|استخدام)|هدف (?:افزایش فروش|بازاریابی)""",
    )
    private val commercialAmount = phrase(VALUE)
    private val financing = phrase(
        """اعتبار (?:واقعی|خرید)|با *$VALUE *(?:اعتبار|وام)|$VALUE *(?:اعتبار|وام)|""" +
            """(?:وام بگیر(?:ید)?|دریافت وام|پرداخت اعتباری|کارت$NEAR متصل به (?:موجودی|دارایی))""",
    )
    private val financingProduct = phrase(
        """(?:شهر ?)?(?:لوازم|کالای) خانگی|مبلمان|طلا|نقره|(?:خرید|درخواست|دریافت) کارت|بدون کارمزد|قرعه ?کشی""",
    )
    private val purchaseInvitation = phrase(
        """(?:رزرو|خرید|اجاره|تهیه|تمدید) (?:کن(?:ید|ین)?|از|با)|""" +
            """(?:مشاهده و رزرو|رزرو و پرداخت|اجاره قسطی)|(?:بخر|بگیر)(?:ید|ین)?|ثبت سفارش|""" +
            """(?:سر بزن|انتخاب کن|سفر کن|مشاهده کن|خودت ببین)(?:ید|ین)?""",
    )
    private val travel = phrase(
        """(?:رزرو|اجاره)$NEAR(?:اقامتگاه|هتل|ویلا|کلبه|سفر|تور|گشت|بلیت)|اقامتگاه|ویلا|بوم ?گردی|گردشگری|""" +
            """تور(?: ?های)? (?:مسافرتی|گردشگری|یک ?روزه|لحظه اخری)""",
    )
    private val travelPitch = phrase(
        """قیمت(?: ?های)? (?:بهتر|عالی|مناسب)|تخفیف|قسطی|اقساطی|محبوب ?ترین|مورد علاقه|""" +
            """پشتیبانی [0-9]{1,2} ساعته|رزرو و پرداخت|مشاهده و رزرو|رزرو فوری|سفر اقتصادی|تور لحظه اخری|پرداخت مرحله ای""",
    )
    private val rideService = phrase(
        """تاکسی ?(?:اینترنتی|ان ?لاین)|(?:سفر|سرویس)(?: ?ها(?:ی)?)? (?:درون ?شهری|بین ?شهری|شهری)|""" +
            """درخواست (?:خودرو|تاکسی|سفر)|سفر (?:اول|اشتراکی)|همسفر|باهمسفر""",
    )
    private val rideBenefits = phrase(
        """ارزان|اقتصادی|کم ?هزینه|قیمت مناسب|بدون هزینه رزرو|سفر$NEAR رایگان(?:ه)?|رایگان سفر|تخفیف سفر اول|""" +
            """سرویس شبانه ?روزی|کاهش هزینه(?: ?های)? رفت و امد""",
    )
    private val rideDiscount = phrase(
        """تخفیف(?: ?ها(?:ی)?)?[^.!؟؛;]{0,80}(?:تا سقف *$VALUE|کد تخفیف)|""" +
            """(?:سفر|مسیر)(?: ?ها(?:ی)?)? (?:اول|بعدی|بعدت|بعدتان)$NEAR(?:$PERCENT|تا سقف *$VALUE)|""" +
            """(?:یک|[0-9]{1,2}) سفر *$PERCENT""",
    )
    private val rideTrial = phrase(
        """رایگان$NEAR (?:سفر برو|بگیر(?:ید)?|امتحان کن(?:ید)?)|(?:کد|کوپن) *[:：] *[a-z][a-z0-9_-]{2,20}""",
    )
    private val freeRideInvitation = phrase("""رایگان[،, ]+$NEAR(?:تاکسی|تپسی|اسنپ) بگیر(?:ید)?|رایگان سفر برو""")
    private val storefront = phrase(
        """(?:محصولات|دسته ?بندی) (?:فصل(?:ی)?|پاییزی|بهاری|تابستانی|زمستانی|جدید|عطر(?: ?ها(?:ی)?)?|محصولات)|""" +
            """(?:ثبت|ارسال) سفارش(?:ات| ?ها(?:ت|ی)?)?|(?:فروشگاه اینترنتی|سایت)$NEAR در دسترس (?:است|قرار گرفت)""",
    )
    private val storefrontPitch = phrase(
        """(?:سر بزن(?:ید)?|تحویل (?:فوری|درب? منزل)|(?:هزینه|روش) ارسال|ارسال رایگان)|""" +
            """کانال (?:بله|روبیکا|تلگرام|ایتا|رسمی|فروشگاه)|انتخاب(?:ی)? تازه""",
    )
    private val seasonalProducts = phrase(
        """(?:مجموعه|کلکسیون)(?: ?ای| ?های)? (?:از )?(?:بهترین |جدیدترین |جدید )?(?:عطر(?: ?ها(?:ی)?)?|پوشاک|لباس|کفش|محصولات|رایحه ?ها)|""" +
            """(?:عطر|رایحه|لباس|پوشاک)(?: ?ها(?:ی)?)? (?:گرم|خنک|تابستانی|پاییزی|زمستانی|بهاری)""",
    )
    private val shoppingSeason = phrase("""بهار|تابستان|پاییز|زمستان|یلدا|نوروز|پایان فصل""")
    private val discountDirectory = phrase("""(?:انواع|فهرست|لیست) تخفیف(?:ات| ?های)?""")
    private val fixedDiscount = phrase("""تخفیف *[:=]? *${CommercialTerms.PRICE}|${CommercialTerms.PRICE} تخفیف""")
    private val browse = phrase("""(?:جهت|برای) اطلاع از|به لینک زیر مراجعه (?:کنید|نمایید)|مشاهده(?: از طریق)?""")
    private val digitalProduct = phrase(
        """وب ?سرویس|مرورگر|فضای ابری?|هاست|میزبانی|سیم ?کارت|بیمه (?:سرقت|موبایل)|دوره ?های اموزشی""",
    )
    private val productPitch = phrase(
        """رایگان|به قیمت قبل|نصف قیمت|بدون کارمزد|جلوگیری از فیشینگ|ضمانت بازگشت وجه|فقط با $VALUE""",
    )
    private val hostingSale = phrase(
        """(?:خرید|تمدید) (?:هاست|میزبانی|سرور)$NEAR(?:مبلغ|هزینه) [0-9]{1,2} ماه """ +
            """(?:را|رو) (?:بپرداز(?:ند|ید|ن|ی)|پرداخت کن(?:ند|ید)?)""",
    )
    private val hostingPurchaseMenu = phrase(
        """برای خرید[ ،,/] *(?:و )?تمدید(?:[ ،,/] *(?:و )?ارتقا)?$NEAR اقدام کن(?:ید)?""",
    )
    private val hostingProduct = phrase("""هاست|میزبانی وب|سرور(?: مجازی)?|خرید دامنه""")
    private val limitedBuyers = phrase("""(?:فقط|تنها) [0-9]{1,4} *نفر|ظرفیت محدود""")
    private val introductoryCloud = phrase(
        """[0-9]{1,4} *گیگ(?:ا ?بایت)? *(?:(?:فضای|حافظه) (?:ابری?|ذخیره ?سازی) رایگان|""" +
            """(?:فضای|حافظه) رایگان (?:ابری?|ذخیره ?سازی)|(?:فضای|حافظه) (?:ابری?|ذخیره ?سازی) هدیه)""",
    )
    private val hostingGift = phrase(
        """[0-9]{1,4} *(?:ساعت|روز|ماه) (?:سرور|هاست|میزبانی)(?: ابری| اشتراکی| مجازی)? (?:هدیه|رایگان)""",
    )
    private val subscriptionPlan = phrase(
        """(?:[0-9]{1,2}|یک|دو|سه) *ماهه (?:اختصاصی|ویژه)|اشتراک(?: ?های)? (?:اختصاصی|ویژه|پرو)|""" +
            """[0-9]{1,2} *ماه$NEAR (?:اختصاصی|ویژه|پریمیوم|پرمیوم|پرمیام)""",
    )
    private val installmentPrice = phrase("""[0-9]{1,2} *قسط(?:ه|ی)?[ :،]*(?:\n *){0,2}$PRICE""")
    private val immediateDeadline = phrase("""فقط تا|فقط امشب|(?:تا پایان|تا اخر) (?:روز|امشب|هفته)|فرصت محدود""")
    private val medicine = phrase("""(?:داروی|امپول) (?:کاهش وزن|لاغری)|محصول(?: ?های)? لاغری""")
    private val pharmacyPurchase = phrase("""خرید از|سفارش دارو""")
    private val medicalBooking = phrase(
        """(?:نوبت (?:و مشاوره (?:ان ?لاین|اینترنتی) (?:پزشکی|درمانی)|پزشک(?:ی|ت|تان)?|ویزیت)|""" +
            """ویزیت (?:ان ?لاین|اینترنتی)|مشاوره (?:پزشکی|درمانی))""",
    )
    private val firstAppointment = phrase(
        """(?:نوبت|ویزیت|مشاوره)$NEAR(?:بگیر(?:ید|ین)?|رزرو کن(?:ید|ین)?|رزرو ان ?لاین|ثبت کن(?:ید|ین)?)|""" +
            """نوبت و مشاوره (?:ان ?لاین|اینترنتی) (?:پزشکی|درمانی)""",
    )
    private val phoneInsurance = phrase("""بیمه$NEAR سرقت (?:گوشی|موبایل)|سرقت (?:گوشی|موبایل)$NEAR بیمه""")
    private val insurancePitch = phrase("""بیمه کن(?:ید)?|بیمه$NEAR قسطی|(?:ماهی|ماهانه)$NEAR(?:تومان|تومن)""")
    private val featureRelease = phrase(
        """(?:اپدیت|به ?روز ?رسانی|نسخه|قابلیت) جدید|اپلیکیشن$NEAR منتشر شد|""" +
            """سرویس(?: ?های)? جدید$NEAR اضافه شد|(?:امکان|قابلیت) ارسال تیکت$NEAR فعال شد|""" +
            """ارسال تیکت در سایت فعال شد|(?:رونمایی از|جدیدترین) (?:مدل|محصول)""",
    )
    private val featureAccess = phrase(
        """نسخه (?:ایفون|اندروید|ویندوز)|در دسترس (?:مشترکین|مشترکان|کاربران)|در (?:سایت|پنل|اپلیکیشن)|""" +
            """(?:اپدیت|به ?روز ?رسانی) (?:جدید )?(?:بانک|فهرست) شماره|کد ?پستی|مشاهده و خرید""",
    )
    private val publicServiceMenu = phrase(
        """مدیریت سرویس|خدمت در محل|انواع خدمات|انتخاب(?: بهترین)? شبکه|مدیریت بسته(?: ?های)? اینترنت""",
    )
    private val serviceMenuAction = phrase(
        """خرید بسته|تمدید بسته|ثبت درخواست از طریق|(?:بدون مراجعه حضوری)""",
    )
    private val serviceMenuChannel = phrase("""شماره ?گیری|کد دستوری|(?:سوپر ?)?اپلیکیشن""")
    private val seasonal = phrase("""نوروز|(?:تعطیلات|مناسبت) عید|عید نوروز|سالگرد""")
    private val networkSelection = phrase("""انتخاب (?:بهترین )?شبکه|شبکه(?: دلخواه)?(?:ت|تان)? (?:را|رو) انتخاب""")
    private val dialCode = ClassificationRules.ussd
    private val club = phrase("""باشگاه ?مشتریان|جشنواره|سالگرد (?:فعالیت|تاسیس)""")
    private val audienceOutreach = phrase(
        """خوشحالیم که$NEAR همراه(?:مون| ما) هستید|به ?زودی (?:اغاز|شروع) می ?شود|منتظر (?:اغاز|شروع)""",
    )
    private val courseRecommendations = phrase(
        """(?:دوره|کارگاه)(?: ?های)? (?:مخصوص|پیشنهادی)|چند دوره$NEAR پیشنهاد داده|(?:مشاهده|تهیه) دوره(?: ?ها)?""",
    )
    private val careerTraining = phrase("""دوره(?: ?های)?|بوت ?کمپ|کارگاه(?: ?های)?|وبینار""")
    private val careerBenefit = phrase("""مسیر شغلی|اینده شغلی|تغییر شغل|ورود به بازار کار|فرصت استخدام|امادگی مصاحبه""")
    private val careerInvitation = phrase(
        """(?:تصمیم|بهره) بگیر(?:ید|ین)?|(?:مسیر|مهارت)$NEAR (?:انتخاب|شروع) کن(?:ید|ین)?|دوره (?:را|رو) شروع کن(?:ید)?""",
    )
    private val courseProspecting = phrase(
        """(?:بر اساس|براساس) علاقه|(?:مخصوص|پیشنهادی برای) خودت""",
    )
    private val courseAuthorInvite = phrase("""(?:ایجاد|ساخت) اولین دوره|دوره (?:خود|خودتان) را بسازید""")
    private val sampleSubmission = phrase("""نمونه (?:ویدیو|تدریس|درس)$NEAR ارسال (?:کنید|نمایید)""")
    private val survey = phrase("""نظر ?سنجی|پرسش ?نامه""")
    private val surveyAction = phrase("""(?:این بار )?شما بگویید|نظر(?:تان| شما) را (?:بگویید|ثبت کنید)|(?:پاسخ|تکمیل)""")
    private val publicSurvey = phrase("""(?:نظر ?سنجی|پرسش ?نامه)(?: کوتاه| عمومی| سالانه)?[^.!؟؛;]{0,60}?\s{1,3}شرکت کن(?:ید)?""")
    private val rewardedSurvey = phrase(
        """(?:با |برای )?شرکت در (?:این |یک )?(?:نظر ?سنجی|پرسش ?نامه)|تکمیل (?:این )?(?:نظر ?سنجی|پرسش ?نامه)""",
    )
    private val surveyIncentive = phrase(
        """کد ?تخفیف|هدیه(?: ?ای)? بگیر(?:ید)?|دریافت (?:هدیه|جایزه|اعتبار)|شانس (?:برد|قرعه ?کشی)""",
    )
    private val event = phrase(
        """پنل (?:سرمایه گذاری|تخصصی)|نمایشگاه|اجرای (?:زنده|موسیقی)|روی صحنه|""" +
            """المپیک (?:فناوری|رباتیک)|المپیاد (?:فناوری|رباتیک)""",
    )
    private val eventSchedule = phrase(
        """ساعت *[0-9]{1,2}(?::[0-9]{2})?|هر شب|(?:امشب|فردا) در|پخش می ?شود""",
    )
    private val publicProgram = phrase(
        """(?:استیج|سن|صحنه) اصلی|با (?:حضور|هنرمندی)|(?:از|در) شبکه (?:[0-9]{1,2}|یک|دو|سه|چهار)|""" +
            """(?:اجرای|برنامه) هنرمندان|پای تلویزیون""",
    )
    private val ticketedShow = phrase(
        """ت[یئ]?اتر|کنسرت|سیرک|نمایش (?:عروسکی|موزیکال|کودک|صحنه ?ای)|اکران (?:ویژه|فیلم)|برنامه زنده""",
    )
    private val ticketBooking = phrase(
        """(?:رزرو|تهیه|خرید) (?:کن(?:ید|ین)?|بلیت|بلیط|صندلی)|(?:بلیت|بلیط) (?:بخر(?:ید|ین)?|بگیر(?:ید|ین)?)""",
    )
    private val collateralLoan = phrase(
        """(?:با|به) (?:پشتوانه|ضمانت|وثیقه) (?:طلا(?:ت|تان|ی)?|سکه|شمش|دارایی دیجیتال)|وام (?:با|روی) (?:طلا|سکه|شمش)""",
    )
    private val loanInvitation = phrase("""وام بگیر(?:ید|ین)?|(?:دریافت|درخواست) (?:وام|تسهیلات)|ثبت درخواست (?:وام|اعتبار)""")
    private val collateralTerms = phrase("""بدون (?:چک|ضامن|سفته)|تا *$VALUE""")
    private val digitalAsset = phrase(
        """بیت ?کوین|اتریوم|ریپل|تتر|دوج ?کوین|سولانا|رمز ?ارز(?: ?ها)?|ارز دیجیتال""",
    )
    private val marketPitch = phrase(
        """(?:بهترین|بالاترین|پایین ?ترین) (?:قیمت|نرخ)|(?:زیر|کمتر از) قیمت بازار|""" +
            """(?:کمیسیون|کارمزد) صفر|بدون (?:پرداخت )?(?:کارمزد|کمیسیون)""",
    )
    private val exchange = phrase("""صرافی (?:ارز(?:های)? دیجیتال|ان ?لاین)|(?:معامله|خرید و فروش) رمز ?ارز""")
    private val marketAction = phrase(
        """بخر(?:ید|ین)?|خرید کن(?:ید|ین)?|خودت(?:ان)? ببین(?:ید|ین)?|قیمت(?: ?ها)? (?:را|رو) از دست نده(?:ید|ین)?""",
    )
    private val referralReward = phrase(
        """(?:برای|به ازای|با) (?:حداقل )?(?:هر|یک|[0-9]{1,3}) دعوت موفق|دعوت کن(?:ید)? و هدیه بگیر(?:ید)?""",
    )
    private val reward = phrase("""سکه|امتیاز|هدیه|جایزه|قرعه ?کشی""")

    fun match(message: ClassificationText): ClassificationReason? {
        val text = message.marketingText
        val link = ClassificationText.LINK in text
        val footer = message.hasUnsubscribe
        return when {
            footer && catalogTerms.containsMatchIn(text) &&
                (shortDeadline.containsMatchIn(text) || retailLocation.containsMatchIn(text)) &&
                catalogPriceLine.findAll(text).take(3).count() == 3 -> ClassificationReason.COMMERCIAL_LISTING
            footer && marketBranch.containsMatchIn(text) && marketPeriod.containsMatchIn(text) &&
                (retailLocation.containsMatchIn(text) || catalogTerms.containsMatchIn(text)) &&
                catalogPriceLine.findAll(text).take(2).count() == 2 -> ClassificationReason.COMMERCIAL_LISTING
            footer && localService.containsMatchIn(text) &&
                ((contactAction.containsMatchIn(text) && salesTerms.containsMatchIn(text)) ||
                    (link && convenience.containsMatchIn(text))) -> ClassificationReason.COMMERCIAL_LISTING
            footer && enrollment.containsMatchIn(text) && admissionsTerms.containsMatchIn(text) &&
                (link || contactAction.containsMatchIn(text) || text.count { it == '\n' } >= 3) ->
                ClassificationReason.REGISTRATION_OFFER
            (footer || link) && financing.containsMatchIn(text) && financingProduct.containsMatchIn(text) &&
                (link || commercialAmount.containsMatchIn(text)) -> ClassificationReason.FINANCING_OFFER
            link && travel.containsMatchIn(text) && travelPitch.containsMatchIn(text) &&
                (footer || purchaseInvitation.containsMatchIn(text)) -> ClassificationReason.TRAVEL_OFFER
            link && ((rideService.containsMatchIn(text) && rideBenefits.containsMatchIn(text) &&
                (footer || purchaseInvitation.containsMatchIn(text) || rideTrial.containsMatchIn(text))) ||
                (rideTrial.containsMatchIn(text) && freeRideInvitation.containsMatchIn(text)) ||
                (footer && rideDiscount.containsMatchIn(text))) -> ClassificationReason.TRAVEL_OFFER
            footer && link && storefront.containsMatchIn(text) && storefrontPitch.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            footer && link && seasonalProducts.containsMatchIn(text) && shoppingSeason.containsMatchIn(text) &&
                purchaseInvitation.containsMatchIn(text) -> ClassificationReason.COMMERCIAL_LISTING
            footer && link && (fixedDiscount.containsMatchIn(text) ||
                (discountDirectory.containsMatchIn(text) && browse.containsMatchIn(text))) ->
                ClassificationReason.DISCOUNT
            digitalProduct.containsMatchIn(text) && productPitch.containsMatchIn(text) &&
                ((link && (footer || purchaseInvitation.containsMatchIn(text))) ||
                    (footer && contactAction.containsMatchIn(text))) -> ClassificationReason.COMMERCIAL_LISTING
            link && introductoryCloud.containsMatchIn(text) -> ClassificationReason.PRODUCT_ANNOUNCEMENT
            link && hostingGift.containsMatchIn(text) -> ClassificationReason.PURCHASE_INCENTIVE
            link && hostingProduct.containsMatchIn(text) && hostingPurchaseMenu.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            footer && link && hostingSale.containsMatchIn(text) && limitedBuyers.containsMatchIn(text) ->
                ClassificationReason.DISCOUNT
            link && subscriptionPlan.containsMatchIn(text) &&
                ((footer && commercialAmount.containsMatchIn(text) && shortDeadline.containsMatchIn(text)) ||
                    (installmentPrice.containsMatchIn(text) && immediateDeadline.containsMatchIn(text))) ->
                ClassificationReason.SUBSCRIPTION_OFFER
            footer && link && medicine.containsMatchIn(text) && pharmacyPurchase.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            footer && link && medicalBooking.containsMatchIn(text) && firstAppointment.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            contactAction.containsMatchIn(text) && insurancePitch.containsMatchIn(text) &&
                phoneInsurance.containsMatchIn(text) -> ClassificationReason.COMMERCIAL_LISTING
            footer && link && featureRelease.containsMatchIn(text) && featureAccess.containsMatchIn(text) ->
                ClassificationReason.PRODUCT_ANNOUNCEMENT
            link && publicServiceMenu.containsMatchIn(text) && serviceMenuAction.containsMatchIn(text) &&
                serviceMenuChannel.containsMatchIn(text) -> ClassificationReason.PRODUCT_ANNOUNCEMENT
            seasonal.containsMatchIn(text) && networkSelection.containsMatchIn(text) &&
                dialCode.containsMatchIn(text) -> ClassificationReason.PACKAGE_OFFER
            footer && club.containsMatchIn(text) && audienceOutreach.containsMatchIn(text) ->
                ClassificationReason.BRAND_OUTREACH
            footer && link && (courseRecommendations.containsMatchIn(text) || enrollment.containsMatchIn(text)) &&
                courseProspecting.containsMatchIn(text) -> ClassificationReason.REGISTRATION_OFFER
            footer && link && careerTraining.containsMatchIn(text) && careerBenefit.containsMatchIn(text) &&
                (careerInvitation.containsMatchIn(text) || purchaseInvitation.containsMatchIn(text)) ->
                ClassificationReason.REGISTRATION_OFFER
            footer && link && courseAuthorInvite.containsMatchIn(text) && sampleSubmission.containsMatchIn(text) ->
                ClassificationReason.PARTNER_PROGRAM
            footer && link && survey.containsMatchIn(text) && surveyAction.containsMatchIn(text) ->
                ClassificationReason.SURVEY_INVITATION
            link && publicSurvey.containsMatchIn(text) -> ClassificationReason.SURVEY_INVITATION
            link && rewardedSurvey.containsMatchIn(text) && surveyIncentive.containsMatchIn(text) ->
                ClassificationReason.SURVEY_INVITATION
            (footer || link) && event.containsMatchIn(text) && eventSchedule.containsMatchIn(text) &&
                publicProgram.containsMatchIn(text) -> ClassificationReason.EVENT_INVITATION
            link && ticketedShow.containsMatchIn(text) && ticketBooking.containsMatchIn(text) ->
                ClassificationReason.EVENT_INVITATION
            link && collateralLoan.containsMatchIn(text) && loanInvitation.containsMatchIn(text) &&
                collateralTerms.containsMatchIn(text) -> ClassificationReason.FINANCING_OFFER
            link && marketPitch.containsMatchIn(text) && digitalAsset.containsMatchIn(text) &&
                ((footer && marketAction.containsMatchIn(text)) ||
                    (exchange.containsMatchIn(text) &&
                        digitalAsset.findAll(text).map { it.value }.distinct().take(2).count() == 2)) ->
                ClassificationReason.INVESTMENT_OFFER
            link && referralReward.containsMatchIn(text) && reward.containsMatchIn(text) ->
                ClassificationReason.REFERRAL
            else -> null
        }
    }
}
