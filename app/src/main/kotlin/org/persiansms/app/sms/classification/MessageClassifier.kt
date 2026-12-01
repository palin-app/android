package org.persiansms.app.sms.classification

import kotlin.coroutines.cancellation.CancellationException

internal fun interface MessageClassifier {
    fun classify(body: String, sender: String): ClassificationDecision
}

internal fun MessageClassifier.classifyOrNull(body: String, sender: String): ClassificationDecision? =
    classificationOrNull { classify(body, sender) }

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

internal enum class ClassificationReason {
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
}

internal data class ClassificationDecision(
    val classification: Classification,
    val reasons: Set<ClassificationReason> = emptySet(),
    val protection: Set<ProtectionSignal> = emptySet(),
) {
    val confidence: ClassificationConfidence
        get() = if (classification == Classification.UNKNOWN || classification == Classification.POSSIBLE_AUTHENTICATION) {
            ClassificationConfidence.LIMITED
        } else {
            ClassificationConfidence.HIGH
        }
    val archive: Boolean get() = classification == Classification.PROMOTION && protection.isEmpty()
    val archiveFromSavedContact: Boolean get() = archive && ClassificationReason.EXPLICIT_SOLICITATION in reasons
}

internal object OfflineMessageClassifier : MessageClassifier {
    const val VERSION = 25

    data class HistoryDecision(val decision: ClassificationDecision, val pattern: AdaptiveTemplate?)

    override fun classify(body: String, sender: String): ClassificationDecision {
        val message = matchingText(body) ?: return ClassificationDecision(Classification.UNKNOWN)
        return classify(message)
    }

    fun classifyHistory(body: String, salt: String?): HistoryDecision? {
        var text: ClassificationText? = null
        val decision = classificationOrNull {
            text = matchingText(body)
            text?.let(::classify) ?: ClassificationDecision(Classification.UNKNOWN)
        } ?: return null
        val pattern = if (salt == null) null else try {
            AdaptiveTemplate.create(body, decision, salt, text)
        } catch (_: StackOverflowError) {
            null
        }
        return HistoryDecision(decision, pattern)
    }

    private fun matchingText(body: String): ClassificationText? =
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) null else ClassificationText(body)

    private fun classify(message: ClassificationText): ClassificationDecision {
        AuthenticationDetector.detect(message)?.let {
            return ClassificationDecision(
                if (it.code != null) Classification.AUTHENTICATION else Classification.POSSIBLE_AUTHENTICATION,
                setOf(it.reason),
                setOf(ProtectionSignal.AUTHENTICATION),
            )
        }
        val essential = EssentialDetector.detect(message)
        if (essential != null) {
            var reasons = setOf(essential.reason)
            val classification = when {
                !essential.confirmed -> Classification.UNKNOWN
                essential.signal == ProtectionSignal.FINANCIAL -> Classification.FINANCIAL
                essential.signal == ProtectionSignal.SECURITY -> Classification.ACCOUNT_SECURITY
                essential.signal == ProtectionSignal.PERSONAL -> Classification.PERSONAL
                else -> {
                    val promotion = PromotionDetector.detect(message)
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
        val promotion = PromotionDetector.detect(message)
        return ClassificationDecision(
            if (promotion.archive) Classification.PROMOTION else Classification.UNKNOWN,
            promotion.reasons,
        )
    }
}
