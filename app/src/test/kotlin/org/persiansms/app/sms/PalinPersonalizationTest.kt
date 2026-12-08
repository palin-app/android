package org.persiansms.app.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.PalinAdaptiveExample
import org.persiansms.app.sms.classification.PalinAdaptiveModel
import org.persiansms.app.sms.classification.PalinAdaptiveVector
import org.persiansms.app.sms.classification.PalinFeedbackMatch
import org.persiansms.app.sms.classification.PalinFingerprints
import org.persiansms.app.sms.classification.PalinRoutingClassifier
import org.persiansms.app.sms.classification.PalinText

class PalinPersonalizationTest {
    private val fingerprints = PalinFingerprints("test-installation")
    private val publicNotice = "شهرداری شهر نمونه برنامه دیدار عمومی خانواده ها در میدان مرکزی شهر را برگزار می کند"

    @Test
    fun feedbackMatchesExactAndCloselyRelatedNoncommercialMessages() {
        val example = example(publicNotice, true)
        val model = PalinAdaptiveModel.train(listOf(example))
        assertEquals(PalinFeedbackMatch.EXACT_SPAM, match(model, publicNotice))
        assertEquals(PalinFeedbackMatch.SIMILAR_SPAM, match(model, "$publicNotice فردا"))
        assertNull(match(model, "شهرداری شهر نمونه خدمات میدان مرکزی را به علت خرابی متوقف کرد"))
        assertEquals(model, PalinAdaptiveModel.decode(model.encode()))
    }

    @Test
    fun latestExactDecisionReplacesTheEarlierDecisionAndQueuesOldAndNewMatches() {
        val old = example(publicNotice, true)
        val oldModel = PalinAdaptiveModel.train(listOf(old))
        val newModel = PalinAdaptiveModel.train(listOf(old, old.copy(spam = false)))
        assertEquals(1, newModel.effective)
        assertEquals(PalinFeedbackMatch.EXACT_HAM, match(newModel, publicNotice))
        assertEquals(PalinFeedbackMatch.SIMILAR_HAM, match(newModel, "$publicNotice فردا"))
        assertTrue("exact:${old.sample}" in newModel.changedKeys(oldModel))
        assertTrue(newModel.changedKeys(oldModel).any { it.startsWith("phrase:") })
    }

    @Test
    fun exactFeedbackOverridesProtectionWhileSimilarityRetainsIt() {
        val essential = "کد ورود شما ۲۸۴۷۳۱ است. این کد را در اختیار دیگران قرار ندهید."
        val (base, guard) = PalinRoutingClassifier.decisionForScore(ClassificationText(essential), 0.95)
        assertFalse(base.archive)
        assertFalse(PalinRoutingClassifier.personalize(base, guard, PalinFeedbackMatch.SIMILAR_SPAM).archive)
        assertTrue(PalinRoutingClassifier.personalize(base, guard, PalinFeedbackMatch.EXACT_SPAM).archive)
        assertTrue(PalinRoutingClassifier.personalize(base, guard, PalinFeedbackMatch.EXACT_HAM).supportsRestoration)
    }

    @Test
    fun exactMatchPrecedesConflictingSimilarityAndSimilarHamVetoesSimilarSpam() {
        val spam = example(publicNotice, true)
        val ham = example("$publicNotice فردا", false)
        val model = PalinAdaptiveModel.train(listOf(spam, ham))
        assertEquals(PalinFeedbackMatch.EXACT_SPAM, match(model, publicNotice))
        assertEquals(PalinFeedbackMatch.SIMILAR_HAM, match(model, "$publicNotice امروز"))
        assertNull(match(model, "برنامه برگزار نمی شود"))
    }

    private fun example(body: String, spam: Boolean) = PalinAdaptiveExample(fingerprints.sample(body), spam, vector(body))

    private fun match(model: PalinAdaptiveModel, body: String) = model.match(fingerprints.sample(body), vector(body))

    private fun vector(body: String) = PalinAdaptiveVector.from(PalinText.normalize(body), fingerprints)
}
