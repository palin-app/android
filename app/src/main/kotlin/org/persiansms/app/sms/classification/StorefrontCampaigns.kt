package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.CONTACT
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.PRICE
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object StorefrontCampaigns {
    private const val LINK = ClassificationText.LINK
    private val catalog = Cue(phrase(
        """(?:کالکشن|کلکسیون|ویترین|مجموعه) (?:جدید|تازه|منتخب|تابستانی|زمستانی)|نیو ?کالکشن|""" +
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
            """(?:خرید|سفارش) *(?=[:：]|[ \n]{0,8}$LINK)|خرید(?= (?:با|به) (?:بهترین|کمترین|عالی ترین) قیمت)|""" +
            """سفارش (?:بدید|بدهید|بده|کنید)|بخرید""",
    ), 3)
    private val sales = Cue(phrase(
        """فروش (?:ویژه|قسطی|عمده|مستقیم)|(?:پیشنهاد|قیمت) مخصوص|پیشنهاد ویژه|خرید قسطی|""" +
            """فقط با $VALUE|بدون پیش ?پرداخت|خرید بدون واسطه|قیمت (?:همکاری|عمده|تولیدی)|""" +
            """خرید (?:اعتباری|نقد و قسطی)|پیشفروش|فروش (?:فوق ?العاده|کارخانه)|تخلیه انبار|""" +
            """(?:طرح|فروش) تعویض (?:نو ?با ?کهنه|کهنه ?با ?نو)|(?:قیمت|نرخ) (?:پارسال|قدیم|زیر بازار)""",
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
    private val annotatedCode = Cue(phrase(
        """(?:کد(?: ?(?:خرید|تخفیف|هدیه|سفارش|کوپن))?|کوپن) *[:=：]? *(?=[a-z0-9_-]{3,24}(?![a-z0-9_-]))""" +
            """[a-z0-9_-]{0,20}[a-z][a-z0-9_-]{0,20}""",
    ), 3)
    private val orderMinimum = Cue(phrase(
        """(?:حداقل|کف)(?: (?:خرید|سفارش))? *[:=：]? *$VALUE|(?:روی|خرید|سفارش) *$VALUE""",
    ), 3)
    private val advertisedDiscount = Cue(phrase(
        """$VALUE *(?:تخفیف|هدیه)|(?:تخفیف(?: ?من)?|هدیه) *(?:به ارزش )?$VALUE|""" +
            """(?:تا )?[0-9]{1,3} *درصد (?:ارزان ?تر|کمتر از قیمت)""",
    ), 4)
    private val timedStock = Cue(phrase(
        """(?:برای|فقط)(?: تا)? (?:امروز|امشب|این هفته|پایان هفته)|تا اتمام (?:کالا|موجودی)|""" +
            """فرصت(?:ی)? (?:تکرار ?نشدنی|استثنایی)|موجودی (?:محدود|رو به اتمام)|اخرین فرصت خرید""",
    ), 2)
    private val catalogPrice = Cue(phrase(
        """(?:قیمت(?: فروش)?|هر (?:عدد|کیلو|بسته)) *[:：]? *$VALUE|(?:فقط|تنها) *(?:با )?$PRICE""",
    ), 2)
    private val pricePitch = Cue(phrase(
        """(?:فقط|تنها) *(?:با )?$PRICE|(?:به ?جای|به عوض) *$VALUE *[،,]? *(?:با )?قیمت *$VALUE|""" +
            """(?:با|به) (?:بهترین|کمترین|عالی ترین) قیمت""",
    ), 4)
    private val retailCondition = Cue(phrase(
        """(?:خرید|پرداخت) (?:قسطی|اعتباری)|(?:پرداخت|خرید) از درگاه|فقط (?:داخل|در) درگاه|ارسال رایگان""",
    ), 3)
    private val advertisingEvent = Cue(phrase(
        """جمعه سیاه|(?:بلک )?فرایدی|قسطی ?جمعه|روزهای پر ?تخفیف|هفته پر ?تخفیف""",
    ), 4)
    private val eventLaunch = Cue(phrase("""(?:شروع|اغاز) (?:شد|شده)|همین (?:امروز|امشب)|از دست نده(?:ید|ین)?"""), 3)
    private val eventTerms = Cue(phrase("""[0-9]{1,3} *درصد|تخفیف|شارژ هدیه|$VALUE"""), 3)
    private val eventDeadline = Cue(phrase(
        """تا ?(?:پایان )?(?:(?:[12345] ?شنبه|شنبه|یک ?شنبه|دو ?شنبه|سه ?شنبه|چهار ?شنبه|پنج ?شنبه|جمعه) )?""" +
            """[0-9]{1,2} *(?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|ابان|اذر|دی|بهمن|اسفند)|""" +
            """تا ?(?:پایان )?(?:امشب|جمعه|امروز|فردا)|(?:فقط|تنها) امروز|[0-9]{1,2} *(?:صبح|ظهر|عصر|شب)""",
    ), 2)
    private val storefrontLink = Cue(phrase(
        """فروشگاه (?:انترنتی|انلاین)|شعب (?:حضوری|فروشگاه)|(?:فهرست|ادرس) شعب|""" +
            """(?:هایپر|سوپر) ?مارکت|فروشگاه زنجیره ?ای|(?:خانه|مرکز|فروشگاه) تخفیف""",
    ), 3)
    private val merchandising = Cue(phrase(
        """(?:گوناگونی|تنوع) (?:بالا|محصول|کالا)|(?:محبوب ترین|جدیدترین) (?:برند|محصول|کالا)(?: ?های)?|""" +
            """(?:جذاب ترین|بهترین|کمترین) قیمت(?: ?های)?|(?:تخفیف ویژه|کف قیمت) برای اعضا(?:ی)?""",
    ), 4)
    private val membershipOffer = Cue(phrase("""تخفیف(?: ویژه)? برای اعضا(?:ی)?|تخفیف (?:اعضا|باشگاه مشتری)"""), 4)
    private val memberShop = Cue(phrase(
        """(?:در|از) (?:فروشگاه|پوشاک|لباس|رستوران|سایت|اپلیکیشن)|(?:برای|در) (?:خرید|سفارش)""",
    ), 3)
    private val financedBasket = Cue(phrase(
        """(?:خرید (?:انلاین|قسطی|اعتباری)|لوازم (?:خانگی|اشپزخانه|اشپزخونه)|سفارش (?:انلاین|قسطی))""",
    ), 4)
    private val creditOrShipping = Cue(phrase(
        """(?:به صورت )?قسطی|(?:پرداخت|خرید) اعتباری|ارسال رایگان|پرداخت در [0-9]{1,2} قسط""",
    ), 3)
    private val checkoutFinancing = Cue(phrase(
        """(?:خرید|سفارش) (?:قسطی|اعتباری)|(?:خرید|سفارش) (?:را |رو )?(?:در [0-9]{1,2} قسط|قسطی انجام دهید)""",
    ), 4)
    private val waivedFinanceCosts = Cue(phrase(
        """بدون (?:سود|کارمزد|بهره|پیش ?پرداخت)|(?:سود|کارمزد) صفر|[0-9]{1,2} *قسط بدون (?:سود|کارمزد)""",
    ), 3)
    private val couponBenefit = Cue(phrase(
        """$VALUE تخفیف|[0-9]{1,3} *درصد تخفیف|تخفیف (?:ویژه|اختصاصی)|""" +
            """(?:(?:هزینه|نرخ) )?(?:ارسال|تحویل) رایگان""",
    ), 4)
    private val couponRedemption = Cue(phrase(
        """(?:دریافت|گرفتن|استفاده از) (?:کد )?تخفیف|با (?:این |همین )?کد (?:بخرید|سفارش دهید)|""" +
            """(?:کد|کوپن)(?: تخفیف)? (?:را |رو )?وارد کنید|برای (?:خرید|سفارش) اقدام کنید""",
    ), 3)
    private val shoppingAmount = Cue(phrase("""$VALUE"""), 2)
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
    private val purchaseDigest = Cue(phrase(
        """پیشنهاد(?: ?های)? (?:خرید|فروش|تخفیف)|(?:پیشنهاد|محصول|کالا)(?: ?های)? (?:جدید|تازه|منتخب)(?: برای شما)?|""" +
            """تخفیف(?: ?های)? (?:اختصاصی|منتخب|مخصوص شما)""",
    ), 4)
    private val digestInvitation = Cue(phrase(
        """چک (?:کنید|کنین)|(?:همه|تمام) (?:مدل|کالا|پیشنهاد)|(?:لینک|برای) مشاهده|""" +
            """مشاهده *(?=[:：]|$LINK)|اکنون (?:ببینید|بخرید)|به ویترین سر بزنید""",
    ), 3)
    private val orderChannels = Cue(phrase(
        """سفارش تلفنی|(?:سفارش|خرید) از طریق تماس|تماس بگیرید و|(?:تلفن|تماس) *(?=[:：])""",
    ), 4)
    private val onlineOrder = Cue(phrase(
        """(?:انلاین|به صورت انلاین) سفارش (?:بدهید|دهید|کنید)|(?:از|در) سایت [^.!؟؛;\n]{0,40} سفارش (?:بدهید|دهید|کنید)|""" +
            """ثبت (?:انلاین )?سفارش *(?=[:：]|$LINK)""",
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
            """حراج (?:اخر هفته|پایان هفته)|جشنواره (?:خرید|فروش)|با هر خرید هدیه|[0-9]{1,5} *جایزه|پذیرایی و جایزه""",
    ), 3)
    private val returnCue = Cue(phrase(
        """دلمون (?:برات|واست|برای شما) تنگ شده|دلمان برای شما تنگ شده|به خرید برگردید|""" +
            """(?:خیلی وقته|مدتیه|چند وقته|مدتی است) (?:سفارش نداد(?:ی|ید)|خرید نکرد(?:ی|ید|ه اید)|سر نزد(?:ی|ید))|""" +
            """به سبدخرید برگردید|(?:سبد(?:خرید)?(?:ت|تون|تان)?|خرید) (?:ناتمام|نیمه ?کاره|رها شده)|""" +
            """سبدخرید (?:هنوز )?(?:باز|خالی نشده|جا) (?:مانده|مونده)|""" +
            """(?:جا گذاشت(?:ی|ید)|رها کرد(?:ی|ید))(?=.{0,28}سبدخرید)|we miss you|return to your cart""",
    ), 4)
    private val shortSale = Cue(phrase(
        """حراج|[0-9]{1,3} *درصد تخفیف|تخفیف (?:ویژه|تا)|جشن (?:بزرگ|سالگرد) افتتاح|""" +
            """[0-9]{1,3} *درصد(?= کل کالا)""",
    ), 4)
    private val outletMarker = Cue(phrase(
        """(?:در|جنب|داخل|شعبه|طبقه|غرفه) (?:مرکز خرید|مجتمع|پاساژ|بازار|[\p{L}]{2,18} ?مال)|""" +
            """(?:در|تا) [0-9]{1,2} *(?:مهر|ابان|اذر|دی|بهمن|اسفند)|""" +
            """(?:فقط )?تا (?:پایان )?(?:امشب|جمعه|امروز)|(?:هدیه|تخفیف)[،, ]{1,5}(?:پذیرایی|جایزه)""",
    ), 3)
    private val purchaseCampaign = Cue(phrase(
        """هدیه روز (?:مادر|دختر|پدر|زن|مرد)|هدیه خرید|کد(?= *[:：])|[0-9]{1,3} *درصد شارژ هدیه""",
    ), 3)
    private val mallOutlet = Cue(Regex(
        """(?m)^ *(?:(?:مرکز خرید|مجتمع تجاری|پاساژ) [\p{L}][\p{L} ]{1,32}|[\p{L}]{2,20} ?مال) *$""",
    ), 2)
    private val retailOccasion = Cue(phrase(
        """جشن(?: بزرگ)? افتتاح|افتتاح فروشگاه|جشن(?: بزرگ)? سال ?گرد|سال ?گرد(?: تاسیس)?|[0-9]{1,3} *سالگی""",
    ), 4)
    private val urgentSale = Cue(phrase("""وقت خریده|وقت خرید(?:ه| است)?|فرصت کم(?:ه| است)?|فرصت حراج|خرید کنید"""), 3)
    private val saleHeadline = Cue(phrase("""حراج|فروش ویژه|زنگ تخفیف|تخفیف (?:خرید|پرداخت) اعتباری"""), 4)
    private val subsidizedShopping = Cue(phrase(
        """خرید کالا ?برگی|خرید(?: انلاین)? با کالا ?برگ|(?:سفارش|خرید) (?:خواربار|سوپر ?مارکت|مواد غذایی)(?: با )?کالا ?برگ""",
    ), 4)
    private val browseOffers = Cue(phrase(
        """مشاهده و خرید|اینجا (?:ببینید|مشاهده کنید)|(?:لینک|برای) استفاده|ثبت سفارش|""" +
            """از (?:انواع )?(?:میوه|تنقلات|مواد غذایی|پروتینی|محصول تازه)|خرید (?:کنید|اسون تر|راحت تر)""",
    ), 3)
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
    private val retailDelivery = Cue(phrase(
        """(?:ارسال|تحویل) (?:کاملا )?رایگان|(?:ارسال|تحویل) (?:فوری|همان روز)""",
    ), 3)
    private val shippedMerchandise = Cue(phrase(
        """محصول (?:داروخانه ?ای|بهداشتی|مراقبتی|خوراکی|تازه)|(?:محصول|کالا) (?:منتخب|فروشگاه)|""" +
            """سوپر ?مارکت|فروشگاه (?:انلاین|محلی)|داروخانه|لوازم (?:خانگی|ارایشی|بهداشتی)""",
    ), 2)
    private val timedShipping = Cue(phrase(
        """(?:فقط|تنها) (?:برای |تا )?(?:امروز|امشب|فردا)|خرید انلاین|برای سفارش|ویژه (?:اولین|این) خرید""",
    ), 2)
    private val saleCountdown = Cue(phrase(
        """(?:(?:فقط|تنها) )?(?:[0-9]{1,2}|یک|دو|سه|چهار|پنج) *روز(?:های)? *(?:پایانی|نهایی|مانده)|""" +
            """پایان (?:این |همین )?هفته|اخرین روز(?:های)? (?:تخفیف|حراج)""",
    ), 3)
    private val merchantChannel = Cue(phrase(
        """(?:عضویت|عضو شوید) در کانال|به کانال [^.!؟؛;\n]{1,28} بپیوندید|کانال (?:فروشگاه|خرید)""",
    ), 4)
    private val channelOffer = Cue(phrase(
        """خرید (?:با )?(?:اقساط|قسطی|اعتباری)|تخفیف ویژه|کد تخفیف|پیشنهاد(?: ?های)? (?:خرید|فروش)""",
    ), 3)
    private val shopVisit = Cue(phrase(
        """به فروشگاه سر بزنید|خرید حضوری|(?:برای|جهت) خرید مراجعه کنید|(?:به|از) """ +
            """(?:شعبه|غرفه|فروشگاه)(?: [\p{L}]{1,16}){0,3} (?:سر بزنید|دیدن کنید)|""" +
            """(?:نشانی|ادرس) (?:غرفه|فروشگاه|شعبه)|(?:طبقه|غرفه|واحد|پلاک|فاز) *[0-9]{1,4}""",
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
            evidence.matches(curated, selectionView, shoppingPressure, WEB) ||
            evidence.matches(purchaseDigest, digestInvitation, route = WEB) ||
            evidence.matches(orderChannels, onlineOrder, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(opening, localOutlet, openingOffer) ||
            evidence.matches(opening, openingOffer, RetailVocabulary.venue) ||
            evidence.matches(opening, openingOffer, RetailVocabulary.shop) ->
            ContextualPromotions.Match(ClassificationReason.CAMPAIGN, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(discount, orderMinimum, annotatedCode, WEB) ||
            evidence.matches(advertisedDiscount, orderMinimum, annotatedCode, WEB) ||
            message.hasUnsubscribe && evidence.matches(advertisedDiscount, annotatedCode, route = WEB) ||
            message.hasUnsubscribe && evidence.matches(advertisedDiscount, orderMinimum, retailCondition) ||
            evidence.matches(couponBenefit, couponRedemption, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.DISCOUNT, ClassificationReason.VOUCHER_CODE)
        evidence.matches(financedBasket, annotatedCode, shoppingAmount, WEB) ->
            ContextualPromotions.Match(ClassificationReason.PURCHASE_INCENTIVE, ClassificationReason.VOUCHER_CODE)
        evidence.matches(checkoutFinancing, waivedFinanceCosts, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.FINANCING_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(pricePitch, shop, route = WEB) ||
            evidence.matches(membershipOffer, memberShop, route = WEB) ||
            evidence.matches(merchandising, storefrontLink, route = WEB) ||
            message.hasUnsubscribe && evidence.matches(merchantChannel, channelOffer, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.DISCOUNT, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(retailDelivery, shippedMerchandise, timedShipping, WEB) ->
            ContextualPromotions.Match(ClassificationReason.DELIVERY_OFFER, ClassificationReason.LIMITED_TIME)
        evidence.matches(discount, saleCountdown, route = CONTACT) ||
            evidence.matches(discount, saleCountdown, RetailVocabulary.venue) ->
            ContextualPromotions.Match(ClassificationReason.DISCOUNT, ClassificationReason.LIMITED_TIME)
        evidence.matches(subsidizedShopping, browseOffers, route = WEB) ||
            evidence.matches(catalog, creditOrShipping, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        message.hasUnsubscribe && (
            evidence.matches(retailOccasion, openingOffer) ||
                evidence.matches(saleHeadline, urgentSale, route = WEB) ||
                evidence.matches(saleHeadline, eventLaunch, route = WEB) ||
                evidence.matches(saleHeadline, browseOffers, route = WEB)
            ) ->
            ContextualPromotions.Match(ClassificationReason.CAMPAIGN, ClassificationReason.COMMERCIAL_TERMS)
        message.hasUnsubscribe && (
            evidence.matches(shortSale, outletMarker) ||
                evidence.matches(advertisingEvent, purchaseCampaign) ||
                evidence.matches(purchaseCampaign, advertisedDiscount, retailCondition) ||
                evidence.matches(advertisedDiscount, annotatedCode, shoppingAmount, WEB)
            ) ->
            ContextualPromotions.Match(ClassificationReason.CAMPAIGN, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(shortSale, outletMarker, mallOutlet, CONTACT) ||
            evidence.matches(shortSale, shopVisit, RetailVocabulary.venue) ->
            ContextualPromotions.Match(ClassificationReason.CAMPAIGN, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(advertisingEvent, eventTerms, route = WEB) ||
            evidence.matches(advertisingEvent, eventLaunch, route = WEB) ||
            message.hasUnsubscribe && (evidence.matches(advertisingEvent, eventTerms, eventDeadline) ||
                evidence.matches(advertisingEvent, eventLaunch, eventTerms) ||
                evidence.matches(advertisingEvent, eventLaunch, eventDeadline)) ->
            ContextualPromotions.Match(ClassificationReason.CAMPAIGN, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(catalog, storefrontLink, route = WEB) ||
            evidence.matches(financedBasket, creditOrShipping, route = WEB) ||
            evidence.matches(sales, merchandise, eventDeadline, CONTACT) ||
            evidence.matches(sales, eventDeadline, RetailVocabulary.goods, CONTACT) ||
            evidence.matches(sales, shopVisit, RetailVocabulary.goods, CONTACT) ||
            message.hasUnsubscribe && (
                evidence.matches(sales, catalogPrice, RetailVocabulary.goods, CONTACT) ||
                    evidence.matches(catalog, timedStock, catalogPrice, CONTACT)
                ) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        message.hasUnsubscribe && evidence.matches(discount, redemptionCode) ->
            ContextualPromotions.Match(ClassificationReason.DISCOUNT, ClassificationReason.VOUCHER_CODE)
        evidence.matches(discount, shop, merchandise, WEB) ->
            ContextualPromotions.Match(ClassificationReason.DISCOUNT, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(catalog, shop, storefront, WEB) ||
            evidence.matches(sales, shop, merchandise, WEB) ||
            evidence.matches(sales, shop, RetailVocabulary.goods, WEB) ||
            evidence.matches(catalog, shop, RetailVocabulary.goods, WEB) ||
            evidence.matches(discount, shop, RetailVocabulary.venue, WEB) ||
            evidence.matches(limitedStock, shop, storefront, WEB) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        else -> null
    }
}
