package org.persiansms.app.sms

internal fun reviewProtectionSignals(message: ClassificationText): Set<ProtectionSignal> = buildSet {
    val rules = ClassificationRules
    val text = message.text
    if (rules.explicitAuthentication.containsMatchIn(text) || rules.genericAuthentication.containsMatchIn(text) ||
        rules.codeLabel.findAll(text).any { label -> rules.otherCodeLabel.findAll(text).none { it.overlaps(label) } } ||
        message.hasRetrieverHash()
    ) add(ProtectionSignal.AUTHENTICATION)
    if (rules.bankingReviewCue.containsMatchIn(text)) add(ProtectionSignal.FINANCIAL)
    if (rules.securitySubject.containsMatchIn(text)) add(ProtectionSignal.SECURITY)
    if (rules.serviceReviewCue.containsMatchIn(text)) add(ProtectionSignal.SERVICE)
}

internal object FinancialDetector {
    fun matches(text: String): Boolean = with(ClassificationRules) {
        if (financialReceipt.containsMatchIn(text) || bankingAmount.containsMatchIn(text) ||
            text.hasRelated(installment, installmentStatus)
        ) return true
        val transactionText = conditionalPurchaseCredit.replace(text, " ")
        transactionText.hasRelated(financialEvent, financialContext)
    }
}

internal object AccountSecurityDetector {
    fun matches(text: String): Boolean = with(ClassificationRules) {
        securityNotice.containsMatchIn(text) || text.hasRelated(securitySubject, securityEvent, allowOverlap = true)
    }
}

internal object ServiceDetector {
    fun detect(text: String): Set<ClassificationReason> = buildSet {
        for (rule in ClassificationRules.service) {
            if (text.hasRelated(rule.subject, rule.event, allowOverlap = true)) add(rule.reason)
        }
    }
}

internal object PromotionDetector {
    fun detect(message: ClassificationText): Evidence {
        val text = message.text
        val cues = ClassificationRules.promotion.flatMap { rule ->
            rule.cue.findAll(text).map { rule.reason to it }.toList()
        }
        val support = ClassificationRules.promotionSupport.flatMap { (reason, pattern) ->
            pattern.findAll(text).map { reason to it }.toList()
        }
        val signals = cues + support
        val corroboratingReasons = buildSet {
            for ((reason, cue) in cues) {
                for ((otherReason, otherCue) in signals) {
                    val gap = maxOf(cue.range.first - otherCue.range.last, otherCue.range.first - cue.range.last)
                    if (otherReason != reason && gap in 1..MAX_CONTEXT_GAP) {
                        add(reason)
                        add(otherReason)
                    }
                }
            }
        }
        val explicitReasons = ClassificationRules.promotion.filter { it.explicit.containsMatchIn(text) }.map { it.reason }
        val reasons = buildSet {
            addAll(cues.map { it.first })
            addAll(explicitReasons)
            addAll(corroboratingReasons)
            if (message.hasUnsubscribeFooter) add(ClassificationReason.UNSUBSCRIBE_11)
        }
        return Evidence(
            hasAdvertising = corroboratingReasons.isNotEmpty() || explicitReasons.isNotEmpty(),
            highConfidence = corroboratingReasons.isNotEmpty(),
            reasons = reasons,
        )
    }

    internal data class Evidence(
        val hasAdvertising: Boolean,
        val highConfidence: Boolean,
        val reasons: Set<ClassificationReason>,
    )
}

private fun String.hasRelated(subject: Regex, event: Regex, allowOverlap: Boolean = false): Boolean =
    subject.findAll(this).any { topic ->
        val start = (topic.range.first - MAX_CONTEXT_GAP).coerceAtLeast(0)
        val end = topic.range.last + MAX_CONTEXT_GAP
        event.findAll(this, start).takeWhile { it.range.first <= end }.any { action ->
            action.range.last >= start && (allowOverlap || !topic.overlaps(action))
        }
    }

private const val MAX_CONTEXT_GAP = 80
