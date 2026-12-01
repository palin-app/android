package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal data class EssentialRule(
    val reason: ClassificationReason,
    val signal: ProtectionSignal,
    val confirmed: Regex,
    val uncertain: Regex? = null,
)

internal object EssentialRules {
    private const val NEAR = """[^\n]{0,54}?"""
    private const val COMPLETED = """(?:با موفقیت )?(?:شد(?:ه(?: است)?)?|گردید|نشد(?:ه(?: است)?)?|نگردید)"""
    private const val EXPIRY = """(?:به پایان (?:رسید|می ?رسد)|رو به اتمام(?: است)?|منقضی (?:شد(?:ه)?|می ?شود|خواهد شد)|تاریخ (?:اتمام|انقضا)|اتمام اعتبار|پایان اعتبار)"""
    private const val AMOUNT = """[+\-−]? *(?:[0-9]{1,3}(?:[.,،٬ ][0-9]{3}){1,5}|[0-9]{1,16})(?:[.٫][0-9]{1,2})?(?![0-9])"""
    private const val FIELD = """(?: *[:=：] *| +)"""
    private const val CREDIT_REQUEST = """(?:اعتبار|وام|تسهیلات|خرید(?: اقساطی| قسطی| اعتباری)?)"""

    val campaignSubject = phrase("""کمپین|جشنواره|طرح فروش|تخفیف|پیشنهاد ویژه""")
    val hostingRenewal = phrase("""تمدید $COMPLETED""")
    val personalHosting = phrase("""(?:هاست|میزبانی|دامنه|سرور) ?(?:شما|تان)""")
    val conditions = phrase(
        """(?:با|پس از|به ازای) (?:هر )?(?:خرید|ثبت ?نام|معرفی (?:دوست|دوستان))|""" +
            """در صورت (?:خرید|ثبت ?نام|تمدید)|اگر (?:خرید|پرداخت|ثبت ?نام|تمدید|مبلغ|وجه)|""" +
            """(?:با|پس از|در صورت)\s{1,4}(?:افزایش موجودی|شارژ (?:کیف پول|کارت)|تکمیل درخواست اعتبار)|""" +
            """(?:if you|when you|once you) (?:buy|order|shop|pay|subscribe|sign up|renew)|(?:on|with) (?:every|your next) purchase""",
    )
    val bankingAmount = Regex(
        """^(?:(?:مبلغ )?(?:واریز|برداشت|انتقال وجه|تراکنش|خرید(?: کارت(?:ی)?)?|پرداخت)|""" +
            """(?:purchase|debit|credit|withdrawal|deposit) amount|(?:deposit|withdrawal|amount))$FIELD$AMOUNT""",
    )
    val bankingBalance = Regex(
        """^(?:مانده|موجودی|باقی ?مانده|balance|available balance)""" +
            """(?: (?:حساب|کارت|قابل برداشت|سپرده)(?: شما)?)?$FIELD$AMOUNT""",
    )
    val bankingAccount = Regex(
        """^(?:(?:شماره )?(?:حساب|کارت|شبا|سپرده)|(?:bank )?account|card)""" +
            """(?: (?:شما|منتهی به|ending(?: in)?))?[ :=.*#-]{0,12}[0-9]{2,20}(?![0-9])""",
    )
    val signedAmount = Regex("""^[+−-] *[0-9][0-9.,،٬ ]{1,24}(?: *(?:ریال|تومان|irr|irt))?$""")
    val bankingReference = phrase(
        """شماره (?:پیگیری|مرجع|پایانه|تراکنش)|شناسه (?:واریز|تراکنش)|transaction (?:id|reference)|reference (?:number|no)""",
    )
    val pendingTransfer = phrase(
        """(?:مبلغ(?:ی)?|وجه|بازپرداخت|مبلغ استرداد)$NEAR (?:واریز|مسترد|بازگردانده|برگشت داده) (?:می ?شود|خواهد شد)|""" +
            """(?:your refund|the amount) (?:is pending|will be refunded|will be credited to your (?:account|card))""",
    )
    val publicFraud = phrase(
        """(?:برنامه|پیام|اپلیکیشن)(?: های)? جعلی|کلاهبردار(?:ی|ان)? سایبری|الوده ?سازی گوشی|سرقت موجودی حساب""",
    )
    val fraudPrevention = phrase(
        """(?:هرگز )?(?:به|روی) (?:این |ان |این گونه )?(?:پیام(?: ها)?|لینک(?: ها)?|برنامه(?: ها)?)(?:ی)?$NEAR (?:اعتماد|توجه|کلیک) نکن(?:ید)?|""" +
            """(?:اعتماد|باز|نصب|دانلود) نکن(?:ید)?|فریب$NEAR نخور(?:ید)?""",
    )
    val invoiceAmount = Regex(
        """(?m)^ *(?:مبلغ قابل پرداخت(?: نهایی)?|مبلغ نهایی قابل پرداخت|مبلغ (?:فاکتور|صورت ?حساب)|invoice total|amount due)""" +
            """(?: *[:=] *(?:\n *){0,3}| +)$AMOUNT *(?:تومان|ریال|irr|irt|tomans?|usd|eur|gbp) *(?=$|\n)""",
    )
    private const val LINK = ClassificationText.LINK
    val invoicePayment = Regex(
        """(?m)^ *(?:لینک پرداخت|لینک صورت ?حساب|پرداخت (?:صورتحساب|فاکتور)|payment link|invoice link) *[:=] *(?:\n *){0,3}$LINK""",
    )
    val supportIncident = phrase(
        """(?:تاخیر|اختلال|مشکل|عدم پاسخ ?گویی)[^.!؟؛;]{0,60}?(?:تیکت|درخواست پشتیبانی|پاسخ ?گویی)|""" +
            """(?:delay|issue) (?:with|in|responding to)[^.!?;]{0,45}?(?:ticket|support request)""",
    )
    val supportCompensation = phrase(
        """(?:به ?منظور|برای|جهت) جبران[^.!؟؛;]{0,180}?(?:اعتبار|وجه|مبلغ)[^.!؟؛;]{0,180}?""" +
            """\s+(?:اختصاص|تخصیص|اضافه|واریز)\s+(?:داده\s+)?$COMPLETED|""" +
            """(?:to compensate|as compensation)[^.!?;]{0,140}?(?:credit|amount)[^.!?;]{0,120}?(?:was|has been) (?:added|credited)""",
    )
    val purchaseThanks = phrase(
        """از خرید (?:شما|تان)\s*[,،]?\s*(?:ممنونیم|متشکریم|سپاسگزاریم|سپاس گزاریم|سپاس)|""" +
            """(?:ممنونیم|متشکریم|سپاسگزاریم) (?:از|بابت) خرید (?:شما|تان)|thank you for your (?:completed )?(?:purchase|order)""",
    )
    val personalizedReferral = phrase(
        """کد (?:معرف(?:ی)?|دعوت|ارجاع)(?: اختصاصی)? (?:شما|تان)|your (?:personal |unique )?referral code""",
    )
    val assignedCode = Regex(
        """(?m)^ *(?:کد (?:اختصاصی|معرف(?:ی)?|دعوت|ارجاع)(?: اختصاصی)? (?:شما|تان)|""" +
            """your (?:personal |unique )?referral code) *[:=] *(?:\n *)?[a-z0-9][a-z0-9_-]{3,30} *(?=$|\n)""",
    )

    val notices = listOf(
        EssentialRule(
            ClassificationReason.FINANCIAL_TRANSACTION,
            ProtectionSignal.FINANCIAL,
            phrase(
                """(?:وجه|مبلغ(?:ی)?|تراکنش|کارت به کارت|انتقال وجه|پرداخت|رسید پرداخت)$NEAR """ +
                    """(?:واریز|برداشت|کسر|منتقل|مسترد|استرداد|بازگردانده|برگشت داده|تسویه|تایید|ثبت|انجام) $COMPLETED|""" +
                    """(?:بازپرداخت|مبلغ|وجه|پول خرید(?: شما|تان|ت)?)$NEAR """ +
                    """(?:برگشت خورد|به (?:حساب|کارت|کیف پول)(?: شما)? برگشت(?=$|[،,]))|""" +
                    """(?:سود|پاداش|بازده|اعتبار)$NEAR به (?:حساب|کارت|کیف پول)(?: شما|تان)? (?:واریز|افزوده|اضافه) $COMPLETED|""" +
                    """(?:به حساب|از حساب)(?: شما)?$NEAR (?:واریز|برداشت|کسر|مسترد|منتقل) $COMPLETED|""" +
                    """(?:به حساب|از حساب)(?: شما)?$NEAR (?:نشست|پرید)|""" +
                    """(?:تراکنش|پرداخت|خرید کارت(?:ی)?|برداشت وجه|انتقال وجه|کارت به کارت)(?: شما)? (?:موفق(?:یت امیز بود)?|ناموفق(?: بود)?)|""" +
                    """(?:وام|تسهیلات)(?: (?:اعتباری|خرید کالا))? (?:شما|تان)$NEAR (?:پرداخت|واریز|تایید|ثبت|تسویه) $COMPLETED|""" +
                    """درخواست(?:(?: شما| ?تان) (?:برای )?$CREDIT_REQUEST| (?:برای )?$CREDIT_REQUEST(?: شما| ?تان))""" +
                    """$NEAR (?:تایید|رد|ثبت|لغو) $COMPLETED|""" +
                    """(?:موجودی|مانده) (?:حساب|کارت)(?: شما)? (?:کافی نیست|کمتر از|به پایان رسید)|""" +
                    """(?:deposit|withdrawal|transfer|payment|refund|card purchase) (?:was |has been )?""" +
                    """(?:successful|confirmed|posted|completed|declined|failed|processed|received)|""" +
                    """(?:debited from|credited to|refunded to) your (?:account|card)|insufficient (?:account balance|funds)""",
            ),
            phrase(
                """(?:مانده|موجودی) (?:حساب|کارت)(?: شما)?|رسید (?:بانکی|تراکنش|انتقال وجه)|""" +
                    """(?:مانده|موجودی) کیف پول(?: شما)?$FIELD$AMOUNT|""" +
                    """(?:واریز|برداشت|مبلغ (?:تراکنش|انتقال وجه)) *[:=] *$AMOUNT|""" +
                    """(?:برداشت از|واریز به) (?:حساب|کارت)(?: شما)?$FIELD[0-9]|bank (?:transfer|transaction) (?:id|receipt)|""" +
                    """(?:your |available )?(?:account|card) balance *: *[0-9]|transaction (?:id|reference) *:""",
            ),
        ),
        EssentialRule(
            ClassificationReason.INSTALLMENT_UPDATE,
            ProtectionSignal.FINANCIAL,
            phrase(
                """(?:قسط(?: شما| ها)?|اقساط(?: شما)?|مانده بدهی)$NEAR (?:پرداخت $COMPLETED|سررسید|معوق|موعد پرداخت|رسید پرداخت)|""" +
                    """(?:سررسید|موعد پرداخت|یاداوری پرداخت) (?:قسط|اقساط)(?: (?:وام|تسهیلات|شما))?|""" +
                    """(?:مبلغ بدهی(?: پرداخت نشده)?|مانده بدهی)(?: شما)?$FIELD$AMOUNT *(?:تومان|ریال)|""" +
                    """(?:your (?:loan )?)?(?:installment|instalment)(?: payment)? (?:is |was )?(?:due|overdue|paid|received|confirmed)""",
            ),
        ),
        EssentialRule(
            ClassificationReason.ACCOUNT_SECURITY_EVENT,
            ProtectionSignal.SECURITY,
            phrase(
                """ورود (?:جدید|مشکوک|موفق|موفقیت امیز|ناموفق|غیر ?مجاز)(?: به حساب)?|""" +
                    """تلاش (?:ناموفق|مشکوک) برای ورود|ورود به حساب(?: شما)?$NEAR (?:شناسایی|انجام|ثبت) $COMPLETED|""" +
                    """(?:ورود|لاگین) از (?:دستگاه|مکان|مرورگر|ای پی)(?: جدید)?|دسترسی (?:مشکوک|غیر ?مجاز) به حساب|""" +
                    """(?:رمز ?عبور|گذرواژه)(?: شما)?$NEAR (?:تغییر (?:کرد|یافت)|(?:تغییر داده|بازیابی|بازنشانی) $COMPLETED)|""" +
                    """(?:درخواست|تایید) (?:تغییر|بازنشانی|بازیابی) (?:رمز(?: ?عبور)?|گذرواژه|حساب)(?: شما)?|""" +
                    """(?:برای|جهت) حفظ امنیت (?:حساب|پنل)(?: کاربری)?(?: خود| شما)?$NEAR """ +
                    """فقط از (?:طریق )?(?:سایت|وب ?سایت|درگاه|اپلیکیشن) (?:رسمی|اصلی)|""" +
                    """ادرس (?:واریز|کیف ?پول(?: ?های)?)(?: شما| ?تان)?$NEAR """ +
                    """(?:تغییر (?:کرد|یافت)|(?:به ?روز ?رسانی|اپدیت|غیر ?فعال|باطل|عوض) $COMPLETED)|""" +
                    """(?:new|suspicious|successful|failed|unauthorized|unusual) (?:log[ -]?in|sign[ -]?in)|""" +
                    """(?:log[ -]?in|sign[ -]?in) (?:attempt|detected|from|failed|successful|activity)|you (?:logged|signed) in|""" +
                    """your (?:password|account) (?:was |has been )?(?:changed|reset|recovered)|""" +
                    """(?:password reset (?:was )?requested|suspicious activity (?:on|in) (?:your )?account)""",
            ),
            phrase(
                """در صورت عدم (?:تغییر رمز|تشخیص این ورود)|اگر (?:این ورود|شما (?:وارد|درخواست نکرده اید))|""" +
                    """اگر شما نبودید|if (?:this was not|this wasn't|that wasn't) you""",
            ),
        ),
        EssentialRule(
            ClassificationReason.ORDER_UPDATE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:سفارش(?:تان| تان| شما)?|مرسوله(?: پستی)?|بسته پستی|خرید شما)$NEAR """ +
                    """(?:(?:ثبت|تایید|ارسال|لغو|تحویل(?: داده)?|دریافت) $COMPLETED|""" +
                    """اماده (?:ارسال|تحویل)|در (?:راه|مسیر(?: ارسال)?|حال (?:ارسال|پردازش|بسته بندی))|تحویل پست)|""" +
                    """(?:بلیت|بلیط|رزرو|جلسه)(?: (?:پرواز|قطار|اتوبوس|تور|اقامتگاه|هتل|جلسه))? (?:شما|تان)""" +
                    """$NEAR (?:صادر|رزرو|تایید|ثبت|لغو) $COMPLETED|""" +
                    """(?:سفر|درخواست (?:خودرو|تاکسی|سفر))(?: شما|تان)$NEAR """ +
                    """(?:(?:ثبت|تایید|لغو) $COMPLETED|به پایان رسید|راننده (?:رسیده|در مسیر است))|""" +
                    """ثبت ?نام(?: شما|تان) در (?:دوره|کلاس|مسابقه|وبینار|المپیاد|المپیک|بوت ?کمپ|نمایشگاه|رویداد|جشنواره)""" +
                    """$NEAR (?:تایید|ثبت|تکمیل|لغو|انجام) $COMPLETED|""" +
                    """(?:وبینار|کلاس|جلسه|رویداد|نمایشگاه|پخش زنده|لایو)$NEAR (?:لغو $COMPLETED|به تعویق افتاد|تغییر زمان یافت)|""" +
                    """(?:بار|محموله|مرسوله)(?: (?:شما|تان|سفارشی))$NEAR """ +
                    """(?:(?:ترخیص|بارگیری|تخلیه|توزیع|تحویل داده) $COMPLETED|به انبار رسید|در گمرک است)|""" +
                    """(?:کد|شماره|شناسه|بارکد) (?:رهگیری|پیگیری|مرسوله|بارنامه)$FIELD[0-9]{5,24}|""" +
                    """(?:your )?(?:order|shipment|parcel) (?:was |has been |is )?""" +
                    """(?:confirmed|placed|shipped|dispatched|delivered|cancelled|canceled|out for delivery|on (?:its|the) way)|""" +
                    """delivery (?:attempt|failed|scheduled|rescheduled)|tracking (?:number|id)$FIELD[a-z0-9-]{5,30}""",
            ),
            phrase(
                """(?:شماره|شناسه) (?:سفارش|مرسوله)$FIELD[0-9]{3,24}|""" +
                    """(?:وضعیت|پیگیری) (?:سفارش|مرسوله) (?:شما|تان)|سفارش(?:تان| تان| شما) (?:به شماره|به مقصد|به دست)|""" +
                    """(?:سفارش شما|مرسوله شما)$NEAR (?:در تاریخ|تا ساعت) [0-9]{1,4}|""" +
                    """^(?:سفارش(?:تان| تان| شما)|مرسوله شما) *[:：]?$|""" +
                    """(?:order|shipment) (?:number|id)$FIELD[a-z0-9-]{4,30}""",
            ),
        ),
        EssentialRule(
            ClassificationReason.BILLING_UPDATE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:قبض(?: (?:اب|برق|گاز|تلفن))?|صورت ?حساب|فاکتور)$NEAR """ +
                    """(?:(?:صادر|ایجاد|پرداخت|ثبت) $COMPLETED|مبلغ قابل پرداخت|مهلت پرداخت|سررسید|پرداخت نشده)|""" +
                    """شناسه (?:قبض|پرداخت)$FIELD[0-9]{6,24}|(?:مبلغ قابل پرداخت|بدهی قبض)$FIELD$AMOUNT|""" +
                    """(?:بدهی|قبض|صورت ?حساب) (?:میان دوره|پایان دوره)(?: (?:خط|شماره|سیم ?کارت) شما)?""" +
                    """$NEAR(?:مبلغ$FIELD$AMOUNT|$AMOUNT *(?:ریال|تومان))|""" +
                    """(?:invoice|bill) (?:is |was |has been )?(?:issued|paid|unpaid|overdue|due)|""" +
                    """(?:invoice|billing) (?:number|id)$FIELD[a-z0-9-]{4,30}|payment (?:due|received|confirmed|failed)""",
            ),
        ),
        EssentialRule(
            ClassificationReason.MOBILE_SERVICE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:بسته(?: های)? (?:اینترنت(?:ی)?|مکالمه|ترکیبی|فعال|رزرو)|بسته(?: تان|تان| شما)|اینترنت همراه|""" +
                    """(?:حجم|ترافیک)(?: بسته| اینترنت)?|اعتبار (?:سیم ?کارت|بسته|شارژ)|شارژ سیم ?کارت)$NEAR """ +
                    """(?:(?:فعال|خریداری|تمدید|رزرو) $COMPLETED|فعال (?:است|می ?باشد)|$EXPIRY|""" +
                    """(?:باقی ?مانده|باقی ?ماند|باقی است)|کمتر از [0-9]{1,5} *(?:گیگابایت|مگابایت|درصد|تومان|ریال))|""" +
                    """(?:حجم|ترافیک|اعتبار) باقی ?مانده(?: (?:اینترنت|بسته|سیم ?کارت))?$FIELD$AMOUNT|""" +
                    """بسته (?:فعال|رزرو شده)$FIELD$AMOUNT|""" +
                    """بسته (?:[0-9]{1,5} *(?:دقیقه|ساعت|گیگ(?:ابایت)?|مگابایت)(?:ی)?|هدیه)$NEAR """ +
                    """(?:فعال|خریداری|تمدید|رزرو|لغو) $COMPLETED|""" +
                    """(?:سیم ?کارت(?: هوشمند| اعتباری| دایمی)?|خط) (?:شما|تان)""" +
                    """$NEAR (?:یک ?طرفه|دو ?طرفه|قطع|وصل|شارژ|مسدود|رفع مسدودی) $COMPLETED|""" +
                    """خرید شارژ (?:برای |پس از درخواست )?(?:شما|سیم ?کارت شما)$NEAR (?:موفق بود|(?:ثبت|انجام|تایید) $COMPLETED)|""" +
                    """تمدید خودکار (?:بسته|سرویس) (?:شما|تان)$NEAR (?:لغو|غیر ?فعال) $COMPLETED|""" +
                    """(?:اینترنت|تلفن|شبکه|خط)(?: (?:ثابت|همراه|منطقه))?$NEAR """ +
                    """(?:به دلیل|به علت) (?:عملیات|تعمیرات|اختلال)$NEAR (?:قطع|مختل|از دسترس خارج) (?:می ?شود|شده است|شد)|""" +
                    """(?:mobile|internet|data) (?:package|bundle|plan|allowance) """ +
                    """(?:is |was |has been )?(?:activated|renewed|expired|expires|expiring|runs out|remaining)|""" +
                    """(?:mobile|data|airtime) balance (?:is )?(?:low|remaining|insufficient)""",
            ),
            phrase(
                """(?:حجم|اعتبار) باقی ?مانده (?:بسته|اینترنت|سیم ?کارت)|""" +
                    """(?:لیست |فهرست )?بسته ?های (?:فعال|رزرو شده)(?: شما| ?تان)|گزارش مصرف (?:اینترنت|بسته)(?: شما| ?تان)|""" +
                    """(?:اتمام|انقضای|پایان اعتبار) (?:بسته|اینترنت) (?:شما|تان)|remaining (?:data|mobile allowance)""",
            ),
        ),
        EssentialRule(
            ClassificationReason.HOSTING_UPDATE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:هاست|میزبانی|دامنه|سرور)(?: (?:شما|تان))?$NEAR """ +
                    """(?:$EXPIRY|(?:تمدید|تعلیق|فعال) $COMPLETED)|""" +
                    """(?:your )?(?:hosting|domain|server) (?:is |was |has been )?(?:expires?|expired|expiring|renewed|suspended)|""" +
                    """(?:انقضای|اتمام اعتبار|تاریخ انقضای) (?:هاست|دامنه|سرور) (?:شما|تان)""",
            ),
        ),
        EssentialRule(
            ClassificationReason.ACCOUNT_STATUS,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:سرویس|اشتراک|عضویت|حساب(?: کاربری)?)(?:تان| (?:شما|تان|فعال))?$NEAR """ +
                    """(?:(?:تمدید|فعال|غیر ?فعال|مسدود|رفع مسدودی|تعلیق|تایید|به روز ?رسانی|بسته|لغو) $COMPLETED|$EXPIRY)|""" +
                    """(?:یاداوری (?:انقضا|تمدید)|پایان اعتبار) (?:سرویس|اشتراک|عضویت) (?:شما|تان)|""" +
                    """(?:اشتراک|سرویس) (?:فروشگاه |سایت |پنل )?(?:شما|تان)$NEAR در حال اتمام(?: است)?|""" +
                    """(?:سرویس|اشتراک|عضویت)(?: شما|تان)?$NEAR دار(?:د|ه) تموم می ?ش(?:ه|ود)|""" +
                    """(?:کمتر از )?[0-9]{1,3} *روز تا (?:پایان|اتمام) (?:سرویس|اشتراک|عضویت)$NEAR باقی ?م(?:انده|ونده)|""" +
                    """همکاری در فروش (?:برای شما|(?:برای )?(?:حساب(?: کاربری)?|پنل) شما)$NEAR (?:فعال|غیر ?فعال) $COMPLETED|""" +
                    """(?:اوای انتظار|اهنگ پیشواز)(?:تان| شما)$NEAR (?:فعال|تمدید|لغو|غیر ?فعال) $COMPLETED|""" +
                    """(?:لغو|فعال ?سازی|تمدید) (?:اشتراک |سرویس )?(?:اوای انتظار|اهنگ پیشواز)$NEAR """ +
                    """(?:موفقیت امیز بود|با موفقیت (?:انجام|ثبت) $COMPLETED)|""" +
                    """your (?:account|service|subscription|membership) (?:is |was |has been )?""" +
                    """(?:activated|deactivated|suspended|locked|unlocked|verified|updated|closed|cancelled|canceled|renewed|expired|expiring|expires)|""" +
                    """your (?:subscription|membership|service) (?:ends|renews)(?: on| in)?""",
            ),
            phrase(
                """(?:تاریخ|موعد) (?:تمدید|پایان|انقضای) (?:سرویس|اشتراک|عضویت)(?: (?:شما|تان))?|""" +
                    """(?:اعتبار|وضعیت) (?:اشتراک|عضویت) شما$FIELD[0-9]|subscription (?:expiry|expiration|renewal) date""",
            ),
        ),
        EssentialRule(
            ClassificationReason.SUPPORT_UPDATE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:تیکت|درخواست پشتیبانی|درخواست شما)$NEAR """ +
                    """(?:پاسخ (?:داده|ثبت|ارسال) $COMPLETED|پاسخ جدید|در حال بررسی|(?:ثبت|بسته|حل) $COMPLETED)|""" +
                    """(?:به تیکت|به درخواست شما)$NEAR پاسخ (?:داده|ارسال) $COMPLETED|""" +
                    """(?:your )?(?:support ticket|support request) (?:was |has been )?(?:updated|resolved|closed|received|answered)""",
            ),
            phrase("""(?:شماره|شناسه) تیکت$FIELD[0-9]{3,20}|support ticket (?:id|number)$FIELD[0-9]{3,20}"""),
        ),
        EssentialRule(
            ClassificationReason.EDUCATION_UPDATE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:کارنامه|نتیجه(?: ی)? (?:ازمون|امتحان)|کارت ورود به جلسه) (?:شما|دانش ?اموز(?: شما)?|فرزندتان)$NEAR """ +
                    """(?:منتشر|اماده|صادر|ارسال) $COMPLETED|""" +
                    """(?:غیبت|تاخیر) (?:دانش ?اموز|فرزند(?: شما|تان))$NEAR (?:ثبت|گزارش) $COMPLETED|""" +
                    """(?:مدرسه(?: فرزند شما)?|مدارس(?: منطقه| شهرستان| استان)?)$NEAR """ +
                    """(?:امروز|فردا|به دلیل|به علت)$NEAR تعطیل (?:است|خواهد بود|اعلام شد)|""" +
                    """(?:سررسید|موعد پرداخت|یاداوری پرداخت) شهریه (?:شما|دانشجو|دانش ?اموز)""",
            ),
        ),
        EssentialRule(
            ClassificationReason.UTILITY_UPDATE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:قطعی|قطع) (?:اب|برق|گاز)(?: (?:شرب|منطقه|محله|مشترکین))?$NEAR """ +
                    """(?:از ساعت [0-9]{1,2}|تا ساعت [0-9]{1,2}|به (?:علت|دلیل) (?:تعمیرات|عملیات|شکستگی|نشت))|""" +
                    """(?:اب|برق|گاز) (?:منطقه|محله|مشترکین)$NEAR """ +
                    """به (?:علت|دلیل) (?:تعمیرات|عملیات|شکستگی|نشت)$NEAR قطع (?:می ?شود|خواهد شد|شده است)""",
            ),
        ),
        EssentialRule(
            ClassificationReason.PUBLIC_SERVICE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:ابلاغیه(?: الکترونیک(?:ی)?)?|دادخواست|اخطاریه|احضاریه|پرونده قضایی|جریمه رانندگی|اظهارنامه(?: مالیاتی)?)$NEAR """ +
                    """(?:(?:صادر|ثبت|ارسال|ابلاغ|تایید|رد|دریافت) $COMPLETED|اماده مشاهده|چاپ شده|مهلت (?:اعتراض|پرداخت)|در حال بررسی)|""" +
                    """(?:شماره|شناسه) (?:ابلاغیه|دادخواست|پرونده|پیگیری مالیاتی)$FIELD[0-9]{5,24}|""" +
                    """(?:court notice|tax notice|government application|case filing) (?:was |has been )?(?:issued|approved|rejected|filed|received)""",
            ),
            phrase(
                """(?:ابلاغیه|اخطاریه|اجراییه) (?:جدید|الکترونیک(?:ی)?)|(?:پیگیری|وضعیت) پرونده (?:شما|قضایی)|""" +
                    """مهلت (?:تسلیم اظهارنامه|اعتراض به جریمه)|court (?:summons|hearing) (?:on|at)""",
            ),
        ),
        EssentialRule(
            ClassificationReason.MEDICAL_UPDATE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:نوبت(?: (?:ویزیت|شما))?|ویزیت (?:انلاین )?شما|وقت معاینه|جواب ازمایش|نتیجه ازمایش|نسخه(?: الکترونیک(?:ی)?)?)$NEAR """ +
                    """(?:(?:ثبت|تایید|رزرو|لغو|اماده|ارسال) $COMPLETED|اماده (?:دریافت|مشاهده)(?: است)?|""" +
                    """به نام|ساعت [0-9]{1,2}:[0-9]{2})|یاداوری نوبت (?:شما|ویزیت)|""" +
                    """(?:your )?(?:appointment|visit|prescription|(?:lab |test )?results?) (?:is |was |has been )?""" +
                    """(?:confirmed|cancelled|canceled|booked|scheduled|ready|rescheduled)""",
            ),
            phrase(
                """نوبت (?:شما|تان) (?:در تاریخ|روز|ساعت|با دکتر|(?:فردا|امروز) ساعت)|""" +
                    """(?:کد|شماره) (?:نسخه|پیگیری نوبت)$FIELD[0-9]{3,24}|""" +
                    """(?:your appointment|appointment reminder) (?:on|at|with)""",
            ),
        ),
        EssentialRule(
            ClassificationReason.INSURANCE_UPDATE,
            ProtectionSignal.SERVICE,
            phrase(
                """(?:بیمه ?نامه(?: (?:شما|تان))?|پرونده خسارت|گزارش خسارت|حق بیمه شما)$NEAR """ +
                    """(?:(?:صادر|ثبت|تمدید|تایید|پرداخت|واریز|رد) $COMPLETED|$EXPIRY|مهلت پرداخت)|""" +
                    """(?:شماره|شناسه) (?:بیمه ?نامه|پرونده خسارت)$FIELD[0-9]{5,24}|""" +
                    """(?:your )?(?:insurance policy|insurance claim) (?:was |has been |is )?""" +
                    """(?:issued|approved|rejected|filed|received|renewed|expires?|expired)""",
            ),
        ),
        EssentialRule(
            ClassificationReason.PERSONAL_CONVERSATION,
            ProtectionSignal.PERSONAL,
            phrase(
                """(?:برام|برات|بهت|بهم)$NEAR (?:بفرست|فرستادم|بگو|گفتم|میام|بیا|بگیرم|بخری|خریدم)|""" +
                    """(?:بفرست|بگو|بگیر|خریدم|خریدی|فرستادم|گفتم) (?:برام|برات|بهت|بهم)|""" +
                    """(?:بیا|میام|میای) (?:خونه|پیشم|پیشت)|(?:کجایی|رسیدی|خونه ای)(?: عزیزم)?|""" +
                    """(?:زنگ بزن|تماس بگیر) (?:بهم|به من|وقتی|هر وقت)|خرید(?:م|ی) رو$NEAR (?:کردم|کردی|بگیر)|""" +
                    """(?:can|could) you$NEAR (?:for me|for us|tell me|let me know)|let me know (?:once|when) you|""" +
                    """(?:salam|salaam)$NEAR (?:kojayi|kojaei|mersi|miam|biam)""",
            ),
        ),
    )
}
