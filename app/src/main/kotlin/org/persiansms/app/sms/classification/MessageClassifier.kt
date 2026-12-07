package org.persiansms.app.sms.classification

import kotlin.coroutines.cancellation.CancellationException

internal fun interface MessageClassifier {
    fun classify(body: String, sender: String): ClassificationDecision

    val version: Int get() = OfflineMessageClassifier.VERSION

    fun analyze(body: String, sender: String): MessageAnalysis = MessageAnalysis(body, classify(body, sender))

    fun analyzeForRouting(body: String, sender: String): MessageAnalysis = analyze(body, sender)
}

internal fun MessageClassifier.classifyOrNull(body: String, sender: String): ClassificationDecision? =
    classificationOrNull { classify(body, sender) }

internal fun MessageClassifier.analyzeOrNull(body: String, sender: String): MessageAnalysis? =
    classificationOrNull { analyze(body, sender) }

internal fun MessageClassifier.analyzeForRoutingOrNull(body: String, sender: String): MessageAnalysis? =
    classificationOrNull { analyzeForRouting(body, sender) }

internal data class HistoryDecision(
    val decision: ClassificationDecision,
    val pattern: AdaptiveTemplate?,
    val palin: PalinAssessment? = null,
)

internal fun MessageClassifier.historyDecision(body: String, salt: String?): HistoryDecision? {
    val analysis = analyzeForRoutingOrNull(body, "") ?: return null
    val pattern = salt?.takeUnless { analysis.decision.keywordFiltered }?.let(analysis::template)
    return HistoryDecision(analysis.decision, pattern)
}

internal inline fun <T> classificationOrNull(evaluate: () -> T): T? =
    try {
        evaluate()
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        null
    } catch (_: StackOverflowError) {
        // A recursive regex match must fail open without dropping the inbound message.
        null
    }

internal enum class Classification {
    UNKNOWN,
    AUTHENTICATION,
    POSSIBLE_AUTHENTICATION,
    FINANCIAL,
    ACCOUNT_SECURITY,
    SERVICE,
    MIXED_SERVICE_PROMOTION,
    PROMOTION,
    PERSONAL,
}

internal enum class ClassificationConfidence { HIGH, LIMITED }

internal enum class ProtectionSignal(val mask: Int) {
    AUTHENTICATION(1),
    FINANCIAL(2),
    SECURITY(4),
    SERVICE(8),
    PERSONAL(16),
}

internal enum class ClassificationReason(val storedCode: String? = null) {
    AUTHENTICATION_CONTEXT,
    SMS_RETRIEVER_FORMAT,
    STANDALONE_NUMBER,
    AMBIGUOUS_AUTHENTICATION_CODE,
    FINANCIAL_TRANSACTION,
    ACCOUNT_SECURITY_EVENT,
    MOBILE_SERVICE,
    ORDER_UPDATE,
    BILLING_UPDATE,
    HOSTING_UPDATE,
    SUPPORT_UPDATE,
    PUBLIC_SERVICE,
    ACCOUNT_STATUS,
    DISCOUNT,
    CAMPAIGN,
    PURCHASE_INCENTIVE,
    SWEEPSTAKES,
    FREE_DELIVERY,
    PACKAGE_OFFER,
    LIMITED_TIME,
    PURCHASE_ACTION,
    UNSUBSCRIBE_11,
    INSTALLMENT_UPDATE,
    MEDICAL_UPDATE,
    INSURANCE_UPDATE,
    PERSONAL_CONVERSATION,
    CONDITIONAL_REWARD,
    REFERRAL,
    FINANCING_OFFER,
    COMMERCIAL_LISTING,
    REGISTRATION_OFFER,
    QUALIFYING_PURCHASE,
    COMMERCIAL_TERMS,
    UNSUBSCRIBE,
    LINKED_OFFER,
    CAMPAIGN_TEMPLATE,
    BROADCAST_SENDER,
    PARTNER_PROGRAM,
    LOYALTY_REWARD,
    DELIVERY_OFFER,
    RECURRING_SERVICE_OFFER,
    ACTIVATION_INSTRUCTIONS,
    VOUCHER_CODE,
    CASHBACK_OFFER,
    INVESTMENT_OFFER,
    TRAVEL_OFFER,
    SURVEY_INVITATION,
    EVENT_INVITATION,
    PRODUCT_ANNOUNCEMENT,
    BRAND_OUTREACH,
    CHECKOUT_REMINDER,
    MEDIA_PROMOTION,
    SUBSCRIPTION_OFFER,
    EDUCATION_UPDATE,
    UTILITY_UPDATE,
    TOPIC_BROADCAST,
    CONTEXTUAL_PROMOTION,
    EXPLICIT_SOLICITATION,
    PERSONALIZED_RECOMMENDATION,
    KEYWORD_FILTER,
    EXACT_FEEDBACK,
    INSUFFICIENT_EVIDENCE,
    PUBLIC_ADVISORY,
    COMPARATIVE_OFFER,
    SERVICE_SOLICITATION,
    PALIN_SCORE("LITE_V2_SCORE"),
    PALIN_ADAPTIVE,
}

internal data class ClassificationDecision(
    val classification: Classification,
    val reasons: Set<ClassificationReason> = emptySet(),
    val protection: Set<ProtectionSignal> = emptySet(),
    val supportsRestoration: Boolean = false,
) {
    val confidence: ClassificationConfidence
        get() = if (classification == Classification.UNKNOWN || classification == Classification.POSSIBLE_AUTHENTICATION) {
            ClassificationConfidence.LIMITED
        } else {
            ClassificationConfidence.HIGH
        }
    val archive: Boolean get() = classification == Classification.PROMOTION && protection.isEmpty()
    val archiveFromSavedContact: Boolean get() = archive && ClassificationReason.EXPLICIT_SOLICITATION in reasons
    val keywordFiltered: Boolean get() = ClassificationReason.KEYWORD_FILTER in reasons
}

internal class MessageAnalysis(
    private val body: String,
    val decision: ClassificationDecision,
    private val text: ClassificationText? = null,
    private val allowTemplate: Boolean = true,
) {
    fun template(salt: String): AdaptiveTemplate? = if (!allowTemplate) null else try {
        AdaptiveTemplate.create(body, decision, salt, text)
    } catch (_: StackOverflowError) {
        null
    }

    fun sample(salt: String): String = AdaptiveTemplate.sample(body, salt, text)
}

internal object OfflineMessageClassifier : MessageClassifier {
    const val VERSION = 58

    data class HistoryDecision(val decision: ClassificationDecision, val pattern: AdaptiveTemplate?)

    override fun classify(body: String, sender: String): ClassificationDecision = classify(matchingText(body))

    override fun analyze(body: String, sender: String): MessageAnalysis = analyze(body)

    override fun analyzeForRouting(body: String, sender: String): MessageAnalysis = analyze(body, applyKeywords = true)

    private fun analyze(body: String, applyKeywords: Boolean = false): MessageAnalysis {
        val text = matchingText(body)
        return MessageAnalysis(body, classify(text, body.takeIf { applyKeywords }), text)
    }

    fun classifyHistory(body: String, salt: String?): HistoryDecision? {
        if (salt == null) {
            val decision = classificationOrNull { classify(matchingText(body), body) } ?: return null
            return HistoryDecision(decision, null)
        }
        val analysis = classificationOrNull { analyze(body, applyKeywords = true) } ?: return null
        if (analysis.decision.keywordFiltered) return HistoryDecision(analysis.decision, null)
        return HistoryDecision(analysis.decision, analysis.template(salt))
    }

    private fun matchingText(body: String): ClassificationText? =
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) null else ClassificationText(body)

    private fun classify(message: ClassificationText?, keywordSource: String? = null): ClassificationDecision {
        if (message == null) return ClassificationDecision(Classification.UNKNOWN, setOf(ClassificationReason.INSUFFICIENT_EVIDENCE))
        val auth = AuthenticationDetector.detect(message)
        val essential = if (auth == null) EssentialDetector.detect(message) else null
        if (auth == null && essential == null && keywordSource != null && BlockedKeywords.matches(keywordSource)) {
            return BlockedKeywords.decision
        }
        return classifyDetected(message, auth, essential)
    }

    internal fun classifyDetected(
        message: ClassificationText,
        auth: AuthenticationDetector.Match?,
        essential: EssentialDetector.Evidence?,
    ): ClassificationDecision {
        auth?.let {
            return ClassificationDecision(
                if (it.code != null) Classification.AUTHENTICATION else Classification.POSSIBLE_AUTHENTICATION,
                setOf(it.reason),
                setOf(ProtectionSignal.AUTHENTICATION),
            )
        }
        if (essential != null) {
            var reasons = setOf(essential.reason)
            val classification = when {
                !essential.confirmed -> Classification.UNKNOWN
                essential.signal == ProtectionSignal.FINANCIAL -> Classification.FINANCIAL
                essential.signal == ProtectionSignal.SECURITY -> Classification.ACCOUNT_SECURITY
                essential.signal == ProtectionSignal.PERSONAL -> Classification.PERSONAL
                else -> {
                    val promotion = message.promotionEvidence
                    if (promotion.archive) {
                        reasons += promotion.reasons
                        Classification.MIXED_SERVICE_PROMOTION
                    } else {
                        Classification.SERVICE
                    }
                }
            }
            return ClassificationDecision(classification, reasons, setOf(essential.signal))
        }
        val promotion = message.promotionEvidence
        return ClassificationDecision(
            if (promotion.archive) Classification.PROMOTION else Classification.UNKNOWN,
            if (promotion.archive) promotion.reasons else promotion.reasons + ClassificationReason.INSUFFICIENT_EVIDENCE,
        )
    }
}
