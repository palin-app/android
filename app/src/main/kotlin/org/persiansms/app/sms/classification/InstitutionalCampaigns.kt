package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object InstitutionalCampaigns {
    private val occasion = Cue(phrase(
        """(?:هفته|روز|بزرگداشت|گرامیداشت) (?:فراجا|پلیس|نیروی انتظامی|فرماندهی (?:کل )?انتظامی|""" +
            """نظم و امنیت(?: اجتماعی)?|قانون اساسی|مرزبان(?:ی|ان)|ارتش|معلم|دانشجو|پرستار|کارگر|داوطلب|""" +
            """(?:ملی|جهانی) [\p{L}]{2,20})|نوروز|سال نو|عید(?: فطر| غدیر| قربان)?|یلدا|ماه رمضان""",
    ), 4)
    private val greeting = Cue(phrase(
        """(?:مبارک|گرامی|خجسته) باد|تبریک (?:عرض می ?کنیم|می ?گوییم|به (?:کارکنان|مرزبانان|همکاران|نیروهای))|""" +
            """(?:برای شما|برایتان) (?:ارزوی|ارزومندیم)|برای(?:تان|تون) ارزومندیم|""" +
            """(?:عرض|تقدیم) (?:تبریک|شادباش)|شادی و سلامتی ارزو می ?کنیم""",
    ), 3)
    private val personalRecipient = phrase(
        """(?:مامان|بابا|مادر|پدر|خواهر|برادر|عمو|خاله|دایی|عمه|همسر)(?:م)? (?:جان|عزیزم)|دوست خوبم|عزیز دلم""",
    )
    private val institutionalOccasion = Cue(phrase(
        """(?:هفته|روز|بزرگداشت|گرامیداشت) (?:فراجا|پلیس|نیروی انتظامی|فرماندهی (?:کل )?انتظامی|""" +
            """نظم و امنیت(?: اجتماعی)?|قانون اساسی|مقام پلیس|مرزبانی)|""" +
            """(?:فرماندهی کل انتظامی|پلیس مقتدر)""",
    ), 4)
    private val organization = Cue(phrase(
        """روابط عمومی|از طرف (?:باشگاه|موسسه|دانشگاه|شرکت|فروشگاه)|""" +
            """(?:شرکت|گروه صنعتی|دانشگاه|انجمن|موسسه|فروشگاه|کارگزاری|بانک|کلینیک|رستوران|داروخانه|""" +
            """مجتمع تجاری|نمایندگی|باشگاه مشتریان|مرکز اموزشی) [\p{L}]{2,22}""",
    ), 3)
    private val civicSlogan = Cue(phrase(
        """(?:رافت|مهر) و مهربانی|وفاق ملی|نظم و امنیت اجتماعی|اقتدار و امنیت|خدمت به مردم|همبستگی ملی|""" +
            """به همه (?:کارکنان|مرزبانان|نیروهای انتظامی)|ستون(?: های)? استوار امنیت|مشارکت مردمی|ارامش عمومی""",
    ), 3)
    private val statement = Cue(phrase(
        """بیانات (?:مهم|زنده)|سخنرانی (?:مهم|زنده)|پیام (?:رئیس ?جمهور|رهبر|نامزد انتخاباتی)|""" +
            """(?:بیانیه|مواضع) (?:سیاسی|انتخاباتی|رسمی)|(?:حضور میلیونی|همه با هم) در (?:انتخابات|راهپیمایی|تجمع)""",
    ), 4)
    private val broadcast = Cue(phrase(
        """(?:پخش(?: می ?شود)?|ببینید|بشنوید) از شبکه|از شبکه [\p{L}]{2,14}|پخش زنده|""" +
            """روی انتن|از رسانه ملی|پخش سراسری|اخبار (?:سراسری|انتخابات)""",
    ), 3)
    private val mobilization = Cue(phrase(
        """حضور میلیونی(?: و چشمگیر)? مردم|اتحاد مقدس|همه با هم در (?:راهپیمایی|تجمع)""",
    ), 4)
    private val massFrame = Cue(phrase(
        """در سراسر (?:ایران|کشور)|در (?:تمام|همه) استان(?: های)?|حضور سراسری|علیه تروریسم|مردم سراسر""",
    ), 3)
    private val publicEvent = Cue(phrase(
        """جشن (?:بزرگ|مردمی|میلاد)|به مناسبت (?:میلاد|ولادت)|مراسم (?:بزرگداشت|زیارت|عزاداری)|""" +
            """جشنواره (?:مذهبی|فرهنگی|مردمی|محلی)|مهمانی (?:بزرگ|مردمی)|فراخوان (?:عمومی|مردمی)|""" +
            """(?:جمع ?اوری نذورات|پویش کمک|اطعام|مشارکت در تهیه غذا)""",
    ), 3)
    private val attendance = Cue(phrase(
        """اعلام حضور|دعوت (?:به حضور|به شرکت|عمومی)|حضور (?:یابید|به هم رسانید)|""" +
            """منتظر حضور(?: شما|تون)?|همه دعوتید|از عموم(?: مردم)? دعوت|عدد *[0-9]{1,4} *(?:را|رو)? *""" +
            """(?:ارسال کنید|بفرستید)|مشارکت کنید|کمک کنید|به (?:پویش|جمع ما) بپیوندید""",
    ), 3)
    private val schedule = Cue(phrase(
        """ساعت *[0-9]{1,2}(?::[0-9]{2})?|[0-9]{1,2} *(?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|""" +
            """مهر|ابان|اذر|دی|بهمن|اسفند)|[0-9]{1,2} *(?:صبح|ظهر|عصر|شب)|""" +
            """محل(?: برگزاری)? *[:：]|زمان(?: برگزاری)? *[:：]|مکان(?: برگزاری)? *[:：]|""" +
            """در (?:مسجد|حسینیه|مصلی|سالن|میدان|نمایشگاه) [\p{L}]{2,20}|شماره کارت *[:：] *[0-9]{12,19}""",
    ), 2)
    private val event = Cue(phrase(
        """(?:جشنواره|المپیک|نمایشگاه) (?:فناوری|نواوری|استارتاپی)|اینوتکس|(?:ریسرچ|استارت ?اپ) پیچ|""" +
            """رویداد (?:سرمایه گذاری|استارتاپی|فناوری|کارافرینی)|تجاری ?سازی فناوری|""" +
            """(?:وبینار|کارگاه|همایش) (?:تخصصی|اموزشی|رایگان)|رویداد (?:اموزشی|دانش ?بنیان)""",
    ), 3)
    private val eventInvitation = Cue(phrase(
        """مخاطب (?:جشنواره|رویداد)(?: [\p{L}]{2,18}){0,3} باشید|دعوت به (?:حضور|شرکت)|ثبتنام (?:کنید|اغاز شد|برای حضور)|""" +
            """جزئیات (?:و ثبتنام|رویداد)|مشاهده (?:برنامه|جزییات)|برای (?:حضور|شرکت|ثبتنام)|""" +
            """به (?:رویداد|جشنواره) بپیوندید|بلیت(?: را)? (?:بگیرید|تهیه کنید)|""" +
            """پخش زنده|دنبال کنید|(?:ببینید|مشاهده) *[:：]""",
    ), 3)
    private val openCall = Cue(phrase(
        """فراخوان (?:ارسال|دریافت|پذیرش) (?:طرح|ایده|اثر|مقاله)|""" +
            """(?:مهلت|فرصت) ارسال (?:طرح|ایده|اثر|مقاله)|ثبتنام (?:عمومی|ازاد)|""" +
            """open call for (?:proposals|submissions)|call for (?:papers|entries)""",
    ), 2)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(occasion, greeting, organization) ||
            (!personalRecipient.containsMatchIn(evidence.text) &&
                (evidence.matches(institutionalOccasion, greeting) || evidence.matches(institutionalOccasion, civicSlogan))) ->
            ContextualPromotions.Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.BRAND_OUTREACH)
        evidence.matches(statement, broadcast, schedule) || evidence.matches(mobilization, massFrame) ||
            evidence.matches(publicEvent, attendance, schedule) ||
            evidence.matches(publicEvent, attendance, organization, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.EVENT_INVITATION)
        evidence.matches(event, eventInvitation, schedule) || evidence.matches(event, eventInvitation, organization, WEB) ||
            evidence.matches(event, eventInvitation, openCall) ->
            ContextualPromotions.Match(ClassificationReason.EVENT_INVITATION, ClassificationReason.BRAND_OUTREACH)
        else -> null
    }
}
