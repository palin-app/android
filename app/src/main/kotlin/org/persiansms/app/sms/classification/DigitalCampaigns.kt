package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.PERCENT
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object DigitalCampaigns {
    private const val NEAR = """[^.!؟؛;\n]{0,48}?"""
    private const val LINK = ClassificationText.LINK
    private val discount = phrase(
        """(?:طرح|جشنواره|طوفان|کد|کوپن) تخفیف|$PERCENT *تخفیف|$VALUE تخفیف|""" +
            """تخفیف (?:روی |برای )?(?:هر خرید|تمام(?:ی)? (?:محصولات|اموزش ?ها))|سوپر ?تخفیف|تخفیف(?:ات)? ویژه""",
    )
    private val saleHeading = phrase("""(?:طرح|جشنواره|طوفان) تخفیف""")
    private val discountAmount = phrase("""$PERCENT *تخفیف|تخفیف *(?:تا *)?$PERCENT""")
    private val deadline = phrase(
        """فقط تا|فقط امروز|فقط امشب|تا (?:پایان|اخر) (?:امشب|امروز|هفته)|""" +
            """[0-9]{1,3} *ساعت (?:تا|مانده به|اخر)|فقط [0-9]{1,3} *ساعت|""" +
            """(?:اخرین|پایان) فرصت|فرصت زیادی نمونده|(?:امروز|فردا)(?: شب)?$""",
    )
    private val course = phrase(
        """دوره(?: ?های)? (?:اموزش(?:ی)?|تخصصی|مهارتی)|(?:تمام|همه) اموزش(?: ?ها)?|وبینار|کارگاه اموزشی|""" +
            """(?:انتخاب رشته|مشاوره تحصیلی) هوشمند|روز برنامه ?نویس|اموزش ان ?لاین|بوت ?کمپ|mba|dba""",
    )
    private val courseBenefit = phrase(
        """رایگان|مدرک معتبر|پرداخت اقساطی|کد (?:ویژه|هدیه|تخفیف)|تخفیف|دسترسی نامحدود|[0-9]{1,2} *ماهه""",
    )
    private val reply = phrase("""(?:ارسال|پیامک) *(?:عدد *)?[0-9]{1,5}|(?:دریافت قیمت|دریافت لینک) *[◀⬅️:=-]{1,5} *[0-9]{1,5}""")
    private val courseInvitation = phrase(
        """برای دریافت لینک|دریافت لینک|ثبت ?نام|اموزش(?: ?های)? (?:مورد علاقه|دلخواه)|شرکت در دوره|بزن (?:رو|روی) لینک""",
    )
    private val jobs = phrase(
        """(?:اگهی|فرصت|موقعیت)(?: ?های)? شغلی|کار ?جو(?:ها|یان)?|شانس استخدام|نمایشگاه کار|ارسال رزومه""",
    )
    private val jobDigest = phrase(
        """(?:لیست|فهرست|مشاهده) (?:فرصت|اگهی|موقعیت)(?: ?ها(?:ی)?)?|رزومه(?: ?های)? بیشتری بفرست(?:ید)?|""" +
            """(?:ناراحت نباش(?:ید)?|به تلاش(?:تان)? ادامه دهید)|منطبق با علایق|به انتخاب هوش مصنوعی|""" +
            """فرصت دیدار با کارفرما(?: ?ها(?:ی)?)?|(?:ورود|بازدید) رایگان""",
    )
    private val tech = phrase(
        """(?:ای ?پی|ip)(?:[ -]?(?:static|ثابت))|static[ -]?ip|ادرس ثابت اینترنتی|vps|سرور(?: ?های)? (?:ابری|مجازی)|""" +
            """فضای ذخیره ?سازی|(?:قالب|افزونه) (?:سایت|وردپرس|فروشگاهی)|ورد ?پرس|وب ?سرویس|(?:توسعه|ساخت|طراحی) (?:وب ?)?سایت|""" +
            """فروشگاه ?ساز|رپورتاژ(?: اگهی)?|بک ?لینک|لینک ?سازی|(?:قسطی|اقساطی) ?ساز|گیت پرداخت|درگاه(?: ?های)? (?:اقساطی|پرداخت)|""" +
            """پلتفرم (?:تحلیل|ارتباط|خرید)|نرم ?افزار(?: ?های)? (?:سازمانی|حسابداری|اتوماسیون)""",
    )
    private val techBenefit = phrase(
        """رایگان|هدیه|کف کارمزد|سازگار با|پایداری|ارتقای امنیت|امکان تبدیل به|ساعتی|اختصاصی|تضمینی|""" +
            """اشتراک هدیه|دمو|ازمایشی|افزایش فروش|(?:قیمت|تعرفه) (?:سابق|قبلی)|تنها در (?:یک|[0-9]{1,2}) روز""",
    )
    private val techAction = phrase(
        """ثبت ?نام|کسب اطلاعات بیشتر|فعال ?سازی|خرید|دریافت (?:کوپن|کد)|ساخت (?:سایت|فروشگاه)|ورود به جشنواره|""" +
            """ترافیک رایگان|امکان تبدیل به|مشاهده(?: از طریق)?""",
    )
    private val techFeature = phrase("""dns|waf|ipv[46]|rebuild|ترافیک رایگان|پهنای باند اختصاصی""")
    private val techLaunch = phrase("""(?:به پنل|به ابزارها|به امکانات)$NEAR اضافه شد|(?:امکان|قابلیت) جدید$NEAR فعال شد""")
    private val techLaunchBenefit = phrase("""تقویت (?:رپورتاژ|لینک)|جایگاه بهتر|نتایج موتور(?: ?های)? جستجو|از رقبا پیشی بگیر(?:ید)?""")
    private val weekdayPitch = phrase("""(?:شنبه|یک ?شنبه|دو ?شنبه|سه ?شنبه|چهار ?شنبه|پنج ?شنبه|جمعه)(?: ?ها)?$NEAR (?:می ?چسبه|ویژه|اختصاصی)""")
    private val app = phrase("""اپلیکیشن|سوپر ?اپ(?:لیکیشن)?|برنامه (?:موزیک|موسیقی|پیام ?رسان)""")
    private val appLaunch = phrase(
        """لینک (?:مستقیم )?(?:نصب|دانلود)|(?:اپلیکیشن|نسخه) جدید|اپدیت کن(?:ید)?|به ?روز ?رسانی به اخرین نسخه|""" +
            """وقتشه$NEAR نو کنی|نصب از طریق|فیچر(?: ?ها)?|امکانات جدید""",
    )
    private val appPitch = phrase(
        """اپلیکیشن (?:موزیک|موسیقی)|خدمات (?:ارتباطی|پرداختی|دیجیتال)|مدیریت یکپارچه|امکانات جدید|جذب بازاریاب|""" +
            """تجربه جدید|راحت ?تر|ساده ?تر|خوش (?:امدی|اومدی|امدید)|دریافت رایگان""",
    )
    private val serviceDirectory = phrase("""سامانه|درگاه|اپلیکیشن""")
    private val serviceDirectoryAccess = phrase("""دسترسی سریع|دسترسی یکپارچه|خدمات روزمره""")
    private val serviceDirectorySectors = phrase("""بانک(?: ?ها)?|اموزش تخصصی|سلامت|بیمارستان|دانشگاه|خدمات دولت""")
    private val unfinished = phrase(
        """(?:سبد خرید|سفارش|خرید)(?:ت| ?تون| ?تان| شما)?[^.!؟؛;]{0,65}(?:ناتم(?:ام|وم)|نیمه ?کاره)(?: *\n *)? *(?:موند(?:ه)?|ماند(?:ه)?)|""" +
            """(?:خرید|سفارش)(?:ت| ?تون| ?تان| شما)?[^.!؟؛;]{0,50}(?:تکمیل نکرد(?:ی|ید)|کامل نکرد(?:ی|ید))|""" +
            """هنوز محصولی$NEAR انتخاب نکرد(?:ی|ید)|برگرد(?:ید)? به (?:لیست|فهرست)""",
    )
    private val resume = phrase(
        """ادامه (?:خرید|سفارش)|(?:سفارش|خرید)(?:ت| ?تون| ?تان)? (?:را|رو) ادامه بده(?:ید)?|""" +
            """تکمیل (?:خرید|سفارش)|مشاهده (?:گزینه ?ها|محصولات)|(?:بهترین )?انتخاب(?:ت|تو)? (?:کن(?:ید)?|داشته باش(?:ید)?)|""" +
            """عجله کن|تا تخفیف (?:تموم|تمام) نش(?:ده|ود)""",
    )
    private val storefrontReview = phrase(
        """(?:امتیاز و نظرات|نظر(?: ?های)? کاربران|امتیاز خریداران)(?:ش| محصول)? (?:را|رو) ببین(?:ید)?|""" +
            """(?:قبل از خرید|پیش از خرید) (?:محصول|قالب|افزونه)""",
    )
    private val loyaltyDiscount = phrase("""تخفیف (?:برای |روی )?هر خرید|بدون$NEAR خرید نکن(?:ید)?""")
    private val merchandise = phrase(
        """سوپر ?مارکت(?:ی)?|فروشگاه(?: ?های)? (?:زنجیره ?ای|محلی|کالابرگی)|کالابرگ|خواروبار|محصولات (?:غذایی|پروتیینی|پروتینی)|""" +
            """(?:خرید|سفارش) ان ?لاین|مغازه(?: ?های)? اطراف|جستجوی خرید|کالاهای اساسی|غذا(?:ی)?""",
    )
    private val merchantOffer = phrase(
        """تحویل (?:دم در|درب? منزل)|ارسال (?:همیشه )?رایگان|سفارش بده(?:ید)?|جستجو کن(?:ید)?|""" +
            """امکان (?:سفارش|خرید)|پرداخت با کالابرگ|با کالابرگ پرداخت|فروش ویژه|سوپر ?تخفیف|تخفیف|ضمانت مرجوعی""",
    )
    private val shortSale = phrase("""(?:امروز|فردا|دوشنبه|سه ?شنبه|چهارشنبه|پنج ?شنبه|جمعه|شنبه|یکشنبه) (?:اختصاصی|ویژه)|پیشنهاد ویژه""")
    private val gift = phrase("""هدیه|کش ?بک|باز ?گشت پول|جایزه|قرعه ?کشی|پول نقد ببر|برنده بش(?:ی|ید)|شانس بازی|فرصت برای بردن""")
    private val giftAction = phrase(
        """پیش ?بینی کن|(?:وجه|مبلغ|ریال|تومان) واریز کن|واریز (?:ریال|پول)|افزایش موجودی|خرید کن|فعال ?سازی|""" +
            """شانس(?:ت|تان)?$NEAR بیشتر کن|ورود به قرعه ?کشی|خرید تا (?:پایان|اخر)|کل سایت|برای (?:برد|قرعه ?کشی)|(?:تا سقف|فقط تا)""",
    )
    private val shoppingCredit = phrase("""به حساب [\p{L}\p{M}]{2,18}(?:[ _][\p{L}\p{M}]{2,18}){0,2}""")
    private val advertisedAmount = phrase(VALUE)
    private val asset = phrase("""طلا(?:ی)?|نقره|تتر|رمز ?ارز|کیف ?پول(?:ت|تان)?|کیف ثروت""")
    private val assetPitch = phrase(
        """بدون کارمزد|کف کارمزد|بهترین قیمت|قیمت لحظه ?ای|سرمایه ?گذاری|بازدهی (?:سالانه|روز ?شمار)|""" +
            """تبدیل انی|وارد بازار|خرید و فروش ان ?لاین|در دسترس است""",
    )
    private val assetAction = phrase(
        """سرمایه ?گذاری|وارد (?:بازار|شو)|تبدیل کن|معامله|(?:خرید|فروش) ان ?لاین|بخر|فعال ?سازی|بدون کارمزد""",
    )
    private val survey = phrase(
        """نظر ?سنجی|(?:تجربه و )?نظرت(?:ان)? (?:برامون|برای ما) مهم(?:ه| است)|نظر (?:خود|شما)$NEAR به اشتراک""",
    )
    private val serviceType = phrase("""سرویس|اشتراک|خرید|کارت(?: بانکی)?|اپلیکیشن|تجربه""")
    private val homeTest = phrase("""(?:ازمایش|نمونه ?گیری) (?:رایگان )?در (?:منزل|خونه|خانه)|نمونه ?گیر (?:میاد|می ?اید)""")
    private val healthOffer = phrase(
        """رایگان|تعرفه (?:مصوب|دولتی)|تحت پوشش بیمه|بهترین وقت|دوباره ازمایش بده(?:ید)?|بدون صف|ثبت ?نام""",
    )
    private val travel = phrase("""رزرو (?:ویلا|اقامتگاه|هتل|تور)|اقامتگاه(?: ?ها(?:ی)?)?|(?:بلیت|بلیط) و هتل|تور(?: ?ها(?:ی)?)?""")
    private val travelInvitation = phrase("""رزرو کن(?:ید)?|رزرو از|تا دیر نشده|مشاهده (?:لیست|فهرست)|شروع کن(?:ید)?|قسطی|اقساطی""")
    private val financeOffer = phrase(
        """تا *$VALUE *(?:اعتبار|وام)|وام(?: فوری)?|پرداخت (?:قسطی|اقساطی)|(?:شرایط|امکان) خرید قسطی""",
    )
    private val financeTerms = phrase("""بدون (?:نیاز به )?(?:مدرک شغلی|ضامن)|یک برگ چک|درخواست فوری|شرایط استفاده""")
    private val partnership = phrase("""بازاریاب(?:ان|ی)?|بیمه ?نامه|شبکه فروش|همکاری در فروش""")
    private val commission = phrase("""(?:دو|چند|[0-9]{1,2}) ?برابر (?:کارمزد|پورسانت)|جشنواره ویژه بیمه|دریافت پورسانت""")
    private val quoteService = phrase("""کاشت (?:مو|ابرو)|لیزر|کلینیک زیبایی|خدمات (?:درمانی|زیبایی)""")
    private val installment = phrase("""اقساط ویژه|بدون ضامن|اقساطی|قسطی""")
    private val software = phrase(
        """هوش مصنوعی|(?:مدل|نسخه|اشتراک|چت) (?:هوش مصنوعی|جدید|پرو|ویژه|پرو ?مکس)|مدل(?: ?های)? جدید|""" +
            """(?:(?:چت|گپ) ?جی ?پی ?تی|chat ?gpt|gemini|grok)|پلتفرم (?:دیجیتال|برنامه ?نویسی)""",
    )
    private val release = phrase(
        """(?:هم ?زمان با )?رونمایی|در دسترس (?:مشترکین|مشترکان|کاربران) قرار گرفت|در دسترس است|""" +
            """قابلیت(?: ?های)? جدید|(?:مدل|نسخه) (?:جدید )?(?:عرضه|منتشر) شد|تجربه کن(?:ید)?|گرون نخر(?:ید)?|تخفیف ویژه""",
    )
    private val promotionDate = phrase(
        """(?:اعتبار|مهلت|فرصت) تا [0-9]{1,2}|تا [0-9]{1,2} *(?:مهر|ابان|اذر|دی|بهمن|اسفند|شهریور|خرداد)|""" +
            """تخفیف (?:ویژه|انحصاری)|فقط برای خرید""",
    )
    private val studyGuide = phrase("""جمع ?بندی (?:شب )?امتحان|امادگی (?:برای )?(?:امتحان|ازمون)|ویدیوهای مرور امتحان""")
    private val studySubject = phrase("""ریاضی|فیزیک|شیمی|زیست|ویدیو ببین|درس(?: ?های)?|نمره(?: ی)? [0-9]{1,2}""")
    private val promoTraining = phrase("""وبینار|اموزش(?:ی)?|کارگاه""")
    private val trainingInvite = phrase(
        """لینک ورود|جزییات وبینار|امشب ساعت|فقط برای شما رایگان(?:ه)?|این اموزش رایگان(?:ه)?|وبینار (?:ان ?لاین|رایگان)""",
    )
    private val ticketedEvent = phrase("""رویداد|همایش|نشست|کارگاه""")
    private val ticketOffer = phrase("""ثبت ?نام با کد تخفیف|بلیت با تخفیف|بلیط با تخفیف|ورود رایگان برای بازدید""")
    private val abbreviatedDiscount = phrase("""[0-9]{1,5} *ت تخفیف|(?:net|off) *$PERCENT""")
    private val purchaseFloor = phrase("""کف خرید|حداقل خرید|با ?کد|درگاه""")
    private val datedVoucher = phrase("""(?:کد تخفیف|کوپن(?: تخفیف)?) *[:=]? *[a-z][a-z0-9_-]{2,23}""")
    private val adService = phrase("""پنل پیامک(?:ی)?|تبلیغات پیامکی|(?:خرید|ارسال|شارژ) پیامک|(?:شارژ|خرید) (?:گوگل )?ادز|گوگل ادز|رپورتاژ(?: اگهی)?|پروژه(?: ?های)? سیو|پروژه(?: ?های)? سئو""")
    private val adPitch = phrase(
        """بدون (?:هیچ )?(?:کارمزد|هزینه بیشتر)|تعرفه پایه|شارژ$NEAR با فاکتور رسمی|سفارش نامحدود|""" +
            """مدیریت پروژه|مولتی ?اکانت|انتشار (?:انی|سریع)|مشاهده رسانه(?: ?ها)?|مشتری اماده خرید""",
    )
    private val adAction = phrase(
        """اکانت(?:ت|تان)? (?:را|رو) شارژ کن(?:ید)?|(?:ارسال|خرید) پیامک|(?:لینک )?ورود به پنل|شروع دوباره تبلیغات|""" +
            """(?:تست|امتحان|مشاهده) کن(?:ید)?|مشاهده رسانه(?: ?ها)?""",
    )
    private val channelLaunch = phrase(
        """(?:وارد|به) (?:بله|روبیکا|ایتا|تلگرام)(?: شد(?:یم)?| (?:اضافه شد|امدیم|اومدیم))|""" +
            """کانال (?:بله|روبیکا|ایتا|تلگرام) (?:راه اندازی|افتتاح) شد""",
    )
    private val technologyGuide = phrase(
        """[0-9]{1,2} *راهکار$NEAR (?:سرعت|لود|سئو|سیو) سایت|اموزش رایگان$NEAR(?:فروش|سایت)|اموزش رایگان(?: را| ?رو)? ببین(?:ید)?""",
    )
    private val partnerLaunch = phrase("""امکان فروش (?:بیمه|بیمه ?نامه)|معرفی محصولات بیمه(?: ?ای)?|فروش برای بازاریابان""")
    private val partnerAction = phrase("""(?:درخواست|بیمه ?نامه) (?:را|رو) ثبت کن(?:ید)?|معرفی کن(?:ید)?|فرایند فروش|داخل اپلیکیشن""")
    private val giveaway = phrase("""گردونه(?: ?ی)?|قرعه ?کشی|وارد رقابت|سوپر ?شانس(?:ت)?|(?:بازی|فرصت) شانس""")
    private val prizeCue = phrase(
        """جایزه(?: ?تو| ?ت| ?ش)?|برنده بش(?:ید|ی)|ایفون(?: پرو)?|بدون خرید$NEAR برنده|اعتبار$NEAR منتظرته""",
    )
    private val foodDeal = phrase("""غذا(?:ی)?|سیب ?زمینی|سفارش غذا|رستوران|سفارش بده(?:ید)?""")
    private val foodGift = phrase("""با خرید *$VALUE|مهم(?:ا|و)ن(?: ما)? باش(?:ید|ین)|غذا(?:ی)? رایگان""")
    private val treatmentOffer = phrase("""کاشت (?:مو|ابرو)|درمان غبغب|رهایی از غبغب|جوان ?سازی|(?:تزریق )?بوتاکس|مزونژل""")
    private val treatmentAppointment = phrase("""نوبت ?دهی|وقت(?:ت|تو|تان)? رزرو کن(?:ید)?|رزرو نوبت|ثبت نوبت""")
    private val treatmentPitch = phrase("""ماندگاری|در کمترین زمان|پیش ?پرداخت|یک ?ساعته|مورد تایید|ایمن""")
    private val serviceReply = phrase("""(?:اطلاعات|جزییات|مشاوره) *[=：:] *(?:عدد *)?[0-9]{1,4}""")

    fun match(message: ClassificationText): ClassificationReason? {
        val text = message.marketingText
        val link = LINK in text
        val footer = message.hasUnsubscribe
        if (!link && !footer) return null
        return when {
            ((link || reply.containsMatchIn(text)) && course.containsMatchIn(text) &&
                ((courseBenefit.containsMatchIn(text) && (footer || courseInvitation.containsMatchIn(text))) ||
                    (footer && reply.containsMatchIn(text)))) -> ClassificationReason.REGISTRATION_OFFER
            link && jobs.containsMatchIn(text) && jobDigest.containsMatchIn(text) -> ClassificationReason.REGISTRATION_OFFER
            link && tech.containsMatchIn(text) &&
                ((techBenefit.containsMatchIn(text) && techAction.containsMatchIn(text)) ||
                    (techLaunch.containsMatchIn(text) && techLaunchBenefit.containsMatchIn(text)) ||
                    weekdayPitch.containsMatchIn(text) ||
                    techFeature.findAll(text).map { it.value }.distinct().take(2).count() == 2) ->
                ClassificationReason.PRODUCT_ANNOUNCEMENT
            link && app.containsMatchIn(text) && appLaunch.containsMatchIn(text) && (footer || appPitch.containsMatchIn(text)) ->
                ClassificationReason.PRODUCT_ANNOUNCEMENT
            link && serviceDirectory.containsMatchIn(text) && serviceDirectoryAccess.containsMatchIn(text) &&
                serviceDirectorySectors.findAll(text).map { it.value }.distinct().take(3).count() == 3 ->
                ClassificationReason.PRODUCT_ANNOUNCEMENT
            footer && link && unfinished.containsMatchIn(text) && resume.containsMatchIn(text) ->
                ClassificationReason.CHECKOUT_REMINDER
            footer && link && storefrontReview.containsMatchIn(text) && resume.containsMatchIn(text) ->
                ClassificationReason.CHECKOUT_REMINDER
            link && merchandise.containsMatchIn(text) && merchantOffer.containsMatchIn(text) &&
                (footer || discount.containsMatchIn(text)) -> ClassificationReason.COMMERCIAL_LISTING
            footer && link && (discount.containsMatchIn(text) || shortSale.containsMatchIn(text)) &&
                (deadline.containsMatchIn(text) || tech.containsMatchIn(text) || appPitch.containsMatchIn(text)) ->
                ClassificationReason.DISCOUNT
            footer && link && saleHeading.containsMatchIn(text) && discountAmount.containsMatchIn(text) ->
                ClassificationReason.DISCOUNT
            footer && link && discount.containsMatchIn(text) && loyaltyDiscount.findAll(text).take(2).count() == 2 ->
                ClassificationReason.DISCOUNT
            footer && link && advertisedAmount.containsMatchIn(text) && shoppingCredit.containsMatchIn(text) &&
                deadline.containsMatchIn(text) -> ClassificationReason.PURCHASE_INCENTIVE
            link && gift.containsMatchIn(text) && giftAction.containsMatchIn(text) -> ClassificationReason.PURCHASE_INCENTIVE
            link && asset.containsMatchIn(text) && assetPitch.containsMatchIn(text) && assetAction.containsMatchIn(text) ->
                ClassificationReason.INVESTMENT_OFFER
            footer && link && survey.containsMatchIn(text) && serviceType.containsMatchIn(text) ->
                ClassificationReason.SURVEY_INVITATION
            footer && link && homeTest.containsMatchIn(text) && healthOffer.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            footer && link && travel.containsMatchIn(text) && travelInvitation.containsMatchIn(text) ->
                ClassificationReason.TRAVEL_OFFER
            link && financeOffer.containsMatchIn(text) && financeTerms.containsMatchIn(text) ->
                ClassificationReason.FINANCING_OFFER
            footer && link && partnership.containsMatchIn(text) && commission.containsMatchIn(text) ->
                ClassificationReason.PARTNER_PROGRAM
            footer && quoteService.containsMatchIn(text) && installment.containsMatchIn(text) && reply.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            footer && link && software.containsMatchIn(text) &&
                (release.containsMatchIn(text) || (discount.containsMatchIn(text) && promotionDate.containsMatchIn(text))) ->
                ClassificationReason.PRODUCT_ANNOUNCEMENT
            footer && link && studyGuide.containsMatchIn(text) && studySubject.containsMatchIn(text) ->
                ClassificationReason.REGISTRATION_OFFER
            footer && link && promoTraining.containsMatchIn(text) && trainingInvite.containsMatchIn(text) ->
                ClassificationReason.REGISTRATION_OFFER
            footer && link && ticketedEvent.containsMatchIn(text) && ticketOffer.containsMatchIn(text) ->
                ClassificationReason.EVENT_INVITATION
            link && abbreviatedDiscount.containsMatchIn(text) &&
                (purchaseFloor.containsMatchIn(text) || (footer && deadline.containsMatchIn(text))) ->
                ClassificationReason.DISCOUNT
            footer && link && datedVoucher.containsMatchIn(text) && promotionDate.containsMatchIn(text) ->
                ClassificationReason.DISCOUNT
            footer && link && adService.containsMatchIn(text) && adPitch.containsMatchIn(text) && adAction.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            footer && link && channelLaunch.containsMatchIn(text) -> ClassificationReason.BRAND_OUTREACH
            footer && link && technologyGuide.containsMatchIn(text) -> ClassificationReason.PRODUCT_ANNOUNCEMENT
            footer && link && partnerLaunch.containsMatchIn(text) && partnerAction.containsMatchIn(text) ->
                ClassificationReason.PARTNER_PROGRAM
            link && giveaway.containsMatchIn(text) && prizeCue.containsMatchIn(text) -> ClassificationReason.SWEEPSTAKES
            link && foodDeal.containsMatchIn(text) && foodGift.containsMatchIn(text) && deadline.containsMatchIn(text) ->
                ClassificationReason.PURCHASE_INCENTIVE
            footer && treatmentOffer.containsMatchIn(text) && treatmentPitch.containsMatchIn(text) &&
                ((link && treatmentAppointment.containsMatchIn(text)) || (installment.containsMatchIn(text) && serviceReply.containsMatchIn(text))) ->
                ClassificationReason.COMMERCIAL_LISTING
            else -> null
        }
    }
}
