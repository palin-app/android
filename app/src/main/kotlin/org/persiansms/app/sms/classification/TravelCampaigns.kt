package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object TravelCampaigns {
    private const val LINK = ClassificationText.LINK
    private const val STAY = """(?:اقامتگاه|هتل|ویلای?|کلبه|بوم ?گردی)"""
    private val accommodation = Cue(phrase(
        """$STAY(?: ?های(?:ی)?)?|اقامت (?:(?:پنج|5) ?ستاره|نوروزی|لوکس)|جاباما|jabama|hotel stays?""",
    ), 3)
    private val booking = Cue(phrase(
        """رزرو (?:کنید|بفرمایید|نمایید)|(?:برای|لینک) رزرو|رزرو(?: انلاین)? *(?:[:：][ \n]{0,8})?(?=$LINK)|""" +
            """انتخاب کنید|(?:انتخاب|رزرو)(?= $STAY)|جا بگیرید|رزرو زود(?:تر|هنگام)|""" +
            """(?:مشاهده|دیدن) (?:اتاق|ویلا|اقامتگاه)(?: ?های)? (?:موجود|منتخب)|book now""",
    ), 3)
    private val stayOffer = Cue(phrase(
        """بهترین (?:قیمت|نرخ)|(?:قیمت|نرخ) (?:ویژه|رقابتی)|ارزان ترین|تضمین قیمت|رزرو قسطی|""" +
            """(?:تخفیف|هدیه) (?:رزرو|اقامت|اولین سفر)|کد تخفیف|با تخفیف|[0-9]{1,3} *درصد تخفیف|""" +
            """برای تعطیلات(?:تون|تان|ت)?|(?:ظرفیت|اتاق)(?: ?ها)? (?:محدود|رو به اتمام)|در حال پر شدن|""" +
            """(?:تنوع|قیمت|نرخ) بهتر|بی ?جا نمون(?:ید)?|لحظه اخری|تخفیف رزرو زودهنگام|مقایسه قیمت|قیمت تور|""" +
            """(?:ظرفیت|موجودی) (?:رو به اتمام|محدود)|فقط (?:تا|امروز|امشب)|best price|rooms filling""",
    ), 2)
    private val survey = Cue(phrase(
        """در نظرسنجی شرکت کنید|شرکت در نظرسنجی|(?:نظر|بازخورد)(?: ?تان|تون)? (?:را|رو) (?:ثبت کنید|بفرستید|بگویید)""",
    ), 3)
    private val surveyReward = Cue(phrase(
        """کد تخفیف|(?:هدیه|جایزه) (?:برای |با )?(?:رزرو|اقامت)|تخفیف (?:رزرو|اقامت|سفر) بعدی|اعتبار (?:سفر|رزرو)""",
    ), 2)
    private val ride = Cue(phrase(
        """تاکسی (?:انلاین|اینترنتی)|سفر (?:شهری|درون ?شهری|بین ?شهری)|سفر(?: ?های)? (?:بعدی|اول|جدید)(?:ت|تان|تون)?|""" +
            """درخواست خودرو|پیک موتوری|وانت(?: ?بار)?|باربری|اسباب ?کشی|جابجایی|جابه ?جایی|""" +
            """(?:اسنپ|تپسی) (?:خودرو|سفر)|ride ?hailing""",
    ), 3)
    private val rideRequest = Cue(phrase(
        """درخواست (?:خودرو|سفر|ماشین|پیک|وانت) (?:بدهید|بدید|ثبت کنید)|(?:سفر|مسیر)(?:تون|تان|ت)? (?:رو|را) (?:شروع کنید|ثبت کنید)|""" +
            """(?:برای|لینک) درخواست (?:سفر|خودرو|تاکسی)|(?:بریم|بروید) سفر|(?:سفر|تاکسی) بگیرید|""" +
            """از (?:این )?کد (?:استفاده کنید|در سفر استفاده کنید)|""" +
            """(?:ثبت|درخواست) سفر *(?:[:：][ \n]{0,8})?(?=$LINK)|book a ride""",
    ), 3)
    private val rideBenefit = Cue(phrase(
        """کد تخفیف|(?:تخفیف|هدیه|کشبک) (?:سفر|کرایه|اولین سفر)|[0-9]{1,3} *درصد تخفیف|""" +
            """${CommercialTerms.VALUE} تخفیف|اعتبار سفر|سفر ارزان|کرایه کمتر|بدون هزینه ارسال""",
    ), 2)
    private val tour = Cue(phrase(
        """تور (?:مسافرتی|داخلی|خارجی|گروهی|زمینی|هوایی|لحظه اخری)|(?:بسته|پکیج) (?:سفر|مسافرتی)|""" +
            """رزرو ناتمام (?:هتل|اقامتگاه|پرواز|تور)|خرید ناتمام (?:بلیت|پرواز|تور)|اتاق(?: های)? هتل""",
    ), 3)
    private val bookOrComplete = Cue(phrase(
        """رزرو (?:کنید|کنین|کن|بفرمایید|نمایید)|(?:رزرو|خرید)(?:ت|تان|تون)? (?:را |رو )?(?:کامل|تکمیل) کن(?:ید)?|""" +
            """(?:برای|لینک) رزرو *[:：]? *(?=$LINK)|(?:سفارش|ثبتنام) (?:کنید|کنین)|جا بگیرید""",
    ), 3)

    private const val STAY_VALUE = CommercialTerms.VALUE
    private val firstStay = Cue(phrase("""اقامتگاه|هتل|ویلا|رزرو اقامت|مقصد سفر"""), 3)
    private val firstStayCredit = Cue(phrase(
        """$STAY_VALUE (?:اعتبار|تخفیف) (?:اولین|نخستین) رزرو|(?:اعتبار|تخفیف) (?:اولین|نخستین) رزرو""",
    ), 4)
    private val reservationPitch = Cue(phrase(
        """رزرو (?:زودتر|روزهای اخر|از همین امروز|تعطیلات)|(?:اقامتگاه|ویلا|اتاق)(?: را| رو)? بگیرید""",
    ), 4)
    private val bookingValue = Cue(phrase(
        """قیمت بهتر|تنوع (?:بیشتر|و قیمت)|نظرات مثبت و منفی|مقایسه قیمت|بدون معطلی""",
    ), 3)
    private val travelCredit = Cue(phrase(
        """$STAY_VALUE اعتبار|(?:اعتبار|تخفیف) (?:ویژه|تا) $STAY_VALUE|(?:دریافت|درخواست) اعتبار(?= *[:：]|[ \n]{1,8}$LINK)""",
    ), 2)
    private val travelInstallments = Cue(phrase("""(?:در|با) [0-9]{1,2} *قسط|اجاره قسطی|قسطی اجاره کنید"""), 2)

    fun match(evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(firstStay, firstStayCredit, route = WEB) ||
            evidence.matches(firstStay, travelCredit, travelInstallments, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.QUALIFYING_PURCHASE)
        evidence.matches(reservationPitch, bookingValue, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(accommodation, booking, stayOffer, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(tour, bookOrComplete, stayOffer) ||
            evidence.matches(accommodation, bookOrComplete, stayOffer) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(accommodation, survey, surveyReward, WEB) ->
            ContextualPromotions.Match(ClassificationReason.SURVEY_INVITATION, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(ride, rideRequest, rideBenefit, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.DISCOUNT)
        else -> null
    }
}
