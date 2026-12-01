package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object FinancialCampaigns {
    private const val ACCOUNT = """(?:حساب|کارت|کیف ?پول)(?: ?(?:شما|تان|ت))?"""
    private const val ASSET = """(?:طلا|نقره|سکه|رمز ?ارز|ارز دیجیتال)(?:ی)?"""
    private const val CREDIT = """(?:وام|تسهیلات|اعتبار (?:خرید|قسطی)|خرید (?:اعتباری|قسطی)|پرداخت قسطی)"""
    private const val CASH = CommercialTerms.VALUE
    private const val LINK = ClassificationText.LINK
    private val payoff = Cue(phrase(
        """کشبک|(?:برگشت|بازگشت) (?:وجه|پول|مبلغ)|(?:مبلغ|درصدی از) (?:هر |اولین )?خرید[^.!؟؛;\n]{0,28} """ +
            """(?:بر ?می ?گرد(?:ه|د)|پس داده می ?شود)|""" +
            """(?:هدیه|جایزه|پاداش) نقدی|اعتبار (?:رایگان|هدیه)|بستانکار(?: می ?شی(?:د)?| شوید)|""" +
            """(?:موجودی|اعتبار) $ACCOUNT (?:هدیه|رایگان|افزایش یافت)""",
    ), 4)
    private val wallet = Cue(phrase(
        """کیف ?پول|اعتبار خرید|موجودی $ACCOUNT|(?:هدیه|جایزه|پاداش) (?:نقدی|خرید)|پول هدیه""",
    ), 3)
    private val depositStyle = Cue(Regex(
        """(?<![\p{L}\p{N}])\+ *$CASH +(?:اعتبار +)?(?:به|برای) $ACCOUNT(?![\p{L}\p{N}])""",
    ), 4)
    private val claim = Cue(phrase(
        """فعالسازی(?: (?:و افزایش موجودی|هدیه|اعتبار|پاداش))?|افزایش موجودی|""" +
            """(?:اولین|نخستین) خرید|(?:با|به ازای) هر خرید|با هر پرداخت|""" +
            """(?:برای )?(?:دریافت|گرفتن) (?:هدیه|پاداش|جایزه|اعتبار)|(?:برداشت|واریز) (?:هدیه|پاداش) (?:کنید|کنین)|""" +
            """(?:خرید|ثبتنام|عضویت) (?:کنید|کنین)|هنوز [^.!؟؛;\n]{0,28}(?:خرید نکرد(?:ی|ید)|نخرید(?:ی|ید))""",
    ), 3)
    private val deadline = Cue(phrase(
        """فقط (?:تا|امروز|امشب|فردا)|(?:تا امشب|تا پایان امروز)|تنها تا|""" +
            """(?:اعتبار|زمان|مهلت|فرصت|موجودی) محدود|اخرین فرصت|today only|limited time""",
    ), 3)
    private val campaign = Cue(phrase(
        """کمپین|جشنواره|حراج|پیشنهاد ویژه|زنگ تخفیف|هدیه (?:اولین خرید|ثبتنام)|صرفا برای خرید""",
    ), 2)
    private val benefit = Cue(phrase(
        """$CASH|[0-9]{1,3} *درصد|(?:هدیه|اعتبار) (?:نقدی|خرید|رایگان)|کارمزد صفر""",
    ), 2)
    private val promise = Cue(phrase(
        """(?:مبلغ|وجه|پول|اعتبار|پاداش)(?: نقدی| خرید)?[^.!؟؛;\n]{0,40}(?:به کیف ?پول|به اعتبار حساب|به حساب|واریز شد)|""" +
            """اعتبار (?:برای |به )?شما (?:فراهم|اماده|مهیا|اختصاص داده) شد|""" +
            """(?:طلا|نقره|هدیه)ی? (?:شما|تان) (?:اماده|منتظر)(?: است| ست)?|اعتبار خرید(?: تا)? $CASH""",
    ), 3)
    private val qualifying = Cue(phrase(
        """(?:با|با انجام|پس از|پس از انجام|در صورت|به ازای) (?:هر |نخستین |اولین )?(?:خرید|تراکنش|پرداخت|فعالسازی)|""" +
            """(?:فقط|تنها) (?:با|پس از) (?:خرید|پرداخت|فعالسازی)|(?:نخستین|اولین) (?:خرید|تراکنش|پرداخت)|""" +
            """(?:مشروط به|به شرط) (?:خرید|ثبتنام|فعالسازی)|(?:باید|کافیه) (?:خرید|فعالسازی|شارژ) کنید|first purchase""",
    ), 3)
    private val promiseDetail = Cue(phrase(
        """هدیه|جایزه|پاداش|رایگان|کشبک|مهلت|تا امشب|(?:درخواست|فعالسازی) اعتبار|اعتبار خرید|[0-9]{1,3} *درصد|$CASH""",
    ), 2)
    private val loan = Cue(phrase(
        """$CREDIT|(?:افزایش|دریافت) اعتبار (?:برای خرید|خرید)|(?:وام|اعتبار) تا""",
    ), 3)
    private val loanAction = Cue(phrase(
        """(?:ثبت|تکمیل|ارسال) درخواست(?: (?:وام|اعتبار|تسهیلات))?|درخواست (?:در|از طریق)|""" +
            """(?:دریافت|گرفتن)(?:ش|ش رو|ش را)? (?:کنید|کنی|بگیری)|(?:وام|اعتبار)(?:ش)? (?:بگیرید|بگیرین)|""" +
            """برای دریافت|فعالسازی اعتبار|(?:خرید|مشاهده) از فروشگاه(?: ها)?ی همکار|apply now""",
    ), 3)
    private val loanTerms = Cue(phrase(
        """$CASH|(?:بدون|با) (?:پیش ?پرداخت|سفته|ضامن|وثیقه|چک)|""" +
            """فقط (?:با|تا)|در کمتر از [0-9]{1,3} (?:ساعت|روز)|""" +
            """(?:اقساط|بازپرداخت) [0-9]{1,3} ماهه|[0-9]{1,3} قسط|اعتبار (?:فوری|انلاین)""",
    ), 2)
    private val asset = Cue(phrase("""$ASSET(?: و $ASSET)?"""), 3)
    private val assetReady = Cue(phrase("""(?:طلا|نقره)ی? (?:شما|تان) (?:اماده|منتظر)(?: است| ست)?"""), 4)
    private val saveAction = Cue(phrase(
        """(?:پس ?انداز|سرمایه گذاری) (?:کنید|کنین|کن)|پس ?انداز (?:در|با) (?:طلا|نقره|سکه)|""" +
            """(?:برای|شروع) پس ?انداز|(?:مدیریت|مدیریت کردن) (?:هوشمندانه|هوشمندانه تر)|""" +
            """هرچی داری طلا کن|خرید طلا|طلایی(?:ش)? کن|طلا پس ?انداز کنید|""" +
            """پس ?انداز $ASSET(?: و $ASSET)? *(?=[:：])|""" +
            """(?:طلا|نقره) بخرید|(?:خرید|معامله)(?: (?:طلا|نقره))? *[:：]""",
    ), 3)
    private val savePitch = Cue(phrase(
        """بدون (?:پرداخت )?(?:کارمزد|کمیسیون)|کارمزد[^.!؟؛;\n]{0,32} صفر|هوشمندانه(?: تر)?|""" +
            """پس ?انداز مستمر|افزودن به دارایی|اضافه کردن[^.!؟؛;\n]{0,40} به دارایی|کم هزینه""",
    ), 2)
    private val investmentProduct = Cue(phrase(
        """صندوق (?:طلا|درامد ثابت|سهامی|سرمایه گذاری)|طلای اب ?شده|اوراق (?:بهادار|درامد ثابت)|""" +
            """سرمایه گذاری (?:در|روی|انلاین)|معامله (?:انلاین|انی) (?:طلا|نقره|رمز ?ارز)""",
    ), 3)
    private val investmentAction = Cue(phrase(
        """شروع (?:کنید|به سرمایه گذاری)|(?:سرمایه گذاری|معامله|خرید) کنید|""" +
            """برای (?:سرمایه گذاری|معامله|شروع)|(?:خرید|معامله|سرمایه گذاری) *(?=[:：]|$LINK)|""" +
            """واحد(?: ?های)? صندوق (?:بخرید|انتخاب کنید)|همین حالا بخرید|invest now""",
    ), 3)
    private val investmentTerms = Cue(phrase(
        """سود (?:روز ?شمار|ثابت|تضمینی|سالانه)|بازدهی (?:بیشتر|سالانه|بالا)|بدون (?:ریسک|کارمزد|کمیسیون)|""" +
            """کارمزد (?:صفر|کم)|با حداقل $CASH|از $CASH شروع|تضمین اصل سرمایه|نقدشوندگی (?:بالا|فوری)|""" +
            """(?:سود|بازدهی) [0-9]{1,3} *درصد|[0-9]{1,3} *درصد (?:سود|بازدهی)""",
    ), 2)
    private val marketQuote = Cue(phrase(
        """قیمت(?: (?:هر|امروز|لحظه ?ای|روز|یک|گرم|مثقال)){0,4} (?:طلای?|نقره|سکه)""" +
            """[^.!؟؛;\n]{0,48}(?:به|از) $CASH(?: (?:رسید|گذشت|عبور کرد|شد))?""",
    ), 4)
    private val quoteAction = Cue(phrase(
        """(?:خرید|معامله) (?:طلای?|نقره|سکه) (?:از|به صورت انلاین)|(?:خرید|معامله) (?:طلای?|نقره|سکه) *(?=[:：]|$LINK)|""" +
            """(?:با|روی) (?:طلای?|نقره|سکه)[^.!؟؛;\n]{0,24} سرمایه گذاری کنید|""" +
            """(?:طلای?|نقره|سکه) (?:را |رو )?(?:بخرید|معامله کنید)|دارایی(?:ت|تان|تون)? (?:را|رو) طلا کنید""",
    ), 3)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(promise, qualifying, promiseDetail) ->
            ContextualPromotions.Match(ClassificationReason.CASHBACK_OFFER, ClassificationReason.QUALIFYING_PURCHASE, explicit = true)
        evidence.matches(promise, loanAction, loanTerms, WEB) ||
            evidence.matches(depositStyle, deadline, route = WEB) ||
            evidence.matches(payoff, claim, route = WEB) ||
            evidence.matches(payoff, deadline, route = WEB) ||
            evidence.matches(wallet, claim, benefit, WEB) ||
            evidence.matches(wallet, claim, campaign, WEB) ||
            evidence.matches(wallet, deadline, campaign, WEB) ->
            ContextualPromotions.Match(ClassificationReason.CASHBACK_OFFER, ClassificationReason.LINKED_OFFER, explicit = true)
        evidence.matches(loan, loanAction, loanTerms, WEB) ->
            ContextualPromotions.Match(ClassificationReason.FINANCING_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(assetReady, saveAction, route = WEB) ||
            evidence.matches(asset, saveAction, savePitch, WEB) ||
            evidence.matches(investmentProduct, investmentAction, investmentTerms, WEB) ||
            evidence.matches(marketQuote, quoteAction, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.INVESTMENT_OFFER, ClassificationReason.LINKED_OFFER)
        else -> null
    }
}

