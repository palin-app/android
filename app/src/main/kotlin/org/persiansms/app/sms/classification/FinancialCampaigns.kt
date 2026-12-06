package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.CONTACT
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
    private val merchantCredit = Cue(Regex(
        """(?<![\p{L}\p{N}])\+ *$CASH +(?:به|برای) حساب (?:فروشگاه|خرید|اعتباری فروشگاه)(?![\p{L}\p{N}])""",
    ), 4)
    private val walletHeadline = Cue(phrase(
        """$CASH به کیف(?: ?پول)?(?: شما|تان|ت)? (?:واریز|اضافه|شارژ) شد|""" +
            """(?:اعتبار|پاداش) $CASH (?:اماده|منتظر)(?: است|ته)?""",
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
    private val balanceSource = Cue(phrase(
        """(?:موجودی|مانده) $ACCOUNT|موجودی(?:ت|تون|تان)|اعتبار (?:کیف ?پول|خرید)|کیف ?پول(?:ت|تون|تان)?""",
    ), 3)
    private val balanceGrowth = Cue(phrase(
        """(?:تا )?$CASH (?:بیشتر|اضافه|هدیه)|(?:دو|سه|چند|[2-9]) ?برابر (?:کنید|می ?شود|می ?کنیم)|""" +
            """(?:تبدیل (?:به|کنید)|(?:می ?تونه|می ?تواند) بشه) [^.!؟؛;\n]{0,20}(?:$CASH|اعتبار (?:خرید|هدیه)|""" +
            """پاداش|طلا)|(?:تبدیل کنید|کن) به (?:$CASH|اعتبار خرید)|""" +
            """(?:به|تا) (?:$CASH|اعتبار خرید) تبدیل (?:شود|بشه|می ?شود|میشه)|(?:می ?شود|میشه) تا $CASH""",
    ), 3)
    private val topUpAction = Cue(phrase(
        """(?:شارژ|واریز|فعالسازی) کنید|(?:برای|با|پس از|به ازای) (?:شارژ|واریز) (?:کیف ?پول|حساب|$CASH)|""" +
            """(?:کیف ?پول|حساب)(?:ت|تون|تان)? (?:رو|را) شارژ کنید|(?:ثبت|تکمیل) خرید|""" +
            """(?:خرید|ثبتنام) کنید|(?:برای|لینک) (?:فعالسازی|دریافت پاداش)|top up now""",
    ), 2)
    private val promise = Cue(phrase(
        """(?:مبلغ|وجه|پول|اعتبار|پاداش)(?: نقدی| خرید)?[^.!؟؛;\n]{0,40}(?:به کیف ?پول|به اعتبار حساب|به حساب|واریز شد)|""" +
            """اعتبار (?:برای |به )?شما (?:فراهم|اماده|مهیا|اختصاص داده|در نظر گرفته) شد|""" +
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
    private val offeredCredit = Cue(phrase(
        """(?:$CASH +اعتبار (?:هدیه|رایگان)|اعتبار (?:هدیه|رایگان) +$CASH)|""" +
            """(?:$CASH +)?(?:به $ACCOUNT) (?:اضافه|واریز|افزوده) می ?شود|""" +
            """$CASH (?:اعتبار|پاداش) برای شما در نظر گرفته شد""",
    ), 4)
    private val creditAction = Cue(phrase(
        """درخواست(?: خود|تان| اعتبار)? (?:را |رو )?(?:ثبت|ارسال|تکمیل) (?:کنید|کنین|کن)|""" +
            """(?:اعتبار|هدیه|پاداش) (?:را |رو )?(?:بگیرید|فعال کنید|دریافت کنید)""",
    ), 3)
    private const val FINANCED_PRODUCT =
        """(?:گوشی(?: موبایل| هوشمند)?|تلفن همراه|لپ ?تاپ|تبلت|لوازم (?:خانگی|دیجیتال)|""" +
            """فرش|پوشاک|کولر ?گازی|مبلمان|موتور ?سیکلت|خودرو|ماشین)"""
    private val financedProduct = Cue(phrase(FINANCED_PRODUCT), 3)
    private val installmentTerms = Cue(phrase(
        """خرید (?:قسطی|اعتباری)|(?:قسطی|بازپرداخت) [0-9]{1,3} *ماهه|چند ?قسطه|شرایط (?:قسطی|خرید قسطی)|""" +
            """بدون (?:نیاز به )?(?:پیش ?پرداخت|ضامن)|$CASH پیش ?پرداخت|[0-9]{1,2} قسط(?: بدون بهره)?|""" +
            """فروش (?:قسطی|اقساطی|اعتباری)|(?:به صورت|شرایط) اقساطی|به صورت قسطی|پرداخت قسطی|""" +
            """ماهیانه *$CASH|با اقساط (?:بلند ?مدت|[0-9]{1,3} *ماهه)""",
    ), 2)
    private val financedPurchase = Cue(phrase(
        """(?:قسطی )?بخر(?:ید|ین)?|(?:خرید|سفارش) (?:کنید|کنین|بدهید|بدید)|""" +
            """(?:ثبت|تکمیل) (?:سفارش|درخواست اعتبار)|(?:برای|لینک) (?:خرید|سفارش) *(?=[:：])|""" +
            """(?:برای|جهت) (?:خرید|ثبت سفارش|استعلام شرایط) (?:تماس|پیام) بگیرید|""" +
            """(?:جهت|برای) (?:اطلاعات بیشتر|مشاهده شرایط) (?:تماس بگیرید|کلیک کنید)|همین حالا سفارش دهید|""" +
            """(?:خرید|ثبت سفارش|مشاوره خرید|استعلام شرایط خرید|تماس و سفارش) *[:：] *(?=$LINK|[0-9]{8,14})""",
    ), 3)
    private val financedSalePitch = Cue(phrase(
        """(?:بهترین )?فرصت(?: (?:ویژه|مناسب|محدود|استثنایی))? (?:خرید|تهیه|ارتقا(?:ی)?|تعویض)""" +
            """(?= $FINANCED_PRODUCT)""",
    ), 3)
    private val financingEnrollment = Cue(phrase(
        """ثبتنام (?:کنید|کنین)|(?:همین حالا |اکنون )?درخواست(?: خود|تان)? (?:را )?ثبت کنید""",
    ), 3)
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
            """(?:قسطی|بازپرداخت) [0-9]{1,3} ماهه|[0-9]{1,3} قسط|اعتبار (?:فوری|انلاین)|""" +
            """بدون اعتبارسنجی|(?:قسطی|بازپرداخت) بلند ?مدت""",
    ), 2)
    private val financingPitch = Cue(phrase(
        """(?:تا|سقف) $CASH (?:وام|اعتبار خرید|قدرت خرید)|اعتبار(?: برای)? (?:خرید|خرید کالا|خرید از فروشگاه)|""" +
            """(?:خرید|تمدید) (?:بیمه|بیمه ?نامه)(?: [\p{L}]{1,14}){0,3} (?:قسطی|اعتباری)|""" +
            """(?:بیمه(?: ?نامه)?|بیمه خودرو) (?:قسطی|اعتباری)|(?:وام|تسهیلات) (?:خرید|انلاین)|""" +
            """قدرت خرید را افزایش دهید|الان بخر(?:ید)? [،,]? (?:بعدا|بعدتر) پرداخت کنید|buy now pay later""",
    ), 4)
    private val financingAction = Cue(phrase(
        """(?:اعتبار|وام|تسهیلات) (?:بگیرید|فعال کنید|بگیرید و خرید کنید)|""" +
            """(?:دریافت|فعالسازی) (?:اعتبار|وام|تسهیلات)|از فروشگاه(?: ?های)? (?:همکار|طرف قرارداد) خرید کنید|""" +
            """(?:برای|لینک) (?:درخواست|استعلام|خرید|فعالسازی)|(?:درخواست اعتبار|استعلام بیمه) *(?:[:：][ \n]{0,8})?(?=$LINK)|""" +
            """قسطی(?:ش)? کنید|(?:بیمه|بیمه ?نامه)(?:ت|تان)? (?:را|رو) (?:بخرید|قسطی کنید)""",
    ), 3)
    private val applicationInvitation = Cue(phrase(
        """درخواست(?:تان| خود| وام| تسهیلات| اعتبار)? (?:را |رو )?(?:ثبت|ارسال|تکمیل) (?:کنید|نمایید)|""" +
            """(?:ثبت|ارسال|تکمیل) (?:فرم )?درخواست (?:وام|تسهیلات|اعتبار)|""" +
            """برای (?:درخواست|دریافت) (?:وام|تسهیلات|اعتبار)[ \n،]{1,6}(?:اقدام کنید|تماس بگیرید)|apply for financing""",
    ), 3)
    private val applicationTerms = Cue(phrase(
        """بدون (?:نیاز به )?(?:ضامن|وثیقه|پیش ?پرداخت|اعتبارسنجی)|""" +
            """(?:فقط|تنها) با (?:یک برگ چک|سفته(?: الکترونیکی)?)|بازپرداخت [0-9]{1,3} *ماهه|no guarantor required""",
    ), 2)
    private val publishedFinancingTerms = Cue(phrase(
        """بدون (?:نیاز به )?(?:چک و ضامن|ضامن و وثیقه|ضامن و پیش ?پرداخت)|""" +
            """(?:(?:فقط|تنها) )?با یک برگ چک و (?:بدون ضامن|بازپرداخت [0-9]{1,3} *ماهه)|""" +
            """با بازپرداخت [0-9]{1,3} *ماهه و بدون (?:ضامن|وثیقه|پیش ?پرداخت)""",
    ), 4)
    private val asset = Cue(phrase("""$ASSET(?: و $ASSET)?"""), 3)
    private val assetReady = Cue(phrase(
        """(?:طلا|نقره)(?:ی? (?:شما|تان)|ت|تون|تان) (?:اماده|منتظر)(?: ?ست| است)?""",
    ), 4)
    private val metalBonus = Cue(phrase(
        """(?:هدیه|پاداش) (?:طلا|نقره)|(?:طلا|نقره) (?:هدیه|رایگان)|""" +
            """[0-9]{1,6} *(?:سوت|گرم) (?:طلای?|نقره)[ ،:]*(?:هدیه|جایزه|پاداش)""",
    ), 4)
    private val metalOnboarding = Cue(phrase(
        """(?:ثبتنام|احراز هویت)(?:ت|تان)? (?:کنید|تکمیل کنید)|(?:تکمیل|برای) ثبتنام|""" +
            """(?:اولین|نخستین) (?:خرید|واریز)|(?:با|به ازای|پس از) (?:ثبتنام|واریز|خرید)|""" +
            """برای شروع سرمایه گذاری|(?:دریافت|گرفتن) هدیه *(?:[:：][ \n]{0,8})?(?=$LINK)""",
    ), 3)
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
            """سرمایه گذاری (?:در|روی|انلاین)|معامله (?:انلاین|انی) (?:طلا|نقره|رمز ?ارز)|""" +
            """(?:طرح|سبد) درامد ثابت|پس ?انداز (?:با|روی) (?:طلا|نقره|ارز دیجیتال)|صندوق (?:بورسی|کالایی)""",
    ), 3)
    private val investmentAction = Cue(phrase(
        """شروع (?:کنید|به سرمایه گذاری)|(?:سرمایه گذاری|معامله|خرید) کنید|""" +
            """برای (?:سرمایه گذاری|معامله|شروع)|(?:خرید|معامله|سرمایه گذاری) *(?=[:：]|$LINK)|""" +
            """واحد(?: ?های)? صندوق (?:بخرید|انتخاب کنید)|همین حالا بخرید|""" +
            """شروع (?:معامله|خرید|پس ?انداز)|معامله کن(?:ید|ین)?|invest now""",
    ), 3)
    private val investmentTerms = Cue(phrase(
        """سود (?:روز ?شمار|ثابت|تضمینی|سالانه)|بازدهی (?:بیشتر|سالانه|بالا)|بدون (?:ریسک|کارمزد|کمیسیون)|""" +
            """کارمزد (?:صفر|کم)|با حداقل $CASH|از $CASH شروع|تضمین اصل سرمایه|نقدشوندگی (?:بالا|فوری)|""" +
            """(?:سود|بازدهی) [0-9]{1,3} *درصد|[0-9]{1,3} *درصد (?:سود|بازدهی)|""" +
            """سود (?:ماهانه|دلاری)|بدون (?:اجرت|مالیات|نیاز به سجام)|برداشت (?:فوری|بدون محدودیت)""",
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

    fun hasBalanceGrowthOffer(evidence: CampaignEvidence): Boolean =
        evidence.matches(balanceSource, topUpAction, balanceGrowth, WEB)

    private val retailCard = Cue(phrase("""کارت(?: بانکی| خرید| اعتباری| پیش ?پرداخت)?|کارت ?خوان"""), 3)
    private val cardCashback = Cue(phrase(
        """کشبک|(?:بازگشت|برگشت) (?:انی|فوری) (?:وجه|پول|مبلغ)|پول بر ?می ?گرده|""" +
            """از هر خرید(?:[^.!؟؛;\n]{0,40})? پس بگیر(?:ید)?|""" +
            """(?:مبلغ|پول)[^.!؟؛;\n]{0,32} به (?:حساب|کیف ?پول)(?:ت|تان)? برگرد(?:ه|د)""",
    ), 2)
    private val cardRequest = Cue(phrase(
        """درخواست کارت|دریافت(?= *[:：])|فعالسازی کنید|با $CASH فعال(?:ش)? کنید|""" +
            """$CASH شد|(?:خرید|درخواست|تهیه) کارت *(?=[:：]|$LINK)""",
    ), 3)
    private val walletCashback = Cue(phrase(
        """هر خرید(?:[^.!؟؛;\n]{0,30})? به (?:حساب|کیف ?پول)(?:ت|تان)? برگرد(?:ه|د)|""" +
            """[0-9]{1,3} *درصد (?:کشبک|از هر خرید)|پول بر ?می ?گرده به کیف ?پول""",
    ), 4)
    private val paymentCategory = Cue(phrase(
        """(?:قبض|قبوض|خلافی|عوارض)(?:ت|تان|تون)?|جریمه خودرو""",
    ), 2)
    private val financedPayment = Cue(phrase(
        """اعتباری(?: (?:از طریق|با) [\p{sc=Arabic}a-z0-9 ]{2,24})? پرداخت کنید|پرداخت (?:انلاین )?اعتباری""",
    ), 3)
    private val paymentReward = Cue(phrase(
        """با هر پرداخت[^.!؟؛;\n]{0,45} اعتبار بیشتر|شانس دریافت[^.!؟؛;\n]{0,45} اعتبار|""" +
            """اعتبار بیشتر (?:دریافت کنید|بگیرید)""",
    ), 3)
    private val billCreditRoute = Cue(phrase(
        """(?:پرداخت|تسویه) (?:از طریق|با) (?:اعتبار خرید|کیف ?پول اعتباری)|""" +
            """(?:قسطی|اعتباری) (?:پرداخت|تسویه) کن(?:ید|ین)?|""" +
            """(?:پرداخت|تسویه) (?:کنید|کنین|کن) و (?:اعتبار|امتیاز|پاداش)""",
    ), 3)
    private val billCreditBenefit = Cue(phrase(
        """بدون (?:کارمزد|پیش ?پرداخت)|(?:تا|با) [0-9]{1,2} *قسط بدون سود|""" +
            """(?:دریافت|امکان افزایش|شانس) اعتبار بیشتر|با هر پرداخت (?:اعتبار|امتیاز|پاداش)|تخفیف پرداخت انلاین""",
    ), 2)
    private val shopperCredit = Cue(phrase(
        """$CASH اعتبار(?: [0-9]{1,2} *قسطه)?(?: [\p{L}]{2,18}){0,3} (?:گرفتی|گرفتید)|""" +
            """(?:اعتبار|وام) (?:بدون|ویژه)(?= [\p{L}])""",
    ), 4)
    private val creditActivation = Cue(phrase(
        """فعالسازی (?:انی|فوری)|فعالسازی *(?=[:：\n]|$LINK)|""" +
            """به درگاه .{2,24} مراجعه کنید|بدون اعتبارسنجی""",
    ), 3)
    private val loanProgressPitch = Cue(phrase(
        """(?:زودتر|سریع ?تر) وام(?:ت|تان|تون)? (?:را|رو) دریافت کن(?:ی|ید)|وام(?= بگیرید)|""" +
            """به پشتوانه دارایی(?:ت|تان|تون)?|دریافت[^.!؟؛;\n]{0,18}وام""",
    ), 4)
    private val loanProgressAction = Cue(phrase(
        """اطلاعات هویت(?:ی)?(?:ت|تان|تون)? (?:را|رو) تکمیل کنید|بگیرید(?=[^.!؟؛;\n]{0,40}$LINK)|""" +
            """کارمزد (?:کمتر از|زیر|تا) [0-9]{1,3}(?:[.٫][0-9]{1,2})? *درصد|بدون اعتبارسنجی""",
    ), 3)
    private val localTerms = Cue(phrase(
        """[0-9]{1,3} *ماهه|(?:بدون|با) (?:چک|ضامن|پیش(?: ?پرداخت)?)|با ?سود ?بانکی|سند ?به ?نام""",
    ), 2)
    private val localFinancing = Cue(phrase(
        """$CASH اعتبار|فروش قسطی|(?:بدون چک )?قسطی|قسطی بگیرید|بخرید""",
    ), 2)
    private val retailInsurance = Cue(phrase(
        """بیمه(?: ?نامه)? (?:سرقت|(?:شخص )?ثالث|بدنه|گوشی|موبایل|خودرو|ماشین)|""" +
            """بیمه(?= [^.!؟؛;\n]{0,56} (?:ماشین|خودرو)(?:ت|تان|تون)?)|""" +
            """(?:گوشی|موبایل)(?:ت|تان)? (?:را|رو) بیمه کنید|""" +
            """از روی (?:قبض|شارژ) (?:بیمه|پرداخت)|پرداخت بیمه""",
    ), 3)
    private val insurancePitch = Cue(phrase(
        """به مدت محدود|فرصت محدود|قسطی|قسطه|ماهی(?:انه)? $CASH|پرداخت در [0-9]{1,3} *قسط|روی قبض یا شارژ|""" +
            """بدون (?:سود|بهره|پیش ?پرداخت)|تخفیف (?:تمدید|بیمه)""",
    ), 2)
    private val insuranceAction = Cue(phrase(
        """ارسال عدد *[0-9]{1,3} به (?:سرشماره *)?[0-9]{3,8}|تمدید کنید|(?:خرید|فعالسازی) بیمه""",
    ), 2)
    private val vehiclePolicy = Cue(phrase(
        """بیمه(?: ?نامه)?(?: (?:شخص )?ثالث| بدنه| خودرو| ماشین)|(?:ماشین|خودرو)(?:ت|تان|تون)? (?:رو|را)(?= [^\n.!؟]{0,36} تمدید کنید)""",
    ), 3)
    private val insuranceRenewal = Cue(phrase("""تمدید کنید|(?:برای|لینک) تمدید|(?:خرید|تمدید) بیمه *(?=[:：]|$LINK)"""), 2)
    private val insuranceIncentive = Cue(phrase(
        """بدون (?:سود|بهره|پیش ?پرداخت)|قسطی|با تخفیف|فرصت محدود(?: برای تمدید)?|شرایط ویژه(?: تمدید)?""",
    ), 2)
    private val insuranceDiscount = Cue(phrase(
        """(?:تخفیف|هدیه) (?:ویژه|اختصاصی)|[0-9]{1,3} *درصد تخفیف|$CASH تخفیف|کد تخفیف""",
    ), 2)
    private val insuranceLead = Cue(phrase(
        """(?:برای|لینک) (?:خرید|تمدید|استعلام قیمت)|(?:خرید|تمدید) کنید|دریافت (?:مشاوره|استعلام) رایگان|""" +
            """(?:امکان|قابلیت) (?:خرید|تمدید) انلاین|(?:استعلام|خرید) *(?=[:：]|$LINK)""",
    ), 2)
    private val loyaltyGift = Cue(phrase(
        """به پاس (?:همراهی|وفاداری)|(?:هدیه|پاداش) (?:همراهی|وفاداری|باشگاه مشتری)|به عنوان هدیه""",
    ), 3)
    private val walletPurchaseCredit = Cue(phrase(
        """اعتبار خرید[^.!؟؛;\n]{0,36} (?:به|در) کیف ?پول|کیف ?پول[^.!؟؛;\n]{0,36} اعتبار خرید""",
    ), 2)
    private val redemptionWindow = Cue(phrase(
        """(?:فقط|تنها) (?:تا )?[0-9]{1,2} *(?:روز|ساعت)|مهلت استفاده *[:：]? *[0-9]{1,2} *(?:روز|ساعت)""",
    ), 2)
    private val merchantExpiry = Cue(phrase(
        """[0-9]{1,3} *روز (?:تا|به) (?:اتمام|انقضا(?:ی)?|پایان) اعتبار|اعتبار (?:خرید|هدیه) [^.!؟؛;\n]{0,40} منقضی""",
    ), 4)
    private val expiryRedemption = Cue(phrase(
        """سفارش انلاین|تلفن سفارش|برای سفارش|خرید کنید|کد تخفیف|(?:ثبت|تکمیل) خرید(?: بعدی)?""",
    ), 3)
    private val metalRebate = Cue(phrase(
        """(?:هزینه(?: ?اش|ش)?|مبلغ (?:خرید|پرداخت)|[0-9]{1,3} درصد)[^.!؟؛;\n]{0,45} (?:طلا|نقره) بگیرید|""" +
            """کشبک (?:به صورت |در قالب )?(?:طلا|نقره)|اعتبار (?:برای |ویژه )?خرید (?:طلا|نقره)""",
    ), 4)
    private val purchaseForRebate = Cue(phrase("""بخرید|با هر خرید|با خرید(?: انلاین)?|(?:پرداخت|سفارش) کنید"""), 3)
    private val automaticPayment = Cue(phrase("""فعالسازی پرداخت خودکار|با پرداخت خودکار|پرداخت خودکار(?: را| رو)? فعال کنید"""), 3)
    private val paymentAdvantage = Cue(phrase(
        """نگران پرداخت|همیشه به ?موقع|از کیف ?پول|هرگز فراموش نمی ?کنید|پرداخت سریع و به ?موقع|""" +
            """(?:فرصت|مهلت) بخشودگی جرایم دیرکرد""",
    ), 2)
    private val metalInstallments = Cue(phrase(
        """(?:خرید|تهیه)(?: [\p{sc=Arabic}]{2,14}){0,3} (?:قسطی|اعتباری|(?:[0-9]{1,2}|دو|سه|چهار|پنج|شش) *قسطه) $ASSET|""" +
            """(?:طلا|نقره) (?:با|در) [0-9]{1,2} *قسط|(?:طلا|نقره) (?:قسطی|اعتباری) (?:بخرید|بگیرید)""",
    ), 4)
    private val purchaseAvailability = Cue(phrase(
        """امکان(?= خرید)|از این پس|فعالسازی (?:خرید|پرداخت)|به صورت انلاین|(?:فعال|ارایه|راه اندازی) شد|""" +
            """ثبت درخواست|برای خرید|برای دریافت|بدون (?:نیاز به )?(?:چک|ضامن|پیش ?پرداخت)""",
    ), 3)
    private val pledgedLoan = Cue(phrase(
        """به دارندگان (?:طلا|نقره|دارایی)|با ضمانت (?:طلا|نقره)|به پشتوانه (?:طلا|نقره|دارایی)|با وثیقه (?:طلا|سکه)""",
    ), 4)
    private val quickLoanPitch = Cue(phrase("""پرداخت (?:فوری|انی) (?:وام|تسهیلات)|وام (?:فوری|انی)|دریافت وام انلاین"""), 3)
    private val lendingLaunch = Cue(phrase(
        """وام(?: ?دهی)?[^.!؟؛;\n]{0,40} (?:اغاز|شروع) شد|(?:امکان|شروع|اغاز) (?:ثبت درخواست|دریافت) وام|""" +
            """دریافت (?:یک ?روزه|فوری) (?:اعتبار|وام)""",
    ), 3)
    private val statedLoan = Cue(phrase("""وام $CASH|$CASH وام|تا $CASH اعتبار"""), 2)
    private val lendingOnline = Cue(phrase(
        """با چک یا سفته|کاملا انلاین|اعتبارسنجی (?:برای|جهت) تعیین (?:نوع )?ضمانت|بدون نیاز به مراجعه""",
    ), 2)
    private val vehicleEnrollment = Cue(phrase(
        """(?:برای|جهت) خرید (?:خودروی?|ماشین)|طرح (?:فروش|خرید|عرضه) (?:خودروی?|ماشین)|""" +
            """ثبت ?نام (?:در طرح |در )?(?:خرید |فروش )?(?:خودروی?|ماشین)|سامانه یکپارچه (?:فروش|عرضه) خودرو""",
    ), 3)
    private val proxyAccountInvitation = Cue(phrase(
        """وکالتی (?:کن(?:ید|ین|ند)|نمای(?:ید|ند)|فرمایید)|""" +
            """(?:برای|جهت|امکان) وکالتی ?(?:کردن|نمودن) (?:حساب|سپرده)|""" +
            """(?:افتتاح|ایجاد) حساب وکالتی|ثبت درخواست وکالتی ?کردن (?:حساب|سپرده)""",
    ), 4)
    private val recordedProxyAccount = phrase(
        """(?:حساب|سپرده)(?: [\p{L}]{1,16}){0,4} وکالتی (?:شد(?:ه است)?|گردید)|""" +
            """حساب وکالتی(?: شما|تان)? (?:با موفقیت )?(?:ثبت|فعال|تایید) (?:شد|گردید)|""" +
            """(?:مسدودی|رفع مسدودی) (?:وجه|مبلغ) (?:انجام|ثبت|تایید) شد|وجه [^.!؟؛;\n]{0,28} مسدود شد""",
    )
    private val paymentFeature = Cue(phrase(
        """(?:ثبت|مدیریت|افزودن) کارت(?: بانکی)?|درگاه(?: ?های)? (?:پرداخت|بانکی)|""" +
            """پرداخت (?:درون ?برنامه ?ای|با اپلیکیشن)|رمزساز (?:بانکی|دیجیتال)""",
    ), 3)
    private val paymentFeatureBenefit = Cue(phrase(
        """بدون(?: نیاز به)?(?: وارد ?کردن)? رمز (?:پویا|دوم(?: پویا)?)|""" +
            """دسترسی (?:اسان|سریع|امن) به (?:اپ(?:لیکیشن)?|بانک|درگاه)|پرداخت با یک کلیک""",
    ), 2)
    private val paymentFeatureActivation = Cue(phrase(
        """(?:برای|جهت) (?:نصب|دانلود|فعالسازی)|(?:نصب|دانلود) (?:اپ(?:لیکیشن)?|برنامه)|""" +
            """(?:نصب|دانلود|فعالسازی) *(?:[:：][ \n]{0,8})?(?=[ \n]{0,8}$LINK)""",
    ), 2)

    fun hasExpiringPurchaseCredit(message: ClassificationText, evidence: CampaignEvidence): Boolean =
        message.hasLink && message.hasUnsubscribe && !message.hasBankingReference &&
            evidence.matches(walletPurchaseCredit, loyaltyGift, redemptionWindow, WEB)

    fun hasPaymentFeatureOffer(evidence: CampaignEvidence): Boolean =
        evidence.matches(paymentFeature, paymentFeatureBenefit, paymentFeatureActivation, WEB)

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        message.hasPaymentFeatureOffer ->
            ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        evidence.matches(retailCard, cardCashback, cardRequest, WEB) ||
            evidence.matches(walletCashback, cardRequest, route = WEB) && message.hasUnsubscribe ||
            evidence.matches(paymentCategory, financedPayment, paymentReward, WEB) ||
            evidence.matches(metalRebate, purchaseForRebate, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.CASHBACK_OFFER, ClassificationReason.QUALIFYING_PURCHASE)
        evidence.matches(paymentCategory, automaticPayment, paymentAdvantage, WEB) ||
            evidence.matches(paymentCategory, financedPayment, paymentAdvantage, WEB) ||
            evidence.matches(paymentCategory, billCreditRoute, billCreditBenefit, WEB) ||
            evidence.matches(vehiclePolicy, insuranceRenewal, insuranceIncentive, WEB) ||
            evidence.matches(retailInsurance, insuranceLead, insuranceDiscount, WEB) ||
            evidence.matches(metalInstallments, purchaseAvailability, route = WEB) ||
            evidence.matches(lendingLaunch, statedLoan, lendingOnline, WEB) ||
            message.hasUnsubscribe && evidence.matches(pledgedLoan, quickLoanPitch, route = CONTACT) ->
            ContextualPromotions.Match(ClassificationReason.FINANCING_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(shopperCredit, creditActivation, route = WEB) ||
            evidence.matches(loanProgressPitch, loanProgressAction, route = WEB) ||
            evidence.matches(retailInsurance, insuranceAction, insurancePitch, WEB) ||
            message.hasUnsubscribe && (
                evidence.matches(financedProduct, localFinancing, localTerms) ||
                    evidence.matches(retailInsurance, insuranceAction, insurancePitch) ||
                    evidence.matches(financedProduct, financedPurchase, localTerms, CONTACT)
                ) ->
            ContextualPromotions.Match(ClassificationReason.FINANCING_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(vehicleEnrollment, proxyAccountInvitation, route = WEB) &&
            !recordedProxyAccount.containsMatchIn(evidence.text) ->
            ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(promise, qualifying, promiseDetail) ||
            evidence.matches(walletHeadline, qualifying, promiseDetail) ||
            evidence.matches(offeredCredit, creditAction) ||
            evidence.matches(offeredCredit, financedPurchase, qualifying) ->
            ContextualPromotions.Match(ClassificationReason.CASHBACK_OFFER, ClassificationReason.QUALIFYING_PURCHASE, explicit = true)
        message.hasExpiringPurchaseCredit || evidence.matches(merchantCredit, deadline) ||
            message.hasUnsubscribe && evidence.matches(merchantExpiry, expiryRedemption, route = CONTACT) ->
            ContextualPromotions.Match(ClassificationReason.PURCHASE_INCENTIVE, ClassificationReason.LIMITED_TIME)
        message.hasBalanceGrowthOffer ->
            ContextualPromotions.Match(ClassificationReason.CONDITIONAL_REWARD, ClassificationReason.QUALIFYING_PURCHASE)
        evidence.matches(promise, loanAction, loanTerms, WEB) ||
            evidence.matches(depositStyle, deadline, route = WEB) ||
            evidence.matches(payoff, claim, route = WEB) ||
            evidence.matches(payoff, deadline, route = WEB) ||
            evidence.matches(wallet, claim, benefit, WEB) ||
            evidence.matches(wallet, claim, campaign, WEB) ||
            evidence.matches(wallet, deadline, campaign, WEB) ->
            ContextualPromotions.Match(ClassificationReason.CASHBACK_OFFER, ClassificationReason.LINKED_OFFER, explicit = true)
        evidence.matches(loan, loanAction, loanTerms, WEB) ||
            evidence.matches(financingPitch, financingAction, route = WEB) ||
            evidence.matches(loan, applicationInvitation, applicationTerms) ||
            evidence.matches(loan, financingEnrollment, applicationTerms) ||
            evidence.matches(loan, financedPurchase, applicationTerms) ||
            evidence.matches(financedProduct, financedPurchase, installmentTerms) ||
            evidence.matches(installmentTerms, financedSalePitch, financedProduct, WEB) ||
            evidence.matches(loan, publishedFinancingTerms, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.FINANCING_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(metalBonus, metalOnboarding, route = WEB) ||
            evidence.matches(assetReady, metalOnboarding, benefit, WEB) ||
            evidence.matches(assetReady, saveAction, route = WEB) ||
            evidence.matches(asset, saveAction, savePitch, WEB) ||
            evidence.matches(investmentProduct, investmentAction, investmentTerms, WEB) ||
            evidence.matches(marketQuote, quoteAction, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.INVESTMENT_OFFER, ClassificationReason.LINKED_OFFER)
        else -> null
    }
}

