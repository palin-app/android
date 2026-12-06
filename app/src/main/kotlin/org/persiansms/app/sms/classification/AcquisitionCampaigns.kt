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
        """(?:با|برای|پس از|به ازای) (?:اولین|نخستین) ورود به (?:اپلیکیشن|برنامه)""",
    ), 4)
    private val mobileReward = Cue(phrase(
        """[0-9]{1,4} *(?:گیگ(?:ابایت)?|مگ(?:ابایت)?) (?:اینترنت )?(?:هدیه|رایگان)""",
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

    fun hasSignInReward(evidence: CampaignEvidence): Boolean =
        evidence.matches(firstSignIn, mobileReward, appInstall, WEB)

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? = when {
        evidence.matches(firstAction, benefit, destination) || evidence.matches(rewardAction, rewardClaim) ||
            message.hasSignInReward ->
            ContextualPromotions.Match(ClassificationReason.CONDITIONAL_REWARD, ClassificationReason.QUALIFYING_PURCHASE)
        evidence.matches(pricedDiscount, saleAction, saleWindow, WEB) ->
            ContextualPromotions.Match(ClassificationReason.DISCOUNT, ClassificationReason.PURCHASE_ACTION)
        evidence.matches(club, redeem, prize, PURCHASE) ->
            ContextualPromotions.Match(ClassificationReason.LOYALTY_REWARD, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(invitation, destination, incentive, WEB) ->
            ContextualPromotions.Match(ClassificationReason.REFERRAL, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(paidReferral, referralEnroll, referralBenefit, WEB) ->
            ContextualPromotions.Match(ClassificationReason.REFERRAL, ClassificationReason.PURCHASE_INCENTIVE)
        evidence.matches(replyProduct, reply, enrollment) ->
            ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
        else -> null
    }
}
