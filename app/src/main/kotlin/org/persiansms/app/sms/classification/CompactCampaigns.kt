package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.MONEY
import org.persiansms.app.sms.classification.CommercialTerms.PERCENT
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object CompactCampaigns {
    private const val NEAR = """[^.!؟؛;\n]{0,40}?"""
    private val sale = phrase("""جشنواره(?: ?های)?|(?:بزرگترین|مگا|سوپر) ?حراج|حراج|فروش ویژه|زنگ تخفیف|طرح تخفیف|پیشنهاد ویژه""")
    private val discount = phrase("""$PERCENT *تخفیف|تخفیف *(?:تا *)?$PERCENT|$VALUE *تخفیف|(?:کد|کوپن) تخفیف""")
    private val percentage = phrase(PERCENT)
    private val price = phrase(VALUE)
    private val advertisedPrice = phrase("""(?:فقط|تنها) *${CommercialTerms.PRICE}""")
    private val joinedSale = Regex("""(?:فروشویژه|جشنوارهخرید|حراجویژه)\p{sc=Arabic}{2,36}(?:باتخفیف|تخفیف) *$PERCENT""")
    private val joinedOrder = phrase("""(?:سفارش(?:در|ثبت)?(?:بدهید|دهید)|ثبتسفارش(?:کنید|کنین)|همینحالا(?:بخرید|خریدکنید))""")
    private val arabicOffer = phrase("""عرض (?:خاص|حصری|لفتره محدوده)|تخفیضات|تصفیه""")
    private val arabicDiscount = phrase("""خصم *$PERCENT|$PERCENT *خصم""")
    private val arabicPurchase = phrase("""اشتر (?:الان|الیوم)|اطلب (?:الان|الیوم)|تسوق (?:الان|الیوم)""")
    private val catalogPrices = Regex("""(?m)(?<![0-9])(?:[0-9]{1,3}(?:[.,،٬][0-9]{3}){1,4}|[0-9]{5,9}) *$""")
    private val catalogHeadline = phrase(
        """فهرست (?:قیمت|تخفیف)|لیست (?:قیمت|تخفیف)|تا (?:اتمام|پایان) موجودی|""" +
            """شارژ مجدد موجودی|(?:موجودی|تعداد) محدود|فروش (?:روزانه|تعداد محدود)|قیمت (?:همکاری|عمده)""",
    )
    private val catalogOfferRow = Regex(
        """(?m)^ *([\p{L}\p{M}][\p{L}\p{M} ]{1,48}?) *[:：=–-]? *""" +
            """(?:$VALUE|[0-9]{1,3} *درصد(?: تخفیف)?) *[.!،]* *$""",
    )
    private val deadline = phrase(
        """(?:فقط *)?تا *(?:فردا|امشب|امروز|پایان|جمعه|[0-9]{1,2} *(?:روز|ساعت|مرداد|شهریور|مهر|ابان|اذر))|""" +
            """(?:شروع|اغاز|تمدید) شد|مدت محدود""",
    )
    private val orderAction = phrase(
        """(?:ثبت|نهایی ?سازی) سفارش|(?:برای )?(?:خرید|سفارش) *(?=[:：\n]|$)|(?:خرید|سفارش) از (?:وب ?سایت|سایت)|""" +
            """(?:دریافت|رزرو) نوبت|(?:ثبت ?نام|رزرو|سفارش) کن(?:ید)?|مشاوره رایگان|کل سایت|همه اجناس|""" +
            """(?:حضور|شرکت) در (?:جشنواره|قرعه ?کشی)|(?:خرید|سفارش) ارزان""",
    )
    private val phone = Regex(
        """(?<![0-9])(?:0(?:[0-9] *){6,9}[0-9]|(?:\+98|0098) *(?:[0-9] *){9}[0-9])(?! *[0-9])""",
    )
    private val storefront = phrase("""نشانی|تقاطع|پلاک|(?:شعبه|نمایندگی)(?: ها)?""")
    private val reply = phrase(
        """(?:اطلاعات|جزییات|مشاوره|قیمت) *[=：:⬅◀] *(?:عدد *)?[0-9]{1,5}|""" +
            """(?:ارسال|پیامک) *(?:عدد *)?[0-9]{1,5}|عدد (?:گزینه صحیح|[0-9]{1,5})$NEAR سرشماره""",
    )
    private val health = phrase(
        """ایمپلنت|دندان ?پزشکی|ارتودنسی|لمینت دندان|کامپوزیت(?: دندان)?|دندان مصنوعی|کلینیک(?: ?های)?|درمانگاه|""" +
            """سونو ?گرافی|رادیولوژی|ازمایشگاه|فیزیوتراپی|لیزر|ویزیت ان ?لاین|نمونه ?گیری|""" +
            """جراحی زیبایی|خدمات (?:درمانی|پزشکی|دندان ?پزشکی|زیبایی)|دارو(?: ?های)?|داروخانه|مکمل(?: ?های)? (?:دارویی|غذایی|ورزشی)""",
    )
    private val treatmentPitch = phrase(
        """بدون (?:درد|سود|ضامن|پیش ?پرداخت)|نوبت ?دهی سریع|(?:جواب|پاسخ) ?دهی دقیق|محیطی تمیز|""" +
            """متد جدید(?: دیجیتال)?|تعرفه ویژه|اقساط(?:ی| ویژه)|مشاوره رایگان|تحت پوشش بیمه|معاینه رایگان""",
    )
    private val lending = phrase("""وام|تسهیلات|اعتبار درمان|پرداخت اقساطی""")
    private val hardware = phrase(
        """کامپیوتر(?:ی)?|رایانه|سخت ?افزار|قطعات(?: جانبی)?|لوازم جانبی|موبایل|لپ ?تاپ|تبلت|فلش|""" +
            """اس ?اس ?دی|ssd|هارد(?: اکسترنال)?|کارت گرافیک|پردازنده|مادربرد|پرینتر|تجهیزات شبکه""",
    )
    private val hardwareTrade = phrase("""پخش(?: عمده)?|فروش(?: عمده)?|تسویه *[0-9]{1,2} *ماه(?:ه)?|قیمت همکاری|لیست قیمت|گارانتی|سرویس موبایل کارکرده""")
    private val hardwarePitch = phrase("""تسویه|[0-9]{1,2} *ماهه|قیمت کمتر|قیمت عمده|کارکرده(?: اش)?|اقساطی|ضمانت|پخش عمده""")
    private val groceries = phrase("""کالا ?برگ(?:ی)?|یارانه(?: شما)?""")
    private val groceryPitch = phrase(
        """ارزشمندتر(?:است)?|(?:شما)?در [\p{L}]{2,18}ارزشمندتر(?:است)?|اعتبار ?تشویقی|اقلام مشمول|اقلام کالابرگی|""" +
            """خرید ?اقلام|قرعه ?کشی|زیر قیمت بازار|ارزان ?خرید ?کن(?:ید)?""",
    )
    private val merchantCredit = phrase("""$VALUE به حساب [\p{L}\p{M}]{2,20}(?:[ -][\p{L}\p{M}]{2,20}){0,2}""")
    private val sportsOrFilm = phrase(
        """تماشای بازی|(?:تماشای|پخش) (?:مسابقه|فوتبال|والیبال|کشتی|فینال|فیلم)|اکران ان ?لاین|لیگ قهرمانان""",
    )
    private val program = phrase("""فینال|قهرمانی|لیگ|بازی|فیلم|ساعت *[0-9]{1,2}(?:[:.][0-9]{2})?|تماشا کن(?:ید)?|فوتبال ببین(?:ید)?""")
    private val streamOutlet = phrase("""(?:در|از) (?:روبیکا|اپلیکیشن|سوپر ?اپ|شبکه|پلتفرم)|اکران ان ?لاین|پخش (?:زنده|مسابقه)""")
    private val memberChannel = phrase("""گروه (?:پشتیبانی|شرکت ?کنندگان) دوره|کانال (?:دوره|اموزش|پشتیبانی)""")
    private val joinChannel = phrase("""(?:حتما )?عضو بش(?:ید|وید|ین)|عضو (?:شوید|کانال)|بپیوندید|برنامه(?: ?های)? جدید داریم""")
    private val donationDrive = phrase("""با (?:اهدای|کمک به)|پویش کمک به|حمایت از دانش ?اموزان|کمک(?: ?های)? مردمی""")
    private val donationAppeal = phrase("""با هر مبلغ(?:ی)?|اهدای (?:کوله|بسته اموزشی|لوازم تحریر)|کمک کن(?:ید)?""")
    private val quiz = phrase("""(?:پاسخ|جواب) به سوال|گزینه صحیح|مسابقه پیامکی""")
    private val prize = phrase("""هدیه|هدایا(?:ی)?|جایزه|جوایز|قرعه ?کشی""")
    private val voucherCode = phrase("""با کد *[:：=]?\s{0,8}[0-9]{4,8}""")
    private val purchaseFloor = phrase("""حداقل (?:سفارش|خرید)|کف (?:سفارش|خرید)""")
    private val webinarStart = phrase("""وبینار (?:هم ?اکنون |الان )?(?:شروع|اغاز) (?:شد|شده|می ?شود)""")
    private val webinarWindow = phrase(
        """تا (?:شروع|اغاز) وبینار|وبینار$NEAR(?:امروز|امشب|راس ساعت|ساعت [0-9]{1,2}|شروع می ?شود)""",
    )
    private val webinarEntry = phrase(
        """ورود به (?:وبینار|جلسه)|(?:برای|لینک) (?:شرکت|ورود)(?: در| به)? وبینار|""" +
            """از لینک زیر (?:به [^.!؟؛;\n]{1,36} بپیوندید|وارد شوید|در وبینار شرکت کنید)""",
    )
    private val confirmedWebinar = phrase(
        """(?:ثبت ?نام|رزرو) شما$NEAR(?:تایید|ثبت) شد|برای ثبت ?نام ?شدگان|لینک اختصاصی (?:شما|ورود شما)""",
    )
    private val billCredit = phrase(
        """پرداخت (?:قسطی|اعتباری|اقساطی)$NEAR بدون (?:هیچ )?کارمزد|بدون کارمزد$NEAR پرداخت (?:اعتباری|قسطی|اقساطی)""",
    )
    private val billIncentive = phrase(
        """شانس (?:دریافت|افزایش|برنده شدن|بردن)|(?:دریافت|افزایش) اعتبار تا *$VALUE|شرکت در قرعه ?کشی""",
    )
    private val billHeadline = Regex(
        """قبض (?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|ابان|اذر|دی|بهمن|اسفند) ?ماه (?:شما|تان) صادر شد""",
    )
    private val billFields = phrase(
        """مبلغ(?: قابل پرداخت| قبض| بدهی)?(?: *[:：] *$MONEY| +$VALUE)|(?:مهلت|شناسه) (?:پرداخت|قبض)|""" +
            """شماره (?:اشتراک|پرونده|کنتور)|$VALUE بدهی""",
    )

    fun isBillTeaser(message: ClassificationText, heading: String): Boolean =
        billHeadline.matches(heading) && isBillOffer(message)

    fun isWebinarPitch(message: ClassificationText): Boolean {
        if (!message.hasUnsubscribe || !message.hasLink) return false
        val text = message.marketingText
        return webinarStart.containsMatchIn(text) ||
            webinarWindow.containsMatchIn(text) && webinarEntry.containsMatchIn(text) && !confirmedWebinar.containsMatchIn(text)
    }

    fun isPurchaseVoucher(message: ClassificationText, number: MatchResult): Boolean =
        !message.hasRetrieverPrefix && !message.hasRetrieverHash &&
            isVoucherOffer(message) && voucherCode.findAll(message.lines).any { it.range.last == number.range.last }

    fun match(message: ClassificationText): ClassificationReason? {
        val text = message.marketingText
        val link = ClassificationText.LINK in text
        val footer = message.hasUnsubscribe
        val contact = link || (footer && (phone.containsMatchIn(text) || reply.containsMatchIn(text)))
        return when {
            text.length <= 160 && sale.containsMatchIn(text) && advertisedPrice.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            footer && (sale.containsMatchIn(text) || catalogHeadline.containsMatchIn(text)) &&
                catalogOfferRow.findAll(message.campaignText).take(PromotionRules.MATCH_LIMIT)
                    .map { it.groupValues[1].trim() }.distinct().take(2).count() == 2 ->
                ClassificationReason.COMMERCIAL_LISTING
            link && joinedSale.containsMatchIn(text) && joinedOrder.containsMatchIn(text) ->
                ClassificationReason.DISCOUNT
            arabicOffer.containsMatchIn(text) && arabicDiscount.containsMatchIn(text) &&
                arabicPurchase.containsMatchIn(text) -> ClassificationReason.DISCOUNT
            isBillOffer(message) -> ClassificationReason.FINANCING_OFFER
            isVoucherOffer(message) -> ClassificationReason.DISCOUNT
            isWebinarPitch(message) -> ClassificationReason.REGISTRATION_OFFER
            link && footer && memberChannel.containsMatchIn(text) && joinChannel.containsMatchIn(text) ->
                ClassificationReason.BRAND_OUTREACH
            link && streamOutlet.containsMatchIn(text) &&
                sportsOrFilm.find(text)?.let { cue -> program.findAll(text).any { !it.overlaps(cue) } } == true ->
                ClassificationReason.MEDIA_PROMOTION
            link && footer && donationDrive.containsMatchIn(text) && donationAppeal.containsMatchIn(text) ->
                ClassificationReason.BRAND_OUTREACH
            reply.containsMatchIn(text) && quiz.containsMatchIn(text) && prize.containsMatchIn(text) ->
                ClassificationReason.SWEEPSTAKES
            contact && health.containsMatchIn(text) && lending.containsMatchIn(text) && treatmentPitch.containsMatchIn(text) ->
                ClassificationReason.FINANCING_OFFER
            contact && health.containsMatchIn(text) && treatmentPitch.containsMatchIn(text) -> ClassificationReason.COMMERCIAL_LISTING
            contact && hardware.containsMatchIn(text) && hardwareTrade.find(text)?.let { trade ->
                hardwarePitch.findAll(text).any { !it.overlaps(trade) } ||
                    hardware.findAll(text).map { it.value }.distinct().take(2).count() == 2
            } == true -> ClassificationReason.COMMERCIAL_LISTING
            footer && groceries.containsMatchIn(text) && groceryPitch.containsMatchIn(text) -> ClassificationReason.COMMERCIAL_LISTING
            link && footer && merchantCredit.containsMatchIn(text) && deadline.containsMatchIn(text) ->
                ClassificationReason.PURCHASE_INCENTIVE
            contact && discount.containsMatchIn(text) && (footer || sale.containsMatchIn(text) || orderAction.containsMatchIn(text)) ->
                ClassificationReason.DISCOUNT
            (contact || (footer && storefront.containsMatchIn(text))) && sale.containsMatchIn(text) &&
                ((footer && (percentage.containsMatchIn(text) || price.containsMatchIn(text) ||
                    catalogPrices.findAll(text).take(2).count() == 2)) ||
                    (orderAction.containsMatchIn(text) && deadline.containsMatchIn(text))) -> ClassificationReason.CAMPAIGN
            else -> null
        }
    }

    private fun isBillOffer(message: ClassificationText): Boolean {
        val text = message.marketingText
        return message.hasUnsubscribe && ClassificationText.LINK in text &&
            billCredit.containsMatchIn(text) && billIncentive.containsMatchIn(text) && !billFields.containsMatchIn(text)
    }

    private fun isVoucherOffer(message: ClassificationText): Boolean {
        val text = message.marketingText
        return message.hasUnsubscribe && ClassificationText.LINK in text &&
            purchaseFloor.containsMatchIn(text) && discount.containsMatchIn(text) && voucherCode.containsMatchIn(text)
    }
}
