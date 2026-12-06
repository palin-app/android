package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.VALUE

internal object AcquisitionCampaigns {
    private val pricedDiscount = Cue(phrase(
        """(?:تخفیف|اف ویژه)[ :=]{0,5}(?:تا )?[0-9]{1,3} *درصد|[0-9]{1,3} *درصد تخفیف|""" +
            """کد تخفیف [a-z0-9][a-z0-9_-]{2,20}|(?:کد تخفیف|کوپن) (?:اختصاصی|جشنواره|اولین خرید)""",
    ), 4)
    private val saleAction = Cue(phrase(
        """(?:خرید|سفارش|مشاهده) (?:کنید|کنین)|از دست(?:ش)? نده(?:ید|ین)?|""" +
            """(?:کلیک|لمس) کنید|بزنید رو لینک|(?:بیا|بیایید) خرید|(?:لینک|برای) مشاهده""",
    ), 3)
    private val saleWindow = Cue(phrase(
        """فقط (?:تا|امروز|امشب|فردا)|تا پایان (?:امروز|امشب|فردا)|موجودی محدود|عجله کنید|""" +
            """فرصت محدود|فروش ویژه|جشنواره (?:ویژه|خرید)|ویژه اولین سفارش|مهلت استفاده""",
    ), 2)
    private val firstAction = Cue(phrase(
        """(?:با|برای|بعد از|پس از|به ازای)(?: انجام)? (?:اولین|نخستین) """ +
            """(?:تراکنش|پرداخت|خرید|سفارش|شارژ|ورود به اپلیکیشن|سفر)|""" +
            """(?:هر دو|هردو) (?:نفر|تون|تان) (?:هدیه|جایزه) (?:می ?گیرید|بگیرید)""",
    ), 4)
    private val benefit = Cue(phrase(
        """اینترنت هدیه|هدیه اینترنت|[0-9]{1,6} *امتیاز|گردونه شانس|شانس (?:برنده شدن|شرکت)|""" +
            """قرعهکشی|(?:اعتبار|پاداش) نقدی|(?:اینترنت|اشتراک|شارژ|بسته) رایگان|""" +
            """(?:هدیه|جایزه) (?:ویژه|اختصاصی|رایگان)|(?:هدیه|جایزه|پاداش) (?:بگیرید|دریافت کنید)""",
    ), 3)
    private val destination = Cue(phrase(
        """(?:دانلود|نصب|ورود به|دریافت) (?:اپلیکیشن|برنامه)|(?:لینک|نسخه) (?:نصب|دانلود)|""" +
            """فروشگاه (?:انلاین|اینترنتی)|پرداخت (?:کنید|کنین)|(?:خرید|سفارش) (?:کنید|کنین)|""" +
            """(?:به اپلیکیشن|به برنامه|به باشگاه) مراجعه کنید""",
    ), 3)
    private val club = Cue(phrase(
        """باشگاه(?: های)? (?:مشتریان|مشتری|کاربران|مشترکین|اعضا|وفاداری)|""" +
            """(?:هدیه|پاداش|تخفیف|امتیاز) باشگاه|عضویت در باشگاه""",
    ), 3)
    private val redeem = Cue(phrase(
        """(?:برای|جهت) (?:دریافت|گرفتن|استفاده از) (?:هدیه|پاداش|امتیاز)|""" +
            """(?:به باشگاه|به اپلیکیشن|به فروشگاه) مراجعه (?:کنید|کنین)|""" +
            """(?:با|به ازای) (?:خرید|سفارش|شارژ)|خرید بسته|امتیاز(?:تان|ت)? را خرج کنید|""" +
            """(?:در|به) باشگاه (?:عضو شوید|بپیوندید|سر بزنید)""",
    ), 3)
    private val prize = Cue(phrase(
        """فقط (?:برای|تا|امروز|امشب)|[0-9]{1,6} *امتیاز|هدیه|تخفیف|قرعهکشی|رایگان|گردونه شانس""",
    ), 2)
    private val birthday = Cue(phrase("""به مناسبت (?:زادروز|تولد)|(?:تولد|زادروز)(?:ت|تان| شما)? (?:مبارک|خجسته)"""), 3)
    private val birthdayGift = Cue(phrase("""هدیه (?:اینترنت|مکالمه|شارژ|تولد)|(?:اینترنت|مکالمه|شارژ) هدیه|بسته هدیه"""), 2)
    private val claimBirthdayGift = Cue(phrase(
        """(?:برای|جهت|روش) دریافت (?:این )?هدیه|دریافت از (?:طریق |لینک )?(?:اپلیکیشن|لینک|برنامه)""",
    ), 2)
    private val invitation = Cue(phrase(
        """(?:دعوت|معرفی) (?:از )?دوست(?:ان|تون|تان|ت)?|(?:دوست|رفیق)(?:ت|تان|تون)? (?:را|رو) دعوت|کد معرفی|کد دعوت|""" +
            """(?:کمپین|جشنواره) (?:برگشت|بازگشت)|مدتی (?:غیرفعال|بدون بسته) بود(?:ی|ید)|بسته ای نداشت(?:ی|ید)""",
    ), 3)
    private val incentive = Cue(phrase(
        """(?:هدیه|پاداش) (?:برگشت(?:نت)?|بازگشت|دعوت|رایگان|نقدی|اینترنت)|دوباره فعال کنید|""" +
            """اینترنت هدیه|[0-9]{1,3} *گیگ(?:ابایت)? رایگان|کد تخفیف|کشبک|اعتبار (?:هدیه|رایگان)""",
    ), 2)
    private val reply = Cue(phrase(
        """(?:ارسال|پیامک) (?:عدد|کد) *[0-9]{1,5}|(?:عدد|کد) *[0-9]{1,5} (?:را|رو) (?:ارسال کنید|پیامک کنید|بفرستید)""",
    ), 3)
    private val replyProduct = Cue(phrase(
        """وبینار|دوره (?:اموزشی|انلاین)|کارگاه (?:اموزشی|رایگان)|اموزش (?:رایگان|تخصصی)|""" +
            """نشست تخصصی|معرفی دوره|جلسه معارفه""",
    ), 3)
    private val enrollment = Cue(phrase(
        """برای دریافت (?:لینک|سرفصل|قیمت|اطلاعات بیشتر)|تخفیف ثبتنام|گواهینامه معتبر|""" +
            """ظرفیت محدود|(?:مهلت|فرصت) ثبتنام|اغاز ثبتنام|شرکت رایگان""",
    ), 2)
    private val firstSignIn = Cue(phrase(
        """(?:با|برای|پس از|به ازای) (?:اولین|نخستین) ورود (?:به|در) (?:اپ(?:لیکیشن)?|برنامه)|""" +
            """(?:هدیه|پاداش) (?:اولین|نخستین) ورود|""" +
            """برای اولین بار (?:به |در )?(?:اپ(?:لیکیشن)?|برنامه) وارد (?:شوید|شو)""",
    ), 4)
    private val mobileReward = Cue(phrase(
        """[0-9]{1,4} *(?:گیگ(?:ا ?بایت)?|مگ(?:ا ?بایت)?) (?:اینترنت )?(?:هدیه|رایگان)|""" +
            """(?:اینترنت|بسته اینترنت) (?:رایگان|هدیه) [0-9]{1,4} *(?:گیگ(?:ا ?بایت)?|مگ(?:ا ?بایت)?)""",
    ), 3)
    private val appInstall = Cue(phrase(
        """(?:دانلود|نصب) (?:نسخه )?(?:اندروید|ایفون|موبایل|اپلیکیشن|برنامه)|(?:لینک|نسخه) (?:اندروید|ایفون)""",
    ), 2)
    private val paidReferral = Cue(phrase(
        """(?:با|در ازای|به ازای) (?:دعوت|معرفی) (?:از )?(?:هر )?(?:دوست|رفیق)(?:ان|ت|تان|تون)?|""" +
            """(?:به ازای|برای) هر (?:دعوت|معرفی) (?:موفق|دوست)|for each friend you refer""",
    ), 4)
    private val referralBenefit = Cue(phrase(
        """(?:هدیه|پاداش|اعتبار|جایزه)(?: نقدی)? (?:تا )?$VALUE|$VALUE (?:هدیه|پاداش|اعتبار|جایزه)|""" +
            """(?:هدیه|پاداش) (?:طلا|نقره|نقدی)|(?:تا )?[0-9]{1,4} *(?:گرم|سوت) (?:طلای?|نقره) (?:هدیه )?(?:بگیرید|دریافت کنید)|""" +
            """$VALUE (?:به )?(?:کیف ?پول|اعتبار خرید)|(?:هدیه|پاداش|جایزه) (?:را |رو )?(?:بگیرید|دریافت کنید)""",
    ), 3)
    private val referralEnroll = Cue(phrase(
        """(?:شروع|مشاهده) *(?=[:：])|شروع کنید|اکنون (?:عضو شوید|ثبتنام کنید)|برای شروع|""" +
            """(?:لینک|کد) (?:دعوت|معرفی) (?:خود را )?(?:بفرستید|ارسال کنید|بگیرید)|""" +
            """(?:برای دعوت|ثبتنام|دعوت از دوستان) *(?=[:：])|invite now""",
    ), 2)
    private val rewardAction = Cue(phrase(
        """(?:با|پس از|به ازای) (?:نصب (?:این )?(?:برنامه|اپلیکیشن|اپ)|ثبتنام و فعالسازی حساب|""" +
            """عضویت در باشگاه مشتریان|فعالسازی (?:حساب|کمپین)|(?:اولین|نخستین) (?:پرداخت|خرید|معامله|سفارش))|""" +
            """(?:برنامه|اپلیکیشن|اپ) (?:را|رو) نصب کن(?:ید)?|(?:نصب|دانلود) (?:کنید|کن) و وارد شوید|""" +
            """(?:دوست|رفیق)(?:ت|تان|تون) (?:را|رو) دعوت کن(?:ید)?|""" +
            """دوباره (?:خرید|سفارش) کن(?:ید)?|به باشگاه مشتریان بپیوندید""",
    ), 4)
    private val rewardClaim = Cue(phrase(
        """(?:هدیه(?: (?:مخصوص|ویژه) (?:بازگشت|برگشت))?|جایزه|پاداش|اعتبار خرید|اینترنت هدیه|مکالمه رایگان) """ +
            """(?:را |رو )?(?:دریافت کن(?:ید)?|بگیر(?:ید)?)|""" +
            """(?:پاداش|هدیه) (?:ثبتنام|نصب|بازگشت|اولین خرید) (?:بگیرید|دریافت کنید)""",
    ), 3)
    private val appEntry = Cue(phrase(
        """(?:با|پس از|به ازای) (?:اولین |نخستین )?(?:ورود|ثبتنام) (?:در|به) (?:اپ(?:لیکیشن)?|برنامه|حساب)|""" +
            """(?:با|پس از|با یک بار) (?:دانلود|نصب) (?:این )?(?:اپ(?:لیکیشن)?|برنامه)|""" +
            """(?:اپ(?:لیکیشن)?|برنامه) (?:را|رو) (?:نصب|دانلود) کنید|""" +
            """(?:به|در) (?:اپ(?:لیکیشن)?|برنامه|حساب) وارد شوید|وارد (?:اپ(?:لیکیشن)?|برنامه|حساب) شو(?:ید)?|""" +
            """(?:به|روی) (?:اپ(?:لیکیشن)?|برنامه) برگرد(?:ید|ین)?|دوباره (?:وارد شوید|ثبتنام کنید)""",
    ), 4)
    private val appInstallInvitation = Cue(phrase(
        """(?:لینک|برای|جهت) (?:نصب|دانلود) (?:اپ(?:لیکیشن)?|برنامه|نسخه اندروید)|""" +
            """(?:دانلود|نصب) (?:اپ(?:لیکیشن)?|برنامه|نسخه اندروید) *(?=[:：])""",
    ), 4)
    private val installationPoints = Cue(phrase(
        """(?:نصب|دانلود) (?:اپ(?:لیکیشن)?|برنامه) *[:=：] *[0-9]{1,6} *امتیاز""",
    ), 4)
    private val incentiveParticipation = Cue(phrase(
        """(?:با |برای )?(?:شرکت|ورود) در (?:قرعهکشی|گردونه)|(?:در قرعهکشی|در بازی|در گردونه) شرکت کن(?:ید)?|""" +
            """شانس (?:خود را برای |برای )?برنده شدن|جایزه (?:بگیرید|دریافت کنید)|""" +
            """(?:هدیه|پاداش) (?:نصب|ورود|ثبتنام|بازگشت)|(?:پاداش|جایزه|هدیه) (?:برای |به )?(?:هر ورود|هر ثبتنام)""",
    ), 3)
    private val callQualification = Cue(phrase(
        """(?:با|در ازای|به ازای) (?:هر |اولین |نخستین )?(?:تماس|مکالمه)(?: موفق)?|""" +
            """(?:با|برای|پس از) [0-9]{1,3} *دقیقه (?:مکالمه|تماس)|""" +
            """[0-9]{1,3} *دقیقه (?:مکالمه|صحبت|تماس) (?:کنید|کنین)|""" +
            """(?:تماس بگیرید|مکالمه کنید) و""",
    ), 4)
    private val callBonus = Cue(phrase(
        """(?:مکالمه|دقیقه تماس) (?:رایگان|هدیه) (?:بگیرید|دریافت کنید)|""" +
            """[0-9]{1,4} *دقیقه (?:مکالمه |تماس )?(?:رایگان|هدیه)|""" +
            """(?:هدیه|جایزه) [0-9]{1,4} *دقیقه (?:مکالمه|تماس)|مکالمه بیشتر (?:با هزینه کمتر|هدیه)""",
    ), 3)
    private val prizeEvent = Cue(phrase(
        """گردونه(?: شانس)?|قرعهکشی(?: ماهانه| هفتگی| روزانه)?|بازی (?:جشنواره|رایگان|جایزه دار)|""" +
            """مسابقه (?:امتیازی|جایزه دار)|(?:به |با )شرط خرید (?:بسته|سرویس)""",
    ), 3)
    private val prizeParticipation = Cue(phrase(
        """شرکت کن(?:ید|ین)?|بازی کن(?:ید|ین)?|ثبتنام کن(?:ید|ین)?|(?:وارد|عضو) شو(?:ید)?|""" +
            """(?:با|در ازای|به ازای) (?:هر |اولین )?(?:خرید|فعالسازی) (?:بسته|سرویس|اشتراک)|""" +
            """(?:کد|شماره) (?:شرکت|ورود) (?:را |رو )?(?:بگیرید|بفرستید|ارسال کنید)""",
    ), 3)
    private val prizeBenefit = Cue(phrase(
        """(?:جایزه|پاداش|جوایز) (?:نقدی|ارزنده|ویژه|میلیونی)|برنده (?:شوید|می ?شوید)|""" +
            """(?:جایزه|پاداش|هدیه) (?:بگیرید|دریافت کنید)|شانس (?:برنده شدن|برد)""",
    ), 2)
    private val contestEntry = Cue(phrase(
        """پیش ?بینی(?:ت|تان|تون)? (?:را|رو) (?:ثبت|عوض|تغییر) ک(?:نید|نی)|""" +
            """(?:ثبت|تغییر) پیش ?بینی|در (?:مسابقه|رقابت|لیگ پیش ?بینی) شرکت کنید|شرکت در لیگ پیش ?بینی""",
    ), 4)
    private val sportsPrediction = Cue(phrase(
        """پیش ?بینی(?: نتیجه)? (?:بازی|دیدار|مسابقه|فوتبال)|پیش ?بینی (?:لیگ|نتیجه لیگ)""",
    ), 4)
    private val predictionPrize = Cue(phrase(
        """(?:امتیاز|سکه) جمع کنید|شرکت در قرعهکشی|جایزه ببرید|برنده شوید|(?:جایزه|جوایز) (?:نقدی|ارزنده)|""" +
            """قرعهکشی (?:بین|میان) شرکت کنندگان""",
    ), 3)
    private val contestPayoff = Cue(phrase(
        """(?:لیگ|مسابقه) پیش ?بینی|جایزه (?:لیگ|مسابقه)|(?:هر روز|هر هفته) (?:یک|[0-9]{1,6}) .{0,24} """ +
            """(?:برنده|جایزه|بدون قرعهکشی)|(?:برنده|جایزه) [0-9]{1,7} *نفر|[0-9]{1,4} *شانس بیشتر""",
    ), 3)
    private val minimumPurchase = Cue(phrase(
        """(?:با|به ازای) (?:خرید|پرداخت|سفارش) حداقل|(?:با|به ازای) هر [0-9]{1,7} *(?:گرم|میلی ?گرم|سوت|تومان|تومن|ریال|عدد)""",
    ), 4)
    private val prizeOpportunity = Cue(phrase(
        """برنده[^.!؟؛;\n]{0,48} (?:بشی|شوید|بشوید)|شانس (?:بیشتر|اضافه|برنده شدن)|""" +
            """(?:یک|[0-9]{1,3}) شانس بیشتر|در قرعهکشی شرکت کنید|جایزه (?:ببرید|بگیرید)""",
    ), 3)
    private val rewardUnits = Cue(phrase(
        """(?:دریافت|بگیرید|جمع کنید) *[0-9]{1,6} *(?:سکه|امتیاز|شانس)|""" +
            """[0-9]{1,6} *(?:سکه|امتیاز|شانس) (?:هدیه|اضافه|بیشتر)|(?:سکه|امتیاز) (?:هدیه|تشویقی)""",
    ), 3)
    private val challengeEntry = Cue(phrase(
        """(?:برای )?شرکت در (?:جشنواره|قرعهکشی|گردونه|چالش)|به (?:جشنواره|چالش) بپیوندید|""" +
            """با امتیاز(?:ات)?(?: خود|تان)? (?:در |وارد )?(?:جشنواره|قرعهکشی) شرکت کنید""",
    ), 4)
    private val ringbackPrizeEntry = Cue(phrase(
        """(?:با|به ازای|برای) (?:فعالسازی|خرید) (?:سرویس |اهنگ )?(?:پیشواز|اوای انتظار)""",
    ), 3)
    private val merchandiseDraw = Cue(phrase(
        """قرعهکشی (?:(?:یک|چند|[0-9]{1,3}) )?(?:دستگاه )?(?:گوشی|تبلت|لپ ?تاپ|خودرو)""",
    ), 3)
    private val referralInvitation = Cue(phrase(
        """(?:با|برای|به ازای|در ازای) (?:دعوت|معرفی) (?:از )?(?:هر )?(?:دوست|رفیق)(?:ت|ان|تون|تان)?|""" +
            """(?:دوست|رفیق)(?:ت|ان|تون|تان)? (?:را|رو) (?:دعوت|معرفی) کن(?:ید)?|""" +
            """از دوستان(?:ت|تان|تون)? (?:دعوت کنید|بخواهید عضو شوند)|""" +
            """(?:به ازای|برای) هر (?:دعوت|معرفی) موفق|""" +
            """(?:با|به ازای) دعوت از (?:یکی از|هر یک از|[0-9]{1,3} نفر از) دوستان(?:ت|تان|تون)?""",
    ), 4)
    private val referralRewardClaim = Cue(phrase(
        """(?:اعتبار|پاداش|جایزه|هدیه)(?: خرید| نقدی| ویژه)? (?:بگیر(?:ید)?|دریافت کنید)|""" +
            """(?:تا )?$VALUE (?:پاداش|جایزه|اعتبار|هدیه) (?:بگیر(?:ید|ین)?|ببر(?:ید|ین)?|دریافت کن(?:ید|ین)?)|""" +
            """پاداش (?:معرفی|دعوت) به حسابتان (?:اضافه می ?شود|واریز می ?شود)""",
    ), 3)
    private val referralDraw = Cue(phrase(
        """(?:شانس|فرصت) (?:شرکت|برنده شدن) در قرعه ?کشی|(?:وارد|راهی) قرعه ?کشی (?:شوید|می ?شوید)|""" +
            """در قرعه ?کشی(?: [\p{L}]{1,18}){0,3} """ +
            """(?:شرکت کن(?:ید|ین)?|شرکت می ?کن(?:ید|ین)|شرکت داده می ?ش(?:وید|ید|ین)|حضور پیدا می ?کنید)|""" +
            """(?:یک|[0-9]{1,3}) شانس (?:بیشتر|اضافه) (?:در|برای) قرعه ?کشی""",
    ), 3)

    fun hasSignInReward(evidence: CampaignEvidence): Boolean =
        evidence.matches(firstSignIn, mobileReward, appInstall, WEB)

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(firstAction, benefit, destination) || evidence.matches(rewardAction, rewardClaim) ||
            message.hasSignInReward || evidence.matches(appEntry, incentiveParticipation) ||
            evidence.matches(appEntry, rewardClaim) || evidence.matches(callQualification, callBonus) ||
            evidence.matches(appInstallInvitation, incentiveParticipation, route = WEB) ||
            evidence.matches(appInstallInvitation, rewardClaim, route = WEB) ||
            evidence.matches(installationPoints, prizeEvent, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.CONDITIONAL_REWARD, ClassificationReason.QUALIFYING_PURCHASE)
        evidence.matches(prizeEvent, prizeParticipation, prizeBenefit) ||
            evidence.matches(contestEntry, contestPayoff, route = WEB) ||
            evidence.matches(sportsPrediction, predictionPrize, route = WEB) ||
            evidence.matches(challengeEntry, rewardUnits, route = PURCHASE) ||
            evidence.matches(minimumPurchase, prizeOpportunity, route = WEB) ||
            evidence.matches(ringbackPrizeEntry, prizeParticipation, merchandiseDraw) ->
            ContextualPromotions.Match(ClassificationReason.SWEEPSTAKES, ClassificationReason.CONDITIONAL_REWARD)
        evidence.matches(pricedDiscount, saleAction, saleWindow, WEB) ->
            ContextualPromotions.Match(ClassificationReason.DISCOUNT, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(club, redeem, prize, PURCHASE) ||
            evidence.matches(birthday, birthdayGift, claimBirthdayGift, PURCHASE) ->
            ContextualPromotions.Match(ClassificationReason.LOYALTY_REWARD, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(invitation, destination, incentive, WEB) ||
            evidence.matches(referralInvitation, referralRewardClaim) ||
            evidence.matches(referralInvitation, referralDraw, route = WEB) ->
            ContextualPromotions.Match(ClassificationReason.REFERRAL, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(paidReferral, referralEnroll, referralBenefit, WEB) ->
            ContextualPromotions.Match(ClassificationReason.REFERRAL, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(replyProduct, reply, enrollment) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        else -> null
    }
}
