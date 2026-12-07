package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object PalinCommercialEvidence {
    private val checkout = phrase("""ثبت سفارش|حداقل (?:مبلغ )?خرید|سبد خرید|هنگام پرداخت|در خرید بعدی""")
    private val purchaseBenefit = phrase("""تخفیف|کوپن|ارزان ?تر|اعتبار (?:با|خرید)|با تخفیف|رایگان""")
    private val boundPurchaseCode = phrase("""(?:با|همراه) کد *[:：=] *([0-9]{4,10})(?![0-9])""")
    private val separateCode = phrase("""(?:^|\n) *کد *[:：=] *([0-9]{4,10})(?![0-9])""")
    private val sessionEvidence = phrase(
        """(?:ورود|دسترسی) (?:به )?(?:حساب|پنل|سامانه) (?:شما|تان)|(?:به اشتراک|در اختیار)[^\n]{0,20}(?:نگذار|قرار نده)|""" +
            """(?:کد|رمز) (?:به درخواست شما|برای ورود|برای تایید تراکنش)|(?:دقایق|ثانیه|دقیقه)[^\n]{0,10}(?:اعتبار|معتبر)""",
    )
    private val singleUseOfferCode = phrase(
        """کد یک ?بار ?مصرف *[:：=] *(?=[a-z0-9]*[a-z])(?=[a-z0-9]*[0-9])[a-z0-9]{4,12}(?![a-z0-9])""",
    )
    private val redeem = phrase("""(?:از این کد|این کد را) (?:استفاده (?:کنید|کنی|کن)|وارد کنید)|(?:کد|کوپن) را (?:هنگام|قبل از) خرید""")
    private val publicServiceOffer = phrase(
        """(?:^|\n) *(?:فروش|عرضه) (?:[\p{L}]+ ){0,7}(?:فعال|اغاز|شروع) شد|""" +
            """(?:بسته|طرح|خدمات) ?های?[^!؟؛\n]{0,65}(?:ویژه|اختصاصی|جشنواره)[^!؟؛\n]{0,42}(?:عرضه|فعال|ارایه) شد""",
    )
    private val publicTerms = phrase(
        """تحویل انی|تعداد (?:خیلی )?محدود|[0-9]{1,3} گیگ(?:ابایت)? ?(?:یک|[0-9])|پشتیبانی [0-9]{1,2} ساعته""",
    )
    private val boundService = phrase(
        """(?:سرویس|بسته|اشتراک|سرور|دامنه) (?:شما|فعلی|خریداری شده)|(?:مانده|باقیمانده|انقضای) (?:حجم|اشتراک)|""" +
            """(?:شماره|شناسه|کد) (?:سفارش|مشترک|تیکت|پیگیری|تراکنش)""",
    )
    private val postedAsset = phrase(
        """[0-9]{1,14} *(?:هزار|میلیون|میلیارد)? *(?!(?:تومان|ریال|درهم|یورو|دلار)(?: |$))""" +
            """[\p{L}]{2,18}(?: +[\p{L}]{2,18}){0,2} +به (?:حساب|کیف ?پول) (?:شما|تان) (?:واریز|اضافه) شد""",
    )
    private val firstTrade = phrase("""(?:با|پس از|به شرط) (?:انجام )?(?:اولین|نخستین) (?:معامله|ترید)""")
    private val fiat = phrase("""[0-9][0-9.,،٬ ]{0,24} *(?:هزار|میلیون|میلیارد)? *(?:تومان|ریال|درهم|یورو|دلار)(?: |$)""")
    private val futureReward = phrase(
        """(?:هدیه|پاداش|جایزه)(?: شما| برای شما)? (?:فعال|قابل برداشت|قابل استفاده) (?:می ?شود|می ?گردد|خواهد شد)""",
    )
    private val ledger = phrase(
        """(?:مانده|موجودی) (?:حساب|کیف ?پول) *[:：=]|(?:شناسه|شماره|کد) (?:تراکنش|رهگیری|پیگیری)|""" +
            """(?:تراکنش|رسید) (?:قطعی|موفق)|(?:شبای|کارت) (?:مقصد|مبدا)""",
    )
    private val financialService = phrase("""صرافی|کیف ?پول معاملاتی|حساب معاملاتی""")
    private val codeDeliveryProduct = phrase("""(?:کد (?:تایید|ورود) (?:بفرست|ارسال کن|کاربر)|ارسال (?:کد|رمز) (?:تایید|ورود))""")
    private val comparativeCost = phrase("""(?:نصف|کاهش|صرفه جویی در) (?:هزینه|قیمت)|هزینه (?:کمتر|پایین تر)|ارزان تر""")
    private val businessContact = phrase("""(?:برای )?مشاوره (?:ارسال|تماس)|(?:شماره|درخواست) مشاوره""")
    private val paymentCapability = phrase(
        """(?:بدون نیاز به|دسترسی (?:رایگان|امن) به) (?:کارت و |پیامک )?رمز (?:دوم|پویا)""",
    )
    private val activationRoute = phrase("""(?:فعال ?سازی|خرید) (?:از بخش|از طریق)|کد دستوری|فروشگاه اینترنتی""")
    private val paymentOffer = phrase("""(?:بخر|خرید) (?:اسان )?(?:بسته|اینترنت|رومینگ)|(?:بسته|اینترنت) (?:بخر|بخرید)|تسویه (?:در |سر )?ماه""")
    private val applyForLoan = phrase("""(?:دریافت|درخواست) وام(?= *(?:از|[:：]|[^\p{L}\p{N}\s]|$))""")
    private val offeredLoan = phrase("""[0-9]{1,14} *(?:هزار|میلیون|میلیارد)(?: تومان)? وام""")
    private val loanTerms = phrase("""بدون (?:تضامین|ضامن|وثیقه)|(?:فقط|تنها) با (?:یک |[0-9]+ )?(?:برگ )?چک""")
    private val pendingGift = phrase("""(?:هدیه|رایگان)[^\n؛]{0,80}(?:ویژه|تا پایان)|مهلت برخورداری از هدیه""")
    private val claimGift = phrase("""(?:جهت|برای) دریافت[^\n؛]{0,65}(?:هدیه|رایگان)[^\n؛]{0,65}(?:اقدام کنید|لینک)""")

    fun usesGenericCodeForPurchase(message: ClassificationText, code: String): Boolean {
        if (!message.hasLink || !checkout.containsMatchIn(message.lines) || !canDisambiguate(message)) return false
        val bound = boundPurchaseCode.findAll(message.lines).any { it.groupValues[1] == code }
        val separate = separateCode.findAll(message.lines).any { it.groupValues[1] == code }
        return (bound || separate) && purchaseBenefit.containsMatchIn(message.lines)
    }

    fun redeemsPromotionalCode(message: ClassificationText): Boolean =
        message.hasLink && canDisambiguate(message) && singleUseOfferCode.containsMatchIn(message.lines) &&
            purchaseBenefit.containsMatchIn(message.lines) && redeem.containsMatchIn(message.lines)

    fun publicServiceCatalog(message: ClassificationText): Boolean =
        message.hasLink && publicServiceOffer.containsMatchIn(message.lines) &&
            publicTerms.containsMatchIn(message.lines) && !boundService.containsMatchIn(message.lines)

    fun sellsCodeDelivery(message: ClassificationText): Boolean =
        canDisambiguate(message) && (message.hasLink || message.hasUnsubscribe) &&
            codeDeliveryProduct.containsMatchIn(message.lines) && comparativeCost.containsMatchIn(message.lines) &&
            businessContact.containsMatchIn(message.lines)

    fun advertisesPaymentCapability(message: ClassificationText): Boolean =
        canDisambiguate(message) && paymentCapability.containsMatchIn(message.lines) &&
            activationRoute.containsMatchIn(message.lines) && paymentOffer.containsMatchIn(message.lines)

    fun unclaimedServiceGift(message: ClassificationText): Boolean =
        message.hasLink && !boundService.containsMatchIn(message.lines) &&
            pendingGift.containsMatchIn(message.lines) && claimGift.containsMatchIn(message.lines)

    fun loanAcquisition(message: ClassificationText): Boolean =
        message.hasLink && !boundService.containsMatchIn(message.lines) && !ledger.containsMatchIn(message.lines) &&
            !message.hasBankingReference && offeredLoan.containsMatchIn(message.lines) &&
            loanTerms.containsMatchIn(message.lines) && applyForLoan.containsMatchIn(message.lines)

    fun conditionalTradingReward(message: ClassificationText): Boolean {
        if (!message.hasLink || message.hasBankingReference || ledger.containsMatchIn(message.lines)) return false
        val claims = message.clauses.filter(postedAsset::containsMatchIn)
        if (claims.isEmpty() || claims.any(fiat::containsMatchIn)) return false
        val residual = ClassificationText(message.clauses.filterNot(claims::contains).joinToString("\n"))
        return financialService.containsMatchIn(residual.lines) &&
            residual.clauses.any { firstTrade.containsMatchIn(it) && futureReward.containsMatchIn(it) } &&
            !EssentialDetector.isRestorableNotice(residual) && AuthenticationDetector.detect(residual) == null
    }

    private fun canDisambiguate(message: ClassificationText): Boolean =
        !message.hasRetrieverPrefix && !message.hasRetrieverHash &&
            !message.hasBankingReference && !sessionEvidence.containsMatchIn(message.lines)
}
