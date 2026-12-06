package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.CONTACT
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
        """رزرو (?:زودتر|روزهای اخر|از همین امروز|تعطیلات|اخر هفته|وسط هفته)|""" +
            """(?:اقامتگاه|ویلا|اتاق)(?: را| رو)? بگیر(?:ید|ین)?|""" +
            """(?:اکنون|زودتر|همین حالا) رزرو کن(?:ید|ین)?|(?:تخفیف|پیشنهاد) رزرو(?= (?:اقامت|تعطیلات|زودهنگام))""",
    ), 4)
    private val bookingValue = Cue(phrase(
        """قیمت (?:بهتر|مناسب ?تر|اقتصادی|کمتر)|تنوع (?:بیشتر|و قیمت)|نظرات مثبت و منفی|مقایسه قیمت|بدون معطلی|""" +
            """(?:با|همراه) تخفیف|تا [0-9]{1,3} *درصد تخفیف|رزرو قسطی|پایین ?ترین نرخ|""" +
            """قبل از (?:تکمیل ظرفیت|پر شدن)|(?:اتاق|اقامتگاه)(?: ?ها)? (?:هنوز )?جای خالی دار(?:د|ند)""",
    ), 3)
    private val bookingNudge = Cue(phrase(
        """هنوز (?:دیر نشده|فرصت (?:هست|دارید))|بهترین زمان (?:سفر|رزرو)|""" +
            """ظرفیت (?:محدود|رو به اتمام)|قبل از (?:تکمیل ظرفیت|پر شدن)""",
    ), 2)
    private val travelCredit = Cue(phrase(
        """$STAY_VALUE اعتبار|(?:اعتبار|تخفیف) (?:ویژه|تا) $STAY_VALUE|(?:دریافت|درخواست) اعتبار(?= *[:：]|[ \n]{1,8}$LINK)""",
    ), 2)
    private val travelInstallments = Cue(phrase("""(?:در|با) [0-9]{1,2} *قسط|اجاره قسطی|قسطی اجاره کنید"""), 2)

    private val travelProduct = Cue(phrase(
        """تور(?: ?های)?|گشت (?:یک ?روزه|شهری|طبیعت ?گردی|دریایی|تفریحی)|(?:بسته|پکیج) (?:سفر|گردشگری|مسافرتی)|""" +
            """مسافرت (?:گروهی|زمینی|هوایی)|سفر (?:ترکیبی|دور دنیا|داخلی|خارجی)|جهان ?گردی|""" +
            """(?:بلیت|بلیط) (?:هواپیما|پرواز|قطار|اتوبوس|کشتی)|پرواز(?: ?های)? (?:داخلی|خارجی|چارتر|سیستمی)|""" +
            """کروز|کشتی (?:تفریحی|مسافرتی)|اکوتور|اکوتوریسم|کویر ?نوردی|کویر ?گردی|سافاری|""" +
            """(?:گردش|تفریح) (?:یک ?روزه|دریایی)|مدار گردشگری|کاروان (?:مسافرتی|زیارتی)|حج (?:عمره|تمتع)|""" +
            """اربعین|عتبات (?:عالیات|عراق)|سفر (?:تجاری|نمایشگاهی|درمانی|ورزشی|زیارتی)|""" +
            """(?:هتل|اقامتگاه|هاستل|هتل اپارتمان)(?: ?های)?|پرواز به|(?:travel|tour) packages?|cruise""",
    ), 3)
    private val travelAction = Cue(phrase(
        """(?:برای|جهت|لینک) (?:رزرو|نام ?نویسی|ثبتنام|خرید بلی[تط]|استعلام قیمت)|""" +
            """(?:ثبتنام|رزرو|خرید بلی[تط]) (?:کنید|کنین|کنید و|انلاین)|""" +
            """(?:(?:اطلاعات(?: بیشتر)?|ثبتنام) و )?رزرو *(?=[:：]|$LINK)|""" +
            """رزرو و (?:خرید|ثبتنام|دریافت اطلاعات)|""" +
            """(?:رزرو|ثبتنام|فروش) (?:شروع|اغاز) (?:شده|شد)|""" +
            """(?:زودتر|الان|همین حالا) (?:رزرو|ثبتنام) کن(?:ید|ین)?|""" +
            """(?:خرید|فروش|رزرو) (?:بلی[تط]|پکیج|تور) *(?=[:：]|$LINK)|""" +
            """(?:دریافت|مشاهده) (?:برنامه سفر|برنامه حرکت|نرخ (?:تور|هتل))|book now|reserve now""",
    ), 3)
    private val travelTerms = Cue(phrase(
        """$STAY_VALUE|(?:از |هر نفر )?[0-9]{1,6} *(?:دلار|یورو|درهم|لیر)|""" +
            """(?:قیمت|نرخ) (?:ویژه|اقتصادی|تضمینی|رقابتی|استثنایی)|هزینه کمتر|زیر قیمت|""" +
            """تخفیف|حراج|قسطی|اقساط(?:ی)?|پیش ?پرداخت|بدون چک|لحظه اخری|""" +
            """(?:ظرفیت|تعداد صندلی) (?:محدود|رو به اتمام)|اخرین ظرفیت|فقط تا پایان|""" +
            """(?:ترانسفر|ترانسپورت|گشت شهری|صبحانه|راهنمای فارسی زبان) (?:رایگان|ویژه)|""" +
            """(?:پیشنهاد|پکیج) (?:ویژه|اقتصادی|محدود)|(?:هر نفر|شروع قیمت) (?:از )?$STAY_VALUE""",
    ), 2)
    private val catalogSale = Cue(phrase(
        """(?:فروش|حراج|پیش ?فروش) (?:ویژه |اقساطی )?(?:تور|پکیج سفر)|""" +
            """تور(?: ?های)? (?:قسطی|اقساطی|لحظه اخری)|(?:تور|سفر) با اقساط|(?:نرخ|قیمت) ویژه تور""",
    ), 4)
    private val itineraryRow = Cue(Regex(
        """(?m)^ *(?:تور(?: ?های)? +)?([\p{sc=Arabic}a-z][\p{L}\p{M} -]{0,34}?)""" +
            """(?: *[0-9]{1,2} *(?:شب|روز))?(?: +| *[:=：] *)""" +
            """(?:$STAY_VALUE|[1-9][0-9]{2,8}|[0-9]{1,6} *(?:یورو|دلار|درهم|لیر)) *$""",
    ), 3)
    private val immigration = Cue(phrase(
        """مهاجرت(?:ی)?(?: (?:تحصیلی|کاری|سرمایه ?گذاری|قانونی|خانوادگی|به خارج))?|""" +
            """ویزای?(?: (?:شینگن|شنگن|تحصیلی|کاری|توریستی|گردشگری|سرمایه ?گذاری|همراه|جست ?و ?جوی کار|طلایی|""" +
            """ویزیتوری|دیجیتال نومد|استارتاپ|استارت ?اپ|تلنت|درمان|درمانی|تجاری|دیدار خانواده))?|""" +
            """روادید(?: (?:گردشگری|کاری|تحصیلی|تجاری))?|وقت سفارت|اپلای|جاب ?افر|اکسپرس انتری|""" +
            """پذیرش (?:دانشگاه(?:ی)?|تحصیلی|کالج)|بورسیه تحصیلی|فاند تحصیلی|تحصیل در خارج|""" +
            """اقامت (?:دایم(?:ی)?|موقت|تمکن مالی|سرمایه ?گذاری|اروپا|طلایی|کاری|خود حمایتی|دیجیتال نومد)|""" +
            """کارت (?:اقامت|سبز)|پاسپورت دوم|اخذ تابعیت|گرین کارت|پناهندگی|معادل ?سازی مدرک|""" +
            """(?:ویزای?|اقامت) (?:کشور|اتحادیه اروپا)|immigration|(?:golden|student|work|schengen|investor) visa""",
    ), 3)
    private val immigrationAction = Cue(phrase(
        """(?:برای|جهت) (?:مشاوره|ارزیابی اولیه|دریافت پذیرش|گرفتن (?:ویزا|وقت سفارت)|رزرو جلسه)|""" +
            """(?:درخواست|رزرو|ثبت) (?:مشاوره|ارزیابی|جلسه|وقت سفارت)|""" +
            """(?:نوبت|وقت) مشاوره (?:بگیرید|رزرو کنید)|(?:فرم|پرسشنامه) ارزیابی(?: اولیه)?|""" +
            """(?:مشاوره|ارزیابی) *(?=(?:رایگان|تخصصی)? *[:：]|$LINK)|(?:تماس|ثبتنام|اقدام) کنید|book a consultation""",
    ), 3)
    private val immigrationTerms = Cue(phrase(
        """(?:رایگان|تخصصی)|بدون (?:مدرک زبان|نیاز به مدرک|سابقه کار|پیش ?پرداخت|تمکن مالی)|""" +
            """(?:تضمینی|تضمین(?:ی)? (?:اخذ|دریافت|پذیرش|اقامت|ویزا))|بازگشت وجه|بازپرداخت هزینه|""" +
            """شرایط (?:ویژه|اقساطی|استثنایی)|اقساط(?:ی)?|تخفیف|ظرفیت محدود|فرصت محدود|""" +
            """اخذ (?:ویزا|اقامت) (?:در کمترین زمان|با هزینه کمتر)|(?:پرونده|ویزای?) فوری|""" +
            """$STAY_VALUE|[0-9]{1,6} *(?:دلار|یورو|درهم|لیر)|free (?:consultation|assessment)""",
    ), 2)
    private val immigrationReply = Cue(phrase(
        """(?:ارسال|پیامک) (?:عدد |کد )?[0-9]{1,4}|(?:عدد|کد) *[0-9]{1,4} (?:را )?(?:ارسال کنید|بفرستید)""",
    ), 2)
    private val consularStatus = phrase(
        """(?:پرونده|درخواست|نوبت|وقت|گذرنامه|پاسپورت|روادید|ویزا)(?: (?:سفارت|کنسولگری|شما|تان|شماره)){0,2}""" +
            """[^.!؟؛;\n]{0,46}(?:ثبت شد|تایید شد|لغو شد|صادر شد|تحویل داده شد|اماده تحویل|در حال بررسی است)|""" +
            """(?:نوبت|وقت) (?:سفارت|کنسولگری)(?: شما|تان)? (?:در تاریخ|مورخ|روز) [0-9]|""" +
            """(?:شماره|کد|شناسه) (?:پیگیری|پرونده|درخواست) *[:：=] *[a-z0-9]{6,24}|""" +
            """(?:انگشت ?نگاری|احراز هویت|بیومتریک) (?:شما|تان) (?:ثبت|انجام|تایید) شد""",
    )

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(firstStay, firstStayCredit, route = WEB) ||
            evidence.matches(firstStay, travelCredit, travelInstallments, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.QUALIFYING_PURCHASE)
        evidence.matches(reservationPitch, bookingValue, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        evidence.matches(accommodation, booking, stayOffer, WEB) ||
            evidence.matches(travelProduct, bookOrComplete, bookingNudge, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(tour, bookOrComplete, stayOffer) ||
            evidence.matches(accommodation, bookOrComplete, stayOffer) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(accommodation, survey, surveyReward, WEB) ->
            ContextualPromotions.Match(ClassificationReason.SURVEY_INVITATION, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(ride, rideRequest, rideBenefit, WEB) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.DISCOUNT)
        (evidence.matches(immigration, immigrationAction, immigrationTerms, CONTACT) ||
            message.hasUnsubscribe && evidence.matches(immigration, immigrationReply, immigrationTerms)) &&
            !consularStatus.containsMatchIn(evidence.text) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        (evidence.matches(travelProduct, travelAction, travelTerms, CONTACT) ||
            travelAction.pattern.containsMatchIn(evidence.text) && travelTerms.pattern.containsMatchIn(evidence.text) &&
                evidence.matches(travelAction, travelTerms, TravelVocabulary.destination, CONTACT) ||
            matchesCompactCatalog(evidence)) && !consularStatus.containsMatchIn(evidence.text) ->
            ContextualPromotions.Match(ClassificationReason.TRAVEL_OFFER, ClassificationReason.COMMERCIAL_TERMS)
        else -> null
    }

    private fun matchesCompactCatalog(evidence: CampaignEvidence): Boolean =
        evidence.matches(catalogSale, itineraryRow, route = CONTACT) &&
            itineraryRow.pattern.findAll(evidence.text).take(PromotionRules.MATCH_LIMIT)
                .map { it.groupValues[1].trim() }
                .distinct()
                .filter(TravelVocabulary.destination.pattern::containsMatchIn)
                .take(2).count() == 2
}
