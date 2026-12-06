package org.persiansms.app.sms

import org.persiansms.app.sms.classification.ClassificationReason
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.CompactCampaigns
import org.persiansms.app.sms.classification.EssentialDetector
import org.persiansms.app.sms.classification.EssentialRules
import org.persiansms.app.sms.classification.NativePromotionScorer
import org.persiansms.app.sms.classification.OperatorCampaigns
import org.persiansms.app.sms.classification.TopicBroadcasts
import org.persiansms.app.sms.classification.TradingOutreach

internal object EssentialMigrationOracle {
    fun matches(body: String): Boolean {
        check(NativePromotionScorer.available)
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) return true
        val message = ClassificationText(body, useNative = false)
        val expected = EssentialDetector.detect(message)
        val text = StringBuilder()
        val segments = listOf(message.lines, message.textWithLinks) + message.clauses
        val ends = IntArray(segments.size) { index ->
            text.append(segments[index]).length
        }
        val actual = checkNotNull(detect(CharArray(text.length) { text[it] }, ends, Input(message)))
        return actual[0] == (expected?.reason?.ordinal ?: -1) &&
            actual[1] == (expected?.signal?.mask ?: 0) &&
            (actual[2] != 0) == (expected?.confirmed == true)
    }

    private class Input(private val message: ClassificationText) {
        fun fact(id: Int): Int = flag(when (id) {
            0 -> TopicBroadcasts.isEmergency(message.lines)
            1 -> message.isRingbackCatalog
            2 -> CompactCampaigns.isWebinarPitch(message)
            3 -> message.hasGiftCampaign
            4 -> message.financialCampaign?.reason == ClassificationReason.CASHBACK_OFFER
            5 -> message.hasConditionalTradingCredit
            6 -> message.hasDatedCallNotice
            7 -> message.hasSignInReward
            8 -> message.hasBankingReference
            9 -> message.hasBalanceTransferReward
            10 -> message.hasBalanceGrowthOffer
            11 -> message.hasRenewalOffer
            else -> error("Unknown protection fact")
        })

        fun tokenCredit(value: String): Int = flag(TradingOutreach.isTokenCredit(value))

        fun billTeaser(value: String): Int = flag(CompactCampaigns.isBillTeaser(message, value))

        fun undatedGiftActivation(clause: String, start: Int, end: Int): Int {
            val mobile = EssentialRules.notices.first { it.reason == ClassificationReason.MOBILE_SERVICE }
            val match = checkNotNull(mobile.confirmed.find(clause, start))
            check(match.range.first == start && match.range.last + 1 == end)
            return flag(OperatorCampaigns.isUndatedGiftActivation(clause, match))
        }

        private fun flag(value: Boolean): Int = if (value) 1 else 0
    }

    @JvmStatic
    private external fun detect(text: CharArray, segmentEnds: IntArray, input: Input): IntArray?
}
