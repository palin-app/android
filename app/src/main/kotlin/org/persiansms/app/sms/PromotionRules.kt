package org.persiansms.app.sms

import org.persiansms.app.sms.ClassificationRules.phrase
import org.persiansms.app.sms.PromotionRule.Companion.offer

internal enum class PromotionPart(val weight: Int) {
    OFFER(4),
    ACTION(3),
    DEADLINE(2),
    TERMS(2),
}

internal data class PromotionRule(
    val reason: ClassificationReason,
    val part: PromotionPart,
    val pattern: Regex,
    val weight: Int = part.weight,
) {
    companion object {
        fun offer(reason: ClassificationReason, expression: String, weight: Int = PromotionPart.OFFER.weight) =
            PromotionRule(reason, PromotionPart.OFFER, phrase(expression), weight)
    }
}

internal object PromotionRules {
    const val MIN_TEXT_SCORE = 6
    const val ARCHIVE_SCORE = 7
    const val CONTEXT_WEIGHT = 1
    const val CONTEXT_DISTANCE = 176
    const val MATCH_LIMIT = 24
    const val GENERAL_OFFER_WEIGHT = 2

    private const val BEFORE_END = """[^.!؟؛;\n]{0,40}?"""
    private const val PERCENT_NUMBER = """[0-9]{1,3}(?:[.٫,][0-9]{1,2})?"""
    private const val MONEY = """(?:[0-9]{1,3}(?:[.,،٬ ][0-9]{3}){1,4}|[0-9]{1,13})(?:[.٫][0-9]{1,2})?"""
    private const val SCALE = """(?:هزار|میلیون|میلیارد)"""
    private const val WRITTEN_AMOUNT = """(?:یک|دو|سه|چهار|پنج|ده|صد) $SCALE"""
    const val PRICE = """(?:$MONEY *$SCALE?|$WRITTEN_AMOUNT) *(?:تومان(?:ی)?|تومن(?:ی)?|ریال)"""
    const val VALUE = """(?:$PRICE|$MONEY *(?:$SCALE(?:ی)?|م)|$WRITTEN_AMOUNT)"""
    const val PERCENT = """(?:$PERCENT_NUMBER *(?:[%٪]|درصد(?:ی)?)|[%٪] *$PERCENT_NUMBER)"""
    private const val SALE_EVENT = """(?:بلک ?فرایدی|جمعه سیاه|قسطی ?جمعه|black friday|cyber monday)"""
    private const val VOUCHER = """(?=[a-z0-9_-]{0,23}[a-z])[a-z0-9][a-z0-9_-]{2,23}"""
    private const val USSD = ClassificationRules.USSD
    private const val LINK = ClassificationText.LINK
    private const val LINK_GAP = """ *(?:\n *){0,3}"""
    const val LINK_POINTER = """(?:👇|👈|👉|⬇|🔗|🌐)[🏻🏼🏽🏾🏿]?"""

    val offers = listOf(
        offer(
            ClassificationReason.DISCOUNT,
            """کد ?تخفیف|تخفیف(?: ?های)? (?:ویژه|استثنایی|انحصاری|واقعی|شگفت انگیز|داغ|طوفانی|یلدا(?:یی)?|نوروز(?:ی)?|مناسبتی)|""" +
                """(?:بالاترین|بیشترین|بزرگ ?ترین) تخفیف(?: ?های)?|$PERCENT *(?:تخفیف|ارزان ?تر)|تخفیف$BEFORE_END$PERCENT|""" +
                """$VALUE تخفیف|تخفیف *[:=]? *$VALUE|(?:با ?قیمت|به قیمت) (?:پارسال|سال قبل|سال گذشته)|زیر قیمت بازار|""" +
                """(?:دوره|کارگاه|کلاس)(?: های)? با $PERCENT|$PERCENT *[+➕] *$VALUE|$VALUE روی $VALUE|""" +
                """(?:discount|promo|coupon|voucher) codes?|[0-9]{1,3} *% *off|save up to [0-9]{1,3} *%|""" +
                """(?:kod|code)e? (?:takhfif|takhfeef)|[0-9]{1,3} *(?:%|darsad) *(?:takhfif|takhfeef)""",
        ),
        offer(
            ClassificationReason.DISCOUNT,
            """$PRICE *[:=] *(?=[a-z0-9_-]{0,23}[a-z])(?=[a-z0-9_-]{0,23}[0-9])[a-z0-9][a-z0-9_-]{4,23}""",
        ),
        offer(
            ClassificationReason.CAMPAIGN,
            """(?:جشنواره|جشن) (?:فروش|خرید|تخفیف)|(?:حراج|فروش) (?:ویژه|فوق العاده|استثنایی|پایان فصل|بزرگ|زمستانی|تابستانی)|""" +
                """حراج (?:زمستانه|تابستانه|انبار)|حراجی بزرگ|پیشنهاد(?:ات)? (?:ویژه|انحصاری|استثنایی)|""" +
                """$SALE_EVENT|جشن (?:اغاز|شروع) (?:جشنواره|فستیوال)|فروش ویژه (?:یلدا|نوروز|عید)|""" +
                """(?:flash|seasonal|clearance|special|black friday) sales?|(?:exclusive|special|limited[ -]time) offers?""",
        ),
        offer(
            ClassificationReason.PURCHASE_INCENTIVE,
            """(?:هدیه رایگان|کد هدیه|هدیه با خرید|هدیه خرید|اعتبار هدیه|اعتبار خرید رایگان|کارت هدیه رایگان)|""" +
                """اعتبار (?:پیامکی|خرید|اینترنت|مکالمه) هدیه|""" +
                """(?:هدیه|جایزه|اعتبار خرید) (?:بگیر(?:ید)?|ببر(?:ید)?|دریافت کن(?:ید)?)|دریافت(?: (?:هدیه|جایزه)| *🎁)|""" +
                """(?:کش ?بک|بازگشت نقدی) (?:خرید|ویژه|تا [0-9]{1,3} درصد)|""" +
                """(?:free|bonus) gift|gift with (?:any |your )?purchase|buy (?:one|[0-9]+) get (?:one|[0-9]+)|""" +
                """cashback (?:offer|on (?:your )?purchase)|free (?:trial|first month)|اشتراک(?: یک ماهه)? رایگان""",
        ),
        offer(
            ClassificationReason.LOYALTY_REWARD,
            """امتیاز (?:باشگاه ?مشتریان|شانسی)|باشگاه ?مشتریان$BEFORE_END[0-9]{1,6} امتیاز|""" +
                """(?:loyalty|reward) points (?:to claim|to redeem|giveaway)|(?:member|loyalty) rewards? offer""",
        ),
        offer(
            ClassificationReason.CONDITIONAL_REWARD,
            """(?:مبلغ(?:ی)?|وجه|اعتبار|درصدی از مبلغ)$BEFORE_END(?:به (?:حساب|کیف پول|کارت)(?: شما)? )?""" +
                """(?:واریز|اضافه|بازگردانده|برگشت داده) (?:می ?شود|خواهد شد)|""" +
                """(?:اعتبار|پاداش|هدیه) (?:به شما تعلق می گیرد|می گیرید)|""" +
                """(?:you will (?:get|receive)|earn) (?:cashback|credit|a reward|a free gift)|""" +
                """(?:cashback|credit|(?:part of )?the amount) (?:will be refunded|will be credited)""",
        ),
        offer(
            ClassificationReason.REFERRAL,
            """کد ?(?:دعوت|معرفی|معرف|ارجاع)(?: دوستان)?|پاداش (?:دعوت|معرفی) دوستان|جایزه معرفی دوستان|""" +
                """(?:referral|invite) (?:code|bonus|reward)|refer a friend""",
        ),
        offer(
            ClassificationReason.PARTNER_PROGRAM,
            """(?:قابلیت|امکان|طرح|برنامه) (?:جدید )?همکاری در فروش|(?:new|launch of the) affiliate (?:program|programme)""",
        ),
        offer(
            ClassificationReason.SWEEPSTAKES,
            """شانس (?:برای )?(?:برنده شدن|بردن|قرعه ?کشی|شرکت در قرعه ?کشی)|""" +
                """(?:جایزه|هدیه) ببرید|قرعه ?کشی(?: ?های)? (?:بزرگ|فروش|ویژه|هفتگی|ماهانه|فصلی)|""" +
                """جایزه(?: ?های)? $VALUE|$VALUE جایزه|[0-9]{1,4} جایزه (?:هیجان ?انگیز|نقدی|ارزشمند)|""" +
                """(?:enter (?:the |our )?(?:giveaway|sweepstakes)|chance to win|grand prize draw)""",
        ),
        offer(
            ClassificationReason.FREE_DELIVERY,
            """(?:ارسال(?:ت|ش)?|تحویل|حمل) رایگان(?:ه)?|ارسال(?:ت|ش)? با ما|بدون (?:پرداخت )?هزینه ارسال|free (?:shipping|delivery)""",
        ),
        offer(
            ClassificationReason.DELIVERY_OFFER,
            """(?:ارسال|تحویل) (?:فوری|همان روز|[0-9]{1,2} ساعته)|same[ -]day delivery""",
        ),
        offer(
            ClassificationReason.PACKAGE_OFFER,
            """بسته(?: ?های| ی)? (?:ویژه|تشویقی|تخفیفی|اقتصادی)(?: اینترنت)?|""" +
                """بسته (?:اینترنت|مکالمه|ترکیبی) (?:ویژه|تشویقی|تخفیفی|هدیه)|""" +
                """بسته(?: ?های| ی)? (?:اینترنت(?:ی)? |مکالمه |دیتای )?(?:ساعتی|بلند ?مدت|حجیم|اشتراکی|اختصاصی|پیشنهادی|تخفیف ?دار|هدیه|نامحدود)|""" +
                """بسته [0-9]{1,5} *(?:دقیقه|ساعت|گیگ(?:ابایت)?|مگابایت)(?: (?:مکالمه|اینترنت|تماس))?|""" +
                """(?:اینترنت|مکالمه|حجم اینترنت|شارژ) (?:هدیه|رایگان)|شارژ (?:مهمان|مهمون) ما|$PERCENT شارژ بیشتر|""" +
                """[0-9]{1,5} *(?:گیگ(?:ابایت)?|مگابایت) (?:اینترنت )?هدیه|پیشنهاد (?:خرید )?بسته (?:اینترنت|مکالمه)|""" +
                """(?:special|bonus|promotional) (?:mobile |data |internet )?(?:bundle|package)|""" +
                """(?:mobile|data|internet) (?:bundle|package) offers?""",
        ),
        offer(
            ClassificationReason.RECURRING_SERVICE_OFFER,
            """(?:هزینه(?: اشتراک)?|حق اشتراک|تعرفه) *[:=]? *$PRICE *(?:در (?:هر )?ماه|ماهانه|در (?:هر )?هفته|هفتگی)|""" +
                """(?:هزینه|تعرفه) (?:ماهانه|هفتگی) *[:=]? *$PRICE|(?:subscription fee|cost) *[:=]? *[$€£] *$MONEY (?:per|a) (?:month|week)""",
        ),
        offer(
            ClassificationReason.FINANCING_OFFER,
            """(?:وام|تسهیلات) (?:فوری|بدون ضامن|بدون سپرده|کم بهره|کم کارمزد)|""" +
                """(?:اعطای|طرح دریافت) (?:وام|تسهیلات)|(?:خرید|فروش) (?:اقساطی|اعتباری) (?:ویژه|بدون ضامن|بدون پیش پرداخت)|""" +
                """(?:پیشنهاد|طرح) (?:ویژه )?سرمایه گذاری|سرمایه گذاری (?:با سود تضمینی|با سود روزشمار)|""" +
                """(?:ماه بعد|بعدا) (?:پرداخت (?:کن|کنید|نمایید)|بپرداز(?:ید)?)|$VALUE (?:وام|تسهیلات)|""" +
                """(?:وام|تسهیلات)(?: اعتباری)? (?:ویژه|برای) خرید کالا|اعتبار(?: خرید| خریدت| خریدتان) (?:را|رو) بگیر(?:ید)?|""" +
                """(?:no[ -]interest instalments?|interest[ -]free financing|instant loans?|investment offers?)""",
        ),
        offer(
            ClassificationReason.COMMERCIAL_LISTING,
            """(?:پیش ?فروش|طرح فروش|فروش اقساطی) (?:خودرو|ماشین|اپارتمان|ویلا|ملک|واحد مسکونی)|""" +
                """(?:فروش|رهن و اجاره|اجاره) (?:ویژه )?(?:اپارتمان|ویلا|ملک|زمین|واحد مسکونی)|""" +
                """(?:رزرو|تور) (?:ویژه|لحظه اخری|لحظه اخر|اقساطی)|(?:بلیط|بلیت|پرواز|هتل|اقامت) (?:ارزان|لحظه اخری|لحظه اخر|اقساطی)|""" +
                """(?:مشاوره|ویزیت|معاینه) رایگان|ویزیت (?:انلاین|از راه دور)|خرید (?:مطمین )?مکمل(?: ?های)? (?:ورزشی|غذایی)|""" +
                """(?:پکیج|خدمات) (?:زیبایی|لیزر|دندان پزشکی) (?:ویژه|اقساطی)|""" +
                """(?:منو|وعده|پکیج) (?:غذایی|رستوران) ویژه|(?:هاست|دامنه|سرور) (?:تخفیفی|ویژه|رایگان)|""" +
                """(?:بیمه ?نامه|بیمه ثالث|بیمه بدنه) (?:اقساطی|با شرایط ویژه)|""" +
                """(?:pre[ -]?sale|special (?:travel|insurance|hosting) offers?|free consultation|car financing offers?)""",
        ),
        offer(
            ClassificationReason.REGISTRATION_OFFER,
            """(?:شروع|اغاز) ثبت ?نام (?:دوره|کلاس|کارگاه|وبینار|اموزش|طرح)|""" +
                """(?:دوره|کارگاه|وبینار) (?:اموزشی )?رایگان|(?:دعوت به همکاری|فرصت شغلی) (?:ویژه|با حقوق|و استخدام)|""" +
                """استخدام (?:فوری|با حقوق ثابت|با مزایا)|(?:limited enrollment|free (?:training|webinar)|now hiring)""",
        ),
        offer(
            ClassificationReason.DISCOUNT,
            """تخفیف(?:ی| های)?|حراج|takhfif|takhfeef|discounts?""",
            weight = GENERAL_OFFER_WEIGHT,
        ),
        offer(
            ClassificationReason.REGISTRATION_OFFER,
            """استخدام|دعوت به همکاری|ثبت ?نام (?:دوره|کلاس|کارگاه)|(?:job opening|course registration)""",
            weight = GENERAL_OFFER_WEIGHT,
        ),
    ) + CampaignOfferRules.offers

    val supporting = listOf(
        PromotionRule(
            ClassificationReason.PURCHASE_ACTION,
            PromotionPart.ACTION,
            phrase(
                """(?:خرید|سفارش|رزرو|تهیه|ثبت ?نام|تمدید|فعال ?سازی|خریداری|نصب|به ?روز ?رسانی) (?:کنید|کنین|کن|نمایید|دهید)|""" +
                    """(?:همین حالا )?(?:بخر(?:ید|ین)?|بشتابید)|(?:از دست نده(?:ید|ین)?|جا ?نمانید|جا ?نمون(?:ی|ید)?|جا ?مونی)|""" +
                    """سفارش بده(?:ید)?|تحویل بگیر(?:ید)?|(?:نصب و (?:به ?روز ?رسانی|اپدیت)|انتخاب کن(?:ید)?|اینجا ببین(?:ید)?)|""" +
                    """(?:کلیک|امتحان|تست|گوگل|شروع|تماشا|اجاره|سفر|معامله|ترید|اقدام) کن(?:ید|ی)?|ثبت نظر|سفارش دارو|""" +
                    """(?:افزایش|خرید) (?:سریع )?شارژ|(?:جستجو و رزرو|رزرو از)|""" +
                    """(?:در )?(?:قرعه ?کشی|مسابقه|جشنواره) شرکت کن(?:ید|ی)?|برای شرکت در (?:قرعه ?کشی|مسابقه)|""" +
                    """در (?:جشنواره|مسابقه)[^.!؟؛;]{0,48}? شرکت کن(?:ید|ی)?|""" +
                    """اوای انتظار(?:تو|ت| را| رو)? فعال کن(?:ید|ی)?|وارد شو(?:ید)?|(?:را|رو) ببین(?:ید)?|""" +
                    """(?:کافیه|کافی است) وارد$BEFORE_END (?:بشی(?:د)?|شو(?:ید)?)|درخواست اعتبار$BEFORE_END ثبت کن(?:ید|ی)?|""" +
                    """(?:اعتبار|کارت(?:ت|تان)?)(?: (?:خود(?:تان)?|شما))?(?: را| رو)? فعال کن(?:ید|ی)?|افزایش موجودی|""" +
                    """موجودی (?:کارت|کیف پول)(?:ت|تان)? (?:را|رو) افزایش بده(?:ید)?|""" +
                    """(?:برگشت|بازگشت) (?:پول|وجه)(?:ت|تان)? (?:را|رو) بگیر(?:ید)?|""" +
                    """استعلام قیمت|(?:اطلاعات بیشتر و خرید|مشاهده شرایط و اقدام)|وقت ارتقا(?:ست| است)|بریم سفر|""" +
                    """(?:بزن|بزنید) (?:رو|روی) (?:این )?لینک|یاد بگیر(?:ید)?|یاری کنید|به ما بپیوندید|""" +
                    """گردونه (?:را|رو) (?:بچرخانید|بچرخون(?:ید)?)|(?:برنامه ?نویس|متخصص) شو(?:ید)?|""" +
                    """(?:استفاده|دریافت) کن(?:ید|ین|ی)?|(?:استفاده|دریافت) نمایید|(?:این بسته را|بسته را|اشتراک خود را) فعال (?:کنید|نمایید)|""" +
                    """دریافت(?: این بسته)? از (?:طریق|قسمت|بخش)|(?:انجام|سفارش) بده(?:ید)?|""" +
                    """(?:دوستان (?:خود|تان) را دعوت کنید|دوستان(?:تان)? را معرفی کنید)|""" +
                    """(?:رزومه(?: خود)? را|عدد [0-9]{1,4} را) (?:ارسال کنید|بفرستید)|""" +
                    """مشاهده(?: (?:اعتبار|قیمت))? و خرید|ورود (?:فقط )?از (?:طریق )?(?:لینک|پیوند)|""" +
                    """(?:لینک )?(?:خرید(?: اینترنتی)?|ثبت ?نام|ثبت سفارش|سفارش|رزرو|خرید بلیت|مسیر ?یابی|(?:شروع )?سرمایه گذاری|""" +
                    """نظر ?سنجی|پرسش ?نامه|مشاهده (?:همه )?(?:پیشنهاد(?: ?ها|ات)|جزییات(?: طرح)?|لیست خدمات|شرایط(?: دریافت وام)?)|""" +
                    """شرایط دریافت وام|دریافت کارت|تحویل (?:انی|فوری) (?:در|از)|پذیرش قوانین و فعال ?سازی|ورود به پنل)(?: انلاین)? *[:：]""" +
                    LINK_GAP +
                    """(?=$LINK|$USSD)|""" +
                    """(?:shop|buy|order|book|subscribe|claim|enroll|register|apply|renew) (?:now|today)|""" +
                    """(?:use|redeem) (?:the |this |your |our )?(?:code|offer|coupon)|apply for (?:a loan|the job)|""" +
                    """(?:kharid|tamdid) konid|sabt ?nam konid""",
            ),
        ),
        PromotionRule(
            ClassificationReason.PURCHASE_ACTION,
            PromotionPart.ACTION,
            Regex("""$LINK_POINTER$LINK_GAP(?=$LINK)"""),
            weight = 2,
        ),
        PromotionRule(
            ClassificationReason.ACTIVATION_INSTRUCTIONS,
            PromotionPart.ACTION,
            phrase(
                """(?:با ?)?شماره ?گیری(?: (?:این )?کد(?: ?های)?(?: دستوری)?(?: زیر| بالا)?)?(?=[\s\S]{0,76}$USSD)|""" +
                    """(?:کد(?: دستوری)? +)?$USSD *(?:را )?شماره ?گیری (?:کنید|فرمایید|نمایید)|""" +
                    """(?:برای |جهت )?فعال ?سازی[^.!؟؛;\n]{0,32}? *(?:[:=،] *)?(?:پیامک|ارسال) (?:این )?(?:کد|عدد|شماره)""" +
                    """[^.!؟؛;\n]{0,32}? (?:را )?به\s{1,8}[0-9]{2,18}|""" +
                    """فعال ?سازی[^.!؟؛;\n]{0,42}? (?:از طریق|از(?= *[:：])|با شماره ?گیری)(?=[\s\S]{0,92}(?:$LINK|$USSD))|""" +
                    """فعال ?سازی(?: [\p{sc=Arabic} ]{1,32})? *[:：]$LINK_GAP(?=$LINK|$USSD)""",
            ),
        ),
        PromotionRule(
            ClassificationReason.PURCHASE_ACTION,
            PromotionPart.ACTION,
            Regex("""(?m)^[ \p{S}•]{0,8}(?:ارسال|پیامک) (?:عدد )?[0-9]{1,4} *(?=$)"""),
        ),
        PromotionRule(
            ClassificationReason.QUALIFYING_PURCHASE,
            PromotionPart.ACTION,
            phrase(
                """(?:با|به ازای|پس از)\s{1,4}(?:هر )?(?:خرید|ثبت ?نام|معرفی دوست(?:ان)?)|در صورت (?:خرید|ثبت ?نام|تمدید)|اگر خرید کنید|""" +
                    """(?:با |به ازای )?هر $PRICE (?:خرید(?: شارژ)?|شارژ)|""" +
                    """(?:با |به ازای )?هر (?:خرید|شارژ) (?:یک )?شانس|با [0-9]{1,4} *(?:دقیقه|ساعت) مکالمه|""" +
                    """(?:با|پس از|در صورت) (?:افزایش موجودی|شارژ کیف پول|شارژ کارت)|""" +
                    """[0-9]{1,5} *(?:گیگ(?:ابایت)?|مگابایت) (?:اینترنت )?مصرف کن(?:ید|ی)?|""" +
                    """(?:with|on|after) (?:any |every |your (?:next |first )?)purchase|(?:when|if|after) you (?:buy|order|renew|sign up)""",
            ),
        ),
        PromotionRule(
            ClassificationReason.LIMITED_TIME,
            PromotionPart.DEADLINE,
            phrase(
                """فقط (?:امروز|امشب|تا|برای مدت محدود)|تنها (?:تا|امروز)|(?:فرصت|مهلت) محدود|(?:ظرفیت|تعداد|موجودی) محدود|""" +
                    """تا ?پایان (?:امروز|امشب|فروش|هفته)|[0-9]{1,3} *(?:ساعت|دقیقه|روز) تا ?(?:پایان|اتمام)|""" +
                    """تا ?(?:پایان|شروع) (?=$SALE_EVENT)|(?:اخرین|مهلت) (?:فرصت|مهلت|خرید|ثبت ?نام|سفارش)|""" +
                    """نیمه ?شب امشب|(?:پیشگیری|جلوگیری) از انقضای امتیازات|""" +
                    """[0-9]{1,2}(?::[0-9]{2})? (?:امشب|امروز|فردا)|(?:امروز|فردا) [0-9]{1,2}(?::[0-9]{2})? (?:صبح|شب|بعدازظهر)|""" +
                    """(?:فرصت|مهلت) (?:ثبت کد|فعال ?سازی)(?: تا)?|مهلت *[:=] *تا|زود پر می ?ش(?:ن|ند)|""" +
                    """مهلت (?:استفاده از (?:تخفیف|پیشنهاد)|خرید)|تکرار نمی ?ش(?:ود|ه)|""" +
                    """(?:today|tonight) only|for a limited time|offer ends|while stocks last|until (?:tonight|midnight)|last chance""",
            ),
        ),
        PromotionRule(
            ClassificationReason.COMMERCIAL_TERMS,
            PromotionPart.TERMS,
            phrase(
                """$PRICE|$MONEY *(?:tomans?|irr|irt|usd|eur)|""" +
                    """(?:کف|حداقل) (?:خرید|سفارش) *[:=]? *$MONEY *(?:م|هزار|میلیون|میلیارد)?|""" +
                    """(?:خرید بالای|(?:در |با )?سبد بالای) $VALUE|(?:ویژه|مخصوص) خرید کالا|[0-9]{1,3} روزه(?=\s|$)|""" +
                    """(?:قیمت|متراژ|پیش پرداخت) *[:=]? *$MONEY|[0-9]{2,5} *متر(?: مربع)?|""" +
                    """بدون (?:چک و ضامن|ضامن|نیاز به ضامن|پیش پرداخت|کارمزد|بهره)|[0-9]{1,2} *(?:ماهه|قسط(?:ه|ی)?)|""" +
                    """سفته الکترونیکی|(?:فقط (?:با )?)?یک برگ چک|$VALUE اعتبار|با اعتبار|درخواست اعتبار|""" +
                    """(?:پرداخت|خرید) (?:قسطی|اقساطی)|قسطی(?= *(?:\n|$LINK|$))|پاسخ ?گویی ویژه|ویژه ارسال (?:تبریک|تبلیغات)|""" +
                    """قیمت (?:خوبه|مناسب|امروز)|(?:برای عموم ازاد|غرفه *[0-9]{1,4})|با (?:مدیران|کارشناسان)|""" +
                    """بزرگ ?ترین (?:پلتفرم|شبکه|نمایشگاه|مرکز)|در (?:وبینار|صرافی)|برات (?:فعال|اماده) شد|""" +
                    """پیش ?بینی (?:جام جهانی|نتیجه مسابقه|نتیجه بازی)|""" +
                    """(?:صرف|کمتر از) (?:یک|[0-9]{1,2}) دقیقه|(?:بانوان|اقایان) *[:=]? *[0-9]{2,7}|کارت مخصوص (?:بچه ?ها|کودکان|نوجوانان)|""" +
                    """(?:چت|ردیاب|دستیار|تحلیل ?گر) (?:ai|هوش مصنوعی)$BEFORE_END(?:چت|ردیاب|دستیار|بک ?لینک|mcp)|""" +
                    """حقوق (?:ثابت|ماهانه|توافقی)|بیمه و مزایا|""" +
                    """(?:starting at|only) *[$€£] *$MONEY|[0-9]{1,3} *(?:gb|گیگابایت) *(?:اینترنت|هدیه)""",
            ),
        ),
        PromotionRule(
            ClassificationReason.VOUCHER_CODE,
            PromotionPart.TERMS,
            Regex(
                """(?m)^[ \p{S}•*]{0,8}(?:کد(?: +[\p{sc=Arabic} ]{1,35}(?= *[:=]))?|promo code|coupon code)""" +
                    """(?: *[:=] *| +)$VOUCHER(?![a-z0-9_-])""",
            ),
        ),
        PromotionRule(ClassificationReason.CAMPAIGN, PromotionPart.TERMS, phrase(SALE_EVENT)),
    )

    val retractedOffer = Regex(
        """^[ ,،:]{0,4}(?:(?:شما|امروز|این دوره) )?(?:(?:لغو|باطل|رد|تمام) (?:شد|شده)|""" +
            """(?:منتفی|نامعتبر) (?:شد|است)|دیگر اعتبار ندارد|قابل استفاده نیست|(?:was |is )?(?:cancelled|canceled|invalid|unavailable))""",
    )
}
