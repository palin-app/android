package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object TradingOutreach {
    private const val LINK = ClassificationText.LINK
    private const val GAP = """[^.!؟؛;\n]{0,48}"""
    private const val TOKEN = """(?:توکن|کوین|رمز ?ارز|ارز دیجیتال|تتر|بیت ?کوین|bitcoin|usdt|[a-z][a-z0-9]{1,9})"""
    private const val DESTINATION = """(?:حساب|کیف ?پول)(?: کاربری)?(?: شما|تان|ت)?"""
    private const val COMPLETED = """(?:واریز|اضافه|افزوده|شارژ) +(?:شد(?:ه است)?|گردید)"""
    private val creditedToken = Cue(phrase(
        """[0-9]{1,16} *(?:(?:هزار|میلیون|میلیارد) +)?$TOKEN$GAP به $DESTINATION$GAP $COMPLETED|""" +
            """[0-9]{1,16} *(?:میلیون|میلیارد) +(?!تومان |ریال )\p{sc=Arabic}{2,16}(?: \p{sc=Arabic}{2,16}){0,2}""" +
            """ +به $DESTINATION +$COMPLETED""",
    ), 4)
    private val creditedMoney = Cue(phrase(
        """[0-9]{1,12} *(?:(?:هزار|میلیون|میلیارد) +)?(?:تومان|ریال) +به $DESTINATION +$COMPLETED""",
    ), 4)
    private val qualify = Cue(phrase(
        """(?:با|پس از|به شرط|با انجام|به ازای|برای) (?:انجام )?(?:اولین|نخستین) (?:معامله|ترید|خرید)|""" +
            """(?:هر|به ازای هر|بابت هر|با هر) (?:دعوت|معرفی)(?: موفق| دوست)?|""" +
            """(?:با|با هر|پس از|به ازای) (?:دعوت|معرفی)(?: از)? دوست(?:ان|انت)?|دعوت (?:از )?دوستان معامله ?گر|""" +
            """(?:دوستان معامله ?گر|دوست(?:ان)?(?:ت|تان|تون)?) (?:خود |خودت )?(?:را|رو) دعوت (?:کنید|کن)""",
    ), 3)
    private val freeAsset = Cue(phrase("""(?:رمز ?ارز|ارز دیجیتال|تتر|بیت ?کوین|توکن) رایگان"""), 3)
    private val tradeReferral = Cue(phrase(
        """دوستان معامله ?گر|دعوت از (?:معامله ?گران|تریدرها)|(?:معرفی|دعوت) به صرافی|""" +
            """صرافی (?:ارز ?دیجیتال|رمز ?ارز)""",
    ), 3)
    private val payout = Cue(phrase(
        """هدیه(?: شما|تان| برای شما)? فعال (?:می ?شود|می ?گردد|خواهد شد)|""" +
            """(?:هدیه|پاداش) (?:بگیرید|دریافت کنید|دارد)|به (?:پاداش|هدیه) تبدیل (?:می ?شود|خواهد شد)|""" +
            """(?:برای شرکت|شرکت در)(?: لیگ)? [«"]?سود دو نفره|شروع دعوت|برنده (?:هدیه|پاداش)""",
    ), 2)
    private val finance = Cue(phrase(
        """معامله(?: گران| گر| ای| های)?|حساب معاملاتی|بروکر|فارکس|صرافی(?: های)?|ترید|اسپرد|""" +
            """لوریج|تتر|اهرم|forex|broker|trading|لات معاملاتی""",
    ), 3)
    private val bonus = Cue(phrase(
        """(?:بونوس|بونس|پاداش) (?:قابل ضرر|معاملاتی|واریز|ثبتنام)|(?:دریافت|فعالسازی) (?:بونوس|بونس)|""" +
            """[0-9]{1,6} *(?:دلار|درصد) (?:بونوس|بونس|bonus)|(?:بونوس|بونس|bonus) [0-9]{1,6}|اعتبار معاملاتی|دلار ارزان""",
    ), 4)
    private val bonusTerms = Cue(phrase(
        """(?:فقط|تنها) تا|فرصت (?:محدود|برای استفاده)|تا [0-9]{1,2} روز|[0-9]{1,2} روز فرصت|""" +
            """بدون کارمزد|ویژه (?:کاربران|معامله گران)|با هر (?:واریز|معامله)|سالگرد|جشنواره""",
    ), 3)
    private val method = Cue(phrase(
        """(?:واریز و برداشت|شارژ حساب) ریالی|(?:امکان|روش|راه) (?:جدید )?(?:واریز مستقیم|پرداخت ریالی)|""" +
            """(?:واریز|برداشت) ریالی از طریق|شارژ کیف پول از طریق|واریز مستقیم|بازگشت کامل معاملات|رتبه (?:یک|اول) حجم معاملات""",
    ), 4)
    private val acquire = Cue(phrase(
        """اطلاعات بیشتر|راهنمای (?:واریز|شارژ|معامله)|بیشتر بدانید|(?:شروع|اغاز) (?:معامله|ترید)|""" +
            """مشاهده (?:راهنما|جزییات)|ثبتنام|معامله کنید|دریافت (?:بونوس|بونس|اعتبار)|[0-9]{1,2} روز فرصت|""" +
            """(?:کیف پول|حساب معاملاتی)[^.!؟؛;\n]{0,38} شارژ کنید""",
    ), 3)
    private val depositPitch = Cue(phrase(
        """به راحتی|در کمتر از (?:چند|[0-9]{1,2}) دقیقه|از طریق (?:صرافی همکار|حساب بانکی)|بدون کارمزد""",
    ), 2)
    private val marketReturn = Cue(phrase("""بازگشت کامل معاملات|بازگشایی کامل بازار معاملات"""), 4)
    private val marketRank = Cue(phrase("""رتبه (?:یک|اول) (?:حجم معاملات|بازار رمزارز)|بیشترین حجم معاملات"""), 3)
    private val projectTerms = Cue(phrase(
        """پیش ?بینی(?: [0-9]{1,3} درصد)? سود|پرداخت سود هر (?:[0-9]{1,2}|سه|شش|چند) ماه|""" +
            """گزارش (?:ارزیابی و )?اعتبارسنجی (?:پروژه|طرح)""",
    ), 3)
    private val projectParticipation = Cue(phrase(
        """(?:با|برای|جهت) مشارکت در (?:این )?(?:طرح|پروژه)|(?:اغاز|شروع) سرمایه گذاری در (?:پروژه|طرح)|""" +
            """برای سرمایه گذاری اقدام کنید""",
    ), 3)
    private val investment = Cue(phrase(
        """صندوق(?: های)? (?:سرمایه گذاری|درامد ثابت|طلا)|(?:سکو(?:ی|های)?|پروژه|فرصت|اپلیکیشن) (?:جدید )?سرمایه گذاری|""" +
            """تامین مالی جمعی|(?:نماد|مستندات|گزارش اعتبارسنجی) (?:پروژه|طرح)|عرضه طرح|مشارکت در (?:این )?(?:طرح|پروژه)|""" +
            """فرصت(?: های)? (?:جدید )?سرمایه گذاری|طرح درامد ثابت|پروژه[^.!؟؛;\n]{0,42} (?:بر |به )?روی سکو""",
    ), 4)
    private val yield = Cue(phrase(
        """(?:سود|بازدهی) (?:موثر ?سالیانه|موثر ?سالانه|روزشمار|روز شمار|سالانه|سالیانه|""" +
            """[0-9]{1,3}(?:[.٫/,][0-9]{1,2})? درصد(?: ?(?:موثر ?سالیانه|موثر ?سالانه|روز ?شمار))?)|""" +
            """پیش ?بینی سود|تقسیم سود دوره ?ای|پرداخت سود هر (?:[0-9]{1,2}|سه|شش|چند) ماه""",
    ), 3)
    private val invite = Cue(phrase(
        """(?:برای|جهت) (?:سرمایه گذاری|مشارکت|مشاهده)|سرمایه گذاری (?:کنید|اغاز شد|شروع شد)|مشارکت کنید|""" +
            """دانلود(?: اپلیکیشن)?|دریافت پیامک[»" ]{0,5} را فعال کنید|(?:مشاهده|مطالعه|دریافت) (?:جزییات|مستندات|طرح|گزارش)|""" +
            """(?:طرح|پروژه)(?: جدید)? روی سکو قرار گرفت|مستندات (?:این )?طرح|از فرصت(?: های)? (?:جدید )?سرمایه گذاری""",
    ), 3)
    private val invitationContext = Cue(phrase(
        """(?:اپلیکیشن|سکو|صندوق) [«"]?[\p{L}]{2,20}|تا تکمیل ظرفیت|شروع سرمایه گذاری|ثبتنام سرمایه گذاری|""" +
            """پروژه جدید|مبلغ هدف|ظرفیت سرمایه گذاری""",
    ), 2)
    private val autoInvestment = Cue(phrase(
        """سرمایه گذاری (?:خودکار|اتوماتیک)|خرید (?:خودکار|دوره ?ای) صندوق|""" +
            """(?:سود|موجودی) (?:به صورت )?(?:خودکار|ماهانه) (?:سرمایه گذاری|وارد صندوق)""",
    ), 3)
    private val investmentSignup = Cue(phrase(
        """(?:برای|لینک) (?:فعالسازی|مشاوره|ورود به صندوق)|فعالسازی *(?=[:：]|${ClassificationText.LINK})|""" +
            """مشاوره رایگان|طرح را فعال کنید|(?:ثبتنام|شروع) سرمایه گذاری""",
    ), 3)
    private val fundBenefit = Cue(phrase(
        """(?:اولین|جدیدترین) صندوق|بدون ریسک|ریسک پایین|بازدهی (?:مورد انتظار|دوره ?ای)|""" +
            """(?:سود|بازدهی) [0-9]{1,3}(?:[.٫][0-9]{1,2})? درصد|نقدشوندگی (?:بالا|فوری)""",
    ), 3)
    private val completedCredit = phrase(
        """(?:به $DESTINATION$GAP $COMPLETED)|(?:$COMPLETED به $DESTINATION)""",
    )
    private val linkedPayout = phrase(
        """(?:این (?:مبلغ|اعتبار|هدیه|پاداش)|هدیه (?:شما|تان))[^.!؟؛;\n]{0,50} """ +
            """(?:فعال|قابل برداشت|قابل استفاده|ازاد) (?:می ?شود|خواهد شد)""",
    )
    private val transferInvitation = Cue(phrase(
        """با انتقال (?:مبلغی از |بخشی از )?(?:مانده|موجودی) حساب (?:بانکی|روزمره)""",
    ), 4)
    private val sweepstakes = Cue(phrase("""کد شانس|شانس (?:شما|خود را) برای برنده شدن|در قرعهکشی شرکت"""), 3)
    private val transferReward = Cue(phrase(
        """(?:جایزه|هدیه) نقدی|(?:سکه|امتیاز)(?: های)? بیشتری (?:بگیرید|جمع کنید)|(?:چند|[0-9]{1,7}) نفر برنده""",
    ), 2)

    fun hasConditionalCredit(evidence: CampaignEvidence): Boolean =
        evidence.matches(creditedToken, qualify, payout, WEB) ||
            evidence.matches(creditedMoney, tradeReferral, payout, WEB)

    fun isTokenCredit(value: String): Boolean = completedCredit.containsMatchIn(value)

    fun isClaimedCredit(text: String, clause: String): Boolean {
        val normalized = CampaignText.normalize(PromotionLanguage.normalize(clause))
        val claim = creditedToken.pattern.find(normalized) ?: creditedMoney.pattern.find(normalized) ?: return false
        if (qualify.pattern.containsMatchIn(normalized) && payout.pattern.containsMatchIn(normalized)) return true
        val claimAt = text.indexOf(claim.value)
        if (claimAt < 0) return false
        val following = text.drop(claimAt + claim.value.length).take(120)
        return linkedPayout.containsMatchIn(following) && qualify.pattern.containsMatchIn(following)
    }

    fun hasBalanceTransferReward(evidence: CampaignEvidence): Boolean =
        evidence.matches(transferInvitation, sweepstakes, transferReward, WEB)

    private val offeredAsset = Cue(phrase(
        """تتر(?:ت|تان|هات)?|استیبل ?کوین|رمز ?ارز|ارز دیجیتال|طلا(?:ت|ی)?|نقره|دارایی دیجیتال""",
    ), 3)
    private val yieldPitch = Cue(phrase(
        """(?:سالانه|سالیانه) [0-9]{1,3}(?:[.٫][0-9]{1,2})? *درصد سود|""" +
            """سود [0-9]{1,3}(?:[.٫][0-9]{1,2})? *درصد (?:سالانه|سالیانه|دلاری)|سود سالانه|سود دلاری""",
    ), 2)
    private val assetAction = Cue(phrase(
        """بگیرید|را (?:معامله|تبدیل|پس ?انداز) کنید|رو [\p{L}]{2,20} کنید|""" +
            """برای سرمایه گذاری|شروع رایگان|ویژه نصب|نصب(?: کنید)? *(?=[:：]|$LINK)|کارت هدیه *[:：]""",
    ), 2)
    private val assetPurchase = Cue(phrase(
        """خرید و فروش(?: [0-9]{1,2} *ساعته)?|(?:معامله|خرید) (?:انلاین|بدون کارمزد)|""" +
            """کی بخری[،, ]{1,5}کی بفروشی|(?:تهیه|ساخت) کارت هدیه""",
    ), 2)
    private val investmentBasket = Cue(phrase(
        """(?:بورس|سهام) ?باکس|باکس (?:بورس|سهام)|سبد (?:بورسی|سهام)|صندوق سهام""",
    ), 4)
    private val basketBenefits = Cue(phrase(
        """معامله *[:：]? *بدون پیش ?نیاز|برداشت سود و سرمایه|بی ?نیاز از (?:بررسی|انتخاب) (?:و انتخاب )?سهام|""" +
            """معامله[^.!؟؛;\n]{0,24} با چند کلیک""",
    ), 3)
    private val assetListing = Cue(phrase(
        """لیست شدن|عرضه (?:توکن|رمز ?ارز|ارز دیجیتال)|صرافی(?: های)? بزرگ|ارز پرطرفدار""",
    ), 3)
    private val listedAction = Cue(phrase(
        """معامله (?:ارز|رمز ?ارز|توکن)(?: ?های)? جدید|معامله ارز(?= *[:：])|ادامه به بازار معاملات""",
    ), 4)
    private val metalGift = Cue(phrase("""کارت هدیه(?: دیجیتال)? (?:طلا|نقره)"""), 4)
    private val giftCardRequest = Cue(phrase("""ساخت کارت هدیه(?= *[:：]|[ \n]{1,6}$LINK)|هدیه[^.!؟؛;\n]{0,28}طلایی کنید"""), 3)
    private val quotedPurchase = Cue(phrase(
        """خرید(?: و فروش)?(?: (?:اسان|انلاین|امن|مطمین|و امن|بدون کارمزد)){0,4} (?:طلا|نقره|سکه|رمز ?ارز)|""" +
            """سرمایه گذاری (?:در|با|روی)|(?:خرید|ورود به) صندوق""",
    ), 3)
    private val marketPerks = Cue(phrase(
        """بدون (?:اجرت(?: و مالیات)?|مالیات|محدودیت برداشت|کارمزد معامله)|نقدشوندگی بالا|واریز و برداشت انلاین""",
    ), 2)
    private val quotedReturn = Cue(phrase(
        """بازدهی [^.!؟؛;\n]{0,26}[0-9]{1,3} *درصد|(?:میلیون|هزار) (?:تومان |ریال )?سود|""" +
            """سود [0-9]{1,3} *درصد|امکان ?پذیر شد|در دسترس قرار گرفت""",
    ), 2)
    private val missedOpportunity = Cue(phrase(
        """اگر (?:ان|اون|همون) روز[^.!؟؛;\n]{0,42} خریده بودی(?:د)?|""" +
            """اگر [^.!؟؛;\n]{0,24} (?:خریده بودید|سرمایه گذاری کرده بودید)|فرصت دیگه|فرصت دوباره""",
    ), 3)
    private val tradingReturn = Cue(phrase(
        """شروع (?:معامله|سرمایه گذاری)|دوباره شروع کنید|برای شروع معامله|بازگشت به معاملات""",
    ), 4)
    private val metalTradeCall = Cue(phrase("""(?:طلا|نقره) (?:بخرید|معامله کنید)|شروع کنید|رایگان امتحان کنید"""), 2)
    private val tradeProduct = Cue(phrase(
        """معامله (?:پر ?سود )?(?:ارز دیجیتال|رمز ?ارز|طلا|نقره)|معامله پر ?سود|""" +
            """(?:صندوق|سبد) (?:درامد ثابت|طلا|سهامی|سرمایه گذاری)|(?:بورس|طلا|سهام) ?باکس""",
    ), 4)
    private val investNow = Cue(phrase(
        """وارد شوید و[^.!؟؛;\n]{0,32} معامله کنید|اکنون وارد شوید|معامله کنید|خرید کنید|""" +
            """(?:برای|لینک) سرمایه گذاری|شروع سرمایه گذاری|فرصت (?:خرید|سرمایه گذاری)|فعال ?سازی""",
    ), 3)
    private val marketAccess = Cue(phrase(
        """نقدشوندگی (?:[0-9]{1,2} *ساعته|انلاین|فوری)|بدون نیاز به (?:سجام|کد بورسی)|""" +
            """(?:سود|بازدهی) (?:روز ?شمار|ماهانه|سالانه)|بدون (?:کارمزد|مالیات)|قابلیت خرید و فروش""",
    ), 3)
    private val marketBulletin = Cue(phrase(
        """(?:تحلیل|گزارش|چشم ?انداز) (?:بازار(?: سرمایه)?|بورس|طلا|رمز ?ارز)|خبرنامه (?:بورس|بازار سرمایه)""",
    ), 3)
    private val bulletinFrame = Cue(phrase(
        """(?:پیام|خبر|اطلاعیه) فوری|(?:گزارش|نسخه) (?:روزانه|هفتگی) منتشر شد|(?:جدید|تازه) برای شما ارسال شد""",
    ), 2)
    private val bulletinAccess = Cue(phrase(
        """(?:مشاهده|مطالعه|خواندن) *(?:[:：][ \n]{0,8})?(?=[ \n]{0,8}$LINK)|""" +
            """(?:برای|لینک) (?:مشاهده|مطالعه)(?: (?:تحلیل|گزارش))? *(?=[:：]|$LINK)""",
    ), 2)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(marketBulletin, bulletinFrame, bulletinAccess, WEB) ->
            ContextualPromotions.Match(ClassificationReason.BRAND_OUTREACH, ClassificationReason.LINKED_OFFER)
        evidence.matches(offeredAsset, yieldPitch, assetAction, WEB) ||
            evidence.matches(offeredAsset, assetPurchase, assetAction, WEB) ||
            evidence.matches(quotedPurchase, marketPerks, quotedReturn, WEB) ||
            evidence.matches(quotedPurchase, marketPerks, metalTradeCall, WEB) ||
            evidence.matches(tradeProduct, investNow, route = WEB) ||
            evidence.matches(investmentBasket, marketAccess, route = WEB) ||
            evidence.matches(missedOpportunity, tradingReturn, route = WEB) ||
            evidence.matches(investmentBasket, basketBenefits, route = WEB) ||
            evidence.matches(assetListing, listedAction, route = WEB) ||
            evidence.matches(metalGift, giftCardRequest, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.INVESTMENT_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(freeAsset, qualify, acquire, WEB) ||
            evidence.matches(bonus, finance, route = WEB) || evidence.matches(bonus, bonusTerms) ||
            evidence.matches(method, finance, acquire, WEB) || evidence.matches(method, depositPitch, acquire, WEB) ||
            evidence.matches(marketReturn, marketRank, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.INVESTMENT_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(investment, yield, route = WEB) || evidence.matches(investment, yield, invite) ||
            evidence.matches(investment, autoInvestment, investmentSignup, WEB) ||
            evidence.matches(investment, fundBenefit, route = WEB) ||
            evidence.matches(investment, invite, route = WEB) || evidence.matches(yield, invite, invitationContext, WEB) ||
            evidence.matches(projectTerms, investment, projectParticipation) ->
            ContextualPromotions.Match(ClassificationReason.INVESTMENT_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(tradeReferral, qualify, payout, WEB) ->
            ContextualPromotions.Match(ClassificationReason.REFERRAL, ClassificationReason.CONDITIONAL_REWARD)
        else -> null
    }
}
