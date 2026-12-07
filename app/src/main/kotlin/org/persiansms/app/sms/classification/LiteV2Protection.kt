package org.persiansms.app.sms.classification

import java.util.regex.Pattern

internal object LiteV2Protection {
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
    }

    data class Result(
        val baselineDedicated: Boolean,
        val baselineFull: Boolean,
        val veto: Boolean,
        val action: Action,
        val observed: ClassificationReason,
        val original: ClassificationDecision,
        val text: ClassificationText,
    )

    private fun phrase(expression: String): Regex =
        Pattern.compile(expression, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE).toRegex()

    fun evaluate(message: ClassificationText): Result {
        val auth = AuthenticationDetector.detect(message)
        val notice = if (auth == null) EssentialDetector.detect(message) else null
        val original = OfflineMessageClassifier.classifyDetected(message, auth, notice)
        val dedicated = auth?.code != null || notice?.let { it.confirmed && it.signal != ProtectionSignal.PERSONAL } == true
        val full = original.classification == Classification.AUTHENTICATION ||
            ProtectionSignal.SECURITY in original.protection ||
            (original.protection.isNotEmpty() && EssentialDetector.isRestorableNotice(message))
        val observed = auth?.reason ?: notice?.reason ?: ClassificationReason.INSUFFICIENT_EVIDENCE
        fun result(veto: Boolean, action: Action = Action.UNCHANGED) =
            Result(dedicated, full, veto, action, observed, original, message)

        if (full || auth != null) return result(dedicated || full)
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
            return result(true)
        }
        val lines = message.lines
        if ((notice == null || notice.signal == ProtectionSignal.PERSONAL) &&
            !message.hasLink && privatePlace.containsMatchIn(lines) && personalMeeting.containsMatchIn(lines) &&
            !benefit.containsMatchIn(lines) && !PromotionDetector.detect(message).archive
        ) {
            return result(true, Action.PERSONAL_VISIT)
        }
        if (caseFollowup.containsMatchIn(lines) && datedCase.containsMatchIn(lines) && feedback.containsMatchIn(lines) &&
            !incentive.containsMatchIn(lines)
        ) {
            return result(true, Action.REFERENCED_SERVICE_FEEDBACK)
        }
        return result(false)
    }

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
