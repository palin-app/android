package org.persiansms.app.sms.classification

import java.util.regex.Pattern

internal object PalayProtection {
    private val negated = phrase("""(?:نشد(?:ه(?: است)?)?|نگردید)$""")
    private val caseReference = phrase("""(?:شماره|کد|شناسه) (?:سفارش|پیگیری|رهگیری|تراکنش|پرداخت|پرونده|حساب|مشترک|خط) *[:=：]? *[0-9][0-9 -]{2,24}|(?:سفارش|سرویس|اشتراک|عضویت|حساب|بسته)(?: (?:قبلی|فعلی|جاری|موجود|فعال|ثبت شده))?(?: (?:شما|تان|تون)|تان|تون)(?![\p{L}])|(?:سفارش|اشتراک|سرویس|بسته) (?:قبلی|فعلی|جاری|موجود|ثبت شده)(?![\p{L}])""")
    private val prospectService = phrase("""(?<![\p{L}])(?:(?:الان|هنوز|فعلا|تا الان|در حال حاضر) )?(?:(?:هیچ|هر|یک) )?(?:سرویس|اشتراک|عضویت|حساب)(?:ی| ها(?:ی)?ی?)? [^.!؟؛;\n]{0,62}?(?:فعال|تمدید|تایید|ثبت) (?:نشد(?:ه(?: است)?)?|نگردید)$""")
    private val advertisedPlan = phrase("""(?:این|همین|ان) (?:پیشنهاد|طرح|کمپین|جشنواره|امتیاز)|(?:پیشنهاد|طرح) (?:فروش|خرید|تخفیف|تشویقی)""")
    private val genericOrder = phrase("""(?:روی|برای|ویژه|مختص|مخصوص|شامل|اعمال (?:بر|به)) (?:تمام |همه |هر )?(?:سفارش|رزرو)(?: ها(?:ی)?|ها(?:ی)?) [^.!؟؛;\n]{0,30}?(?:ثبت|تایید|ارسال|پرداخت|تکمیل) (?:نشد(?:ه(?: است)?)?|نگردید)(?![\p{L}])""")
    private val benefit = phrase("""تخفیف|کوپن|حراج|هدیه|رایگان|پیشنهاد (?:ویژه|فروش|خرید|فعال ?سازی|تمدید)|(?:نرخ|قیمت)(?: [\p{L}]{1,18}){0,3} (?:کمتر|ویژه|پایینتر)|(?:کم کردن|کاهش|کسر) (?:نرخ|قیمت|مبلغ)|(?:با|همراه) کد(?: خرید)? (?:کمتر|ارزان)|ارزان(?:تر| میشه)|discount|coupon|voucher|offer|promo""")
    private val acquisition = phrase("""خرید|بخر(?:ید|ی)?|سفارش|رزرو|تمدید|فعالسازی|فعال ?سازی|پیشنهاد فروش|(?:دریافت|گرفتن) (?:کوپن|کد تخفیف)|کد (?:را|رو) (?:پیش از|قبل از|هنگام) پرداخت وارد کن(?:ید)?|(?:تخفیف|کوپن)(?: [\p{L}]{1,18}){0,3} (?:را|رو) (?:بگیر(?:ید)?|فعال کن(?:ید)?)|checkout|purchase|order now""")
    private val privatePlace = phrase("""(?:خونه|خانه|منزل)(?: ی)? (?:ما|من|ماست|مون|مامان|بابا)(?![\p{L}])|(?:خونه|خانه|منزل)(?: مون|مون| م)(?![\p{L}])""")
    private val personalMeeting = phrase("""میای|می ای|می ?یای|می ?خوای بیای|میایید|بیای|بیا|می ?ام|می ?رس(?:ی|ید)|تشریف می ?ارید|خبر بده|به من بگو""")
    private val caseFollowup = phrase("""(?:رسیدگی|پیگیری|پاسخ|نتیجه|بررسی|انجام|تکمیل|بسته شدن)(?: به| برای| پس از)? (?:همان |این )?(?:درخواست|تیکت|پرونده|دستور کار|سفارش)(?: (?:شماره|کد|شناسه|شما|تان)){0,2} *[:=：]? *[0-9]{4,24}(?![0-9])""")
    private val datedCase = phrase("""(?:در|مورخ|تاریخ|روز) *(?:تاریخ *)?[0-9]{1,4}[/.-][0-9]{1,2}(?:[/.-][0-9]{1,4})?(?![0-9])""")
    private val feedback = phrase("""بازخورد|نظر ?سنجی|رضایت ?سنجی|(?:ثبت|درج|ارسال) (?:نظر|دیدگاه|امتیاز)|نظر (?:خود|شما|تان)|ارزیابی (?:کیفیت|خدمات)""")
    private val incentive = phrase("""(?:جایزه|پاداش|تخفیف|کوپن|قرعه ?کشی|خرید|بخرید|برنده|رایگان|ثبت ?نام|عضویت)""")

    enum class Action {
        UNCHANGED,
        CAMPAIGN_NEGATED_ACCOUNT,
        CAMPAIGN_GENERIC_ORDER,
        PERSONAL_VISIT,
        REFERENCED_SERVICE_FEEDBACK,
        COMMERCIAL_AUTHENTICATION_MENTION,
        PURCHASE_CODE,
        PUBLIC_SERVICE_CATALOG,
        CONDITIONAL_TRADING_REWARD,
        UNCLAIMED_SERVICE_GIFT,
        LOAN_ACQUISITION,
        PROSPECTIVE_SERVICE_OFFER,
    }

    data class Result(
        val baselineDedicated: Boolean,
        val baselineFull: Boolean,
        val veto: Boolean,
        val action: Action,
        val observed: ClassificationReason,
        val text: ClassificationText,
        val authentication: AuthenticationDetector.Match?,
        val notice: EssentialDetector.Evidence?,
        val restorationEvidence: Boolean,
    ) {
        val original: ClassificationDecision
            get() = OfflineMessageClassifier.classifyDetected(text, authentication, notice)
    }

    private fun phrase(expression: String): Regex =
        Pattern.compile(expression, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE).toRegex()

    fun evaluate(message: ClassificationText, aboveThreshold: Boolean = false): Result {
        val auth = AuthenticationDetector.detect(message)
        val notice = if (auth == null) EssentialDetector.detect(message) else null
        val dedicated = auth?.code != null || notice?.let { it.confirmed && it.signal != ProtectionSignal.PERSONAL } == true
        val structured = if (auth != null || notice != null && notice.signal != ProtectionSignal.SECURITY) {
            auth?.code == null && EssentialDetector.isRestorableNotice(message)
        } else false
        val full = auth?.code != null || notice?.signal == ProtectionSignal.SECURITY || structured
        val observed = auth?.reason ?: notice?.reason ?: ClassificationReason.INSUFFICIENT_EVIDENCE
        fun result(veto: Boolean, action: Action = Action.UNCHANGED, restore: Boolean = false) =
            Result(dedicated, full, veto, action, observed, message, auth, notice, restore)

        if (aboveThreshold && auth != null) {
            val purchaseCode = auth.generic && auth.code?.let { PalayCommercialEvidence.usesGenericCodeForPurchase(message, it) } == true
            val promotionalCode = !auth.credentialPresent && auth.reason == ClassificationReason.AMBIGUOUS_AUTHENTICATION_CODE &&
                PalayCommercialEvidence.redeemsPromotionalCode(message)
            if ((purchaseCode || promotionalCode) && EssentialDetector.detect(message) == null &&
                !EssentialDetector.isRestorableNotice(message)
            ) return result(false, Action.PURCHASE_CODE)
        }
        if (auth != null && !full && aboveThreshold && auth.reason == ClassificationReason.AMBIGUOUS_AUTHENTICATION_CODE &&
            !auth.credentialPresent && !message.hasRetrieverPrefix && !message.hasRetrieverHash &&
            ((solicitation(message) && commercialCredentialDescription(message)) ||
                PalayCommercialEvidence.sellsCodeDelivery(message) ||
                PalayCommercialEvidence.advertisesPaymentCapability(message)) &&
            EssentialDetector.detect(message) == null
        ) return result(false, Action.COMMERCIAL_AUTHENTICATION_MENTION)
        if (aboveThreshold && notice?.signal == ProtectionSignal.FINANCIAL &&
            notice.reason == ClassificationReason.FINANCIAL_TRANSACTION &&
            PalayCommercialEvidence.conditionalTradingReward(message)
        ) return result(false, Action.CONDITIONAL_TRADING_REWARD)
        if (aboveThreshold && auth == null && !full &&
            notice?.reason in publicCatalogReasons && PalayCommercialEvidence.publicServiceCatalog(message)
        ) return result(false, Action.PUBLIC_SERVICE_CATALOG)
        if (aboveThreshold && !full && notice?.reason == ClassificationReason.MOBILE_SERVICE &&
            PalayCommercialEvidence.unclaimedServiceGift(message)
        ) return result(false, Action.UNCLAIMED_SERVICE_GIFT)
        if (aboveThreshold && !full && notice?.reason == ClassificationReason.ACCOUNT_STATUS &&
            PalayCommercialEvidence.loanAcquisition(message)
        ) return result(false, Action.LOAN_ACQUISITION)
        if (full || auth != null) {
            return result(dedicated || full, restore = auth?.code != null ||
                (auth == null && structured && notice?.confirmed == true))
        }
        if (dedicated) {
            val reason = checkNotNull(notice).reason
            if (reason == ClassificationReason.ACCOUNT_STATUS || reason == ClassificationReason.ORDER_UPDATE) {
                val retained = withoutWeakCampaignClauses(message, reason)
                if (retained != null) {
                    val residual = ClassificationText(retained.joinToString("\n"))
                    val residualEssential = EssentialDetector.detect(residual) != null ||
                        EssentialDetector.isRestorableNotice(residual) || AuthenticationDetector.detect(residual) != null
                    if (!residualEssential) {
                        return result(false, if (reason == ClassificationReason.ACCOUNT_STATUS) {
                            Action.CAMPAIGN_NEGATED_ACCOUNT
                        } else {
                            Action.CAMPAIGN_GENERIC_ORDER
                        })
                    }
                }
            }
            if (aboveThreshold && prospectiveNotice(message, notice)) {
                return result(false, Action.PROSPECTIVE_SERVICE_OFFER)
            }
            return result(true, restore = caseReference.containsMatchIn(message.lines))
        }
        val lines = message.lines
        if ((notice == null || notice.signal == ProtectionSignal.PERSONAL) &&
            !message.hasLink && privatePlace.containsMatchIn(lines) && personalMeeting.containsMatchIn(lines) &&
            !benefit.containsMatchIn(lines) && !message.promotionEvidence.archive
        ) {
            return result(true, Action.PERSONAL_VISIT, restore = true)
        }
        if (caseFollowup.containsMatchIn(lines) && datedCase.containsMatchIn(lines) && feedback.containsMatchIn(lines) &&
            !incentive.containsMatchIn(lines)
        ) {
            return result(true, Action.REFERENCED_SERVICE_FEEDBACK, restore = true)
        }
        return result(false)
    }

    fun solicitation(message: ClassificationText): Boolean {
        val promotion = message.promotionEvidence
        if (ClassificationReason.EXPLICIT_SOLICITATION in promotion.reasons) return true
        if (!promotion.archive) return false
        val text = message.marketingText
        val offer = benefit.find(text) ?: return false
        return (solicitationAction.findAll(text) + giftCardAction.findAll(text).filter { message.hasLink }).any { action ->
            !offer.overlaps(action) && minOf(
                kotlin.math.abs(offer.range.last - action.range.first),
                kotlin.math.abs(action.range.last - offer.range.first),
            ) <= 120
        }
    }

    private fun commercialCredentialDescription(message: ClassificationText): Boolean =
        message.advertisesAuthentication || message.hasPaymentFeatureOffer ||
            (credentialProduct.containsMatchIn(message.lines) && !credentialDelivery.containsMatchIn(message.lines))

    private fun prospectiveNotice(message: ClassificationText, notice: EssentialDetector.Evidence): Boolean {
        if (notice.reason !in prospectiveServiceReasons || caseReference.containsMatchIn(message.lines) ||
            message.hasBankingReference || !solicitation(message)
        ) return false
        val rules = EssentialRules.notices.filter { it.reason == notice.reason && it.signal == notice.signal }
        val status = message.clauses.filter { clause -> rules.any { it.confirmed.containsMatchIn(clause) } }
        if (status.isEmpty() || status.any { !prospectiveCondition.containsMatchIn(it) }) return false
        val residual = ClassificationText(message.clauses.filterNot(status::contains).joinToString("\n"))
        return AuthenticationDetector.detect(residual) == null && EssentialDetector.detect(residual) == null
    }

    private val solicitationAction = phrase(
        """(?:همین حالا|اکنون)? *(?:بخر(?:ید)?|سفارش (?:دهید|بدهید|بده)|ثبت ?نام (?:کنید|کن)|رزرو (?:کنید|کن)|تهیه کنید|درخواست دهید|(?:این|همین) (?:طرح|پیشنهاد|کوپن) را فعال کنید|checkout|order now|buy now)""",
    )
    private val giftCardAction = phrase("""(?:ساخت|خرید|تهیه|سفارش) کارت هدیه(?: دیجیتال)? *[:：]""")
    private val publicCatalogReasons = setOf(ClassificationReason.MOBILE_SERVICE, ClassificationReason.HOSTING_UPDATE)
    private val credentialProduct = phrase(
        """(?:خرید|فروش|ارایه|ارائه|راه اندازی|تعرفه) (?:پنل|سامانه|سرویس|خدمات) (?:ارسال|تولید) (?:رمز|کد)|(?:پنل|سرویس) پیامکی (?:رمز|کد) (?:ورود|تایید|یک ?بار مصرف)""",
    )
    private val credentialDelivery = phrase(
        """(?:رمز|کد) (?:ورود |تایید )?(?:شما|حساب شما)|(?:در اختیار|به اشتراک) نگذار|(?:زمان|مدت) اعتبار (?:کد|رمز)|برای ورود به حساب""",
    )
    private val prospectiveCondition = phrase(
        """^(?:با (?:خرید|ثبت ?نام|سفارش|تمدید)|در صورت (?:خرید|ثبت ?نام|سفارش|تمدید)|برای (?:خرید|ثبت ?نام|سفارش|تمدید)|اگر (?:بخرید|ثبت ?نام کنید|سفارش دهید|تمدید کنید))""",
    )
    private val prospectiveServiceReasons = setOf(
        ClassificationReason.MOBILE_SERVICE, ClassificationReason.ACCOUNT_STATUS,
        ClassificationReason.ORDER_UPDATE, ClassificationReason.HOSTING_UPDATE, ClassificationReason.FINANCIAL_TRANSACTION,
    )

    private fun withoutWeakCampaignClauses(message: ClassificationText, reason: ClassificationReason): List<String>? {
        if (caseReference.containsMatchIn(message.lines)) return null
        val retained = ArrayList<String>()
        var found = false
        for (clause in message.clauses) {
            val weakContext = if (reason == ClassificationReason.ACCOUNT_STATUS) {
                prospectService.containsMatchIn(clause) && advertisedPlan.containsMatchIn(clause)
            } else {
                genericOrder.containsMatchIn(clause)
            }
            if (weakContext && isOnlyNegatedGenericEvidence(clause, reason)) found = true else retained.add(clause)
        }
        val remainder = retained.joinToString("\n")
        return retained.takeIf { found && benefit.containsMatchIn(remainder) && acquisition.containsMatchIn(remainder) }
    }

    private fun isOnlyNegatedGenericEvidence(clause: String, reason: ClassificationReason): Boolean {
        var matched = false
        for (rule in EssentialRules.notices) {
            if (rule.signal == ProtectionSignal.PERSONAL) continue
            for (match in rule.confirmed.findAll(clause)) {
                if (rule.reason != reason || !negated.containsMatchIn(match.value)) return false
                matched = true
            }
        }
        return matched
    }
}
