package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.CampaignEvidence.Cue
import org.persiansms.app.sms.classification.CampaignEvidence.Route.PURCHASE
import org.persiansms.app.sms.classification.CampaignEvidence.Route.WEB
import org.persiansms.app.sms.classification.ClassificationRules.phrase

internal object RetailAndOutreachCampaigns {
    private const val PRODUCT =
        """(?:مرغ|ماهی|گوشت|برنج|روغن|ماکارونی|پنیر|شیر|ماست|کره|تخم ?مرغ|رب گوجه|تن ماهی|حبوبات|قند|شکر|""" +
            """چای|نوشابه|بیسکویت|سیب|موز|پرتقال|سیب ?زمینی|گوجه ?فرنگی|پیاز|مواد شوینده|پوشک|دستمال|مایع ظرفشویی)"""
    private const val PRICE = CommercialTerms.VALUE
    private val item = Regex(
        """(?m)^ *[•\-–—*]{0,3} *($PRODUCT)(?: [\p{L}]{1,14}){0,3} *[:=–—\-]{0,2} *""" +
            """(?:(?:[0-9]{1,3} *درصد)|$PRICE|[0-9]{2,6})""" +
            """(?: *[،,.!؟]| *[|]| *$| +(?:تخفیف|به بالا|فقط)(?![\p{L}\p{N}]))""",
    )
    private val inLineItem = Regex(
        """(?:^|[|؛•،\n]) *($PRODUCT)(?: [\p{L}]{1,14}){0,2} *[:=–—\-]? *""" +
            """(?:[0-9]{1,3} *درصد|$PRICE|[0-9]{2,6})(?= *[|؛•،\n]| *$)""",
    )
    private val retailFrame = phrase(
        """فروش ویژه|زنگ تخفیف|جشنواره|حراج|کف قیمت|مرز قیمت|(?:قیمت|نرخ) ویژه|شگفت انگیز|""" +
            """فقط (?:امروز|فردا|تا امشب)|تا امشب|(?:زمان|تعداد|فرصت|موجودی) محدود|""" +
            """[0-9]{1,3} *درصد تخفیف|حراج (?:اخر هفته|پایان هفته)|قیمت افتتاح(?:یه)?|جمعه سیاه|black friday""",
    )
    private val retailOutlet = phrase("""(?:شعبه|شعب|فروشگاه)(?: های)? (?:منتخب|زنجیره ای)|(?:هایپر|سوپر) ?مارکت""")
    private val sale = Cue(phrase("""[0-9]{1,3} *درصد|کوپن|کد تخفیف"""), 3)
    private val saleCampaign = Cue(phrase("""زنگ تخفیف|جشنواره (?:خرید|فروش)|فروش ویژه|حراج(?: بزرگ)?|کف قیمت"""), 4)
    private val guide = Cue(phrase(
        """(?:پاسخ|جواب) (?:به )?(?:تمام |همه )?(?:سوال|پرسش)(?: ها| های|ات)?(?: شما)?|""" +
            """راهنما(?:ی)?|مزایا و کاربرد(?:ها)?|شرایط (?:و سیم ?کارت(?: ها| های)? قابل استفاده|استفاده)|سوالات متداول""",
    ), 3)
    private val guideSubject = Cue(phrase(
        """خرید و فعالسازی|(?:شرایط|نحوه) (?:خرید|عضویت|فعالسازی)|""" +
            """(?:بسته|سیم ?کارت|خدمت|اشتراک|طرح) (?:اعتباری|اینترنت|مکالمه|ویژه|جدید)|تعرفه(?: ها)?|""" +
            """دوره اموزشی|اشتراک ویژه|اپلیکیشن|افزونه""",
    ), 2)
    private val readMore = Cue(phrase(
        """اطلاعات بیشتر|مشاهده (?:جزییات|شرایط|مزایا|راهنما)|بیشتر بدانید|بخوان(?:ید|ین)|""" +
            """کلیک کنید|مطالعه کنید|(?:ببینید|مشاهده کنید)|(?:همه چیز|تمام جزییات) (?:درباره|در مورد)""",
    ), 3)
    private val guideHeading = Cue(phrase(
        """(?:پاسخ|جواب) (?:به )?(?:تمام|همه) (?:سوال|پرسش)(?: ها| های|ات)?(?: شما)?|""" +
            """راهنمای (?:خرید|فعالسازی)|(?:شرایط و سیم ?کارت(?: ها| های)? قابل استفاده)|مزایا و کاربرد(?:ها)?""",
    ), 4)
    private val purchaseGuide = Cue(phrase("""راهنمای (?:خرید|فعالسازی|عضویت)|شرایط (?:خرید|فعالسازی)"""), 4)
    private val operator = Cue(phrase(
        """بسته (?:اینترنت|مکالمه|شبانه|ترکیبی|هدیه)|(?:هدیه|بسته) اینترنت|""" +
            """اهنگ پیشواز|اوای انتظار|کد (?:اوا|اهنگ|پیشواز)|rbt|ringback tone""",
    ), 3)
    private val activate = Cue(phrase(
        """فعالسازی|(?:خرید|انتخاب|سفارش) (?:اهنگ|اوا|پیشواز|بسته)|""" +
            """(?:شمارهگیری|کد دستوری) (?:خرید|فعالسازی)|ارسال عدد [0-9]{1,6} برای (?:خرید|فعالسازی)""",
    ), 3)
    private val operatorPitch = Cue(phrase(
        """پیشنهاد (?:اختصاصی|ویژه)|فقط برای شما|تا امشب|بسته با تخفیف|تعرفه ویژه|هدیه|""" +
            """اهنگ (?:محبوب|برگزیده|جدید)|[0-9]{1,3} *درصد|$PRICE""",
    ), 2)
    private val enrollment = Cue(phrase(
        """(?:ثبتنام|عضویت|دانلود|نصب|تماشا|مشاهده|شرکت) (?:کنید|کنین)|""" +
            """(?:برای|جهت) (?:ثبتنام|عضویت|دانلود|نصب|تماشا|شرکت)|""" +
            """(?:ثبتنام|عضویت|تماشا|دانلود|نصب|مشاهده) *(?=[:：]|${ClassificationText.LINK})|""" +
            """در (?:لایو|پخش زنده|وبینار) (?:شرکت کنید|همراه شوید)|تماشای (?:انلاین|رایگان)|عضو (?:شوید|شوین)|join now""",
    ), 3)
    private val offering = Cue(phrase(
        """وبینار|کارگاه(?: اموزشی)?|دوره (?:اموزشی|انلاین)|بوت ?کمپ|کلاس (?:انلاین|اموزشی)|""" +
            """فیلم(?: سینمایی)?|سریال|انیمیشن|پخش زنده|کانال (?:واتس ?اپ|تلگرام|رسمی|جدید)|""" +
            """رونمایی از (?:اپلیکیشن|برنامه|افزونه|سرویس)|اپلیکیشن جدید|افزونه جدید""",
    ), 4)
    private val promotionalFrame = phrase(
        """دعوت|رایگان|ظرفیت|ویژه|تازه|برای اولین بار|رونمایی|افتتاح|منتشر شد|اکران|پخش زنده|برگزار می ?شود|""" +
            """از دست نده(?:ید|ین)?|دسترسی ازاد|ثبتنام عمومی|برای همه""",
    )
    private val jobs = Cue(phrase(
        """استخدام|فرصت (?:همکاری|شغلی)|موقعیت شغلی|جذب نیرو|کاریابی|job openings?""",
    ), 3)
    private val resumes = Cue(phrase(
        """ارسال رزومه|ثبت رزومه|رزومه بفرستید|(?:مشاهده|دریافت) فرصت (?:ها|های)? شغلی|""" +
            """برای استخدام|درخواست همکاری (?:دهید|بفرستید)|apply now""",
    ), 3)
    private val jobFrame = Cue(phrase(
        """کارفرما(?:یان|ها| های)?|چند شرکت|فرصت (?:ها|های) جدید|فراخوان عمومی|استخدام سراسری|""" +
            """همه رشته(?: ها)?|در شهر(?: ها| های)? مختلف|تکمیل کادر|حقوق و مزایا""",
    ), 2)
    private val rewards = Cue(phrase(
        """قرعهکشی|گردونه شانس|برنده (?:شوید|شوین|شو)|نظرسنجی|امتیاز باشگاه|رفرال|معرفی دوستان|عضویت در کمپین""",
    ), 3)
    private val participate = Cue(phrase(
        """شرکت کنید|بچرخانید|دوستان(?: خود|تان|ت)? را دعوت کنید|دعوت از دوستان|""" +
            """لینک (?:معرفی|دعوت) را (?:بفرستید|ارسال کنید)|نظر بدهید|برنده شوید|ثبتنام کنید|عضو شوید""",
    ), 3)
    private val incentive = Cue(phrase(
        """جایزه|هدیه|پاداش|شانس (?:بیشتر|برنده شدن)|امتیاز (?:خرید|هدیه)|(?:بین|در میان) شرکت کنندگان""",
    ), 2)
    private val publicSubject = Cue(phrase(
        """راهپیمایی|ستاد (?:انتخاباتی|برگزاری)|مراسم (?:مذهبی|عمومی|ملی)|یادواره|""" +
            """پویش (?:مردمی|سراسری|ملی)|گردهمایی (?:عمومی|مردمی)|کاروان زیارتی|جمع ?اوری نذورات|""" +
            """(?:نذر|نذری|کمک) (?:مردمی|عمومی)|درخواست کمک مالی|دفاع مقدس|نامزد انتخاباتی|رایگیری""",
    ), 3)
    private val publicAction = Cue(phrase(
        """(?:برای|جهت) (?:حضور|مشارکت|شرکت)|دعوت (?:عمومی|به حضور)|به پویش بپیوندید|""" +
            """کمک کنید|برای کمک|حمایت کنید|مشارکت کنید|به (?:ستاد|مراسم) بپیوندید|رای بده(?:ید|ین)?""",
    ), 3)
    private val publicFrame = Cue(phrase(
        """همشهریان گرامی|از عموم(?: مردم)?|ساعت [0-9]{1,2}|مکان برگزاری|محل تجمع|مسیر حرکت|""" +
            """پخش زنده|اعلام حضور|همه دعوتید|حضور پرشور|مشارکت مردمی|فراخوان سراسری|واریز نذورات""",
    ), 2)
    private val fundraiser = Cue(phrase(
        """پویش (?:همدلی|کمک|نذری|حمایت)|جمع ?اوری (?:کمک مردمی|نذورات|کمک مالی)|""" +
            """کمپین (?:خیریه|کمک|نیکوکاری)|طرح (?:اطعام|حمایت از نیازمندان)|گلریزان|کمک به (?:نیازمندان|اسیب دیدگان)""",
    ), 3)
    private val contribution = Cue(phrase(
        """(?:کمک|اهدای|پرداخت|مشارکت) (?:کنید|بفرمایید|نمایید)|(?:برای|جهت) واریز|به پویش بپیوندید|""" +
            """(?:برای|لینک) (?:کمک|مشارکت|حمایت)|واریز (?:نذر|نذورات|کمک)|donate now""",
    ), 3)
    private val distribution = Cue(phrase(
        """فراخوان(?: عمومی| سراسری| مردمی)|دعوت (?:عمومی|همگانی)|کمک(?: ?های)? مردمی|از عموم(?: مردم)?|""" +
            """تا پایان پویش|از طریق درگاه|همه می توانند|همه دعوتید""",
    ), 2)
    private val donationRoute = Cue(phrase(
        """(?:درگاه|لینک) (?:پرداخت|کمک|نذورات)|(?:شماره کارت|شماره حساب|شبا) (?:پویش|خیریه|نذورات)|""" +
            """پرداخت به حساب (?:خیریه|پویش)|شماره کارت *[:：] *[0-9][0-9 -]{13,24}[0-9]""",
    ), 2)
    private val newsletter = Cue(phrase(
        """خبرنامه (?:روزانه|هفتگی|سیاسی)|کانال (?:اخبار|خبری)|اخبار (?:لحظه ?ای|سیاسی|انتخابات)|""" +
            """(?:تازه ?ترین|مهم ?ترین) اخبار (?:روز|انتخابات|سیاسی)""",
    ), 3)
    private val followNews = Cue(phrase(
        """(?:عضو|مشترک) شوید|به کانال بپیوندید|اخبار را دنبال کنید|برای دریافت اخبار|دنبال کنید|join the channel""",
    ), 3)
    private val newsletterPitch = Cue(phrase(
        """هر روز|هر هفته|به صورت رایگان|سریع تر از همه|پوشش زنده|خبر(?: ?های)? اختصاصی|علاقه مندان|پوشش لحظه ?ای""",
    ), 2)

    fun match(message: ClassificationText, evidence: CampaignEvidence): ContextualPromotions.Match? {
        val text = evidence.text
        return when {
            hasRetailList(text) && (retailFrame.containsMatchIn(text) ||
                ((message.hasUnsubscribe || message.campaignDomains.isNotEmpty()) &&
                    (retailOutlet.containsMatchIn(text) || sale.pattern.containsMatchIn(text)))) ->
                ContextualPromotions.Match(ClassificationReason.COMMERCIAL_LISTING, ClassificationReason.COMMERCIAL_TERMS)
            evidence.matches(saleCampaign, sale, route = WEB) ||
                message.hasUnsubscribe && evidence.matches(saleCampaign, sale) ->
                ContextualPromotions.Match(ClassificationReason.CAMPAIGN, ClassificationReason.DISCOUNT)
            evidence.matches(guide, readMore, guideSubject, WEB) ||
                evidence.matches(guideHeading, enrollment, route = WEB) ||
                evidence.matches(purchaseGuide, readMore, route = WEB) ->
                ContextualPromotions.Match(ClassificationReason.PRODUCT_ANNOUNCEMENT, ClassificationReason.LINKED_OFFER)
            evidence.matches(operator, activate, operatorPitch, PURCHASE) ->
                ContextualPromotions.Match(ClassificationReason.PACKAGE_OFFER, ClassificationReason.ACTIVATION_INSTRUCTIONS)
            promotionalFrame.containsMatchIn(text) && evidence.matches(offering, enrollment, route = WEB) ->
                ContextualPromotions.Match(ClassificationReason.MEDIA_PROMOTION, ClassificationReason.REGISTRATION_OFFER)
            evidence.matches(jobs, resumes, jobFrame, WEB) ->
                ContextualPromotions.Match(ClassificationReason.REGISTRATION_OFFER, ClassificationReason.PURCHASE_ACTION)
            evidence.matches(rewards, participate, incentive, WEB) ||
                message.hasUnsubscribe && evidence.matches(rewards, participate, incentive) ->
                ContextualPromotions.Match(ClassificationReason.LOYALTY_REWARD, ClassificationReason.PURCHASE_INCENTIVE)
            evidence.matches(publicSubject, publicAction, publicFrame) ->
                ContextualPromotions.Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.EVENT_INVITATION, explicit = true)
            evidence.matches(fundraiser, contribution, distribution, WEB) ||
                evidence.matches(fundraiser, contribution, distribution) && message.hasUnsubscribe ||
                evidence.matches(fundraiser, contribution, donationRoute) ->
                ContextualPromotions.Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.EVENT_INVITATION)
            evidence.matches(newsletter, followNews, newsletterPitch, WEB) ->
                ContextualPromotions.Match(ClassificationReason.TOPIC_BROADCAST, ClassificationReason.BRAND_OUTREACH)
            else -> null
        }
    }

    private fun hasRetailList(text: String): Boolean =
        sequenceOf(item, inLineItem).flatMap { pattern -> pattern.findAll(text).take(PromotionRules.MATCH_LIMIT) }
            .map { it.groupValues[1] }.distinct().take(2).count() == 2
}

