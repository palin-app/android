package org.persiansms.app.sms

internal fun interface MessageClassifier {
    fun classify(body: String): ClassificationDecision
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
}

internal data class ClassificationDecision(
    val classification: Classification,
    val reasons: Set<ClassificationReason> = emptySet(),
) {
    val archive: Boolean get() = classification == Classification.PROMOTION
    val notifyNormally: Boolean get() = !archive
}

internal object OfflineMessageClassifier : MessageClassifier {
    override fun classify(body: String): ClassificationDecision {
        val message = ClassificationText(body)
        AuthenticationDetector.detect(message)?.let {
            return ClassificationDecision(
                if (it.code != null) Classification.AUTHENTICATION else Classification.POSSIBLE_AUTHENTICATION,
                setOf(it.reason),
            )
        }
        if (FinancialDetector.matches(message.text)) {
            return ClassificationDecision(Classification.FINANCIAL, setOf(ClassificationReason.FINANCIAL_TRANSACTION))
        }
        if (AccountSecurityDetector.matches(message.text)) {
            return ClassificationDecision(Classification.ACCOUNT_SECURITY, setOf(ClassificationReason.ACCOUNT_SECURITY_EVENT))
        }
        val service = ServiceDetector.detect(message.text)
        val promotion = PromotionDetector.detect(message)
        if (service.isNotEmpty()) {
            return if (promotion.hasAdvertising) {
                ClassificationDecision(Classification.MIXED_SERVICE_PROMOTION, service + promotion.reasons)
            } else {
                ClassificationDecision(Classification.SERVICE, service)
            }
        }
        return ClassificationDecision(
            if (promotion.highConfidence) Classification.PROMOTION else Classification.UNKNOWN,
            promotion.reasons,
        )
    }
}
