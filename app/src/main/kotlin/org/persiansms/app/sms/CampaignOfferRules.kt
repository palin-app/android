package org.persiansms.app.sms

import org.persiansms.app.sms.ClassificationRules.USSD
import org.persiansms.app.sms.PromotionRule.Companion.offer
import org.persiansms.app.sms.PromotionRules.PERCENT
import org.persiansms.app.sms.PromotionRules.PRICE
import org.persiansms.app.sms.PromotionRules.VALUE

internal object CampaignOfferRules {
    private const val NEAR = """[^.!؟؛;]{0,56}?"""
    private const val ASSET = """(?:طلا|نقره|مس|سکه طلا|بیت ?کوین|رمز ?ارز(?: ?ها)?|ارز دیجیتال|تتر)"""
    private const val VOLUME = """[0-9]{1,5} *(?:گیگ(?:ابایت)?|مگابایت)"""
    private const val DURATION = """[0-9]{1,4} *(?:دقیقه|ساعت|روز)"""
    private const val INSTALLMENTS = """(?:اقساطی|قسطی|[0-9]{1,2} قسط(?:ه|ی)?)"""
    private const val STAY = """(?:اقامتگاه|ویلا|کلبه|بوم ?گردی|هتل|تور|سفر)"""
    private const val CARD = """(?:[\p{sc=Arabic}]{2,14} ?)?کارت"""

    val offers = listOf(
        offer(
            ClassificationReason.CASHBACK_OFFER,
            """$PERCENT (?:برگشت|باز ?گشت) (?:پول|وجه)|$PERCENT (?:از )?(?:وجه|پول|مبلغ) (?:هر )?خرید(?:ت|تان)?""" +
                """$NEAR پس (?:بگیر(?:ید)?|می ?گیر(?:ی|ید))|(?:بازگشت|برگشت) (?:پول|وجه) (?:انی|خرید نقدی)|""" +
                """(?:up to )?$PERCENT (?:cashback|cash back)""",
        ),
        offer(
            ClassificationReason.FINANCING_OFFER,
            """(?:امکان )?(?:خرید|پرداخت) $INSTALLMENTS|$VALUE اعتبار (?:خرید|اقساطی|قسطی)|""" +
                """وام (?:بانکی|جدید منتظرته|یک ?روزه|خرید کالا)|(?:درخواست|شرایط دریافت) (?:وام|تسهیلات)(?: بانکی| خرید کالا)?|""" +
                """(?:فردا|بعدا|بعدتر) (?:هزینه(?: اش|اش)? را |هزینه(?: اش|اش)? رو )?پرداخت کن(?:ید)?|""" +
                """(?:فقط |تنها )?با $PRICE $CARD (?:بگیر(?:ید)?|دریافت کن(?:ید)?)|""" +
                """$CARD(?: [\p{sc=Arabic}]{2,14}){0,3} (?:فقط|تنها) (?:با )?$PRICE|(?:only |just )?[$€£][0-9]+ (?:credit|prepaid) card""",
        ),
        offer(
            ClassificationReason.INVESTMENT_OFFER,
            """$PERCENT (?:سود|بازده) (?:روز ?شمار|سالانه|نقدی|ثابت|تضمینی|طلایی)|""" +
                """(?:سود|بازده) (?:روز ?شمار|سالانه|تضمینی|ثابت) $PERCENT|""" +
                """(?:خرید|فروش|معامله) (?:انی|انلاین|نقدی|$INSTALLMENTS) $ASSET|""" +
                """$ASSET(?: و $ASSET)? (?:را|رو) (?:نقدی|$INSTALLMENTS)|$ASSET بدون (?:پرداخت )?کارمزد|""" +
                """سرمایه گذاری (?:قسطی(?:ه)?|اقساطی|بدون کارمزد)|(?:طرح|صندوق) درامد ثابت|""" +
                """فرصت ورود به بازار پر ?بازده|شروع پر ?بازده(?:ی)? برای سرمایه گذاری|قیمت لحظه ?ای $ASSET|""" +
                """(?:instant|commission[ -]free) (?:gold|silver|crypto(?:currency)?) (?:trading|purchase)""",
        ),
        offer(
            ClassificationReason.LOYALTY_REWARD,
            """(?:امتیاز|کد) شانس|هدیه(?: شما)? *[:=]? *[0-9]{1,6} *(?:امتیاز|سکه|تتر)(?:ت|تان)?|""" +
                """سکه(?: ?های)?$NEAR (?:دریافت کن(?:ید)?|بگیر(?:ید)?)|دریافت (?:[0-9]{1,2}|دو|چند) ?برابر (?:سکه|امتیاز)|""" +
                """سکه دو ?چندان می ?شود|امتیاز تسهیلات""",
        ),
        offer(
            ClassificationReason.REFERRAL,
            """هر (?:دعوت|معرفی) (?:دوست|دوستان)|(?:اعتبار|پاداش) برای هر دعوت""",
        ),
        offer(
            ClassificationReason.SWEEPSTAKES,
            """شانس تا $VALUE|(?:اعلام|انتشار) (?:نتایج|برندگان) (?:مسابقه|قرعه ?کشی)|""" +
                """(?:جایزه|پاداش) پیش ?بینی|وارد قرعه ?کشی|قرعه ?کشی کمک ?هزینه|هدیه [0-9]{1,4} تتر(?:ت|تان)?""",
        ),
        offer(
            ClassificationReason.PACKAGE_OFFER,
            """بسته(?: ?های)? (?:[0-9]{1,5} *[،,] *){0,5}$VOLUME(?:ی)?|""" +
                """بسته (?:روزانه|هفتگی|ماهانه) $DURATION|(?:اینترنت|تا) $VOLUME (?:روزانه|هفتگی|ماهانه)|""" +
                """$VOLUME (?:اینترنت|دیتا)$NEAR رایگان|$DURATION هدیه (?:اینترنت|مکالمه)|""" +
                """$VOLUME (?:اینترنت|دیتا)(?=$NEAR$DURATION (?:تماس|مکالمه))|""" +
                """مکالمه(?: ?های)? (?:بدون مرز|نامحدود)|$PRICE مکالمه|(?:یک روز|$DURATION) مکالمه رایگان|""" +
                """(?:[0-9]{1,2}|دو|سه|چند) ?برابر (?:(?:ان|اون|همان) )?(?:مبلغ[،,]? *)?شارژ|""" +
                """شارژ همراهی (?:[0-9]{1,3} روزه )?(?:مخصوص|ویژه)|""" +
                """سیم ?کارت (?:هوشمند|اختصاصی|رایگان)""",
        ),
        offer(
            ClassificationReason.RECURRING_SERVICE_OFFER,
            """(?m)^[ \p{S}•]{0,8}(?:یک|[0-9]{1,2}) (?:هفته|ماه|روز) *[:=] *$PRICE(?=[\s\S]{0,56}$USSD)|""" +
                """(?:برترین|محبوب ?ترین|جدیدترین) اوا(?: ?های)? انتظار|اوا(?: ?های)? (?:انتظار )?پیشنهادی""",
        ),
        offer(
            ClassificationReason.TRAVEL_OFFER,
            """(?:رزرو|اجاره) $INSTALLMENTS $STAY(?: ?های)?|$STAY(?:ت| ?تان| ?های)? (?:را |رو )?$INSTALLMENTS|""" +
                """تور(?: ?های)? (?:جذاب|مسافرتی|داخلی|خارجی)|(?:رزرو|اجاره) انواع (?:ویلا|اقامتگاه|هتل|کلبه)|""" +
                """(?:بلیط|بلیت) (?:هواپیما|قطار|اتوبوس) (?:رو|را|ارزان)|(?:همه|انواع) خدمات سفر|""" +
                """(?:book now|pay in installments) for (?:flights?|hotels?|trips?)""",
        ),
        offer(
            ClassificationReason.COMMERCIAL_LISTING,
            """(?:متخصص|کلینیک|خدمات) زیبایی$NEAR اقساطی|لیزر ?فول ?بادی|مکمل(?: ?های)? (?:ورزشی|غذایی)|محصولات لاغری|""" +
                """(?:سرور|هاست|دامنه)(?: اختصاصی)? با شرایط ویژه|پرداخت(?:ش)? (?:دلاری|ارزی) (?:بود|باشه|باشد)""",
        ),
        offer(
            ClassificationReason.REGISTRATION_OFFER,
            """ثبت ?نام رایگان|اموزش (?:به ?روز|بروز|کاربردی) و (?:به ?روز|بروز|کاربردی)|(?:free registration|register free)""",
        ),
        offer(
            ClassificationReason.SURVEY_INVITATION,
            """شرکت در (?:این |یک )?(?:نظر ?سنجی|پرسش ?نامه)|(?:پاسخ به|تکمیل) (?:این )?(?:نظر ?سنجی|پرسش ?نامه)|""" +
                """(?:help us by completing|invited to take part in) (?:our |a |this )?survey""",
        ),
        offer(
            ClassificationReason.EVENT_INVITATION,
            """بازدید (?:از$NEAR )?رایگان|(?:نمایشگاه|رویداد)$NEAR پذیرای بازدیدکنندگان|""" +
                """حامی (?:طلایی|نقره ای|رسمی|اصلی|تبلیغات دیجیتال)|رزرو جلسات اختصاصی|""" +
                """(?:free admission|free entry) (?:to the|for all visitors)""",
        ),
        offer(
            ClassificationReason.PRODUCT_ANNOUNCEMENT,
            """(?:نسخه(?: ی)?|اپدیت|به ?روز ?رسانی) جدید|قابلیت (?:جدید )?ارسال (?:پیام|پیامک) در پیام ?رسان(?: ?ها)?|""" +
                """ارسال (?:پیامک|پیام) (?:زنده|صوتی)|تماس تعاملی|(?:now available|introducing) (?:the )?new features""",
        ),
    )
}
