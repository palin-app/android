package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.USSD
import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object OperatorCampaigns {
    private const val LINK = ClassificationText.LINK
    private val bundle = Cue(phrase(
        """بسته (?:همه ?چیز ?تمام|ترکیبی|دلخواه|پیشنهادی|فصلی)|""" +
            """(?:اینترنت|مکالمه) (?:همراهی|بی ?پایان|نامحدود)|بسته (?:اینترنت|مکالمه|پیامک)""",
    ), 3)
    private val allowance = Cue(phrase(
        """[0-9]{1,5} *(?:گیگ(?:ابایت)?|مگ(?:ابایت)?|دقیقه|پیامک)|مصرف منصفانه|""" +
            """(?:مکالمه|پیامک|اینترنت) (?:رایگان|نامحدود|بی ?پایان)|متناسب با (?:الگوی )?مصرف""",
    ), 2)
    private val price = Cue(phrase("""(?:قیمت|تعرفه|هزینه) *[:：]? *$VALUE|$VALUE"""), 2)
    private val bundleAction = Cue(phrase(
        """شمارهگیری|(?:خرید|فعالسازی) (?:از|با|بسته)|کد (?:خرید|دستوری|فعالسازی)|""" +
            """بسته (?:خودت|خودتو|دلخواهت|اختصاصی خود را) (?:بساز(?:ید)?|انتخاب کن(?:ید)?)|""" +
            """(?:دانلود|نصب|بروزرسانی|به ?روزرسانی) (?:اپ|برنامه|اپلیکیشن)|(?:برای|جهت) (?:خرید|فعالسازی)""",
    ), 2)
    private val network = Cue(phrase("""انتخاب (?:هوشمند )?شبکه|حالت هوشمند|شبکه هوشمند"""), 3)
    private val networkAction = Cue(phrase(
        """(?:فعالسازی|فعال ?سازی) *(?:با|از طریق|[:：])|(?:فعال|انتخاب) کن(?:ید|ین)?|شمارهگیری|""" +
            """(?:برای|جهت) (?:تغییر|انتخاب|فعالسازی)""",
    ), 2)
    private val networkBenefit = Cue(phrase(
        """(?:بهترین|قوی ترین|مناسب ترین) (?:شبکه|سیگنال|پوشش)|(?:انتن ?دهی|پوشش|اتصال) بهتر|""" +
            """(?:بسته به|با توجه به) کیفیت|(?:بدون|با کمترین) قطعی|از بین (?:سه|[0-9]) اپراتور|""" +
            """شبکه دلخواه(?:ت|تان|تون)? (?:رو|را) انتخاب""",
    ), 2)
    private val networkMode = Cue(phrase(
        """(?:انتخاب|تغییر) (?:دستی|خودکار)|(?:حالت|روش) (?:دستی|خودکار)|اپراتور دلخواه(?:ت|تان)?|""" +
            """(?:بین|از میان) (?:شبکه|اپراتور)(?: ?های)? (?:مختلف|موجود)""",
    ), 2)
    private val gifted = Cue(phrase(
        """(?:اینترنت|بسته(?: اینترنت)?) هدیه[^.!؟؛;\n]{0,42} (?:فعال شد(?:ه است)?|فعال گردید)""",
    ), 3)
    private val entertainment = Cue(phrase(
        """(?:فیلم|سریال) (?:ببین(?:ید)?|تماشا کن(?:ید)?)|(?:انلاین|ان ?لاین) بازی کن(?:ید)?|""" +
            """بازی (?:کن(?:ید)?|انلاین)|تماشای (?:فیلم|سریال)""",
    ), 2)
    private val giftPitch = Cue(phrase(
        """با خیال راحت|جشنواره|کمپین|فرصت (?:ویژه|محدود)|فقط کافیه|(?:اینترنت|مکالمه) (?:بی ?پایان|نامحدود)""",
    ), 2)
    private val giftEligibility = phrase(
        """(?:تاریخ|زمان) (?:پایان|اتمام|انقضا)|(?:حجم|مانده) اعتبار|(?:تا تاریخ|تا ساعت) [0-9]|""" +
            """[0-9]{1,4}[/.-][0-9]{1,2}[/.-][0-9]{1,4}""",
    )
    private val planStatus = phrase(
        """اعتبار بسته[^!?؟؛;\n]{0,70} تا [0-9]{1,3} *روز(?: ?اینده)? (?:است|می ?باشد)|""" +
            """(?:مهلت (?:زمانی|استفاده از)|تاریخ انقضای) بسته|""" +
            """بسته[^!?؟؛;\n]{0,95} تا تاریخ [0-9]{1,4}[/.-][0-9]{1,2}[/.-][0-9]{1,4}""" +
            """[^.!؟؛;\n]{0,22} فعال (?:شد|گردید)|""" +
            """(?:شارژ انجام شد|شارژ ثبت شد)[.\n،, ]{1,8}اعتبار ?شما""",
    )
    private val mobileClub = Cue(phrase(
        """باشگاه (?:مشتریان|مشترکین|مشترکان|وفاداری)|باشگاه ویژه(?: مشترکان)?|امتیاز(?:ات)? باشگاه""",
    ), 2)
    private val clubBundle = Cue(phrase(
        """بسته (?:هدیه|اختصاصی|رایگان) (?:اینترنت|مکالمه|تماس)|""" +
            """(?:اینترنت|مکالمه|شارژ)(?: و (?:مکالمه|اینترنت))? (?:رایگان|هدیه)|""" +
            """[0-9]{1,4} *(?:ساعت|دقیقه) (?:تماس|مکالمه)|[0-9]{1,4} *(?:گیگ(?:ابایت)?|مگابایت) (?:اینترنت|هدیه)""",
    ), 3)
    private val clubBundleOptIn = Cue(phrase(
        """(?:این |همین )?بسته(?: ?ات|تان|تون)? (?:را|رو) (?:دریافت|فعال) کن(?:ید|ین)?|""" +
            """(?:برای|جهت) (?:دریافت|فعالسازی) (?:این )?بسته|(?:دریافت|فعالسازی) بسته *(?=[:：]|$LINK)""",
    ), 2)
    private val sizedBundle = Cue(phrase(
        """بسته(?: (?:اینترنت(?:ی)?|مکالمه|ترکیبی|پیشنهادی)){0,2} """ +
            """[0-9]{1,5}(?:[.٫,/][0-9]{1,3})? *(?:گیگ(?:ا ?بایت)?|مگ(?:ا ?بایت)?|دقیقه|پیامک)(?:ی)?""",
    ), 3)
    private val bundleTerms = Cue(phrase(
        """(?:قیمت|تعرفه|هزینه) *[:=]? *$VALUE|[0-9]{1,3} *درصد تخفیف|با تخفیف|""" +
            """[0-9]{1,3} *(?:روزه|ساعته|ماهه|روز|ماه)[ :،,–-]{1,6}$VALUE|فقط $VALUE""",
    ), 2)
    private val optIn = Cue(phrase(
        """(?:خرید|فعال|فعالسازی|سفارش|ثبتنام) (?:کنید|کنین|کن)|(?:برای|جهت) (?:فعالسازی|ثبتنام|خرید) *(?=[:：])|""" +
            """(?:کد (?:دستوری|خرید|فعالسازی)|شمارهگیری) *[:：]? *(?=\*)|""" +
            """(?:عدد|کد) *[0-9]{1,5} (?:را|رو) (?:بفرستید|ارسال کنید|پیامک کنید)""",
    ), 3)
    private val simConversion = Cue(phrase(
        """(?:تبدیل|مهاجرت|ارتقا)(?: خط| سیم ?کارت)?(?: از)? (?:اعتباری به (?:خط |سیم ?کارت )?دایمی|""" +
            """(?:سیم ?کارت|خط)(?: اعتباری| فعلی)?)|(?:سیم ?کارت|خط) اعتباری (?:را|رو) دایمی کنید""",
    ), 3)
    private val communicationReward = Cue(phrase(
        """(?:اینترنت|مکالمه|بسته|شارژ) (?:هدیه|رایگان)|(?:هدیه|جایزه) (?:اینترنت|مکالمه|شارژ)|""" +
            """[0-9]{1,5}(?:[.٫,/][0-9]{1,3})? *(?:دقیقه|گیگ(?:ابایت)?|مگ(?:ابایت)?) (?:هدیه|رایگان)""",
    ), 2)
    private val conditionalBundle = Cue(phrase(
        """(?:با|به ازای|پس از) (?:هر |اولین )?(?:خرید|شارژ|ثبتنام|فعالسازی) (?:بسته|اعتبار|سیم ?کارت)|""" +
            """(?:جشنواره|طرح|پیشنهاد) (?:مکالمه|اینترنت|شارژ)""",
    ), 3)
    private const val SIM_PRODUCT = """(?:سیم ?کارت|خط)(?: اعتباری)?"""
    private const val CONVERSION = """(?:تبدیل|ارتقا(?:ی)?|مهاجرت|دایمی ?کردن)"""
    private val conversionInvitation = Cue(phrase(
        """(?:با|برای|جهت|در صورت|بعد از|پس از) $CONVERSION (?:$SIM_PRODUCT(?: (?:خود|فعلی|شما|اعتباری)){0,2}|""" +
            """از اعتباری به دایمی)|(?:تبدیل|ارتقا) $SIM_PRODUCT(?: (?:خود|فعلی|شما|اعتباری)){0,2} """ +
            """(?:به |از اعتباری به )?(?:(?:خط|سیم ?کارت) )?دایمی|دایمی ?کردن $SIM_PRODUCT""",
    ), 4)
    private val conversionImperative = Cue(phrase(
        """$SIM_PRODUCT(?: ?(?:خودت|خود|ت|تون|تان|شما))?(?: را| رو)? (?:به )?(?:خط )?دایمی (?:کنید|کنین|کن)|""" +
            """از اعتباری به دایمی (?:تبدیل|مهاجرت) کنید""",
    ), 4)
    private val simUpgrade = Cue(phrase(
        """$SIM_PRODUCT(?: (?:خود|شما|تان|فعلی))? (?:را|رو) (?:به [^.!؟؛;\n]{1,28} )?""" +
            """(?:ارتقا(?:ی)? (?:دهید|بدهید)|تعویض کن(?:ید)?|به ?روز کن(?:ید)?)|""" +
            """(?:برای|جهت|امکان) (?:ارتقا(?:ی)?|تعویض) $SIM_PRODUCT""",
    ), 4)
    private val upgradeInstructions = Cue(phrase(
        """شمارهگیری|کد دستوری|(?:با|از طریق) کد|ثبت درخواست تعویض|(?:به|از طریق) (?:دفتر|نمایندگی) مراجعه کنید""",
    ), 3)
    private val networkInformation = Cue(phrase(
        """(?:اینترنت|شبکه) نسل (?:چهارم|پنجم)|پوشش اینترنت پرسرعت|(?:قابلیت|امکان) اتصال به شبکه|""" +
            """راهنمای (?:خدمات|سرویس|تعرفه) رومینگ""",
    ), 4)
    private val networkGuide = Cue(phrase(
        """(?:برای|جهت) کسب اطلاعات(?: بیشتر)?|لینک راهنما|(?:برنامه|اپلیکیشن)(?: خود)? را به نسخه جدید ارتقا دهید|""" +
            """پیش از سفر|قبل از سفر|راهنمای استفاده از رومینگ""",
    ), 3)
    private val conversionBenefit = Cue(phrase(
        """(?:اینترنت|مکالمه|شارژ|بسته) (?:رایگان|هدیه|ارزان تر)|(?:هدیه|جایزه) (?:اینترنت|مکالمه|شارژ)|""" +
            """[0-9]{1,5} *(?:روز|ماه|گیگ(?:ابایت)?|مگ(?:ابایت)?|دقیقه) (?:اینترنت |مکالمه )?(?:هدیه|رایگان)|""" +
            """(?:جایزه|پاداش) $VALUE|(?:شرکت|شانس) (?:در |برنده شدن در )?قرعهکشی|""" +
            """(?:کاهش|تخفیف) (?:قیمت|تعرفه|هزینه)|قیمت (?:کمتر|ارزان تر)|""" +
            """قرعهکشی (?:ماهانه|هفتگی|با جوایز|در تاریخ|مورخ|[0-9]{1,2}[/.-][0-9]{1,2})|""" +
            """(?:تاریخ|زمان) قرعهکشی *[:=：]? *(?=[0-9])""",
    ), 3)
    private val conversionPrizeDraw = Cue(phrase(
        """قرعهکشی[^.!؟؛;\n]{0,42}? (?:[0-9]{1,6} *(?:نفر(?: برنده)?|برنده)|نفر برنده|برنده (?:شوید|می ?شوید))""" +
            """(?! (?:برنده )?(?:شدند|شدید|شده اند|معرفی شدند|اعلام شدند|مشخص شدند))""",
    ), 3)
    private val conversionTerms = Cue(phrase(
        """رایگان|بدون (?:هیچ )?(?:هزینه(?: ای)?|تغییر (?:شماره|سیمکارت))|""" +
            """(?:مهلت|فرصت)[^.!؟؛;\n]{0,20} تمدید نمی ?ش(?:ود|ه)|تبدیل رایگان""",
    ), 3)
    private const val PACKAGE_PITCH = """(?:ویژه|مخصوص|اختصاصی|پیشنهادی|منتخب|اقتصادی|تخفیف ?دار)"""
    private val catalogHeading = Cue(phrase(
        """بسته[ \p{sc=Arabic}]{0,32}? $PACKAGE_PITCH (?:شما|تان|تون)|""" +
            """(?:پیشنهاد ویژه|پیشنهاد مخصوص) (?:بسته|مکالمه|اینترنت) (?:برای )?شما|""" +
            """بسته(?: ?های)? (?:امروز|این هفته|این ماه) $PACKAGE_PITCH""",
    ), 4)
    private val catalogInvitation = Cue(phrase(
        """(?:برای |جهت )?(?:مشاهده|انتخاب|فعالسازی|خرید) (?:بسته(?: ?ها(?:ی)?)?|پیشنهادها|طرح ?ها)|""" +
            """(?:مشاهده|انتخاب) (?:و|یا) (?:فعالسازی|خرید) *(?=[:：\n]|$LINK| از طریق)|""" +
            """(?:برای |جهت )?(?:مشاهده|انتخاب|فعالسازی|خرید) *(?=[:：]| شمارهگیری)|""" +
            """(?:کد (?:پیشنهادی|انتخاب|فعالسازی)|شمارهگیری(?: (?:این )?کد(?: دستوری)?(?: زیر| بالا)?)?""" +
            """(?: را| رو)?(?: (?:کنید|نمایید|فرمایید))?)(?=[ \n:：،,.!؟؛=«»()\-]{0,18}$USSD)""",
    ), 3)
    private val featuredCallPackage = Cue(phrase(
        """(?:خرید|فعالسازی|انتخاب) بسته[ \p{sc=Arabic}]{0,20}? (?:مکالمه|تماس)(?: ?ی)? $PACKAGE_PITCH""",
    ), 4)
    private val callPackageMinutes = Cue(phrase("""[0-9]{1,5} *دقیقه (?:مکالمه|تماس)"""), 3)
    private val packagePurchase = Cue(phrase(
        """خرید و فعالسازی|(?:خرید|فعالسازی) (?:این )?بسته|(?:خرید|فعالسازی)(?= (?:با|از طریق) شمارهگیری)""",
    ), 2)
    private val planSubject = Cue(phrase(
        """(?:بسته(?: ?ی| ?های?)?|طرح) (?:(?:ویژه|اقتصادی|پیشنهادی) )?(?:اینترنت|مکالمه|تماس|ترکیبی|پیامک)|""" +
            """بسته(?: ?ی| ?های?)?(?= (?:تخفیف ?دار|تخفیفی|ارزان(?: تر)?) (?:اینترنت|مکالمه|تماس))""",
    ), 3)
    private val planDiscount = Cue(phrase(
        """تخفیف(?: ?دار| ?خورده|ی| ویژه| اشتراک| مکالمه)?|قیمت (?:ویژه|کمتر)|با قیمت (?:مناسب|ارزان)|""" +
            """(?:مکالمه|تماس|اینترنت) (?:به صرفه|ارزان تر)|ارزان(?: تر)?(?= (?:اینترنت|مکالمه|تماس))|""" +
            """(?:بسته|طرح) اختصاصی با (?:تخفیف|هدیه)""",
    ), 4)
    private val pricedAllowance = Cue(phrase(
        """(?:[0-9]{1,3} *(?:روزه|ساعته|ماهه)|[0-9]{1,5}(?:[.٫,/][0-9]{1,3})? *(?:گیگ(?:ابایت)?|مگ(?:ابایت)?|دقیقه))""" +
            """[ ،,؛:|/–-]{1,10}(?:قیمت *[:=] *|فقط |با قیمت )?$VALUE""",
    ), 4)
    private val deferredTerms = Cue(phrase(
        """بدون (?:نیاز به )?(?:پرداخت(?: (?:هزینه|وجه))? (?:انی|اولیه|نقدی)|پیش ?پرداخت)|""" +
            """پرداخت (?:هزینه |وجه )?(?:در اینده|در زمان دیگری|در شارژ بعدی|با شارژ بعدی)|""" +
            """(?:بعدا|بعدا هم|با شارژ بعدی) (?:پرداخت کنید|هزینه را بدهید)""",
    ), 4)
    private val deferredMobileAcquisition = Cue(phrase(
        """(?:اینترنت|شارژ|بسته(?: اینترنت)?)(?: و (?:اینترنت|شارژ|بسته))? """ +
            """(?:(?:را|رو) )?(?:بگیر(?:ید|ین)?|دریافت کن(?:ید)?|فعال کن(?:ید)?|انتخاب کن(?:ید)?)|""" +
            """(?:بسته ?(?:ات|ت|تون|تان)|بسته (?:خود|دلخواه)) (?:را|رو) انتخاب کن(?:ید)?|""" +
            """(?:بسته|شارژ) (?:اعتباری|اضطراری|قرضی)(?: اینترنت)? (?:بگیرید|فعال کنید|بخرید)|""" +
            """(?:برای|جهت) (?:خرید|دریافت|فعالسازی) (?:بسته|شارژ|اینترنت)""",
    ), 3)
    private val deferredBundlePurchase = Cue(phrase(
        """(?:بسته(?: (?:اینترنتی?|مکالمه))?|شارژ(?: اعتباری)?|اینترنت) (?:را |رو )?""" +
            """(?:بخر(?:ید|ین)?|بگیر(?:ید|ین)?|تهیه کن(?:ید|ین)?|فعال کن(?:ید|ین)?)""",
    ), 3)
    private val monthlyRepayment = Cue(phrase(
        """(?:اخر|پایان) ماه (?:پرداخت کن(?:ید|ین)?|هزینه (?:را|رو) بده(?:ید)?)|""" +
            """(?:پرداخت|تسویه) (?:هزینه )?(?:در )?(?:اخر|پایان) ماه""",
    ), 4)
    private val noUpfrontCharge = Cue(phrase(
        """بدون (?:نیاز به )?پرداخت (?:هیچ |هیچ ?گونه )?(?:هزینه|وجه)(?: ?ای)?|""" +
            """بدون کسر (?:از )?(?:مانده )?شارژ""",
    ), 4)
    private val packageAcquisitionAction = Cue(phrase(
        """(?:فعال|فعالسازی|دریافت|تهیه|خرید|خریداری) (?:کنید|کنین|کن|نمایید)|بخرید""",
    ), 3)
    private val emergencyTopUp = Cue(phrase("""شارژ (?:اضطراری|قرضی) خودکار|شارژ خودکار در مواقع ضروری"""), 4)
    private val newActivation = Cue(phrase(
        """(?:مشاهده و )?فعالسازی(?: رایگان)? *(?=[:：]| با شمارهگیری| با ارسال| از طریق)|""" +
            """فقط با یک ?بار فعال ?کردن|بسته مکالمه(?: خودت)? (?:را|رو) فعال کنید""",
    ), 3)
    private val freeBundle = Cue(phrase(
        """بسته (?:رایگان|هدیه) (?:اینترنت|مکالمه|پیامک)|(?:بسته (?:اینترنت|مکالمه)|اینترنت و مکالمه) (?:رایگان|هدیه)|""" +
            """$VALUE شارژ هدیه|(?:اینترنت|مکالمه|شارژ) رایگان (?:بگیرید|دریافت کنید)""",
    ), 4)
    private val freeBundleEnrollment = Cue(phrase(
        """(?:فعالسازی|برای فعالسازی) (?:با|از طریق) (?:ارسال|شمارهگیری)|""" +
            """(?:فعالسازی|دریافت) *(?=[:：\n]|$LINK)|""" +
            """(?:ارسال|بفرستید) (?:عدد|کد) *[0-9]{1,5}|کد دستوری(?= *[:：]?\s*$USSD)""",
    ), 3)
    private val prepaidService = Cue(phrase(
        """(?:اینترنت|مکالمه) (?:نامحدود|هدیه|اختصاصی|ویژه|به صرفه)|اعتبار (?:مکالمه|تماس)|""" +
            """(?:بسته|سرویس) (?:اینترنتی|ویژه سفر|رومینگ|تمدید اینترنت)|شارژ (?:هدیه|رایگان)""",
    ), 3)
    private val prepaidIncentive = Cue(phrase(
        """(?:با|به ازای) (?:هر |اولین )?(?:پرداخت|خرید|شارژ) $VALUE|(?:فقط|تنها) $VALUE|""" +
            """$VALUE (?:بیشتر|هدیه|تخفیف)|(?:در|با) هزینه کمتر|بسته (?:ارزان|پیشنهادی)|""" +
            """(?:بسته|اینترنت|مکالمه) (?:با|همراه) تخفیف|[0-9]{1,3} *درصد (?:ارزان تر|تخفیف)""",
    ), 2)
    private val prepaidEnrollment = Cue(phrase(
        """(?:در|از طریق|با) کد(?: دستوری)?|(?:برای|لینک) (?:فعالسازی|خرید بسته|خرید شارژ)|""" +
            """(?:پرداخت و )?فعالسازی *(?=[:：]|$LINK)|(?:اینترنت|اعتبار|شارژ) (?:هدیه )?بگیرید""",
    ), 2)
    private val incrementalMinutes = Cue(phrase("""(?:با|به ازای) هر [0-9]{1,3} *دقیقه (?:مکالمه|تماس)"""), 4)
    private val extraMinutes = Cue(phrase(
        """[0-9]{1,3} *دقیقه بعدی(?:[^.!؟؛;\n]{0,32})? مهمان|دقیقه (?:اضافه|بیشتر) (?:هدیه|رایگان)""",
    ), 3)
    private val hourlyCalls = Cue(phrase("""بسته (?:مکالمه|تماس) (?:ساعتی|ویژه ساعت)|مکالمه ساعتی"""), 4)
    private val packageSavings = Cue(phrase("""هزینه کمتر(?:ی)?|تماس بیشتر|قیمت پایین تر"""), 3)
    private val planCatalog = Cue(phrase(
        """بازه مصرف *[:：]|اینترنت (?:صبحانه|صبحانت)|چند بسته اینترنت|انتخاب از میان بسته""",
    ), 2)
    private val publishedPlan = Cue(phrase(
        """بسته(?: ?های)? (?:امروز|پیشنهادی|منتخب|اقتصادی)|(?:طرح|بسته) (?:ویژه|مخصوص|اختصاصی) (?:مصرف|[ \p{sc=Arabic}]{2,20})|""" +
            """(?:هر شب|شبانه|ساعتی|هفتگی)(?= [^.!؟؛;\n]{0,54} (?:مکالمه|تماس))|""" +
            """مکالمه (?:نامحدود|شبانه)|(?:نامحدود|شبانه) مکالمه""",
    ), 3)
    private val planPrice = Cue(phrase(
        """(?:فقط|تنها) *(?:با )?$VALUE|(?:روزانه|هفتگی|ماهانه) *[:：]? *(?:فقط )?$VALUE|(?:به ?صرفه|ارزان)""",
    ), 2)
    private val planEnrollment = Cue(phrase(
        """(?:مشاهده (?:و |یا )?)?(?:فعالسازی|خرید)(?: انلاین)?(?= *[:：\n]| از طریق| با شمارهگیری)|""" +
            """شمارهگیری(?: (?:کد|کد دستوری))?|فعال (?:کنید|کنی)|برای (?:خرید|فعالسازی)""",
    ), 2)
    private val businessMobile = Cue(phrase("""سرویس موبایل سازمانی|سیمکارت سازمانی|تلفن همراه سازمانی"""), 3)
    private val corporateBenefit = Cue(phrase("""مکالمه رایگان و نامحدود|مکالمه بین کارکنان|مکالمه درون ?سازمانی"""), 2)
    private val businessRequest = Cue(phrase("""ثبت درخواست|برای ثبتنام|درخواست سرویس|اطلاعات بیشتر"""), 2)
    private val premiumNumber = Cue(phrase("""(?:خط|شماره) (?:طلایی|رند|منتخب)|سیمکارت رند"""), 4)
    private val numberListing = Cue(phrase(
        """(?:شمار(?:ه)?تون|شمارتان|شماره شما|شماره انتخابی|شماره پیشنهادی) *[:：] *0[0-9]{9,10}|""" +
            """فروش(?= (?:قسطی |اعتباری |ویژه )?(?:خط|شماره|سیمکارت))""",
    ), 3)
    private val phoneTopUp = Cue(phrase("""سیم ?کارت(?:ت|تان|تون)? (?:را|رو) شارژ کنید|سامانه (?:جامع )?شارژ و پرداخت"""), 3)
    private val callForTopUp = Cue(phrase("""(?:با |از طریق )?(?:یک )?تماس رایگان|با یک تماس تلفنی"""), 2)
    private val shortPhoneRoute = Cue(phrase("""(?:تماس با|به شماره|سرشماره) *[0-9]{3,8}"""), 2)
    private val networkCoverage = Cue(phrase("""پوشش (?:اینترنت|شبکه)|دنیای اینترنت (?:پرسرعت )?نسل پنجم"""), 3)
    private val deviceUpgrade = Cue(phrase("""(?:خرید|تهیه) (?:یک )?گوشی (?:موبایل )?(?:5 *g|نسل پنجم)|گوشی 5 *g بخرید"""), 4)
    private val salesStatusPrefix = Regex(
        """(?:^|[ ،,])(?:تخفیف|پیشنهاد(?: ویژه)?|فروش ویژه|جشنواره|کمپین) (?:خرید |فعالسازی )?$""",
    )

    fun hasGiftCampaign(evidence: CampaignEvidence): Boolean =
        evidence.matches(gifted, entertainment, giftPitch)

    fun isUndatedGiftActivation(clause: String, evidence: MatchResult): Boolean =
        gifted.pattern.findAll(clause).take(PromotionRules.MATCH_LIMIT).any { it.overlaps(evidence) } &&
            !giftEligibility.containsMatchIn(clause)

    fun isSalesOnlyStatus(clause: String, evidence: MatchResult): Boolean =
        salesStatusPrefix.containsMatchIn(clause.substring((evidence.range.first - 42).coerceAtLeast(0), evidence.range.first)) &&
            !giftEligibility.containsMatchIn(evidence.value)

    fun hasDirectOffer(evidence: CampaignEvidence, currentTariff: Boolean): Boolean =
        evidence.matches(conversionInvitation, conversionBenefit, route = PURCHASE) ||
            !currentTariff && (
                evidence.matches(conversionInvitation, conversionTerms, route = PURCHASE) ||
                    evidence.matches(conversionImperative, conversionBenefit) ||
                    evidence.matches(planSubject, planDiscount, route = PURCHASE) ||
                    evidence.matches(planSubject, pricedAllowance, route = PURCHASE) ||
                    evidence.matches(deferredTerms, deferredMobileAcquisition) ||
                    evidence.matches(monthlyRepayment, deferredBundlePurchase, route = PURCHASE)
                )

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? {
        if (message.hasDatedCallNotice) return null
        if (message.hasDirectOperatorOffer) {
            return ContextualPromotions.Match(ClassificationReason.PACKAGE_OFFER, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        }
        if (planStatus.containsMatchIn(evidence.text)) return null
        if (evidence.matches(simUpgrade, upgradeInstructions, route = PURCHASE) ||
            evidence.matches(networkInformation, networkGuide, route = WEB) ||
            evidence.matches(mobileClub, clubBundle, clubBundleOptIn, PURCHASE) ||
            evidence.matches(emergencyTopUp, newActivation, route = PURCHASE) ||
            evidence.matches(incrementalMinutes, extraMinutes, route = PURCHASE) ||
            evidence.matches(hourlyCalls, packageSavings, route = PURCHASE) ||
            evidence.matches(sizedBundle, newActivation, planCatalog, PURCHASE) ||
            evidence.matches(businessMobile, corporateBenefit, businessRequest, WEB) ||
            evidence.matches(phoneTopUp, callForTopUp, shortPhoneRoute) ||
            evidence.matches(networkCoverage, deviceUpgrade) ||
            evidence.matches(planPrice, publishedPlan, planEnrollment, PURCHASE) ||
            evidence.matches(freeBundle, freeBundleEnrollment, route = PURCHASE) ||
            evidence.matches(prepaidService, prepaidIncentive, prepaidEnrollment, PURCHASE)
        ) return ContextualPromotions.Match(ClassificationReason.PACKAGE_OFFER, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        if (message.hasUnsubscribe && evidence.matches(premiumNumber, numberListing, route = WEB)) {
            return ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.LINKED_OFFER)
        }
        val directAcquisition =
            (evidence.matches(conversionPrizeDraw, conversionInvitation, price, PURCHASE) ||
                evidence.matches(catalogHeading, catalogInvitation, route = PURCHASE) ||
                evidence.matches(featuredCallPackage, catalogInvitation, route = PURCHASE) ||
                evidence.matches(callPackageMinutes, packagePurchase, price, PURCHASE) ||
                evidence.matches(packageAcquisitionAction, noUpfrontCharge, bundle, PURCHASE)) &&
                !EssentialRules.currentMobileTariff.containsMatchIn(message.lines)
        val packageOffer = directAcquisition || evidence.matches(sizedBundle, optIn, bundleTerms) ||
            evidence.matches(conditionalBundle, optIn, communicationReward) ||
            evidence.matches(bundle, allowance, price, PURCHASE) ||
            evidence.matches(bundle, bundleAction, allowance, PURCHASE)
        val acquisition = !EssentialRules.completedNetworkSelection.containsMatchIn(message.lines) &&
            (evidence.matches(simConversion, optIn, communicationReward) ||
                evidence.matches(network, networkAction, networkBenefit, PURCHASE) ||
                evidence.matches(network, networkAction, networkMode, PURCHASE))
        return if (message.hasGiftCampaign || packageOffer || acquisition) {
            ContextualPromotions.Match(ClassificationReason.PACKAGE_OFFER, ClassificationReason.ACTIVATION_INSTRUCTIONS)
        } else null
    }
}
