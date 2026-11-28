package org.persiansms.app.feature.protection

import org.persiansms.app.R
import org.persiansms.app.sms.Classification
import org.persiansms.app.sms.ClassificationConfidence
import org.persiansms.app.sms.ClassificationReason
import org.persiansms.app.sms.ProtectionSignal

internal val Classification.label: Int
    get() = when (this) {
        Classification.PROMOTION -> R.string.protection_category_promotion
        Classification.AUTHENTICATION -> R.string.protection_category_authentication
        Classification.POSSIBLE_AUTHENTICATION -> R.string.protection_possible_authentication
        Classification.FINANCIAL -> R.string.protection_category_financial
        Classification.ACCOUNT_SECURITY -> R.string.protection_category_security
        Classification.SERVICE -> R.string.protection_category_service
        Classification.MIXED_SERVICE_PROMOTION -> R.string.protection_category_mixed
        Classification.PERSONAL -> R.string.protection_category_personal
        Classification.UNKNOWN -> R.string.protection_category_unknown
    }

internal val ClassificationConfidence.label: Int
    get() = when (this) {
        ClassificationConfidence.HIGH -> R.string.protection_confidence_high
        ClassificationConfidence.LIMITED -> R.string.protection_confidence_limited
    }

internal val ProtectionSignal.label: Int
    get() = when (this) {
        ProtectionSignal.AUTHENTICATION -> R.string.protection_signal_authentication
        ProtectionSignal.FINANCIAL -> R.string.protection_signal_financial
        ProtectionSignal.SECURITY -> R.string.protection_signal_security
        ProtectionSignal.SERVICE -> R.string.protection_signal_service
    }

internal val ClassificationReason.label: Int
    get() = when (this) {
        ClassificationReason.AUTHENTICATION_CONTEXT -> R.string.protection_reason_authentication_context
        ClassificationReason.SMS_RETRIEVER_FORMAT -> R.string.protection_reason_retriever
        ClassificationReason.STANDALONE_NUMBER -> R.string.protection_reason_standalone_number
        ClassificationReason.AMBIGUOUS_AUTHENTICATION_CODE -> R.string.protection_reason_ambiguous_code
        ClassificationReason.FINANCIAL_TRANSACTION -> R.string.protection_reason_financial
        ClassificationReason.ACCOUNT_SECURITY_EVENT -> R.string.protection_reason_security
        ClassificationReason.MOBILE_SERVICE -> R.string.protection_reason_mobile
        ClassificationReason.ORDER_UPDATE -> R.string.protection_reason_order
        ClassificationReason.BILLING_UPDATE -> R.string.protection_reason_billing
        ClassificationReason.HOSTING_UPDATE -> R.string.protection_reason_hosting
        ClassificationReason.SUPPORT_UPDATE -> R.string.protection_reason_support
        ClassificationReason.PUBLIC_SERVICE -> R.string.protection_reason_public
        ClassificationReason.ACCOUNT_STATUS -> R.string.protection_reason_account
        ClassificationReason.DISCOUNT -> R.string.protection_reason_discount
        ClassificationReason.CAMPAIGN -> R.string.protection_reason_campaign
        ClassificationReason.PURCHASE_INCENTIVE -> R.string.protection_reason_incentive
        ClassificationReason.SWEEPSTAKES -> R.string.protection_reason_sweepstakes
        ClassificationReason.FREE_DELIVERY -> R.string.protection_reason_delivery
        ClassificationReason.PACKAGE_OFFER -> R.string.protection_reason_package
        ClassificationReason.LIMITED_TIME -> R.string.protection_reason_limited_time
        ClassificationReason.PURCHASE_ACTION -> R.string.protection_reason_purchase
        ClassificationReason.UNSUBSCRIBE_11 -> R.string.protection_reason_unsubscribe
    }
