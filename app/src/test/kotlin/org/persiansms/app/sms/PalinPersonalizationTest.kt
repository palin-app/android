package org.persiansms.app.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.PalinAdaptiveExample
import org.persiansms.app.sms.classification.PalinAdaptiveModel
import org.persiansms.app.sms.classification.PalinAdaptiveVector
import org.persiansms.app.sms.classification.PalinCampaign
import org.persiansms.app.sms.classification.PalinFingerprints
import org.persiansms.app.sms.classification.PalinModel
import org.persiansms.app.sms.classification.PalinRoutingClassifier
import kotlin.math.ln

class PalinPersonalizationTest {
    private val seen = "حراج فروشگاه آفتاب، ۳۰ درصد تخفیف تا پایان چهارشنبه. با کد خرید A938 سفارش دهید: https://one.example"
    private val similar = "فروشگاه دریا ۲۵ درصد تخفیف ویژه دارد. کد خرید B127 تا امشب، سفارش بدهید: https://two.example"
    private val nearThreshold = ln(PalinModel.THRESHOLD / (1 - PalinModel.THRESHOLD)) - 0.1
    private val fingerprints = PalinFingerprints("test-installation")

    @Test
    fun firstLabelUpdatesSharedWeightsAndChangingTheLabelReversesTheirEffect() {
        val first = example(seen, true)
        val next = example(similar, true)
        assertEquals(first.family, next.family)
        val trained = PalinAdaptiveModel.train(listOf(first, first))
        assertEquals(1, trained.effective)
        val positive = trained.delta(next.family, next.vector)
        assertTrue(positive > 0.1)
        assertTrue(PalinModel.probability(nearThreshold + positive) > PalinModel.THRESHOLD)
        assertEquals(trained, PalinAdaptiveModel.decode(trained.encode()))

        val corrected = PalinAdaptiveModel.train(listOf(first, first.copy(spam = false)))
        assertTrue(first.sample in corrected.negativeSamples)
        assertTrue(corrected.delta(next.family, next.vector) < 0.0)
        assertEquals(0.0, PalinAdaptiveModel.train(emptyList()).delta(next.family, next.vector), 0.0)
    }

    @Test
    fun residualPreservesBaseDecisionsAndCannotOverrideEssentialEvidence() {
        val campaign = checkNotNull(PalinCampaign.find(ClassificationText(similar)))
        val (base, guard) = PalinRoutingClassifier.decisionForScore(ClassificationText(similar), PalinModel.probability(nearThreshold))
        assertEquals(base, PalinRoutingClassifier.personalize(base, guard, nearThreshold, 0.0, campaign, false))

        val essential = listOf(
            "کد ورود شما ۲۸۴۷۳۱ است. این کد را در اختیار دیگران قرار ندهید. تخفیف خرید: https://example.invalid",
            "سفارش شما با شماره پیگیری ۲۸۴۷۳۱ ثبت شد. از تخفیف خرید بعدی استفاده کنید: https://example.invalid",
            "درخواست وام شما با شناسه تراکنش ۲۸۴۷۳۱ ثبت شد. وضعیت وام: https://example.invalid",
        )
        for (body in essential) {
            val (protected, evidence) = PalinRoutingClassifier.decisionForScore(ClassificationText(body), 0.8)
            assertFalse(PalinRoutingClassifier.personalize(protected, evidence, 2.5, 1.25, campaign, false).archive)
        }
    }

    private fun example(body: String, spam: Boolean): PalinAdaptiveExample {
        val campaign = checkNotNull(PalinCampaign.find(ClassificationText(body)))
        val vector = PalinAdaptiveVector.from(PalinModel.Evaluation(nearThreshold, body, emptyList()), campaign)
        return PalinAdaptiveExample(campaign.family, fingerprints.sample(body), spam, vector)
    }
}
