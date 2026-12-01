package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object ContextualPromotions {
    data class Match(
        val reason: ClassificationReason,
        val support: ClassificationReason,
        val explicit: Boolean = false,
    )

    private const val WINDOW = 150
    private val purchase = phrase(
        """بخرید|(?:خرید|سفارش|رزرو|ثبتنام|عضویت|نصب|فعالسازی|سرمایه ?گذاری|مشاهده)(?: ?انلاین)? """ +
            """(?:کنید|انجام دهید|بزنید|بگیرید|شوید)|سفارش (?:دهید|بدهید|بده|بدید)|""" +
            """(?:برای|جهت) (?:خرید|سفارش|ثبتنام|رزرو|عضویت|نصب|فعالسازی|درخواست وام)|""" +
            """(?:اقدام به خرید|سفارش خود را ثبت کنید|نام ?نویسی کنید|برای خرید اقدام کنید|به سبد اضافه کنید)|""" +
            """(?:buy|shop|book|apply|order|install|join) (?:now|today|here|انلاین)|""" +
            """(?:برای |جهت )?(?:دریافت|گرفتن) (?:وام|تسهیلات)|(?:اطلاعات|نوبت) (?:بگیرید|رزرو کنید)""",
    )
    private val request = phrase(
        """(?:عدد|کد)[ :]*[0-9]{1,5}(?: (?:را|رو))? (?:ارسال کنید|بفرستید|پیامک کنید)|""" +
            """(?:جهت|برای) (?:اطلاعات بیشتر|مشاوره|استعلام قیمت)|تماس (?:بگیرید|حاصل فرمایید)|""" +
            """(?:کلیک|لمس) کنید|ببینید|لینک سفارش|send [0-9]{1,5}|(?:reply|text) (?:now|yes)""",
    )
    private val target = phrase(
        """فروش(?:گاه)?|خرید|سفارش|پیشفروش|ثبتنام|محصول|کالا|خدمت|قسطی|سبدخرید|خرید اول|""" +
            """سوپر ?مارکت|پوشاک|لباس|کفش|لوازم|دندان ?پزشکی|اموزش|دوره|وبینار|مشاوره|بلیت|بلیط|""" +
            """اقامت|تور|بیمه|هاست|دامنه|اینترنت|مکالمه|اشتراک|پکیج|بسته|شارژ|نرم ?افزار""",
    )
    private val benefit = phrase(
        """تخفیف|هدیه|جایزه|پاداش|رایگان|کشبک|نیمبها|حراج|زیر قیمت|قیمت شکست(?:ه)?|""" +
            """(?:قیمت|نرخ) (?:ارزان|پارسال|قدیم|ویژه)|هزینه کمتر|پرداخت سبک|بدون کارمزد|""" +
            """امتیاز خرید|اعتبار (?:خرید|هدیه)|فرصت (?:ویژه|خرید)|ارزان(?: تر| ترین)?|""" +
            """(?:[0-9]{1,3} *% *off|save up to|price drop|free trial|complimentary)""",
    )
    private val deadline = phrase(
        """فقط (?:تا|امروز|امشب|فردا|یک بار)|تا (?:امشب|فردا|پایان (?:شب|روز|هفته|ماه|جشنواره))|""" +
            """(?:اخرین|فرصت) (?:فرصت|مهلت|محدود)|(?:ظرفیت|موجودی|تعداد) محدود|""" +
            """تا تکمیل ظرفیت|تمدید نمی شود|(?:today only|last chance|limited time|limited stock)""",
    )
    private val price = phrase(
        """${CommercialTerms.PRICE}|${CommercialTerms.PERCENT}|(?:قیمت|تعرفه|هزینه)[ :=]+${CommercialTerms.VALUE}|""" +
            """[0-9]{1,4} *هز|(?:هر|فقط|تنها) [0-9]{1,4} *هزار""",
    )
    private val condition = phrase(
        """(?:با|به ازای|در ازای|پس از|به شرط|با انجام) (?:هر |اولین )?(?:خرید|ثبتنام|نصب|عضویت|سفارش|دعوت|معرفی)|""" +
            """(?:نخستین|اولین|حداقل) (?:خرید|سفارش)|(?:خرید|سفارش) اول|""" +
            """به شرط (?:پرداخت|خرید)|(?:with|on) (?:your |the )?(?:first|every|next) (?:خرید|order)|(?:buy|order) [12] get""",
    )
    private val retail = phrase(
        """فروش (?:ویژه|عمده|مستقیم|قسطی)|(?:جشنواره|کمپین) (?:خرید|فروش)|پیشنهاد ویژه|پیشفروش|""" +
            """لیست قیمت|فهرست قیمت|مستقیم از تولید(?:ی|کننده)?|ارسال به سراسر|موجود شد|وارد بازار شد|رونمایی|افتتاح""",
    )
    private val orderRoute = phrase(
        """(?:برای|جهت) (?:سفارش|خرید)|سفارش (?:دهید|بدهید|بدید)|برای رزرو (?:تماس|پیام)|order now""",
    )
    private val financing = phrase(
        """(?:وام|تسهیلات) (?:ویژه|فوری|قسطی|بدون ضامن|بدون وثیقه)|(?:بدون ضامن|بدون چک|بدون وثیقه)|""" +
            """سود (?:تضمینی|بدون ریسک)|درامد (?:تضمینی|دلاری|روزانه)|""" +
            """شرایط (?:قسطی|پرداخت|دریافت وام)|اعتبار (?:خرید|قسطی)|(?:guaranteed returns|no down payment)""",
    )
    private val retention = phrase(
        """سبدخرید|خرید ناتمام|سفارش پرداخت نشده|دلمون برات تنگ شده|دلمان برای شما تنگ شده|""" +
            """بازگشت به خرید|(?:مدتی|چند وقته|خیلی وقته) (?:نخریدی|خرید نکرده اید|سر نزدی)|""" +
            """دوباره خرید|باشگاه مشتری|(?:امتیاز|عضو) (?:وفاداری|باشگاه)|(?:we miss you|loyalty rewards?)""",
    )
    private val mobileProduct = phrase(
        """بسته (?:اینترنت|مکالمه|ترکیبی|شبانه|روزانه|هفتگی|ماهانه|پیشنهاد)|طرح شارژ|""" +
            """(?!0)[0-9]{1,4} *(?:گیگ(?:ابایت)?|مگابایت|gb|mb)(?:ی)?|(?:اینترنت|بسته) هدیه""",
    )
    private val mobileTerms = phrase("""[0-9]{1,3} *(?:روزه|ساعته|ماهه|روز اعتبار|ساعت اعتبار)""")
    private val mobilePitch = phrase(
        """(?:بسته|طرح) (?:منتخب|پیشنهاد|جدید|ویژه)|تعرفه (?:ویژه|جدید)|فعال برای (?:تمام|همه)|بدون محدودیت حجم""",
    )
    private val publicSubject = phrase(
        """مراسم (?:مذهبی|سیاسی|عمومی|ملی)|یادواره|راهپیمایی|اردوی زیارتی|کاروان زیارتی|""" +
            """گردهمایی (?:عمومی|مردمی|فرهنگی|ملی)|همایش (?:عمومی|مردمی|فرهنگی|ملی)|نمایشگاه (?:ملی|عمومی|سراسری)|""" +
            """پویش (?:مردمی|سراسری|ملی|فرهنگی)|ستاد (?:انتخابات|انتخاباتی)|جشن (?:مردمی|محله)|""" +
            """محفل قرانی|هیات مذهبی|هیئت مذهبی|مراسم (?:تشییع|بزرگداشت)|""" +
            """(?:مشارکت|تبلیغات|مشاهده نامزد) انتخاباتی|رایگیری|جمع ?اوری نذورات|کمک مردمی""",
    )
    private val invitation = phrase(
        """دعوت (?:عمومی|مردمی|به حضور|به شرکت)|حضور (?:یابید|به هم رسانید)|از عموم(?: مردم)? دعوت|""" +
            """(?:جهت|برای) (?:حضور|مشارکت|شرکت)|به (?:ما|جمع ما|پویش) بپیوندید|همراه شوید|""" +
            """ثبتنام (?:کنید|اغاز شد|برای حضور)|اعلام حضور|مشارکت کنید|رایگیری کنید|کمک کنید|""" +
            """(?:join us|everyone welcome|open to the public|sign up to attend)""",
    )
    private val publicDetails = phrase(
        """(?:محل|مکان|زمان|تاریخ) (?:برگزاری|حرکت|گردهمایی)|ساعت *[0-9]{1,2}|""" +
            """از عموم|عموم (?:مردم|علاقه مندان)|همشهریان گرامی|مسیر حرکت|شهروندان گرامی|""" +
            """پخش زنده|از ساعت [0-9]{1,2}|همه دعوتید|داوطلب گرامی""",
    )
    private val vacancies = phrase(
        """فرصت(?: شغلی| همکاری)|موقعیت شغلی|استخدام|جذب نیرو|تکمیل کادر|job vacancies|we are hiring""",
    )
    private val jobAction = phrase(
        """ارسال رزومه|برای همکاری|درخواست همکاری (?:دهید|بفرستید)|مشاهده (?:فرصت|موقعیت)|(?:submit|send) your cv""",
    )
    private val survey = phrase("""نظرسنجی|رضایت ?سنجی""")
    private val surveyAction = phrase(
        """شرکت کنید|رای دهید|(?:ثبت|اعلام) (?:نظر|دیدگاه)|نظرتان را (?:بگویید|ثبت کنید)|""" +
            """دیدگاه خود را (?:ثبت|ارسال) کنید|(?:take|complete) (?:the|our)""",
    )
    private val response = Regex("""${ClassificationText.LINK}|${ClassificationRules.USSD}""")
    private val dial = Regex(ClassificationRules.USSD)
    private val prospect = phrase("""همکاران|داوطلب|کارجویان|کارجو|فرصت شغلی|فراخوان عمومی""")
    private val retracted = phrase(
        """(?:جشنواره|حراج|فروش ویژه|پیشنهاد|قرعهکشی) (?:لغو شد|پایان یافت|به اتمام رسید|متوقف شد)|""" +
            """(?:مراقب|فریب) [^.!؟؛;\n]{0,40}(?:کلاهبرداری|جعلی)|به پیام(?: ها)?ی جعلی""",
    )

    fun match(message: ClassificationText): Match? {
        val text = message.promotionText
        if (retracted.containsMatchIn(text)) return null
        val hasRoute = message.hasUnsubscribe || response.containsMatchIn(text)
        if (near(text, publicSubject, invitation, publicDetails)) {
            return Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.EVENT_INVITATION, explicit = true)
        }
        if (near(text, retention, purchase, benefit) ||
            hasRoute && near(text, retention, benefit, deadline)
        ) return Match(ClassificationReason.CHECKOUT_REMINDER, ClassificationReason.PURCHASE_INCENTIVE)
        val pricedFinancing = near(text, financing, purchase, price)
        if (pricedFinancing || hasRoute && near(text, financing, purchase)) {
            return Match(ClassificationReason.FINANCING_OFFER, ClassificationReason.PURCHASE_ACTION, explicit = pricedFinancing)
        }
        if (near(text, benefit, condition, purchase) || hasRoute && near(text, benefit, condition, target)) {
            return Match(ClassificationReason.CONDITIONAL_REWARD, ClassificationReason.QUALIFYING_PURCHASE, explicit = true)
        }
        if (near(text, mobileProduct, purchase, mobilePitch) ||
            (near(text, mobileProduct, purchase, price) && near(text, mobileProduct, purchase, mobileTerms)) ||
            (dial.containsMatchIn(text) && near(text, mobileProduct, benefit, mobilePitch))
        ) return Match(ClassificationReason.PACKAGE_OFFER, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        if (near(text, benefit, target, purchase)) {
            return Match(ClassificationReason.PURCHASE_INCENTIVE, ClassificationReason.PURCHASE_ACTION, explicit = true)
        }
        if (near(text, retail, target, purchase) || hasRoute && near(text, retail, target, price)) {
            return Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.COMMERCIAL_TERMS)
        }
        if (hasRoute && (near(text, benefit, target, price) || near(text, benefit, target, deadline))) {
            return Match(ClassificationReason.PURCHASE_INCENTIVE, ClassificationReason.COMMERCIAL_TERMS)
        }
        if (hasRoute && near(text, vacancies, jobAction, prospect)) {
            return Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        }
        if (hasRoute && near(text, survey, surveyAction, benefit)) {
            return Match(ClassificationReason.SURVEY_INVITATION, ClassificationReason.PURCHASE_INCENTIVE)
        }
        if (hasRoute && (near(text, purchase, price, deadline) || near(text, purchase, price, request) ||
                near(text, orderRoute, price, price))
        ) return Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        return message.expandedCampaign
    }

    fun adaptiveReason(message: ClassificationText): ClassificationReason? {
        val text = message.promotionText
        if (retracted.containsMatchIn(text)) return null
        return when {
            near(text, financing, purchase) -> ClassificationReason.FINANCING_OFFER
            near(text, mobileProduct, purchase) -> ClassificationReason.PACKAGE_OFFER
            near(text, retention, purchase) -> ClassificationReason.CHECKOUT_REMINDER
            near(text, benefit, purchase) || near(text, benefit, condition) -> ClassificationReason.PURCHASE_INCENTIVE
            near(text, retail, purchase) -> ClassificationReason.COMMERCIAL_LISTING
            else -> message.expandedCampaign?.reason?.takeUnless { it == ClassificationReason.TOPIC_BROADCAST }
        }
    }

    private fun near(text: String, first: Regex, second: Regex, third: Regex? = null): Boolean =
        first.findAll(text).take(PromotionRules.MATCH_LIMIT).any { anchor ->
            val lower = (anchor.range.last - WINDOW).coerceAtLeast(0)
            val upper = (anchor.range.first + WINDOW).coerceAtMost(text.lastIndex)
            second.findAll(text, lower).takeWhile { it.range.first <= upper }.take(PromotionRules.MATCH_LIMIT).any { supporting ->
                !anchor.overlaps(supporting) && supporting.range.last <= upper &&
                    (third == null || third.findAll(text, lower).takeWhile { it.range.first <= upper }.take(PromotionRules.MATCH_LIMIT).any {
                        it.range.last <= upper && !anchor.overlaps(it) && !supporting.overlaps(it)
                    })
            }
        }
}

