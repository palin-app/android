package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.PERCENT
import org.persiansms.app.sms.classification.CommercialTerms.PRICE

internal object BusinessCampaigns {
    private const val NEAR = """[^.!؟؛;\n]{0,48}?"""
    private val business = phrase(
        """(?:تعمیر|سرویس|نصب) (?:پکیج|کولر|لوازم خانگی|ماشین لباسشویی|تجهیزات|کنسول|موبایل|گوشی)|""" +
            """نظافت (?:منزل|ساختمان|ادارات)|سم ?پاشی|اسباب ?کشی|باربری|لوله ?باز ?کنی|کابینت(?: ?سازی)?|بازسازی ساختمان|""" +
            """مشاور(?:ین)? املاک|(?:رهن|اجاره|فروش) (?:واحد|مغازه|ملک|خانه|ویلا|زمین)|بیمه (?:عمر|خودرو|ثالث|بدنه|درمان)|""" +
            """(?:تعمیرگاه|کارواش|دیتیلینگ) خودرو|تعویض روغن|قطعات (?:یدکی|صنعتی)|لوازم (?:خانگی|یدکی|برقی)|""" +
            """سالن (?:زیبایی|ارایش|ورزشی|عقد)|کلینیک (?:زیبایی|دندان ?پزشکی)|کاشت مو|لیزر موهای زاید|""" +
            """میکاپ|کراتین مو|پت ?شاپ|دام ?پزشکی|تالار پذیرایی|عکاسی(?: عروسی)?|اتلیه|""" +
            """(?:رزرو|نام ?نویسی) (?:کلاس|اردو|تور)|باشگاه(?: ورزشی)?|رستوران|کافه|کترینگ|سفارش غذا|تهیه غذا|""" +
            """(?:مشاوره|خدمات) (?:حقوقی|مالیاتی|حسابداری|مهاجرتی|بیمه|ثبتی)|ثبت شرکت|ثبت برند|""" +
            """تجهیزات (?:صنعتی|ساختمانی|فروشگاهی|اداری|پزشکی)|مصالح ساختمانی|دستگاه (?:بسته ?بندی|تولید)|""" +
            """خدمات (?:چاپ|تبلیغات|طراحی سایت|دیجیتال مارکتینگ|نرم ?افزاری)|پنل (?:پیامک(?:ی)?|فروش)|نرم ?افزار حسابداری|""" +
            """لوازم (?:تحریر|ارایشی|بهداشتی)|فروشگاه (?:ان ?لاین|اینترنتی)|شعبه (?:جدید|مرکزی)|نمایندگی (?:رسمی|فروش)""",
    )
    private val businessOffer = phrase(
        """(?:تخفیف(?: ?ها(?:ی)?)?|قیمت|تعرفه) (?:ویژه|همکاری|عمده|استثنایی)|$PERCENT *تخفیف|""" +
            """(?:فروش|پخش|قیمت) عمده|فروش (?:اقساطی|قسطی)|پیش ?فروش|مشاوره رایگان|بازدید رایگان|""" +
            """(?:نوبت|ظرفیت) خالی|نصب رایگان|ارسال رایگان|ارسال به سراسر کشور|تحویل در محل|ضمانت (?:کتبی|بازگشت وجه)|""" +
            """(?:به مناسبت|جشن) افتتاحیه|(?:اولین|جدیدترین) شعبه$NEAR افتتاح شد|(?:شرایط|پیشنهاد) ویژه همکاری""",
    )
    private val businessAction = phrase(
        """برای (?:رزرو|سفارش|مشاوره|اطلاع|استعلام|خرید|همکاری)$NEAR(?:تماس|پیام|مراجعه|کلیک)|""" +
            """(?:رزرو|سفارش|ثبت ?نام|تماس|بازدید|خرید|دریافت) (?:بگیرید|کن(?:ید|ین)?|بفرمایید|نمایید)|""" +
            """استعلام قیمت|پذیرش سفارش|سفارش می ?پذیریم|(?:بیا|بیایید) (?:بازدید|فروشگاه)|منتظر دیدارتان هستیم""",
    )
    private val publicHiring = phrase(
        """(?:دعوت به همکاری|جذب نیرو|استخدام (?:فوری|نیرو|کارشناس|کارگر|بازاریاب|فروشنده|اپراتور))""",
    )
    private val employmentOffer = phrase(
        """حقوق (?:ثابت|توافقی|ماهانه)|حقوق و مزایا|(?:حقوق|درامد) *$PRICE|بیمه و مزایا|پورسانت|اموزش رایگان""",
    )
    private val application = phrase(
        """ارسال رزومه|تکمیل فرم (?:استخدام|همکاری)|فرصت (?:ثبت ?نام|ارسال رزومه)|درخواست همکاری *[:：]""",
    )
    private val phone = Regex("""(?<![0-9])(?:\+98|0098|0)[ -]?(?:[0-9][ -]?){5,9}[0-9](?![0-9])""")

    fun match(message: ClassificationText): ClassificationReason? {
        val text = message.marketingText
        val link = ClassificationText.LINK in text
        val contact = link || phone.containsMatchIn(text)
        if (!contact) return null
        return when {
            publicHiring.containsMatchIn(text) && employmentOffer.containsMatchIn(text) &&
                application.containsMatchIn(text) -> ClassificationReason.REGISTRATION_OFFER
            business.containsMatchIn(text) && businessOffer.containsMatchIn(text) && businessAction.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            else -> null
        }
    }
}
