package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object AccountNotices {
    private const val MONEY = """[0-9][0-9.,،٬ ]{1,20} *(?:هزار |میلیون )?(?:ریال|تومان)"""
    private const val DATE = """[0-9]{2,4} *[/.-] *[0-9]{1,2} *[/.-] *[0-9]{1,4}"""
    private const val COMPLETE = """(?:شد(?:ه(?: است)?)?|گردید(?:ه(?: است)?)?)"""
    private const val PERSONAL = """(?:شما|تان|تون)"""
    private const val FIELD = """ *[:：=،]? *"""
    private const val LOCAL = """[^.!؟؛;\n]{0,82}?"""
    private const val PLAN_DETAILS = """(?:[^.!؟؛;\n]|(?<=[0-9])\.(?=[0-9])){0,156}?"""

    private val debtAmount = phrase(
        """(?:مبلغ|مانده) (?:قسط|اقساط|بدهی)(?: معوق)? $PERSONAL$FIELD$MONEY(?: است)?|""" +
            """(?:قسط|اقساط) $PERSONAL به مبلغ$FIELD$MONEY""",
    )
    private val debtCollection = phrase(
        """(?:پرداخت|تسویه) (?:انلاین |اینترنتی |بدون جریمه )?(?:بدهی|قسط|اقساط)|""" +
            """(?:بدهی|قسط|اقساط) (?:خود|$PERSONAL) (?:را )?(?:پرداخت|تسویه)|""" +
            """(?:مهلت|سررسید|رسید) (?:پرداخت|تسویه)""",
    )
    private val personalLine = phrase("""(?:اینترنت|اعتبار (?:حساب|بسته|سیم ?کارت))(?: اصلی)?(?: و اینترنت)? $PERSONAL""")
    private val depleting = phrase(
        """(?:رو به|در حال|نزدیک به) (?:پایان|اتمام|تمام شدن)|به (?:پایان|اتمام) رسید|""" +
            """اعتبار$LOCAL (?:کافی نیست|در حال اتمام است)""",
    )
    private val serviceCutoff = phrase(
        """(?:پیشگیری|جلوگیری) از قطع(?:ی)?|(?:اینترنت|خدمت|سرویس)$LOCAL (?:قطع|محدود|غیرفعال) (?:می ?شود|خواهد ?شد)|""" +
            """(?:احتمال|هشدار|خطر) (?:قطع|غیرفعال شدن)""",
    )
    private val datedPackage = phrase(
        """(?:بسته|طرح) $PLAN_DETAILS(?:تا(?: تاریخ)? |اعتبار تا )$DATE""" +
            """(?: (?:ساعت )?[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)?[ ،,:]*(?:با موفقیت )?(?:فعال|تمدید) $COMPLETE|""" +
            """(?:بسته|طرح) $LOCAL(?:فعال|تمدید) $COMPLETE[ ،,:]*(?:و )?(?:تا(?: تاریخ)? |اعتبار تا )$DATE""",
    )
    private val packageDetail = phrase(
        """[0-9]{1,5} *(?:گیگ(?:ابایت)?|مگابایت|دقیقه|gb|mb)|$MONEY|(?:بسته|طرح) (?:اینترنت|مکالمه) $PERSONAL""",
    )
    private val postedAllowance = phrase(
        """(?:[0-9]{1,5}(?:[.٫][0-9]{1,3})?|یک|دو|سه|چهار|پنج|نیم) *(?:گیگ(?:ابایت)?|مگابایت|دقیقه) (?:اینترنت |مکالمه )?(?:هدیه|اضافی)""" +
            """$LOCAL به (?:سیم ?کارت|خط|حساب|بسته) $PERSONAL$LOCAL(?:تعلق گرفت|اضافه $COMPLETE|اختصاص (?:یافت|داده $COMPLETE))""",
    )
    private val retrospectiveAllowance = phrase(
        """(?:در|طی) (?:هفته|ماه|دوره) (?:قبل|گذشته)[ ،:]*(?:مبلغ )?[0-9]{1,5} *(?:گیگ(?:ابایت)?|مگابایت|دقیقه) """ +
            """(?:اینترنت |مکالمه )?هدیه به (?:شما|خط(?:تان)?|سیم ?کارت(?:تان)?) (?:تعلق گرفت|اضافه $COMPLETE|اختصاص یافت)""",
    )
    private val convertedSim = phrase(
        """(?:سیم ?کارت|خط)(?: اعتباری)? $PERSONAL$LOCAL(?:با موفقیت )?(?:دایمی|دائمی) $COMPLETE|""" +
            """(?:سیم ?کارت|خط) $PERSONAL$LOCAL به (?:سیم ?کارت |خط )?(?:دایمی|دائمی)$LOCAL(?:تبدیل|منتقل) $COMPLETE|""" +
            """بسته$LOCAL $PERSONAL$LOCAL از (?:حساب|خط|سیم ?کارت)$LOCAL به (?:حساب |خط )?(?:دایمی|دائمی)$LOCAL""" +
            """(?:انتقال (?:یافت(?:ه است)?|داده $COMPLETE)|منتقل $COMPLETE)""",
    )
    private val panelExpiry = phrase(
        """(?:پنل|سامانه|سرویس) (?:پیامک(?:ی)?|ارسال پیامک) $PERSONAL[ :،]*(?:در استانه انقضا (?:قرار دارد|است)|""" +
            """در حال (?:اتمام|انقضا)(?: است)?|منقضی (?:$COMPLETE|خواهد ?شد)|(?:در تاریخ |تا )$DATE$LOCAL(?:منقضی|تمام))""",
    )
    private val lastAccountAccess = phrase(
        """(?:اخرین|واپسین) (?:ورود|مراجعه|بازدید|دسترسی|استفاده) $PERSONAL$FIELD$DATE|""" +
            """از (?:اخرین|واپسین) (?:ورود|مراجعه|بازدید|استفاده) $PERSONAL$LOCAL [0-9]{1,4} (?:روز|ماه|سال)""",
    )
    private val accountBalance = phrase(
        """(?:شارژ|مانده|موجودی|اعتبار)(?: حساب)? $PERSONAL$FIELD$MONEY""",
    )
    private val recordedCreditAmount = phrase(
        """(?:واریز(?: مبلغ)?|مبلغ (?:واریز|شارژ))$FIELD$MONEY""",
    )
    private val recordedCreditPosting = phrase(
        """(?:حساب اعتباری|اعتبار حساب)(?: [\p{L}]{1,18}){0,4} $PERSONAL (?:شارژ|افزایش داده|بستانکار) $COMPLETE""",
    )
    private val app = phrase("""اپلیکیشن|برنامه (?:گوشی|موبایل|بانکی)|نسخه (?:فعلی|قدیمی|قبلی)""")
    private val update = phrase("""به ?روز ?رسانی|بروزرسانی|به ?روز کنید|نسخه (?:جدید|تازه) را (?:نصب|دریافت)""")
    private val updatePrerequisite = phrase(
        """(?:برای|جهت) (?:ادامه|تداوم|استمرار|حفظ) (?:استفاده|دسترسی|دریافت)(?: از| به)?|""" +
            """(?:نسخه|اپلیکیشن|برنامه)$LOCAL (?:غیرفعال|غیر ?قابل استفاده|قطع) (?:است|(?:خواهد ?)?شد|می ?شود)|""" +
            """(?:پشتیبانی|امکان استفاده) از نسخه$LOCAL (?:پایان می ?یابد|متوقف می ?شود|به پایان می ?رسد)|""" +
            """(?:لازم|ضروری|الزامی) است$LOCAL (?:تا|قبل از) (?:این |ان )?(?:تاریخ|مهلت)""",
    )
    private val liabilityExpiry = phrase(
        """بیمه(?: ?نامه)? (?:خودرو|بدنه|شخص ثالث|ثالث|اتومبیل)$LOCAL(?:منقضی (?:$COMPLETE|خواهد ?شد|می ?شود)|""" +
            """به پایان (?:رسید|می ?رسد)|اتمام اعتبار|در حال انقضا)|""" +
            """بیمه(?: ?نامه)?(?: خودروی)?$LOCAL(?:پلاک|شماره بیمه)$LOCAL(?:منقضی|انقضا)""",
    )
    private val policyMarker = phrase(
        """شماره (?:بیمه ?نامه|پلاک)|پلاک(?: خودرو)?$FIELD[0-9]{2}|$DATE|""" +
            """[0-9]{2} *[\p{sc=Arabic}]{1,4} *[0-9]{3} *(?:ایران *)?[0-9]{2}|""" +
            """[0-9]{2} *[\p{sc=Arabic}]{1,4} *[0-9]{3}|(?:خودرو|بیمه ?نامه) $PERSONAL""",
    )
    private val waiver = phrase("""(?:بخشودگی|مهلت حذف) (?:جریمه|جرایم) دیرکرد""")
    private val remainingWaiver = phrase("""[0-9]{1,3} *(?:روز|ساعت) تا پایان|(?:باقی|باقیمانده) (?:مانده|است)|مهلت تا $DATE""")
    private val explicitPaymentRequest = phrase(
        """$PERSONAL برای اگهی [^.!؟؛;\n]{3,88}? درخواست پرداخت امن$LOCAL""" +
            """(?:دریافت کردید|(?:کرده|نموده|گرفته|داده|فرستاده|داشته) اید|دارید)|""" +
            """درخواست پرداخت امن$LOCAL برای (?:سفارش|اگهی|معامله)$LOCAL[0-9]{4,24}$LOCAL(?:ارسال|ثبت) $COMPLETE""",
    )
    private val ringbackMembership = phrase(
        """عضویت $PERSONAL در (?:سرویس |خدمات )?(?:اهنگ )?(?:پیشواز|اوای (?:انتظار|تماس))""" +
            """$LOCAL با موفقیت (?:انجام|ثبت|فعال) $COMPLETE""",
    )
    private val registeredEnrollment = phrase(
        """(?:ثبت ?نام|نام ?نویسی) $PERSONAL در (?:برنامه|دوره|ازمون|طرح|کارگاه|وبینار|سهام|همایش) $LOCAL""" +
            """با موفقیت (?:انجام|ثبت|تایید) $COMPLETE""",
    )
    private val enrollmentRecord = phrase(
        """(?:فاکتور|صورت ?حساب|کد پیگیری|شناسه ثبت ?نام|کد داوطلبی)|$DATE|(?:مشاهده|دریافت) رسید""",
    )
    private val scheduledApproval = phrase(
        """(?:درخواست|ثبت ?نام|نام ?نویسی|عضویت|پذیرش|احراز هویت|مدارک|پرونده|صلاحیت|اطلاعات) """ +
            """$PERSONAL (?:برای|در) $LOCAL (?:تایید|تصویب|پذیرفته) $COMPLETE""",
    )
    private val sessionDelivery = phrase(
        """جلسه (?:در|انلاین|توجیهی)|(?:زمان|تاریخ) برگزاری|لینک(?: [\p{L}]{1,15}){0,3} اختصاصی برای شما|""" +
            """(?:روز|تاریخ) $DATE|ساعت [0-9]{1,2}:[0-9]{2}""",
    )
    private val lineReassignment = phrase(
        """(?:تخلیه|سلب امتیاز|واگذاری) (?:شماره|خط|سیم ?کارت|تلفن (?:همراه|ثابت))|""" +
            """(?:شماره|خط|سیم ?کارت|تلفن (?:همراه|ثابت))$LOCAL(?:تخلیه|سلب امتیاز)""",
    )
    private val accountRegistration = phrase(
        """شماره (?:همراه|موبایل|تلفن همراه)(?: فعال)?$LOCAL شماره (?:حساب|شبا)|""" +
            """شماره (?:حساب|شبا)$LOCAL شماره (?:همراه|موبایل|تلفن همراه)""",
    )

    fun detect(message: ClassificationText): ClassificationReason? {
        val text = message.lines
        return when {
            ("قسط" in text || "اقساط" in text || "بدهی" in text) &&
                debtAmount.containsMatchIn(text) && debtCollection.containsMatchIn(text) ->
                ClassificationReason.INSTALLMENT_UPDATE
            "اینترنت" in text && personalLine.containsMatchIn(text) &&
                depleting.containsMatchIn(text) && serviceCutoff.containsMatchIn(text) ->
                ClassificationReason.MOBILE_SERVICE
            "بسته" in text && datedPackage.containsMatchIn(text) && packageDetail.containsMatchIn(text) ||
                "هدیه" in text && message.clauses.any {
                    !EssentialRules.conditions.containsMatchIn(it) &&
                        (postedAllowance.containsMatchIn(it) || retrospectiveAllowance.containsMatchIn(it))
                } ->
                ClassificationReason.MOBILE_SERVICE
            ("دایم" in text || "دائم" in text) && convertedSim.containsMatchIn(text) ->
                ClassificationReason.MOBILE_SERVICE
            else -> otherNotice(text)
        }
    }

    private fun otherNotice(text: String): ClassificationReason? = when {
        "بیمه" in text && liabilityExpiry.containsMatchIn(text) && policyMarker.containsMatchIn(text) ->
            ClassificationReason.INSURANCE_UPDATE
        "دیرکرد" in text && waiver.containsMatchIn(text) && remainingWaiver.containsMatchIn(text) ->
            ClassificationReason.INSTALLMENT_UPDATE
        "حساب" in text && EssentialRules.numberedSubscriber.containsMatchIn(text) &&
            recordedCreditAmount.containsMatchIn(text) && recordedCreditPosting.containsMatchIn(text) ->
            ClassificationReason.FINANCIAL_TRANSACTION
        "پنل" in text && panelExpiry.containsMatchIn(text) || lastAccountAccess.containsMatchIn(text) &&
            accountBalance.containsMatchIn(text) ->
            ClassificationReason.ACCOUNT_STATUS
        app.containsMatchIn(text) && update.containsMatchIn(text) && updatePrerequisite.containsMatchIn(text) ->
            ClassificationReason.ACCOUNT_STATUS
        "پرداخت امن" in text && explicitPaymentRequest.containsMatchIn(text) ->
            ClassificationReason.BILLING_UPDATE
        "عضویت" in text && ringbackMembership.containsMatchIn(text) ->
            ClassificationReason.ACCOUNT_STATUS
        registeredEnrollment.containsMatchIn(text) && enrollmentRecord.containsMatchIn(text) ||
            scheduledApproval.containsMatchIn(text) && sessionDelivery.containsMatchIn(text) ->
            ClassificationReason.EDUCATION_UPDATE
        "بدهی" in text && lineReassignment.containsMatchIn(text) && debtCollection.containsMatchIn(text) ->
            ClassificationReason.MOBILE_SERVICE
        "بیمه" in text && accountRegistration.containsMatchIn(text) && "ثبت اطلاعات" in text ->
            ClassificationReason.ACCOUNT_STATUS
        else -> null
    }
}
