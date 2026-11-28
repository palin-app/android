package org.persiansms.app.sms

internal object ClassificationRules {
    val spaces = Regex("""\s+""")
    val bidiControls = Regex("""[\u202a-\u202e\u2066-\u2069]""")
    val url = Regex("""(?<![\p{L}\p{N}@])(?:(?:https?://|www\.)[^\s<>]+|(?:[a-z0-9-]+\.)+(?:[a-z]{2,}|ایران)(?![\p{L}\p{N}])(?:[/:?#][^\s<>]*)?)""")
    val unsubscribe = phrase(
        """(?:برای )?لغو(?: (?:ارسال|دریافت|عضویت|اشتراک|پیامک(?: ها)?|تبلیغات)){0,3}[\s:=\-–—،]*(?:(?:با )?ارسال[\s:=-]+)?(?:عدد\s+)?11(?:\s+را ارسال کنید)?|""" +
            """برای (?:لغو|انصراف)[^\n.!؟]{0,42}(?:عدد|ارسال|بفرستید)[^\n.!؟]{0,14}(?<![0-9])11|""" +
            """(?:ارسال|عدد)\s+11[^\n.!؟]{0,35}(?:برای لغو|لغو عضویت)|11\s*[:=\-]\s*لغو|""" +
            """(?:unsubscribe|opt[ -]?out|stop)(?: code)?[\s:=\-–—]*(?:by (?:sending|texting) )?11|""" +
            """(?:send|text|reply(?: with)?)\s+11\s+to\s+(?:unsubscribe|opt[ -]?out|stop)""",
    )

    val code = phrase("""[0-9]{4,8}""")
    val originalDigits = Regex("""(?<!\p{Nd})\p{Nd}{4,8}(?!\p{Nd})""")
    val explicitAuthentication = phrase(
        """کد (?:ورود|تایید|احراز هویت|تصدیق|فعال ?سازی|اعتبار ?سنجی|محرمانه|امنیتی|امنیت|دسترسی|بازیابی|بازنشانی|ریست|یک ?بار ?مصرف)|""" +
            """شناسه (?:تایید|احراز هویت)|رمز (?:ورود|پویا|دوم پویا|یک ?بار ?مصرف|موقت)|""" +
            """(?:verification|log[ -]?in|sign[ -]?in|security|authentication|confirmation|activation|access|recovery|(?:password )?reset) code|""" +
            """one[ -]?time (?:password|passcode|code|pin)|otp|passcode|""" +
            """برای (?:ورود|تایید (?:شماره|حساب)|فعال ?سازی حساب)[،,]? (?:این )?کد(?: را وارد کنید)?|""" +
            """to (?:sign in|log in|verify your (?:account|phone)|reset your password)""",
    )
    val genericAuthentication = phrase("""your(?: [a-z][a-z0-9&'-]{0,24}){0,3} code|کد شما|کد ورودتان""")
    val codeLabel = Regex("""(?<![\p{L}\p{N}_])(?:code|کد)(?=\s*[:=])""")
    val forwardCodeLink = Regex(
        """[\s:=\-–—،,.\[\](){}<>«»#]*(?:(?:is(?: as follows)?|for you|شما(?:ست)?|عبارت است از|به شرح زیر است|است|می ?باشد)[\s:=\-–—،,.\[\](){}<>«»#]+){0,2}""",
    )
    val backwardCodeLink = Regex("""[\s:=\-–—،,.\[\](){}<>«»#]*(?:(?:is(?: your)?|این|است)[\s:=\-–—،,.\[\](){}<>«»#]+)?""")
    val appHash = Regex("""[A-Za-z0-9+/]{11}""")
    val commercialCodePurpose = phrase(
        """برای (?:اعمال|دریافت|استفاده از) (?:تخفیف|هدیه|اعتبار خرید)|""" +
            """برای (?:دعوت|معرفی) دوستان|(?:to|for) (?:get|claim|redeem|receive) (?:a |your |the )?(?:discount|gift|coupon|reward)""",
    )

    val otherCodeLabel = phrase(
        """کد (?:تخفیف|هدیه|پیشنهاد|معرف(?:ی)?|ارجاع|دعوت|پرومو|جایزه|کوپن|خرید|سفارش|رهگیری|پیگیری|مرسوله)|""" +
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
        Regex("""[*＊#＃](?:[0-9]+\s*[*＊]\s*)*[0-9]+\s*[#＃]"""),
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

    val financialReceipt = phrase(
        """از حساب(?: شما)?[^.!؟]{0,45} پرید|به حساب(?: شما)?[^.!؟]{0,45} نشست|""" +
            """(?:وجه|مبلغ)[^.!؟]{0,40} (?:واریز|برداشت|کسر|منتقل|مسترد) (?:شد|گردید)|""" +
            """(?:وجه|مبلغ)[^.!؟]{0,40} (?:به (?:حساب|کیف پول)(?: شما)? )?بازگردانده شد|""" +
            """(?:واریز وجه|برداشت وجه|خرید کارت(?:ی)?|تراکنش خرید|انتقال وجه|کارت به کارت|پرداخت قسط|پرداخت اقساط) """ +
            """(?:انجام شد|ثبت شد|تایید شد|موفق(?:یت آمیز بود)?|ناموفق بود)|""" +
            """(?:مانده|موجودی|باقی ?مانده) (?:حساب|کارت)|رسید (?:بانکی|تراکنش|انتقال وجه|پرداخت قسط)|""" +
            """(?:deposit|withdrawal|transfer|(?:card )?purchase|(?:installment|instalment) payment) """ +
            """(?:was |has been )?(?:successful|confirmed|posted|completed|declined|failed)|""" +
            """(?:account|available) balance|(?:bank|transaction|transfer) receipt|(?:debited|credited) (?:from|to) your account""",
    )
    val financialEvent = phrase(
        """واریز|برداشت|کسر شد|انتقال وجه|کارت به کارت|ساتنا|پایا|شبا|موجودی|مانده|قسط(?: شما)? پرداخت شد|""" +
            """تراکنش|رسید پرداخت|(?:خرید|پرداخت) (?:موفق|ناموفق|انجام شد|ثبت شد)|""" +
            """deposit|withdrawal|debited|credited|account balance|bank transfer|transaction|(?:installment|instalment) payment|(?:card )?purchase""",
    )
    val financialContext = phrase(
        """حساب(?: شما)?|شماره حساب|کارت(?: شما)?|شبا|مانده|موجودی|ریال|تومان|مبلغ|شماره (?:پیگیری|مرجع|تراکنش)|""" +
            """id تراکنش|account|card|balance|amount|receipt|reference|irr|irt|usd|eur|gbp""",
    )
    val bankingAmount = phrase(
        """(?:واریز|برداشت|مبلغ (?:خرید|انتقال|تراکنش))\s*[:=]\s*[+\-−]?\s*[0-9][0-9,.٬،]{2,}""",
    )
    val conditionalPurchaseCredit = phrase(
        """(?:با (?:هر )?خرید|اگر خرید کنید)[^.!؟?؛;]{0,72}به (?:حساب|کیف پول)(?: شما)? (?:واریز|اضافه) (?:می ?شود|خواهد شد)""",
    )
    val bankingReviewCue = phrase(
        """حساب بانکی|از حساب|به حساب|شماره (?:حساب|کارت|شبا)|موجودی|برداشت از|واریز به|کارت به کارت|انتقال وجه|""" +
            """مانده کیف پول|bank account|card ending|debited|credited|balance due|account balance|bank transfer|transaction (?:id|reference)""",
    )
    val serviceReviewCue = phrase(
        """سفارش (?:شما|تان)|سفارشتان|شماره (?:سفارش|مرسوله)|کد (?:رهگیری|پیگیری)|قبض شما|فاکتور شما|تیکت شما|اعتبار بسته|""" +
            """your (?:order|shipment|invoice|ticket|data balance)|order (?:number|id)|tracking (?:number|id)|invoice (?:number|id)""",
    )
    val installment = phrase("""قسط(?: ها| شما)?|اقساط|installments?|instalments?""")
    val installmentStatus = phrase(
        """پرداخت شد|پرداخت شما|پرداخت موفق|پرداخت ثبت شد|سررسید|معوق|موعد پرداخت|رسید پرداخت|payment received|payment confirmed|paid|past due|overdue|due date""",
    )
    val securityNotice = phrase(
        """ورود (?:جدید|موفق|موفقیت آمیز|مشکوک|ناموفق|غیر ?مجاز)|تلاش (?:ناموفق|مشکوک) برای ورود|""" +
            """(?:ورود|لاگین) از (?:دستگاه|مکان|مرورگر|آی پی)(?: جدید)?|دسترسی (?:مشکوک|غیر ?مجاز) به حساب|""" +
            """ورود[^.!؟]{0,28} با موفقیت انجام شد|""" +
            """(?:تغییر|بازنشانی|بازیابی) (?:رمز(?: ?عبور)?|گذرواژه|حساب)(?: شما)? (?:با موفقیت )?(?:انجام شد|ثبت شد)|""" +
            """(?:new|suspicious|successful|failed|unauthorized|unusual) (?:log[ -]?in|sign[ -]?in)|""" +
            """(?:log[ -]?in|sign[ -]?in) (?:attempt|detected|from|failed|successful|activity)|you (?:logged|signed) in|""" +
            """(?:your )?account (?:was |has been )?(?:recovered|reset)|suspicious activity (?:on|in) (?:your )?account""",
    )
    val securitySubject = phrase(
        """رمز(?: ?عبور)?|گذرواژه|بازیابی حساب|بازنشانی حساب|تغییر رمز(?: ?عبور)?|ورود به حساب|""" +
            """password|account recovery|account reset|login|sign[ -]?in""",
    )
    val securityEvent = phrase(
        """(?:تغییر|بازنشانی|بازیابی) (?:داده )?(?:شد|گردید)|درخواست (?:تغییر|بازنشانی|بازیابی)|""" +
            """(?:تغییر|بازنشانی|بازیابی) (?:با موفقیت|انجام شد|ثبت شد)|فعالیت مشکوک|""" +
            """(?:was |has been )?(?:changed|reset|recovered)|(?:recovery|reset|password change) (?:request(?:ed)?|completed)|""" +
            """(?:requested|request to) (?:a )?(?:password reset|reset|recover|change)|suspicious activity""",
    )

    val service = listOf(
        ContextRule(
            ClassificationReason.MOBILE_SERVICE,
            phrase("""بسته(?: تان| شما| های)?|اینترنت همراه|اینترنت سیم ?کارت|حجم(?: باقی ?مانده)?|اعتبار (?:سیم ?کارت|حساب|شما)|شارژ (?:سیم ?کارت|شما)|(?:mobile |data |internet )?(?:pack(?:age)?|bundle|allowance)|mobile balance|airtime|data"""),
            phrase("""فعال (?:شد|است|گردید|شده)|خریداری شد|تمدید شد|منقضی|انقضای بسته|به پایان (?:رسید|می رسد)|رو به اتمام|اتمام بسته|پایان اعتبار|مهلت استفاده|(?:باقی ?مانده|باقی ?ماند|مانده حجم)|باقی است|اعتبار دارد|[0-9]+\s*(?:گیگابایت|مگابایت|درصد)\s+باقی|کمتر از [0-9]+\s*(?:گیگابایت|مگابایت|درصد|تومان|ریال)|اعتبار کم|اعتبار کافی نیست|(?:is |was |has been )?(?:activated|renewed|expired)|(?:expires?|expiring)|runs? out|remaining|low balance|balance is low|running low|insufficient (?:balance|credit)|used up"""),
        ),
        ContextRule(
            ClassificationReason.ORDER_UPDATE,
            phrase("""سفارش(?: ها|تان| تان| شما)?|مرسوله|بسته پستی|ارسال سفارش|خرید شما|فروشگاه اینترنتی|(?:your )?(?:order|shipment|parcel|delivery)"""),
            phrase("""ثبت (?:شد|گردید|شده)|تایید (?:شد|گردید|شده)|ارسال (?:شد|گردید|شده)|لغو شد|تحویل (?:شد|گردید|داده شد)|آماده (?:ارسال|تحویل)|در (?:مسیر|راه|حال (?:ارسال|پردازش|بسته بندی))|کد (?:پیگیری|رهگیری)|وضعیت ارسال|(?:was |has been )?(?:confirmed|placed|shipped|dispatched|delivered|cancelled|canceled)|out for delivery|on (?:its|the) way|ready (?:for|to)|tracking (?:number|id)|delivery attempt|delivery (?:failed|scheduled|rescheduled)|(?:estimated|expected) delivery"""),
        ),
        ContextRule(
            ClassificationReason.BILLING_UPDATE,
            phrase("""قبض(?: ها| شما)?|صورتحساب(?: ها| شما)?|صورت حساب(?: ها| شما)?|فاکتور(?: ها| شما)?|invoice|bill|billing|payment"""),
            phrase("""صادر (?:شد|گردید|شده)|ایجاد شد|ثبت شد|پرداخت (?:شد|شده|نشده|ناموفق|موفق|انجام شد)|مبلغ قابل پرداخت|مهلت پرداخت|سررسید|شناسه (?:قبض|پرداخت)|(?:is |was |has been )?(?:issued|created|paid|unpaid|overdue)|(?:payment )?due date|payment (?:due|received|confirmed|failed|successful)|(?:received|confirmed|failed|successful)(?: successfully)?"""),
        ),
        ContextRule(
            ClassificationReason.HOSTING_UPDATE,
            phrase("""هاست|میزبانی|دامنه(?: شما)?|سرور(?: شما)?|hosting|domain|(?:your )?(?:server|subscription)"""),
            phrase("""منقضی|انقضای|تاریخ انقضا|اتمام اعتبار|پایان اعتبار|رو به اتمام|به پایان (?:رسید|می رسد)|تمدید (?:شد|گردید)|تعلیق (?:شد|گردید)|(?:expires?|expired|expiring|expiry|expiration)|renewal (?:date|due)|renewed|suspended"""),
        ),
        ContextRule(
            ClassificationReason.SUPPORT_UPDATE,
            phrase("""تیکت(?: شما)?|درخواست پشتیبانی|درخواست شما|پشتیبانی|support (?:ticket|request)|ticket"""),
            phrase("""پاسخ (?:داده شد|ثبت شد|ارسال شد|جدید)|پاسخی|پاسخگویی شد|(?:به تیکت|به درخواست)[^.!؟]{0,35} پاسخ|ثبت (?:شد|گردید)|بسته شد|در حال بررسی|به روز ?رسانی شد|reply|replied|responded|response|updated|resolved|closed|received"""),
        ),
        ContextRule(
            ClassificationReason.PUBLIC_SERVICE,
            phrase("""بیمه(?: ?نامه| درمانی| تامین اجتماعی)?|سازمان تامین اجتماعی|خدمات دولتی|سامانه ثنا|سازمان مالیاتی|ثبت احوال|ابلاغیه|جریمه رانندگی|پرونده قضایی|(?:insurance|government|tax|court)(?: (?:policy|claim|notice|service))?"""),
            phrase("""صادر (?:شد|گردید|شده)|ثبت (?:شد|گردید)|تایید شد|منقضی|مهلت|سررسید|ابلاغ شد|آماده مشاهده|در انتظار|اعلام نتیجه|(?:نتیجه|وضعیت) (?:درخواست|پرونده)|تمدید شد|حق بیمه|اعتبار بیمه|issued|approved|rejected|filed|received|deadline|expires?|renewed|coverage (?:ended|starts?|status)|claim (?:update|status)|payment due"""),
        ),
        ContextRule(
            ClassificationReason.ACCOUNT_STATUS,
            phrase("""حساب(?: کاربری| شما)?|اشتراک(?: شما)?|عضویت(?: شما)?|(?:your )?(?:account|subscription|membership)"""),
            phrase("""فعال (?:شد|گردید)|غیر ?فعال (?:شد|گردید)|مسدود (?:شد|گردید)|رفع مسدودی|تعلیق (?:شد|گردید)|تایید (?:شد|گردید)|به روز ?رسانی شد|تغییر وضعیت|(?:فعال سازی|غیرفعال سازی) انجام شد|(?:was |has been )?(?:activated|deactivated|suspended|locked|unlocked|verified|updated|closed|cancelled|canceled)|status (?:changed|updated)"""),
        ),
    )

    val promotion = listOf(
        PromotionRule(
            ClassificationReason.DISCOUNT,
            phrase("""تخفیف(?: ها)?|ارزان ?تر|discounts?|coupons?|promo codes?|save [0-9]+|[0-9]+\s*[%٪]\s*off"""),
            explicit = phrase("""کد تخفیف|[0-9]+\s*(?:[%٪]|درصد)\s*تخفیف|تخفیف\s*[0-9]+\s*(?:[%٪]|درصد)|discount codes?|promo codes?|[0-9]+\s*%\s*off"""),
        ),
        PromotionRule(
            ClassificationReason.CAMPAIGN,
            phrase("""حراج|جشنواره (?:فروش|خرید)|فروش (?:فوق العاده|ویژه|استثنایی|پایان فصل)|پیشنهاد (?:ویژه|انحصاری|استثنایی)|(?:flash|seasonal|clearance|special) sale|(?:exclusive|special|limited[ -]time) offers?"""),
            explicit = phrase("""جشنواره (?:فروش|خرید)|فروش (?:فوق العاده|استثنایی)|پیشنهاد (?:ویژه|انحصاری|استثنایی)|flash sale|(?:exclusive|special|limited[ -]time) offers?"""),
        ),
        PromotionRule(
            ClassificationReason.PURCHASE_INCENTIVE,
            phrase("""هدیه (?:رایگان|با خرید)|کد هدیه|با (?:هر )?خرید[^.!؟]{0,36}هدیه|هدیه بگیرید|(?:free|bonus) gift|gift with (?:any |your )?purchase|buy (?:one|[0-9]+) get (?:one|[0-9]+)|cashback (?:offer|on (?:your )?purchase)"""),
            explicit = phrase("""هدیه با خرید|با (?:هر )?خرید[^.!؟]{0,36}هدیه|gift with (?:any |your )?purchase|buy (?:one|[0-9]+) get (?:one|[0-9]+)"""),
        ),
        PromotionRule(
            ClassificationReason.SWEEPSTAKES,
            phrase("""قرعه ?کشی|شانس (?:برنده شدن|برنده شدن در)|جایزه ببرید|sweepstakes|giveaway|prize draw|chance to win"""),
            explicit = phrase("""در قرعه ?کشی شرکت کنید|شانس برنده شدن|جایزه ببرید|enter (?:the |our )?(?:giveaway|sweepstakes)|chance to win"""),
        ),
        PromotionRule(
            ClassificationReason.FREE_DELIVERY,
            phrase("""(?:ارسال|تحویل|حمل) رایگان|free (?:shipping|delivery)"""),
            explicit = phrase("""(?:ارسال|تحویل|حمل) رایگان (?:برای (?:خرید|سفارش های)|با خرید)|free (?:shipping|delivery) (?:on|with) (?:all orders|orders? over|purchases?)"""),
        ),
        PromotionRule(
            ClassificationReason.PACKAGE_OFFER,
            phrase("""بسته (?:ویژه|تشویقی|تخفیفی)(?: اینترنت)?|بسته (?:اینترنت|مکالمه|ترکیبی) (?:ویژه|تشویقی|تخفیفی|هدیه)|پیشنهاد (?:خرید )?بسته (?:اینترنت|مکالمه)|(?:special|bonus|promotional) (?:mobile |data |internet )?(?:bundle|package)|(?:mobile |data |internet )(?:bundle|package) offers?"""),
            explicit = phrase("""پیشنهاد (?:خرید )?بسته (?:اینترنت|مکالمه)|(?:mobile |data |internet )(?:bundle|package) offers?"""),
        ),
    )
    val promotionSupport = listOf(
        ClassificationReason.LIMITED_TIME to phrase(
            """فقط (?:امروز|امشب|تا|برای مدت محدود)|تنها (?:تا|امروز)|فرصت محدود|تا پایان (?:امروز|امشب|هفته|فروش)|مهلت خرید|آخرین فرصت|(?:today|tonight) only|for a limited time|offer ends|while stocks last|until (?:tonight|midnight)|last chance""",
        ),
        ClassificationReason.PURCHASE_ACTION to phrase(
            """(?:همین حالا )?(?:خرید|سفارش|رزرو) (?:کنید|دهید)|(?:خرید|سفارش|ثبت نام) همین حالا|از (?:این )?(?:تخفیف|پیشنهاد|کد) استفاده کنید|(?:کد را|کد زیر را) (?:وارد کنید|به کار ببرید)|(?:در جشنواره|در قرعه ?کشی) شرکت کنید|(?:بسته را|این بسته را) (?:بخرید|فعال کنید)|همین حالا (?:بخرید|فعال کنید)|خرید (?:بالای|بیش از) [0-9]+|(?:shop|buy|order|book|subscribe|claim) now|shop today|use (?:the |this |our |promo )?code|redeem (?:this |your )?(?:offer|code)|enter (?:now|to win)|activate (?:this|your) (?:offer|bundle|package)""",
        ),
    )

    data class ContextRule(val reason: ClassificationReason, val subject: Regex, val event: Regex)

    data class PromotionRule(val reason: ClassificationReason, val cue: Regex, val explicit: Regex)

    private fun phrase(pattern: String): Regex =
        Regex("""(?<![\p{L}\p{M}\p{N}_])(?:$pattern)(?![\p{L}\p{M}\p{N}_])""")
}
