package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object LifecycleOffers {
    private val purchase = Cue(phrase(
        """(?:خرید|سفارش|رزرو|نصب|ثبتنام|تمدید|تکمیل خرید|فعالسازی) کنید|بخرید|جا بگیرید|""" +
            """سفارش (?:بدهید|بدید|بده)|(?:برای|جهت|لینک) (?:خرید|رزرو|سفارش|نصب|ثبتنام|تمدید)|""" +
            """(?:خرید|سفارش|رزرو|ثبتنام|دانلود) *[:：] *|ثبت درخواست|تماس بگیرید|order now""",
    ), 3)
    private val terms = Cue(phrase(
        """(?:قیمت|تعرفه) (?:ویژه|همکاری|عمده|پارسال|قدیم|سابق|بهتر)|(?:بهترین|پایین ترین|کف) قیمت|""" +
            """[0-9]{1,3} *درصد تخفیف|$VALUE تخفیف|بدون (?:پیش ?پرداخت|ضامن|کارمزد|اعتبارسنجی)|""" +
            """(?:ارسال|نصب|مشاوره|تحویل) (?:رایگان|مجانی)|تخفیف نقدی|(?:قیمت|فروش) فوق ?العاده|""" +
            """(?:تعداد|ظرفیت|موجودی) محدود|فروش ویژه|زیر قیمت بازار|تضمین (?:قیمت|اصالت کالا)|خرید قسطی""",
    ), 2)
    private val sector = Cue(phrase(
        """(?:فروشگاه|سوپر ?مارکت|هایپر ?مارکت|بازارچه|پخش عمده|پوشاک|کیف و کفش|عطر و ادکلن|لوازم ارایشی|""" +
            """لوازم خانگی|مبلمان|فرش|تشک|لوازم تحریر|اسباب بازی|تجهیزات ورزشی|ابزار الات|مصالح ساختمانی|""" +
            """رستوران|کافه|کترینگ|فست ?فود|بستنی|ابمیوه|نانوایی|تهیه غذا|سفارش غذا|وانت بار|باربری|اسباب ?کشی|""" +
            """اجاره خودرو|پیک موتوری|ویلا|اقامتگاه|هتل|بوم ?گردی|تور (?:زیارتی|تفریحی)|بلیت (?:پرواز|هواپیما|قطار|اتوبوس)|""" +
            """اینترنت (?:فیبر|رومینگ|پرسرعت)|ای ?پی ثابت|مودم|بسته (?:ترکیبی|مکالمه|اینترنت|همه ?چیز ?تمام)|""" +
            """اشتراک (?:تماشا|فیلم|موسیقی)|کتاب صوتی|پادکست|کنسرت|کارت هدیه بازی|سرور اختصاصی|سیستم حسابداری|""" +
            """نرم ?افزار (?:مالیاتی|حسابداری)|افزونه (?:پیامکی|مالیاتی)|پنل پیامک|درگاه پرداخت|دستگاه کارتخوان|""" +
            """حقوق و دستمزد|اتوماسیون بازاریابی|فروشگاه ?ساز|اموزشگاه|تدریس خصوصی|مهاجرت تحصیلی|کاراموزی|""" +
            """کلینیک زیبایی|کاشت مو|لیزر موهای زاید|طراحی لبخند|لمینت دندان|باشگاه ورزشی|محصول مراقبت پوست|""" +
            """خودرو(?:ی کارکرده)?|لوازم یدکی|تجهیزات صنعتی|ماشین الات|تجهیزات کشاورزی|پیشفروش اپارتمان|""" +
            """زمین مسکونی|بازسازی ساختمان|دکوراسیون داخلی|بیمه (?:عمر|بدنه|درمان|شخص ثالث)|مشاوره (?:حقوقی|مالیاتی)|""" +
            """نظافت منزل|خشکشویی|مبل ?شویی|تعمیر لوازم خانگی|پت شاپ|تعمیرات منزل|عکاسی مراسم|چاپ و بسته بندی)""",
    ), 3)
    private val qualifier = Cue(phrase(
        """(?:با|به ازای|در ازای|پس از|به شرط) (?:هر |اولین |نخستین |دومین )?""" +
            """(?:خرید|سفارش|رزرو|معامله|تراکنش|ثبتنام|شارژ|نصب|فروش|تماشای (?:فیلم|سریال)|دعوت|معرفی|ورود به اپلیکیشن)|""" +
            """(?:خرید|سفارش|رزرو|تراکنش|معامله) (?:اول|دوم)(?:ت|تون|تان)?|پس از تکمیل (?:ثبتنام|پروفایل)|minimum purchase""",
    ), 3)
    private val reward = Cue(phrase(
        """(?:هدیه|پاداش|جایزه) (?:نقدی|طلا|خرید|ثبتنام|اختصاصی)|(?:طلای?|نقره|رمز ?ارز) (?:رایگان|هدیه)|""" +
            """(?:(?:تا )?$VALUE|[0-9]{1,6} *(?:امتیاز|سوت|میلی ?گرم)) (?:هدیه|پاداش|اعتبار|جایزه)|""" +
            """کشبک|بن خرید|شانس (?:برنده شدن|در قرعهکشی)|تراکنش بدون کارمزد|مهم(?:ا|و)ن ما|اشانتیون|""" +
            """[0-9]{1,6} *امتیاز|گرفتن (?:اینترنت|مکالمه) رایگان|cashback|welcome bonus""",
    ), 3)
    private val claim = Cue(phrase(
        """(?:هدیه|پاداش|جایزه|اعتبار) (?:را |رو )?(?:بگیرید|دریافت کنید|بردارید)|""" +
            """گردونه (?:را |رو )?بچرخانید|در قرعهکشی شرکت کنید|شانست(?:ان|ون)? (?:را|رو) (?:زیاد|امتحان) کنید|""" +
            """عضو شوید|ثبتنام کنید|(?:ثبتنام|پروفایل) (?:را|رو) تکمیل کنید|لینک دعوت(?:ت|تان)? (?:را|رو) پخش کنید|""" +
            """(?:اهرم خرید|اعتبار) (?:را|رو) فعال کنید|بدون کارمزد معامله کنید|claim your reward""",
    ), 2)
    private val contest = Cue(phrase(
        """قرعهکشی|گردونه (?:شانس|طلا|جایزه)|چالش خرید|رقابت معامله|ماموریت(?: ?های)? روزانه|سفارش vip|watch to win""",
    ), 3)
    private val contestAction = Cue(phrase(
        """(?:فیلم|سریال) ببینید|(?:ارز دیجیتال|رمز ?ارز|طلا) بفروشید|(?:اولین|هر) (?:معامله|سفارش)|""" +
            """(?:در چالش|در مسابقه) شرکت کنید|پیش ?بینی کنید|(?:اپلیکیشن|برنامه) را نصب کنید""",
    ), 3)
    private val win = Cue(phrase(
        """(?:سکه|طلا|کنسول|جایزه) ببر(?:ید|ین)?|جایزه نقدی|[0-9]{1,6} *شانس|برنده (?:شوید|بشید)|""" +
            """جایزه بگیرید|(?:سکه|طلا) (?:هدیه|رایگان)|شانست را زیاد کنید""",
    ), 2)
    private val comeback = Cue(phrase(
        """(?:مدتی|چند وقته|خیلی وقته|مدتیه) (?:سر نزد(?:ی|ید)|خرید نکرد(?:ی|ید)|فعال نبود(?:ی|ید))|""" +
            """(?:به خرید|به فروشگاه) برگردید|(?:پیشنهاد|کمپین) (?:بازگشت|برگشت)|پیشنهاد ویژه بازگشت|""" +
            """(?:حساب|ثبتنام|درخواست)(?:ت|تان|تون)? (?:ناتمام|نیمه ?کاره)|دلمون (?:برات|واست) تنگ شده""",
    ), 3)
    private val saleEvent = Cue(phrase(
        """جمعه سیاه|هفته سیاه|دوشنبه سایبری|زنگ تخفیف|حراج (?:پایان|اخر) فصل|حراج (?:انبار|لحظه ای)|""" +
            """فروش پایان فصل|جشنواره (?:فروش|خرید)|فروش (?:فوق ?العاده|تصفیه)|روزهای حراج""",
    ), 4)
    private val priceSignal = Cue(phrase(
        """تا [0-9]{1,3} *درصد|[0-9]{1,3} *درصد تخفیف|$VALUE تخفیف|قیمت (?:پارسال|قدیم|سابق)|""" +
            """با قیمت (?:قبل|سابق)|یکی بخر(?:ید)? [^.!؟؛;\n]{0,20}(?:هدیه|رایگان)|تخفیف پلکانی""",
    ), 3)
    private val restockedDeal = Cue(phrase(
        """پیشنهاد(?: ?های)? شگفت ?انگیز|(?:کالا|محصول) (?:شگفت ?انگیز|تخفیف ?دار)|""" +
            """شگفت ?انگیز(?: ?ها(?:یی|ی)?)?|شگفتانه(?: ?ها)?""",
    ), 4)
    private val stockUpdate = Cue(phrase(
        """دوباره (?:رسید(?:ند)?|موجود شد(?:ند)?|شارژ شد(?:ند)?)|(?:موجودی|تعداد)(?:ش|شون)?""" +
            """ (?:خیلی )?محدود(?: شد(?:ه)?| است)?|برگشت(?:ند)? به فروشگاه|(?:شارژ|موجود) شد(?:ند)?""",
    ), 3)
    private val attributedReport = Cue(phrase(
        """گزارش (?:سالانه|سهم بازار|عملکرد|رشد)|(?:رکورد|سهم بازار|بیشترین فروش) (?:فروش|بازار|کاربران)|""" +
            """قابلیت (?:تازه|جدید)|رونمایی از|گزارش اختصاصی""",
    ), 3)
    private val utilization = Cue(phrase(
        """(?:نسخه|قابلیت) (?:رایگان|ازمایشی)|(?:برای|جهت) امتحان|(?:امتحان|دانلود|نصب) کنید|""" +
            """به کانال بپیوندید|عضو کانال شوید|عضو شوید|(?:نمایش|مشاهده) دموی رایگان""",
    ), 2)
    private val club = Cue(phrase(
        """باشگاه (?:مشتری|کاربران|مشترکین|وفاداری)|طرح وفاداری|عضو(?:یت)? vip|کارت وفاداری""",
    ), 3)
    private val clubAction = Cue(phrase(
        """به باشگاه سر بزنید|(?:به|در) باشگاه (?:بپیوندید|عضو شوید)|""" +
            """(?:پاداش|امتیاز|هدیه)(?:ت|تان)? (?:را|رو) (?:دریافت|خرج|دریافت و استفاده) کنید|""" +
            """(?:برای|جهت) دریافت (?:امتیاز|هدیه)|(?:باشگاه|طرح) را فعال کنید|برای دریافت هدیه شمارهگیری""",
    ), 2)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(qualifier, reward, claim) || evidence.matches(qualifier, purchase, reward, PURCHASE) ->
            ContextualPromotions.Match(ClassificationReason.CONDITIONAL_REWARD, ClassificationReason.QUALIFYING_PURCHASE)
        evidence.matches(contest, contestAction, win) ->
            ContextualPromotions.Match(ClassificationReason.SWEEPSTAKES, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(club, clubAction, reward, PURCHASE) ->
            ContextualPromotions.Match(ClassificationReason.LOYALTY_REWARD, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(comeback, claim, reward, WEB) || evidence.matches(comeback, purchase, reward, WEB) ->
            ContextualPromotions.Match(ClassificationReason.CHECKOUT_REMINDER, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(saleEvent, priceSignal) ->
            ContextualPromotions.Match(ClassificationReason.CAMPAIGN, ClassificationReason.DISCOUNT)
        evidence.matches(restockedDeal, stockUpdate, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(attributedReport, sector, utilization, WEB) ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.BRAND_OUTREACH)
        evidence.matches(sector, purchase, terms, WEB) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.COMMERCIAL_TERMS)
        else -> null
    }
}
