package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.CONTACT
import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object ListingCampaigns {
    private const val LISTED_PRICE = """(?:$VALUE|[0-9]{1,3} *درصد|[1-9][0-9]{1,7})"""
    private const val RETAIL_ITEM =
        """(?:کوله(?: پشتی)?|کیف|کفش|صندل|کتانی|کتونی|پوشاک|لباس|لوازم خانگی|کولر ?گازی|تشک|سرویس خواب|فرش|مبلمان)"""
    private const val DESTINATION =
        """(?:کیش|قشم|مشهد|شیراز|اصفهان|استانبول|انکارا|کوشاداسی|انتالیا|دبی|ارمنستان|گرجستان|ترکیه|تایلند|روسیه|باکو|مسقط)"""
    private val priceRow = Regex(
        """(?m)(?:^|[،؛]) *([\p{sc=Arabic}][\p{L}\p{M}0-9 .\-/]{1,54}?) +$LISTED_PRICE *(?=$|[،؛])""",
    )
    private val destinationRow = Regex(
        """(?m)^ *$DESTINATION(?: [\p{L}\p{M}0-9]{1,22}){0,5} +$LISTED_PRICE *$""",
    )
    private val destination = Cue(phrase(DESTINATION), 4)
    private val rate = Cue(phrase(LISTED_PRICE), 3)
    private val saleFrame = Cue(phrase(
        """حراج|اخرین فرصت(?:ه|ته|تان)?|با(?:زم|ز هم) تخفیف|قیمت (?:همکاری|عمده|تولیدی|ویژه|پارسال)|کمترین قیمت|""" +
            """(?:این|همین) قیمت(?: ?های)?[^.!؟؛;\n]{0,20}(?:تکرار ?نمی ?شود|تکرار ?نمی ?شه)|دیگه تکرار ?نمی ?شه|""" +
            """(?:فقط|تنها) *[0-9]{1,2} *روز ?وقت دار(?:ی|ید)|زنگ مدرسه|بازار ?(?:را|رو) به ?هم ریختیم|""" +
            """قبل (?:از )?(?:گرانی|گرونی)|این هفته (?=$RETAIL_ITEM)|روز(?:های)? پایانی (?:فروش|حراج)|""" +
            """فروش (?:ویژه|قسطی|عمده|کارخانه)|جشنواره (?:خرید|فروش)|تخلیه انبار|پیشفروش|فروش فوق ?العاده""",
    ), 4)
    private val saleItem = Cue(phrase(
        """$RETAIL_ITEM(?: [\p{L}\p{M}]{1,14}){0,2} *$LISTED_PRICE""",
    ), 3)
    private val compactPrice = Cue(phrase(
        """(?:فقط|تنها|شد(?:ه)?|قیمت|بگیرید|بخرید) *[:=：]? *$LISTED_PRICE|(?:[0-9]{1,3} *درصد|$VALUE) کمتر""",
    ), 3)
    private val postedTerms = Cue(phrase(
        """$VALUE|[0-9]{1,3} *درصد تخفیف|(?:ماهی|ماهانه) *$LISTED_PRICE|""" +
            """[0-9]{1,2} *قسط(?:ه)?|بدون (?:چک|ضامن|پیش ?پرداخت)|(?:هدیه|اشانتیون) (?:با|برای) خرید""",
    ), 3)
    private val retailer = Cue(phrase(
        """(?:هایپر|سوپر)(?: ?[\p{L}]{2,20})|فروشگاه [\p{L}]{2,20}|کالای (?:حراجی|تخفیف ?دار)""",
    ), 2)
    private val market = phrase(
        """(?:هایپر|سوپر)[ \p{sc=Arabic}]{2,24}|فروشگاه زنجیره ?ای|(?:لیست|فهرست) قیمت|فروش عمده""",
    )
    private val saleDays = phrase(
        """[0-9]{1,2} *(?:تا|الی|و|-) *[0-9]{1,2} *(?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|ابان|اذر|دی|بهمن|اسفند)|""" +
            """(?:[0-9]{1,2}[/.-])?[0-9]{1,2} *(?:تا|الی|–) *[0-9]{1,2}[/.-][0-9]{1,2}""",
    )
    private val offerRow = Regex(
        """(?m)^ *[\p{sc=Arabic}][\p{L}\p{M}0-9 .\-/]{1,60}? """ +
            """(?:تا )?(?:[0-9]{1,3} *درصد(?: تخفیف| ت)?|\(?[1-9] *\+ *[1-9]\)?) *$""",
    )
    private val lineWithValue = Regex(
        """(?m)^ *[\p{sc=Arabic}][^\n]{1,64} [0-9][0-9.,]{0,14} *(?:تومان|تومن|ریال|درصد)(?: تخفیف| ت)? *$""",
    )
    private val receiptFrame = phrase(
        """رسید (?:خرید|صندوق)|فاکتور (?:خرید|شماره)|شماره سفارش|ارزش افزوده|جمع کل (?:فاکتور|پرداخت)""",
    )
    private val buyQuantity = Cue(phrase(
        """(?:یکی|یک ?عدد|[1-9](?: ?عدد)?) بخرید[ ،,]{0,8}(?:دو ?تا|دو ?عدد|[2-9](?: ?عدد)?) ببر(?:ید|ین)?|""" +
            """(?:خرید|فروش) [1-9] *\+ *[1-9]""",
    ), 4)
    private val memberAccess = Cue(phrase("""ویژه اعضا(?:ی)?|اعضای باشگاه|نصب(?: کنید)? [^.!؟؛;\n]{0,30} از طریق لینک"""), 3)
    private val productLine = Regex(
        """(?m)^ *(?:شارژر|فلش(?: مموری)?|پارتی ?باکس|اسپیکر|محافظ برق|پاور ?بانک|هندزفری|تبدیل|کابل(?: شارژ)?) *$""",
    )
    private val contactItem = Cue(phrase("""شارژر|فلش|محافظ برق|پارتی ?باکس|پاور ?بانک|هندزفری|اسپیکر|کابل"""), 4)
    private val outletLocation = Cue(phrase(
        """(?:فاز|طبقه|پلاک|غرفه) *[0-9]{1,4}|(?:میدان|خیابان|بلوار|پاساژ|مجتمع تجاری|بازار) [\p{L}]{2,20}""",
    ), 3)
    private val soldCategory = Cue(phrase(
        """فروش (?:انواع )?(?:عایق|پشم سنگ|تجهیزات|قطعات|لوازم|مصالح|ابزار|پارچه|پوشاک|کالا|محصول)""",
    ), 4)
    private val supplierTerms = Cue(phrase("""قیمت (?:همکاری|عمده|تولیدی)|تحویل عمده|قیمت همکار|فروش (?:فله|کیلویی)"""), 3)
    private val tradeIn = Cue(phrase(
        """طرح تعویض|(?:تعویض|جایگزینی) نو ?با ?کهنه|نو ?به ?جای ?کهنه|تعویض (?:کالای|محصول) قدیمی""",
    ), 3)
    private val tradeInTerms = Cue(phrase("""قسطی|اقساط|بدون پیش ?پرداخت|ارسال رایگان|قیمت قبلی|کارشناسی رایگان"""), 2)

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? {
        val text = evidence.text
        if (evidence.matches(soldCategory, supplierTerms, route = CONTACT)) {
            return ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.COMMERCIAL_TERMS)
        }
        if (!message.hasUnsubscribe) return null
        if (destinationRow.findAll(text).take(2).count() == 2 &&
            evidence.matches(destination, rate, route = CONTACT)
        ) return ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.COMMERCIAL_TERMS)

        if (evidence.matches(saleFrame, saleItem, route = CONTACT) ||
            evidence.matches(saleFrame, compactPrice, RetailVocabulary.goods, CONTACT) ||
            evidence.matches(saleFrame, postedTerms, RetailVocabulary.goods, CONTACT) ||
            evidence.matches(tradeIn, tradeInTerms, RetailVocabulary.goods, CONTACT) ||
            evidence.matches(saleFrame, retailer, compactPrice, CONTACT) ||
            evidence.matches(retailer, compactPrice, RetailVocabulary.goods, CONTACT) ||
            evidence.matches(saleFrame, rate, route = CONTACT) && priceRows(text, 3) ||
            marketCatalog(evidence) ||
            productLine.findAll(text).map { it.value.trim() }.distinct().take(3).count() == 3 &&
            evidence.matches(contactItem, outletLocation, route = CONTACT)
        ) return ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.COMMERCIAL_TERMS)
        return null
    }

    private fun marketCatalog(evidence: CampaignEvidence): Boolean {
        val text = evidence.text
        val knownMarketFrame = market.containsMatchIn(text)
        val broaderSaleFrame = !knownMarketFrame && saleFrame.pattern.containsMatchIn(text) &&
            (RetailVocabulary.shop.pattern.containsMatchIn(text) || RetailVocabulary.venue.pattern.containsMatchIn(text))
        if ((!knownMarketFrame && !broaderSaleFrame) || receiptFrame.containsMatchIn(text)) return false
        val pricedRows = lineWithValue.findAll(text).map { it.value.trim() }.distinct().take(3).count()
        return pricedRows == 3 ||
            saleDays.containsMatchIn(text) && (pricedRows >= 2 || priceRows(text, 2)) ||
            offerRow.findAll(text).map { it.value.trim() }.distinct().take(3).count() == 3 ||
            evidence.matches(buyQuantity, memberAccess, route = CONTACT)
    }

    private fun priceRows(text: String, minimum: Int): Boolean =
        priceRow.findAll(text).map { it.groupValues[1].trim() }.distinct().take(minimum).count() == minimum
}
