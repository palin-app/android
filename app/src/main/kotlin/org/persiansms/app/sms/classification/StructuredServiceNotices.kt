package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object StructuredServiceNotices {
    private val patientPrescription = phrase(
        """نسخه(?: (?:دارو(?:یی)?|درمانی|الکترونیک(?:ی)?)){0,2} (?:شما|تان)|نسخه (?:دارویی|الکترونیکی) بیمار|""" +
            """نسخه (?:دارویی|الکترونیک(?:ی)?)(?: دارو(?:یی)?)?(?= (?:تجویز|ثبت) شد)""",
    )
    private val prescriptionTrace = phrase(
        """(?:کد|شماره|شناسه) ?(?:پیگیری|رهگیری|نسخه)(?: نسخه)? *[:=：]? *[0-9]{4,24}""",
    )
    private val prescriptionEvent = phrase(
        """تجویز (?:شد(?:ه(?: است)?)?|گردید)|(?:تحویل|ارایه) دارو|دارو (?:تحویل|ارایه) شد|""" +
            """ثبت (?:تجویز|نسخه)|توسط (?:دکتر|پزشک)""",
    )
    private val prescriptionDate = phrase("""(?:در تاریخ|مورخ|تاریخ) *[:=：]? *[0-9]{2,4}/[0-9]{1,2}/[0-9]{1,2}""")
    private val prescriptionCoverage = phrase(
        """مبلغ [0-9][0-9.,،٬ ]{1,22} *(?:ریال|تومان) از (?:سوی|طرف)[^.!؟؛;\n]{1,100} """ +
            """پرداخت (?:می ?شود|خواهد شد|می ?گردد|شد|شده است)""",
    )
    private val prescriptionAccess = phrase(
        """مشاهده (?:نسخه(?: (?:دارویی|الکترونیک(?:ی)?))?|توصیه(?: ?های)? پزشک) (?:و توصیه(?: ?های)?)?""" +
            """ *(?:دکتر|پزشک|شما)|(?:مشاهده|دریافت) نسخه تجویز شده""",
    )
    private val clinicalRecordExpiry = phrase(
        """(?:نسخه|پرونده|پیام(?: ?های)? دریافتی)(?: و (?:پیام(?: ?های)? دریافتی|نسخه))? """ +
            """(?:پس از|بعد از) (?:[0-9]{1,3}|یک|دو|سه) *(?:ساعت|روز) (?:حذف|پاک) (?:خواهد شد|خواهند شد|می ?شود|می ?شوند)""",
    )
    private val serviceEstimate = phrase(
        """پیش ?فاکتور(?: ?(?:امداد(?: ?سیار| ?خودرو)?|اعزام|سرویس|تعمیرات))?""",
    )
    private val workOrder = Regex(
        """(?m)^ *(?:شماره|کد|شناسه|سریال) (?:دستور ?کار|درخواست(?: امداد)?|ماموریت(?: امدادی)?|اعزام) *[:=：] *[0-9]{4,24} *$""",
    )
    private val dispatchDetails = Regex(
        """(?m)^ *(?:پیمانکار(?: امدادی)?|امدادگر|کارشناس اعزامی|نشانی(?: محل)?|ادرس(?: محل)?) *[:=：] *\S""",
    )
    private val invoiceIdentity = phrase("""شناسه قبض *[:=：]? *[0-9]{5,24}""")
    private val invoicePaymentId = phrase("""شناسه پرداخت *[:=：]? *[0-9]{5,24}""")
    private val invoiceDue = phrase("""(?:مبلغ (?:قابل )?پرداخت|مبلغ قبض) *[:=：]? *[0-9][0-9.,،٬ ]{1,20} *(?:ریال|تومان)""")
    private val insuranceSubject = phrase("""بیمه ?نامه|بیمه (?:شخص )?ثالث|بیمه بدنه|بیمه تکمیلی""")
    private val insuranceRecord = phrase(
        """(?:شماره|شناسه|کد یکتا) (?:بیمه ?نامه|بیمه) *[:=：]? *[0-9][0-9/-]{4,32}|""" +
            """(?:شماره )?پلاک(?: خودرو)? *[:=：]? *[0-9]{2} *[\p{sc=Arabic}]{1,6} *[0-9]{3} *(?:ایران)? *[0-9]{2}""",
    )
    private val insuranceEvent = phrase(
        """(?:صادر|تمدید) (?:شد(?:ه(?: است)?)?|گردید)|تاریخ [0-9]{2,4}/[0-9]{1,2}/[0-9]{1,2} اعتبار دارد|""" +
            """[0-9]{1,3} *روز تا (?:اتمام|انقضا(?:ی)?|پایان|سررسید)|به اتمام (?:رسید|رسیده|خواهد رسید)|""" +
            """[0-9]{1,3} *روز[^.!؟؛;\n]{0,32}? (?:باقی ?مانده|مانده است)""",
    )
    private val examNotice = phrase("""ورود به ازمون|کارت ورود به جلسه|زمان ازمون|تاریخ ازمون|شرکت در ازمون""")
    private val examRecord = phrase(
        """(?:شماره (?:دانشجویی|داوطلبی|صندلی)|نام کاربری|کد (?:داوطلبی|درس)) *[:=：]? *[a-z0-9][a-z0-9-]{3,25}""",
    )
    private val examSchedule = phrase(
        """(?:تاریخ (?:ازمون|برگزاری)|در تاریخ|مورخ) *[:=：]? *[0-9]{2,4}[/.-][0-9]{1,2}[/.-][0-9]{1,2}""",
    )
    private val accountServiceEvent = phrase(
        """(?:اشتراک|عضویت|اعتبار حساب|موجودی حساب|سرویس فعلی)(?: [\p{L}]{1,20}){0,3} (?:شما|تان) """ +
            """(?:منقضی (?:شد(?:ه(?: است)?)?|گردید)|به (?:پایان|اتمام) رسید(?:ه(?: است)?)?)|""" +
            """(?:موجودی|اعتبار) (?:حساب|کیف ?پول) (?:شما|تان)[^.!؟؛;\n]{0,35}? به اتمام رسید(?:ه(?: است)?)?""",
    )
    private val orderRecord = phrase(
        """(?:شماره|کد|شناسه) (?:رهگیری|سفارش|بلی[تط]|رزرو|تحویل) *[:=：]? *[0-9]{4,24}""",
    )
    private val orderEvent = phrase(
        """(?:بلی[تط]|سفارش|رزرو)(?: [\p{L}]{1,20}){0,5} (?:صادر|ارسال|ثبت|تحویل|تایید) (?:شد(?:ه(?: است)?)?|گردید)|""" +
            """(?:خرید|رزرو|سفارش) (?:شما )?(?:با موفقیت )?انجام (?:شد|گردید)|ادرس تحویل سفارش (?:شما|تان)""",
    )

    private val subscriptionTermActivated = Regex(
        """(?m)^ *(?:اشتراک |عضویت )?(?:[0-9]{1,3}|یک|دو|سه|شش|دوازده) *(?:روزه|ماهه|ساله)""" +
            """(?: شما| ?تان) (?:با موفقیت )?فعال (?:شد(?:ه است)?|گردید)[ .!،]*$""",
    )
    private val requestedServiceDate = phrase(
        """(?:درخواست|ثبت درخواست) (?:امدادگر|امداد خودرو|اعزام کارشناس|سرویس|تعمیرات) """ +
            """(?:توسط|از سوی) شما (?:در تاریخ|مورخ) [0-9]{2,4}[/.-][0-9]{1,2}[/.-][0-9]{1,2}""",
    )
    private val serviceFeedback = phrase("""نظرسنجی|نظر ?سنجی|ثبت نظر|ارزیابی خدمات""")

    fun detect(message: ClassificationText): ClassificationReason? {
        val text = message.lines
        return when {
            patientPrescription.containsMatchIn(text) && prescriptionEvent.containsMatchIn(text) &&
                (prescriptionTrace.containsMatchIn(text) ||
                    prescriptionDate.containsMatchIn(text) && prescriptionCoverage.containsMatchIn(text)) ||
                message.hasLink && prescriptionAccess.containsMatchIn(text) && clinicalRecordExpiry.containsMatchIn(text) ->
                ClassificationReason.MEDICAL_UPDATE
            serviceEstimate.containsMatchIn(text) && workOrder.containsMatchIn(text) &&
                dispatchDetails.containsMatchIn(text) && text.lineSequence().any { EssentialRules.receiptDate.matches(it.trim()) } ->
                ClassificationReason.SUPPORT_UPDATE
            requestedServiceDate.containsMatchIn(text) && serviceFeedback.containsMatchIn(text) ->
                ClassificationReason.SUPPORT_UPDATE
            invoiceIdentity.containsMatchIn(text) && invoicePaymentId.containsMatchIn(text) && invoiceDue.containsMatchIn(text) ->
                ClassificationReason.BILLING_UPDATE
            insuranceSubject.containsMatchIn(text) && insuranceRecord.containsMatchIn(text) && insuranceEvent.containsMatchIn(text) ->
                ClassificationReason.INSURANCE_UPDATE
            examNotice.containsMatchIn(text) && examRecord.containsMatchIn(text) && examSchedule.containsMatchIn(text) ->
                ClassificationReason.EDUCATION_UPDATE
            orderRecord.containsMatchIn(text) && orderEvent.containsMatchIn(text) ->
                ClassificationReason.ORDER_UPDATE
            accountServiceEvent.containsMatchIn(text) || subscriptionTermActivated.containsMatchIn(text) ->
                ClassificationReason.ACCOUNT_STATUS
            else -> null
        }
    }
}
