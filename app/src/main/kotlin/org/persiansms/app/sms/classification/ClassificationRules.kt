package org.persiansms.app.sms.classification

internal object ClassificationRules {
    private const val DIAL_SEGMENTS = """[0-9]{1,8}(?:\s*[*＊]\s*[0-9]{1,8}){0,7}\s*"""
    const val USSD = """(?:[*＊]$DIAL_SEGMENTS[#＃]|[#＃]$DIAL_SEGMENTS[*＊#＃])"""
    val ussd = Regex(USSD)

    val code = phrase("""[0-9]{4,8}""")
    val originalDigits = Regex("""(?<!\p{Nd})\p{Nd}{4,8}(?!\p{Nd})""")
    val explicitAuthentication = phrase(
        """کد ?(?:ورود(?:تان)?|تایید|احراز هویت|تصدیق|فعال ?سازی|اعتبار ?سنجی|محرمانه|امنیتی|امنیت|دسترسی|بازیابی|بازنشانی|ریست|یک ?بار ?مصرف)|""" +
            """شناسه (?:تایید|احراز هویت)|کد ?اتصال به (?:حساب|دستگاه)|رمز (?:ورود|پویا|دوم(?: پویا)?|یک ?بار ?مصرف|موقت)|""" +
            """(?:verification|log[ -]?in|sign[ -]?in|security|authentication|confirmation|activation|access|recovery|(?:password )?reset) code|""" +
            """one[ -]?time (?:password|passcode|code|pin)|otp|passcode|""" +
            """(?:kod|code)e? (?:voroo?d|tae?id|taeed|tayid)|ramze? (?:poya|pooya)|""" +
            """برای (?:ورود|تایید (?:شماره|حساب)|فعال ?سازی حساب)[،,]? (?:این )?کد(?: را وارد کنید)?|""" +
            """to (?:sign in|log in|verify your (?:account|phone)|reset your password)""",
    )
    val genericAuthentication = phrase("""your(?: [a-z][a-z0-9&'-]{0,24}){0,3} code|کد شما|(?:kod|code)e? shoma""")
    val activationCode = Regex("""کد ?فعال ?سازی|activation code""")
    val dialingInstructions = Regex("""[ :=،]{0,8}(?:\n *){0,2}$USSD""")
    val codeLabel = Regex("""(?<![\p{L}\p{N}_])(?:code|کد)(?=\s*[:=])""")
    val forwardCodeLink = Regex(
        """[\s:=\-–—،,.\[\](){}<>«»#]*(?:(?:is(?: as follows)?|for you|شما(?:ست)?|عبارت است از|به شرح زیر است|است|می ?باشد)[\s:=\-–—،,.\[\](){}<>«»#]+){0,2}""",
    )
    val backwardCodeLink = Regex("""[\s:=\-–—،,.\[\](){}<>«»#]*(?:(?:is(?: your)?|این|است)[\s:=\-–—،,.\[\](){}<>«»#]+)?""")
    val appHash = Regex("""[A-Za-z0-9+/]{11}""")
    val commercialCodePurpose = phrase(
        """برای (?:اعمال|دریافت|استفاده از) (?:تخفیف|هدیه|اعتبار خرید)|""" +
            """برای (?:دعوت|معرفی) دوستان|(?:کد|رمز) ?(?:تخفیف|هدیه|معرفی|دعوت|ارجاع|رهگیری|پیگیری)|""" +
            """(?:to|for) (?:get|claim|redeem|receive) (?:a |your |the )?(?:discount|gift|coupon|reward)""",
    )

    val otherCodeLabel = phrase(
        """کد ?(?:تخفیف|هدیه|پیشنهاد|معرف(?:ی)?|ارجاع|دعوت|پرومو|جایزه|کوپن|خرید|سفارش|رهگیری|پیگیری|مرسوله)|""" +
            """(?:kod|code)e? (?:takhfif|takhfeef|davat|moaref)|""" +
            """(?:discount|gift(?: card)?|promo(?:tional)?|coupon|voucher|referral|invite|invitation|offer|reward|order|tracking) (?:code|pin)|""" +
            """کد (?:ملی|پستی|شعبه|صورتحساب|قبض|پرداخت)|شناسه (?:قبض|پرداخت|واریز|تراکنش|سفارش)|""" +
            """(?:شماره|شناسه) (?:تلفن(?: همراه)?|تماس|موبایل|حساب|کارت|شبا|فاکتور|صورتحساب|سفارش|پیگیری|رهگیری|مرجع|مرسوله|بارنامه|تراکنش)|""" +
            """(?:تاریخ|ساعت|مبلغ|موجودی|مانده|واریز|برداشت|تلفن|موبایل|حساب|فاکتور|سفارش)|""" +
            """(?:phone|mobile|tel|account|card|invoice|tracking|reference|ref|order|transaction|shipment|receipt)(?: (?:number|no|id))?|""" +
            """(?:date|time|amount|balance|total|price|ip(?: address)?|iban)""",
    )
    val numericUnit = phrase(
        """تومان|ریال|دلار|یورو|درصد|هزار|میلیون|میلیارد|irr|irt|rials?|tomans?|usd|eur|gbp|percent|""" +
            """ثانیه|دقیقه|ساعت|seconds?|minutes?|hours?|days?""",
    )
    val amountPrefix = Regex("""[\p{Sc}%٪+]\s*$""")
    val amountSuffix = Regex("""[\p{Sc}%٪]""")
    val unrelatedNumberFormats = listOf(
        ussd,
        Regex("""(?<![0-9])(?:[0-9]{1,3}\.){3}[0-9]{1,3}(?::[0-9]{1,5})?(?![0-9])"""),
        Regex("""(?<![0-9])(?:[0-9]{1,4}\s*[/.\-]\s*){2}[0-9]{1,4}(?![0-9])"""),
        Regex("""(?<![0-9])(?:[0-9]{4}[-/.][0-9]{1,2}|[0-9]{1,2}[-/.][0-9]{4})(?![0-9])"""),
        phrase(
            """(?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|ابان|اذر|دی|بهمن|اسفند|""" +
                """jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|""" +
                """sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\s+[0-9]{4}""",
        ),
        Regex("""(?<![0-9])[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?(?:[.,][0-9]+)?(?![0-9])"""),
        Regex("""(?<![0-9])[0-9]+(?:[,.،٫٬][0-9]+)+(?=[^0-9]|$)"""),
        Regex("""(?<![0-9])(?:[0-9]{1,3} ){1,3}[0-9]{3}(?![0-9])"""),
        Regex("""(?<![\p{L}\p{N}])(?:\+|00)?(?:98[ -]?)?(?:\(?0?[0-9]{2,3}\)?[ -]+)?[0-9]{3,4}[ -]+[0-9]{4}(?![\p{L}\p{N}])"""),
        Regex("""(?<![\p{L}\p{N}])[0-9]{4}(?:[ -][0-9]{4}){3}(?![\p{L}\p{N}])"""),
    )

    fun phrase(pattern: String): Regex =
        Regex("""(?<![\p{L}\p{M}\p{N}_])(?:$pattern)(?![\p{L}\p{M}\p{N}_])""")
}
