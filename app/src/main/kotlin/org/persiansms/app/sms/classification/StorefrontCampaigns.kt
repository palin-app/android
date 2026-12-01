package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.PRICE
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object StorefrontCampaigns {
    private const val LINK = ClassificationText.LINK
    private val catalog = Cue(phrase(
        """(?:کالکشن|کلکسیون|ویترین|مجموعه) (?:جدید|تازه|منتخب|تابستانی|زمستانی)|""" +
            """جدیدترین (?:مدل|کالا|محصول)|(?:محصول|کالا) (?:جدید|تازه|منتخب)|""" +
            """پرفروش ?ترین (?:کالا|محصول|مدل)|تازه به فروشگاه رسید|عرضه مستقیم|ویترین (?:خرید|فروشگاه)|new collection""",
    ), 4)
    private val storefront = Cue(phrase(
        """فروشگاه (?:انلاین|مرکزی|زنجیره ?ای)|(?:مارکت ?پلیس|سوپر ?مارکت|هایپر ?مارکت)|""" +
            """(?:فروش|خرید) مستقیم از تولیدکننده|تنوع (?:کالا|مدل|محصول)|موجودی محدود|""" +
            """ارسال (?:رایگان|فوری|سریع|سراسری|به سراسر)|ضمانت (?:اصالت|بازگشت)|$PRICE""",
    ), 2)
    private val shop = Cue(phrase(
        """برای (?:خرید|سفارش)|(?:لینک|مشاهده) (?:خرید|محصول|کالا|مدل)|به فروشگاه سر بزنید|""" +
            """(?:خرید|سفارش|مشاهده|دیدن) (?:انلاین|مدل|کالا|محصول|کالکشن|کلکسیون) *(?=[:：]|$LINK)|""" +
            """از فروشگاه(?: [\p{L}]{1,14}){0,3} (?:خرید|سفارش) کنید|""" +
            """(?:خرید|سفارش) (?:از|از طریق) (?:فروشگاه|سایت|اپلیکیشن)|""" +
            """(?:خرید|سفارش) *(?=[:：]|$LINK)|سفارش (?:بدید|بدهید|بده|کنید)|بخرید""",
    ), 3)
    private val sales = Cue(phrase(
        """فروش (?:ویژه|قسطی|عمده|مستقیم)|(?:پیشنهاد|قیمت) مخصوص|پیشنهاد ویژه|خرید قسطی|""" +
            """فقط با $VALUE|بدون پیش ?پرداخت|خرید بدون واسطه|قیمت (?:همکاری|عمده|تولیدی)""",
    ), 3)
    private val limitedStock = Cue(phrase("""(?:محدود(?: بودن)? موجودی|موجودی محدود|تا اتمام موجودی)"""), 3)
    private val merchandise = Cue(phrase(
        """فروشگاه|پوشاک|لباس|کفش|کیف و کفش|لوازم (?:خانگی|دیجیتال|ارایشی)|گوشی (?:موبایل|کارکرده)|""" +
            """مبلمان|تشک|فرش|پسته|برنج|زعفران|محصول|کالا|تجهیزات|بیمه (?:خودرو|بدنه|شخص ثالث)""",
    ), 2)
    private val discount = Cue(phrase(
        """[0-9]{1,3} *درصد تخفیف|تخفیف *(?:تا *)?[0-9]{1,3} *درصد|""" +
            """$VALUE تخفیف|تخفیف (?:به ارزش )?$VALUE|""" +
            """کد تخفیف (?:اختصاصی|فروشگاه|خرید|سفارش)""",
    ), 4)
    private val redemptionCode = Cue(phrase("""(?:کد تخفیف|کوپن خرید) *[:=：] *[a-z0-9][a-z0-9_-]{2,23}"""), 3)
    private val curated = Cue(phrase(
        """(?:برای شما|برات(?:ون)?|واست(?:ون)?) انتخاب کردیم|(?:پیشنهاد|محصول|کالا) (?:منتخب|اختصاصی) (?:شما|برای شما)|""" +
            """(?:داغ ترین|پرفروش ?ترین|پرطرفدارترین) (?:کالا|محصول|مدل)|محصول(?:ی)? که پسندید(?:ی|ید|ین)""",
    ), 3)
    private val shoppingPressure = Cue(phrase(
        """از دست(?:ش)? نده(?:ید|ین)?|(?:فقط|تنها) (?:تا|امروز|امشب)|(?:تعداد|موجودی) محدود|""" +
            """دوباره موجود شد|کاهش قیمت|(?:قیمت|تخفیف) ویژه|کد تخفیف|ارسال رایگان""",
    ), 2)
    private val selectionView = Cue(phrase(
        """(?:ببینید|مشاهده کنید)|(?:لینک|برای) مشاهده|(?:مشاهده|دیدن) *(?:[:：][ \n]{0,8})?(?=$LINK)""",
    ), 3)
    private val availableReward = Cue(phrase(
        """(?:هدیه(?: ی)?|پاداش|اعتبار خرید)(?: شما| اختصاصی)? (?:اماده(?: ?ست| است)?|منتظر(?:ته|تونه| شماست)?)|""" +
            """$VALUE (?:هدیه|اعتبار خرید|پاداش) (?:برای |ویژه )?(?:شما|تو)|""" +
            """(?:یه|یک) هدیه (?:برات(?:ون)?|واست(?:ون)?|برای شما) (?:داریم|کنار گذاشتیم)""",
    ), 4)
    private val rewardRedemption = Cue(phrase(
        """(?:با|برای|پس از|به ازای) (?:اولین|نخستین) (?:خرید|سفارش)(?:ت|تون|تان)?|""" +
            """(?:در|روی|برای) (?:خرید|سفارش) (?:اول|بعدی)(?:ت|تون|تان)?|""" +
            """(?:برای )?(?:دریافت|گرفتن|استفاده از) (?:هدیه|پاداش|اعتبار خرید)|""" +
            """(?:با|به شرط) حداقل خرید|(?:در خرید|با خرید) از (?:فروشگاه|سایت|اپلیکیشن)""",
    ), 3)
    private val opening = Cue(phrase(
        """افتتاح(?:یه)?|بازگشایی شعبه|شروع به کار|شعبه (?:تازه|جدید)|افتتاحیه بزرگ|grand opening""",
    ), 3)
    private val localOutlet = Cue(phrase(
        """(?:هایپر|سوپر) ?مارکت|فروشگاه زنجیره ?ای|مجتمع تجاری|مرکز خرید|فروشگاه محلی""",
    ), 2)
    private val openingOffer = Cue(phrase(
        """(?:فروش|حراج|قیمت) ویژه|تخفیف افتتاح(?:یه)?|تخفیف (?:ویژه|تا)|[0-9]{1,3} *درصد تخفیف|""" +
            """حراج (?:اخر هفته|پایان هفته)|جشنواره (?:خرید|فروش)|با هر خرید هدیه""",
    ), 3)
    private val returnCue = Cue(phrase(
        """دلمون (?:برات|واست|برای شما) تنگ شده|دلمان برای شما تنگ شده|به خرید برگردید|""" +
            """(?:خیلی وقته|مدتیه|چند وقته|مدتی است) (?:سفارش نداد(?:ی|ید)|خرید نکرد(?:ی|ید|ه اید)|سر نزد(?:ی|ید))|""" +
            """به سبدخرید برگردید|(?:سبد(?:خرید)?(?:ت|تون|تان)?|خرید) (?:ناتمام|نیمه ?کاره|رها شده)|""" +
            """سبدخرید (?:هنوز )?(?:باز|خالی نشده|جا) (?:مانده|مونده)|""" +
            """(?:جا گذاشت(?:ی|ید)|رها کرد(?:ی|ید))(?=.{0,28}سبدخرید)|we miss you|return to your cart""",
    ), 4)
    private val nextPurchase = Cue(phrase(
        """(?:خرید|سفارش) (?:بعدی|دوباره)|به خرید ادامه (?:بدهید|بدید|دهید)|برای تکمیل (?:خرید|سبدخرید)|""" +
            """(?:کامل|تکمیل) کردن (?:سبدخرید|خرید)|ادامه خرید|ادامه سفارش|خرید کنید|سفارش (?:بدید|بدهید|بده)|""" +
            """(?:خرید|سفارش) (?:را|رو) (?:تکمیل|نهایی) کنید|""" +
            """به فروشگاه سر بزنید|checkout now""",
    ), 3)
    private val returnIncentive = Cue(phrase(
        """تخفیف|کوپن|اعتبار خرید|ارسال رایگان|هدیه (?:بازگشت|برگشت)|رایگان|مهمان ما|مهمون ما""",
    ), 2)
    private val food = Cue(phrase(
        """سفارش غذا|رستوران|فست ?فود|کافه|پیتزا|ساندویچ|بستنی|ابمیوه|کترینگ|غذای انلاین|منوی غذا|ارسال غذا""",
    ), 3)
    private val foodOffer = Cue(phrase(
        """(?:اولین|نخستین) سفارش|سفارش (?:اول|بعدی)|(?:مهمان|مهمون) ما|تحویل فوری|""" +
            """ارسال رایگان|تحویل درب منزل|منوی (?:تازه|جدید)|کد تخفیف|$VALUE تخفیف|با تخفیف ویژه|""" +
            """(?:نزدیک ترین|بهترین) (?:رستوران|کافه)|رستوران(?: ?های)? (?:اطراف|نزدیک)""",
    ), 2)
    private val foodOrder = Cue(phrase(
        """سفارش (?:بدهید|بدید|بده|دهید|کنید)|برای سفارش|غذا سفارش (?:بدهید|بدید|بده)|""" +
            """(?:برای )?(?:سفارش|خرید) انلاین|روی لینک (?:بزنید|کلیک کنید)|""" +
            """(?:مشاهده|دیدن) منو|منو *(?=[:：]|$LINK)|سفارش *(?=[:：]|$LINK)""",
    ), 3)

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(returnCue, nextPurchase, returnIncentive) ||
            evidence.matches(returnCue, nextPurchase, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.CHECKOUT_REMINDER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(food, foodOrder, foodOffer, WEB) ->
            ContextualPromotions.Match(ClassificationReason.DELIVERY_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(availableReward, rewardRedemption, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.PURCHASE_INCENTIVE, ClassificationReason.QUALIFYING_PURCHASE)
        evidence.matches(curated, shop, shoppingPressure, WEB) ||
            evidence.matches(curated, selectionView, shoppingPressure, WEB) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(opening, localOutlet, openingOffer) ->
            ContextualPromotions.Match(ClassificationReason.CAMPAIGN, ClassificationReason.COMMERCIAL_TERMS)
        message.hasUnsubscribe && evidence.matches(discount, redemptionCode) ->
            ContextualPromotions.Match(ClassificationReason.DISCOUNT, ClassificationReason.VOUCHER_CODE)
        evidence.matches(discount, shop, merchandise, WEB) ->
            ContextualPromotions.Match(ClassificationReason.DISCOUNT, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(catalog, shop, storefront, WEB) ||
            evidence.matches(sales, shop, merchandise, WEB) ||
            evidence.matches(limitedStock, shop, storefront, WEB) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        else -> null
    }
}
