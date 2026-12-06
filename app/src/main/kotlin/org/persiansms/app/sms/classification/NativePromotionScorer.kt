package org.persiansms.app.sms.classification

import androidx.annotation.Keep

internal object NativePromotionScorer {
    val available: Boolean by lazy {
        try {
            System.loadLibrary("persiansms_classifier")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    fun score(
        text: String,
        evidence: PromotionDetector.ScoredEvidence,
        hasUnsubscribe: Boolean,
    ): Set<ClassificationReason>? {
        val result = checkNotNull(evaluate(encode(evidence, text), hasUnsubscribe, adaptive = false))
        if (result.isEmpty()) return null
        val discount = result[0] == 1
        val link = result[1] != 0
        val campaign = result[2] != 0
        return buildSet {
            if (discount && hasUnsubscribe) add(ClassificationReason.UNSUBSCRIBE)
            for (index in 3 until result.size) add(ClassificationReason.entries[result[index]])
            if (!discount && hasUnsubscribe) add(ClassificationReason.UNSUBSCRIBE)
            if (discount) add(ClassificationReason.CAMPAIGN_TEMPLATE)
            if (link) add(ClassificationReason.LINKED_OFFER)
            if (!discount && campaign) add(ClassificationReason.CAMPAIGN_TEMPLATE)
        }
    }

    fun adaptiveOffer(evidence: PromotionDetector.ScoredEvidence): ClassificationReason? =
        checkNotNull(evaluate(encode(evidence, null), hasUnsubscribe = false, adaptive = true))
            .singleOrNull()?.let { ClassificationReason.entries[it] }

    private fun encode(evidence: PromotionDetector.ScoredEvidence, text: String?): IntArray {
        val offers = evidence.offers
        val supporting = evidence.supporting
        val linkCount = text?.count { it == ClassificationText.LINK } ?: 0
        val input = IntArray(2 + (offers.size + supporting.size) * 7 + linkCount)
        input[0] = offers.size
        input[1] = supporting.size
        var index = 2
        fun write(cues: List<PromotionDetector.Cue>) {
            for ((rule, range) in cues) {
                input[index++] = range.first
                input[index++] = range.last
                input[index++] = rule.reason.ordinal
                input[index++] = ruleTag(rule.reason)
                input[index++] = rule.part.ordinal
                input[index++] = rule.weight
                input[index++] = if (rule.pattern == PromotionRules.linkPointer) 1 else 0
            }
        }
        write(offers)
        write(supporting)
        text?.forEachIndexed { position, character ->
            if (character == ClassificationText.LINK) input[index++] = position
        }
        return input
    }

    private fun ruleTag(reason: ClassificationReason): Int = when (reason) {
        ClassificationReason.DISCOUNT -> 1
        ClassificationReason.CONDITIONAL_REWARD -> 2
        ClassificationReason.QUALIFYING_PURCHASE -> 3
        ClassificationReason.RECURRING_SERVICE_OFFER -> 4
        ClassificationReason.ACTIVATION_INSTRUCTIONS -> 5
        ClassificationReason.CASHBACK_OFFER -> 6
        ClassificationReason.SURVEY_INVITATION -> 7
        ClassificationReason.PRODUCT_ANNOUNCEMENT -> 8
        ClassificationReason.FREE_DELIVERY -> 9
        ClassificationReason.PURCHASE_INCENTIVE -> 10
        ClassificationReason.CAMPAIGN -> 11
        else -> 0
    }

    @Keep
    @JvmStatic
    private external fun evaluate(input: IntArray, hasUnsubscribe: Boolean, adaptive: Boolean): IntArray?
}
