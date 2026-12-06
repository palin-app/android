package org.persiansms.app.sms.classification

import org.persiansms.app.sms.classification.ClassificationRules.phrase
import org.persiansms.app.sms.classification.CommercialTerms.PRICE

internal object BroadcastCampaigns {
    private const val NEAR = """[^.!؟؛;\n]{0,54}?"""
    private const val LINK = ClassificationText.LINK
    private const val POINTER = CommercialTerms.LINK_POINTER
    private const val CATALOG_WINDOW = 2200
    private const val MIN_CATALOG_OPTIONS = 4
    private const val SOCIAL = """(?:اینستاگرام|تلگرام|شبکه ?های اجتماعی|کانال (?:رسمی|تلگرامی))"""
    private const val TRACK = """(?:اوا|نوا|اهنگ)(?:ی| ?های(?:ی)?)?"""
    private val ringback = phrase(
        """$TRACK (?:انتظار|پیشواز|تماس ?گیرنده)|بوق انتظار|""" +
            """(?:سرویس|کد|اشتراک|خرید) پیشواز|پیشواز(?: ?های)? (?:همراه ?اول|ایرانسل|رایتل)""",
    )
    private val selectTrack = phrase(
        """(?:ارسال|پیامک) (?:شماره|کد) *(?:اوا|اهنگ|پیشواز)|""" +
            """(?:کد|شماره) *(?:اوا|اهنگ)(?:ی مورد ?نظر)? (?:را )?به [0-9]{3,8} (?:بفرستید|ارسال کنید)|""" +
            """(?:ارسال|پیامک) (?:عدد|کد|شماره)[^.!؟؛;\n]{0,28}?به\s{0,6}[0-9]{3,8}|""" +
            """(?:برای |جهت )?فعال ?سازی$NEAR[ :：،]*(?:ارسال|پیامک) (?:عدد|کد|شماره)|""" +
            """(?:کد|شماره) (?:دلخواه|مورد نظر) (?:را|رو) (?:بفرست(?:ید)?|پیامک کن(?:ید)?|ارسال کن(?:ید)?)""",
    )
    private val numberedTitle = Regex("""(?m)^[ \p{S}•]{0,8}[0-9]{1,5}[ .،,:\-)]{0,6}(?=[\p{sc=Arabic}])""")
    private val titleNumber = Regex("""(?m)^[^\n]{2,45}(?:[:=]|کد(?: اوا)?) *[0-9]{1,5} *$""")
    private val trailingTitleCode = Regex(
        """(?m)^[ \p{S}•]{0,8}[\p{L}\p{M}][^\n0-9]{1,70}?(?:[،,.：:] *| +(?=[0-9]{3}))([0-9]{2,5}) *$""",
    )
    private val catalogActivation = Regex(
        """(?m)^[ \p{S}•]{0,8}فعال ?سازی *[:：-]? *(?:ارسال|پیامک) """ +
            """[^\n0-9]{0,55}?(?:[0-9]{3,8}|شماره)[ .،!]*$""",
    )
    private val catalogRecommendation = Regex(
        """(?m)^[ \p{S}•]{0,8}(?:پیشنهاد(?:ی|ات| ?های)?|گزینه(?: ?های)? پیشنهادی|منتخب|گلچین)(?=[ \p{P}\p{S}]|$)""",
    )
    private val catalogSubmission = Regex(
        """(?m)^[ \p{S}•]{0,8}(?:ارسال|پیامک) *[:：-]? *کد[^\n0-9]{0,48}?[0-9]{3,8}[ .،!]*$""",
    )
    private val catalogReply = Regex(
        """(?m)^[ \p{S}•]{0,8}(?:فعال ?سازی[ :：-]{1,6})?(?:ارسال|پیامک) *[:：-]? *""" +
            """(?:کد|شماره|عدد)[^\n0-9]{0,52}?[0-9]{3,8}(?=[ .،!\n]|$)""",
    )
    private val catalogNumberedOption = Regex(
        """(?m)^[ \p{S}•]{0,8}([0-9]{2,5})[ .،,:\-)]{0,6}(?=[\p{sc=Arabic}])|""" +
            """^[ \p{S}•]{0,8}[\p{L}\p{M}][^\n0-9]{1,64}?(?:[ |،,.：:=\-]+|کد) *([0-9]{2,5}) *$""",
    )
    private val salesHeading = phrase(
        """(?:برترین|محبوب ?ترین|پرطرفدارترین|پیشنهادی(?: ما)?|گلچین|جدیدترین) $TRACK|""" +
            """$TRACK (?:پر ?طرفدار|محبوب|برتر|پیشنهادی|منتخب|جدید)(?:ترین)?""",
    )
    private val trackPreview = phrase(
        """(?:شنیدن|پخش|پیش ?شنوی|دانلود) $TRACK|$TRACK (?:مورد ?نظر|دلخواه)(?:ت|تان)? (?:را|رو) (?:انتخاب|فعال) کن(?:ید)?|""" +
            """(?:انتخاب|خرید|فعالسازی|فعال ?سازی) $TRACK|پیشواز(?:ت|تان)? (?:را|رو) (?:عوض|فعال) کن(?:ید)?""",
    )
    private val trackAcquisition = phrase("""(?:فعال|نصب|انتخاب) کن(?:ید)?|رایگان|تخفیف|هدیه|پیشنهاد ویژه|خرید""")
    private val trackSubscription = phrase(
        """(?:هزینه|تعرفه|اشتراک) *[:=]? *[0-9]{1,6}(?:[.,٬][0-9]{3})?(?: هزار)? *(?:تومان|ریال)|""" +
            """(?:هزینه|تعرفه) (?:ماهانه|هفتگی)|(?:تومان|ریال) در (?:ماه|هفته)|""" +
            """(?:ماهیانه|ماهانه|هفتگی) *$PRICE""",
    )
    private val packageHeading = phrase("""بسته(?: ?های?| ی)?""")
    private val dataAllowance = phrase("""[0-9]{1,5} *(?:گیگ(?:ابایت)?|مگابایت)(?:ی)?""")
    private val dialCode = ClassificationRules.ussd
    private val planSelection = phrase(
        """(?:فعال ?سازی|خرید) (?:بسته|با شماره ?گیری)|بهترین بسته(?: ?ها(?:ی)?)?|""" +
            """بسته(?: ?های)? (?:پیشنهادی|حجیم|شبانه|ساعتی|ویژه)|ویژه (?:ساعت|دانلود)|(?:قیمت|تعرفه)(?: بسته)?|""" +
            """(?:کد دستوری|شماره ?گیری) (?:برای |جهت )?(?:خرید|فعال ?سازی)""",
    )
    private val linkedPlanSelection = phrase("""(?:مشاهده و فعال ?سازی|خرید و فعال ?سازی|فعال ?سازی از طریق)""")
    private val planDuration = phrase("""[0-9]{1,3} *روزه|(?:[0-9]{1,2}|یک|دو|سه|شش|دوازده) *ماهه""")
    private val pricedPlan = phrase(CommercialTerms.PRICE)
    private val appPurchase = phrase("""خرید از (?:اپ|برنامه|اپلیکیشن)|خرید با کد دستوری|خرید با شماره ?گیری""")
    private val telecomProduct = phrase(
        """سیم ?کارت|شارژ (?:سیم ?کارت|اعتباری)|بسته(?: ?های)? (?:اینترنت|مکالمه|تماس|ترکیبی|دیتا|بی ?پایان|همه ?چیز تمام)|""" +
            """اینترنت (?:همراه|ثابت|خانگی|فیبر ?نوری|فیبر به خانه|adsl|vdsl|td[ -]?lte)|تلفن ثابت|ترابرد""",
    )
    private val telecomBenefit = phrase(
        """(?:تخفیف|هدیه) (?:خرید|ترابرد|وصل مجدد|نصب)|نصب رایگان|مودم (?:رایگان|اقساطی|قسطی)|""" +
            """(?:اینترنت|مکالمه|شارژ) (?:رایگان|هدیه|بی ?پایان)|تماس به ?صرفه|بسته(?: ?های)? (?:پیشنهادی|تشویقی|تخفیف ?دار|خوش ?امد(?:گویی)?)|""" +
            """(?:بازگشت|عودت) (?:مبلغ|هزینه) شارژ|پیشنهاد(?: ?های|ات) (?:ویژه|اختصاصی)""",
    )
    private val telecomAction = phrase(
        """(?:درخواست|ثبت درخواست|ثبت ?نام|خرید) (?:سیم ?کارت|اینترنت|بسته|فیبر ?نوری|ترابرد)|""" +
            """(?:خرید|فعال ?سازی|ترابرد|وصل) کن(?:ید|ین)?|فعال کن(?:ید|ین)?|""" +
            """(?:هدیه|بسته)(?: ?ات| ?تان| (?:خود|شما))?(?: را| رو)? بگیر(?:ید|ین)?|""" +
            """(?:شماره ?گیری|کد دستوری)|(?:از طریق|در) (?:اپ|برنامه|اپلیکیشن)""",
    )
    private val seasonalGreeting = phrase(
        """(?:نوروز|سال نو|یلدا|عید)(?:تان| شما| باستانی)? (?:مبارک|پیروز|خجسته)|""" +
            """(?:نوروز|سال نو|یلدا)(?: را)? (?:به شما )?تبریک می ?گوییم""",
    )
    private val customerThanks = phrase(
        """(?:یک سال |این (?:سال|مدت) )?(?:همراه ما|مشتری ما) بود(?:ید|ی)|""" +
            """(?:بابت|از) (?:یک سال )?(?:همراهی|اعتماد)(?: شما|تان|ت)""",
    )
    private val checkout = phrase(
        """برای تکمیل خرید(?:ت|تان| شما)|(?:خرید|سبد خرید|سرمایه گذاری)(?:ت| ?تان| شما)?$NEAR نیمه ?کاره (?:مانده|مونده)|""" +
            """(?:سفارش|سبد خرید)(?:ت|تان| شما)? (?:رو|را) (?:نیمه ?کاره|رها) کرد(?:ی|ید)""",
    )
    private val checkoutInvitation = phrase(
        """پشتیبانی (?:انلاین|[0-9]{1,2} ساعته)|(?:ارتباط|تماس) با (?:تیم )?پشتیبانی|""" +
            """(?:تا|که) خرید(?:ت|تان)? (?:انجام|تکمیل) (?:شود|بشه)|تکمیل سبد خرید|ادامه (?:خرید|سفارش)""",
    )
    private val social = phrase(SOCIAL)
    private val socialInvitation = phrase(
        """(?:ورود|پیوستن) به $SOCIAL|(?:به )?(?:کانال|صفحه) رسمی$NEAR (?:بپیوندید|سر بزنید)|""" +
            """(?:فعالیت|فروش)$NEAR در $SOCIAL از سر گرفته شد|""" +
            """(?:تخفیف(?: ?های)?|پیشنهاد(?: ?های)?)(?: جهانی| ویژه)? را در $SOCIAL""",
    )
    private val live = phrase("""لایو|پخش زنده|نشست زنده""")
    private val liveStart = phrase("""(?:شروع|اغاز) (?:شد|شده|می ?شود)|(?:امروز|امشب)|ساعت [0-9]{1,2}""")
    private val joinLive = phrase(
        """(?:ورود به|تماشای|شرکت در) (?:این )?(?:لایو|پخش زنده|نشست زنده)|""" +
            """(?m)^ *(?:ورود|تماشا) *[:：]? *(?:$POINTER *)?(?:\n *){0,3}(?=$LINK)""",
    )
    private val broadcastSchedule = phrase("""(?:از|در) شبکه (?:[0-9]{1,2}|یک|دو|سه|چهار|پنج|ورزش|نمایش)(?: سیما)?""")
    private val watch = phrase("""از دست ند(?:ه|ید|هید|ین)|تماشا کن(?:ید)?|بیننده باشید""")
    private val roundTheClock = phrase("""دسترسی (?:24 ساعته|شبانه ?روزی) به (?:همه )?خدمات""")
    private val retailLocation = phrase("""کیوسک (?:هوشمند|دیجیتال)|نمایندگی$NEAR شعبه""")
    private val retailServices = phrase("""خرید[،, ]+(?:و )?تعویض سیم ?کارت|خرید و (?:فروش|تعویض) سیم ?کارت""")
    private val newFundingMethod = phrase("""واریز (?:تومانی|ریالی|وجه) به صرافی از طریق (?:کارت به کارت|درگاه بانکی)""")
    private val featureAvailable = phrase("""برای شما (?:فعال|فراهم|در دسترس) (?:شد|شده است)""")
    private val exchangeSignature = phrase("""صرافی (?:ارز|ارزهای) دیجیتال""")
    private val challenge = phrase("""ماراتن|چالش (?:هفتگی|روزانه)|مسابقه (?:هفتگی|پیامکی)""")
    private val reward = phrase("""جایزه(?: ?ها(?:ی)?)?|جوایز|پاداش(?: نقدی)?|امتیاز""")
    private val prizeAmount = phrase(CommercialTerms.VALUE + """ (?:جایزه|پاداش نقدی)""")
    private val tournament = phrase("""جام ?جهانی|لیگ (?:برتر|قهرمانان)|مسابقات (?:ورزشی|فوتبال|والیبال)""")
    private val participate = phrase(
        """(?:تماس|هدیه) بگیر(?:ید)?|شرکت کن(?:ید|ی)?|شانست(?:ان)? (?:را|رو) امتحان کن(?:ید)?|""" +
            """(?:مسابقه|بازی|نتیجه(?: ?های)? بازی)$NEAR پیش ?بینی کن(?:ید)?|هم تماس بگیرید|تماس(?: ?تان)? را پاسخ دهید""",
    )
    private val anniversary = phrase(
        """(?:تولد|سالگرد) (?:[0-9]{1,3} *سالگی|ما|[\p{L}\p{M}]{2,18})|به مناسبت$NEAR(?:تولد|سالگرد)""",
    )
    private val giftInvitation = phrase(
        """(?:روش(?: ?های)?|برای) دریافت هدیه|(?:هدیه|جایزه) بگیر(?:ید|ین)?|پیشنهاد(?: ?های|ات) ویژه|""" +
            """(?:از )?اینجا (?:برش ?دار|بردار)(?:ید|ین)?|(?:هدیه|جایزه) (?:دارن|دارند|داریم)""",
    )
    private val gift = phrase("""هدیه(?: ?ای)?|جایزه""")
    private val specialPlans = phrase("""بسته(?: ?های)? (?:مخصوص|اختصاصی|پیشنهادی|بی ?پایان)""")
    private val planInvitation = phrase("""از بینشون انتخاب|(?:بسته|مخصوص خودت) (?:رو |را )?دیدی|انتخاب کن(?:ید)?|برای خرید بسته""")
    private val planPrice = phrase(
        """فقط(?: با)? *(?:${CommercialTerms.PRICE}|[0-9]{1,3} *(?:تا )?هزاری)|پیشنهاد [0-9]{1,2} از [0-9]{1,2}""",
    )
    private val numberAuction = phrase("""شرکت در حراج|حراج شماره(?: ?ها(?:ی)?)?|مزایده سیم ?کارت""")
    private val catalogNumber = Regex("""(?m)^[ \p{S}•]{0,8}9[0-9]{2}(?: [0-9]{2,4}){2,4}[ ]*$""")
    private val anniversaryDiscount = phrase("""تخفیف(?: ?ها(?:ی)?)?|حراج|فروش ویژه""")

    fun isRingbackCatalog(text: String): Boolean {
        if ('\n' in text && ("ارسال" in text || "پیامک" in text) &&
            (hasTextCatalog(text, catalogActivation) || hasTextCatalog(text, catalogSubmission, catalogRecommendation) ||
                hasCodedOptions(text))
        ) return true
        val named = ringback.containsMatchIn(text)
        val heading = salesHeading.containsMatchIn(text)
        if ((!named && !heading) || !selectTrack.containsMatchIn(text)) return false
        val catalog = numberedTitle.findAll(text).take(2).count() == 2 || titleNumber.findAll(text).take(2).count() == 2
        if (named) return catalog || heading || trackSubscription.containsMatchIn(text)
        return catalog && (trackSubscription.containsMatchIn(text) || trackPreview.containsMatchIn(text))
    }

    private fun hasTextCatalog(text: String, action: Regex, heading: Regex? = null): Boolean {
        return action.findAll(text).take(PromotionRules.MATCH_LIMIT).any { instruction ->
            val start = (instruction.range.first - CATALOG_WINDOW).coerceAtLeast(0)
            val catalog = text.substring(start, instruction.range.first)
            (heading == null || heading.containsMatchIn(catalog)) &&
                trailingTitleCode.findAll(catalog).take(PromotionRules.MATCH_LIMIT).map { it.groupValues[1] }.distinct()
                    .take(MIN_CATALOG_OPTIONS).count() == MIN_CATALOG_OPTIONS
        }
    }

    private fun hasCodedOptions(text: String): Boolean =
        catalogReply.findAll(text).take(PromotionRules.MATCH_LIMIT).any { instruction ->
            val start = (instruction.range.first - CATALOG_WINDOW).coerceAtLeast(0)
            catalogNumberedOption.findAll(text.substring(start, instruction.range.first)).take(PromotionRules.MATCH_LIMIT)
                .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.distinct()
                .take(MIN_CATALOG_OPTIONS).count() == MIN_CATALOG_OPTIONS
        }

    private fun isDataPlanCatalog(text: String): Boolean =
        packageHeading.containsMatchIn(text) && dataAllowance.findAll(text).take(2).count() == 2 &&
            ((planSelection.containsMatchIn(text) && dialCode.findAll(text).map { it.value }.distinct().take(2).count() == 2) ||
                (LINK in text && linkedPlanSelection.containsMatchIn(text) && planDuration.findAll(text).take(2).count() == 2))

    fun match(message: ClassificationText): ClassificationReason? {
        if (message.isRingbackCatalog) return ClassificationReason.RECURRING_SERVICE_OFFER
        val text = message.marketingText
        val link = ClassificationText.LINK in text
        val footer = message.hasUnsubscribe
        return when {
            ringback.find(text)?.let { service ->
                (link || footer || dialCode.containsMatchIn(text) || selectTrack.containsMatchIn(text)) &&
                    (trackPreview.findAll(text).any { it.range != service.range } ||
                        (trackSubscription.containsMatchIn(text) && trackAcquisition.findAll(text).any { !it.overlaps(service) }) ||
                        (salesHeading.containsMatchIn(text) && trackAcquisition.containsMatchIn(text)))
            } == true -> ClassificationReason.RECURRING_SERVICE_OFFER
            isDataPlanCatalog(text) -> ClassificationReason.PACKAGE_OFFER
            (link || dialCode.containsMatchIn(text)) && telecomProduct.containsMatchIn(text) &&
                telecomBenefit.containsMatchIn(text) && telecomAction.containsMatchIn(text) ->
                ClassificationReason.PACKAGE_OFFER
            link && specialPlans.containsMatchIn(text) && planInvitation.containsMatchIn(text) ->
                ClassificationReason.PACKAGE_OFFER
            (link || dialCode.containsMatchIn(text)) && dataAllowance.containsMatchIn(text) &&
                planDuration.containsMatchIn(text) && planPrice.containsMatchIn(text) &&
                (planSelection.containsMatchIn(text) || telecomAction.containsMatchIn(text)) ->
                ClassificationReason.PACKAGE_OFFER
            footer && dialCode.containsMatchIn(text) && dataAllowance.containsMatchIn(text) &&
                planDuration.containsMatchIn(text) && pricedPlan.containsMatchIn(text) && appPurchase.containsMatchIn(text) ->
                ClassificationReason.PACKAGE_OFFER
            link && numberAuction.containsMatchIn(text) && catalogNumber.findAll(text).take(3).count() == 3 ->
                ClassificationReason.COMMERCIAL_LISTING
            footer && seasonalGreeting.containsMatchIn(text) && customerThanks.containsMatchIn(text) ->
                ClassificationReason.BRAND_OUTREACH
            footer && link && anniversary.containsMatchIn(text) &&
                (anniversaryDiscount.containsMatchIn(text) ||
                    (gift.containsMatchIn(text) && giftInvitation.containsMatchIn(text))) -> ClassificationReason.LOYALTY_REWARD
            footer && link && checkout.containsMatchIn(text) && checkoutInvitation.containsMatchIn(text) ->
                ClassificationReason.CHECKOUT_REMINDER
            footer && link && social.containsMatchIn(text) && socialInvitation.containsMatchIn(text) ->
                ClassificationReason.BRAND_OUTREACH
            link && live.containsMatchIn(text) && liveStart.containsMatchIn(text) && (footer || joinLive.containsMatchIn(text)) ->
                ClassificationReason.MEDIA_PROMOTION
            footer && broadcastSchedule.containsMatchIn(text) && watch.containsMatchIn(text) -> ClassificationReason.MEDIA_PROMOTION
            link && challenge.containsMatchIn(text) && reward.containsMatchIn(text) && participate.containsMatchIn(text) ->
                ClassificationReason.SWEEPSTAKES
            link && tournament.containsMatchIn(text) && reward.containsMatchIn(text) && participate.containsMatchIn(text) ->
                ClassificationReason.SWEEPSTAKES
            link && prizeAmount.containsMatchIn(text) && tournament.containsMatchIn(text) -> ClassificationReason.SWEEPSTAKES
            roundTheClock.containsMatchIn(text) && retailLocation.containsMatchIn(text) && retailServices.containsMatchIn(text) ->
                ClassificationReason.COMMERCIAL_LISTING
            footer && link && newFundingMethod.containsMatchIn(text) && featureAvailable.containsMatchIn(text) &&
                exchangeSignature.containsMatchIn(text) -> ClassificationReason.PRODUCT_ANNOUNCEMENT
            else -> null
        }
    }
}
