package org.persiansms.app.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.PalayAdaptiveExample
import org.persiansms.app.sms.classification.PalayAdaptiveModel
import org.persiansms.app.sms.classification.PalayAdaptiveVector
import org.persiansms.app.sms.classification.PalayCampaign
import org.persiansms.app.sms.classification.PalayFingerprints
import org.persiansms.app.sms.classification.PalayModel
import org.persiansms.app.sms.classification.PalayRoutingClassifier
import kotlin.math.ln

class PalayPersonalizationTest {
    private val seen = "حراج فروشگاه آفتاب، ۳۰ درصد تخفیف تا پایان چهارشنبه. با کد خرید A938 سفارش دهید: https://one.example"
    private val similar = "فروشگاه دریا ۲۵ درصد تخفیف ویژه دارد. کد خرید B127 تا امشب، سفارش بدهید: https://two.example"
    private val nearThreshold = ln(PalayModel.THRESHOLD / (1 - PalayModel.THRESHOLD)) - 0.1
    private val fingerprints = PalayFingerprints("test-installation")

    @Test
    fun firstLabelUpdatesSharedWeightsAndChangingTheLabelReversesTheirEffect() {
        val first = example(seen, true)
        val next = example(similar, true)
        assertEquals(first.family, next.family)
        val trained = PalayAdaptiveModel.train(listOf(first, first))
        assertEquals(1, trained.effective)
        val positive = trained.delta(next.family, next.vector)
        assertTrue(positive > 0.1)
        assertTrue(PalayModel.probability(nearThreshold + positive) > PalayModel.THRESHOLD)
        assertEquals(trained, PalayAdaptiveModel.decode(trained.encode()))

        val corrected = PalayAdaptiveModel.train(listOf(first, first.copy(spam = false)))
        assertTrue(first.sample in corrected.negativeSamples)
        assertTrue(corrected.delta(next.family, next.vector) < 0.0)
        assertEquals(0.0, PalayAdaptiveModel.train(emptyList()).delta(next.family, next.vector), 0.0)
    }

    @Test
    fun residualPreservesBaseDecisionsAndCannotOverrideEssentialEvidence() {
        val campaign = checkNotNull(PalayCampaign.find(ClassificationText(similar)))
        val (base, guard) = PalayRoutingClassifier.decisionForScore(ClassificationText(similar), PalayModel.probability(nearThreshold))
        assertEquals(base, PalayRoutingClassifier.personalize(base, guard, nearThreshold, 0.0, campaign, false))

        val essential = listOf(
            "کد ورود شما ۲۸۴۷۳۱ است. این کد را در اختیار دیگران قرار ندهید. تخفیف خرید: https://example.invalid",
            "سفارش شما با شماره پیگیری ۲۸۴۷۳۱ ثبت شد. از تخفیف خرید بعدی استفاده کنید: https://example.invalid",
            "درخواست وام شما با شناسه تراکنش ۲۸۴۷۳۱ ثبت شد. وضعیت وام: https://example.invalid",
        )
        for (body in essential) {
            val (protected, evidence) = PalayRoutingClassifier.decisionForScore(ClassificationText(body), 0.8)
            assertFalse(PalayRoutingClassifier.personalize(protected, evidence, 2.5, 1.25, campaign, false).archive)
        }
    }

    private fun example(body: String, spam: Boolean): PalayAdaptiveExample {
        val campaign = checkNotNull(PalayCampaign.find(ClassificationText(body)))
        val vector = PalayAdaptiveVector.from(PalayModel.Evaluation(nearThreshold, body, emptyList()), campaign)
        return PalayAdaptiveExample(campaign.family, fingerprints.sample(body), spam, vector)
    }
}
