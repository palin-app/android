package org.persiansms.app.sms

import org.persiansms.app.sms.classification.AcquisitionCampaigns
import org.persiansms.app.sms.classification.CampaignEvidence
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.DigitalDiscoveryCampaigns
import org.persiansms.app.sms.classification.FinancialCampaigns
import org.persiansms.app.sms.classification.InstitutionalCampaigns
import org.persiansms.app.sms.classification.LifecycleOffers
import org.persiansms.app.sms.classification.MarketLifecycleCampaigns
import org.persiansms.app.sms.classification.NativePromotionScorer
import org.persiansms.app.sms.classification.ServiceMarketing
import org.persiansms.app.sms.classification.StorefrontCampaigns
import org.persiansms.app.sms.classification.TradingOutreach
import org.persiansms.app.sms.classification.TravelCampaigns

internal object CampaignMigrationOracle {
    fun matches(body: String): Boolean {
        check(NativePromotionScorer.available)
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) return true
        val message = ClassificationText(body, useNative = false)
        val evidence = CampaignEvidence(message)
        val expected = listOf(
            TravelCampaigns.match(evidence),
            InstitutionalCampaigns.match(evidence),
            AcquisitionCampaigns.match(message, evidence),
            FinancialCampaigns.match(message, evidence),
            TradingOutreach.match(evidence),
            DigitalDiscoveryCampaigns.match(evidence),
            StorefrontCampaigns.match(message, evidence),
            ServiceMarketing.match(evidence),
            LifecycleOffers.match(evidence),
            MarketLifecycleCampaigns.match(evidence),
        )
        val actual = checkNotNull(matchCampaigns(evidence.text.toCharArray(), message.hasLink, Input(message)))
        return actual.size == expected.size * 3 && expected.indices.all { index ->
            val match = expected[index]
            actual[index * 3] == (match?.reason?.ordinal ?: -1) &&
                actual[index * 3 + 1] == (match?.support?.ordinal ?: -1) &&
                (actual[index * 3 + 2] != 0) == (match?.explicit == true)
        }
    }

    private class Input(private val message: ClassificationText) {
        fun fact(id: Int): Int = if (when (id) {
            0 -> message.hasBalanceGrowthOffer
            1 -> message.hasSignInReward
            2 -> message.hasUnsubscribe
            3 -> message.campaignDomains.isNotEmpty()
            else -> error("Unknown campaign fact")
        }) 1 else 0
    }

    @JvmStatic
    private external fun matchCampaigns(text: CharArray, hasLink: Boolean, input: Input): IntArray?
}
