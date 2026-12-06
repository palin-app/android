package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object StructuredServiceNotices {
    private val patientPrescription = phrase(
        """نسخه(?: (?:دارویی|درمانی|الکترونیک(?:ی)?)){0,2} (?:شما|تان)|نسخه (?:دارویی|الکترونیکی) بیمار""",
    )
    private val prescriptionTrace = phrase(
        """(?:کد|شماره|شناسه) ?(?:پیگیری|رهگیری|نسخه) *[:=：]? *[0-9]{4,24}""",
    )
    private val prescriptionEvent = phrase(
        """تجویز (?:شد(?:ه(?: است)?)?|گردید)|(?:تحویل|ارایه) دارو|دارو (?:تحویل|ارایه) شد|""" +
            """ثبت (?:تجویز|نسخه)|توسط (?:دکتر|پزشک)""",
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

    fun detect(message: ClassificationText): ClassificationReason? {
        val text = message.lines
        return when {
            patientPrescription.containsMatchIn(text) && prescriptionTrace.containsMatchIn(text) &&
                prescriptionEvent.containsMatchIn(text) ||
                message.hasLink && prescriptionAccess.containsMatchIn(text) && clinicalRecordExpiry.containsMatchIn(text) ->
                ClassificationReason.MEDICAL_UPDATE
            serviceEstimate.containsMatchIn(text) && workOrder.containsMatchIn(text) &&
                dispatchDetails.containsMatchIn(text) && text.lineSequence().any { EssentialRules.receiptDate.matches(it.trim()) } ->
                ClassificationReason.SUPPORT_UPDATE
            else -> null
        }
    }
}
