package org.persiansms.app.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.PalinModel
import org.persiansms.app.sms.classification.PalinProtection
import org.persiansms.app.sms.classification.PalinRoutingClassifier
import org.persiansms.app.sms.classification.PalinText
import java.io.File
import java.util.Base64
import kotlin.math.abs

class PalinParityTest {
    @Test
    fun contextualCodesAndOffersKeepConfirmedEssentialEvidence() {
        fun route(body: String) = PalinRoutingClassifier.decisionForScore(ClassificationText(body), 0.96).first

        assertTrue(route("ارسال رایگان در خرید بعدی، با کد: 284731\nحداقل خرید ۲۰۰ هزار تومان\nثبت سفارش: https://example.invalid").archive)
        assertTrue(!route("کد ورود شما ۲۸۴۷۳۱ است. این کد را در اختیار دیگران قرار ندهید. تخفیف خرید: https://example.invalid").archive)
        assertTrue(!route("سفارش شما با شماره پیگیری ۲۸۴۷۳۱ ثبت شد. از تخفیف خرید بعدی استفاده کنید: https://example.invalid").archive)
        assertTrue(!route("درخواست وام شما با شناسه تراکنش ۲۸۴۷۳۱ ثبت شد. وضعیت وام: https://example.invalid").archive)
    }

    @Test
    fun operationalRoutingPreservesReviewedControls() {
        val fixtures = File("build/palin-reviewed-routing.tsv")
        assumeTrue("The private routing audit must be available", fixtures.isFile)
        val model = PalinModel.load(File("src/main/assets/${PalinModel.ASSET}").inputStream())
        val decoder = Base64.getDecoder()
        val results = linkedMapOf<String, Int>()
        fixtures.forEachLine { row ->
            val (family, encoded) = row.split('\t')
            val body = decoder.decode(encoded).toString(Charsets.UTF_8)
            val probability = model.score(body)
            val (decision, guard) = PalinRoutingClassifier.decisionForScore(ClassificationText(body), probability)
            fun add(key: String) { results[key] = (results[key] ?: 0) + 1 }
            add(family)
            if (decision.archive) add(family + "_archive")
            if (decision.archiveFromSavedContact) add(family + "_solicitation")
            if (decision.supportsRestoration) add(family + "_restore")
            if (guard.action == PalinProtection.Action.COMMERCIAL_AUTHENTICATION_MENTION ||
                guard.action == PalinProtection.Action.PROSPECTIVE_SERVICE_OFFER
            ) add(family + "_relaxed")
        }
        println("PALIN operational audit: $results")
        assertEquals(14, results["prior_reply_archive"])
        assertEquals(0, results["reviewed_ham_archive"] ?: 0)
        assertEquals(0, results["approved_ham_full_archive"] ?: 0)
        assertEquals(0, results["held_spam_restore"] ?: 0)
        assertEquals(0, results["score_only_restore"] ?: 0)
    }

    @Test
    fun kotlinMatchesFrozenPythonAndJavaCheckpoints() {
        val fixtures = File("build/palin-parity.tsv")
        assumeTrue("Generate the parity inputs with prepare_android_palin_parity.py", fixtures.isFile)
        val model = PalinModel.load(File("src/main/assets/${PalinModel.ASSET}").inputStream())
        val decoder = Base64.getDecoder()
        var highestDelta = 0.0
        var rows = 0
        var vetoes = 0
        fixtures.useLines { lines ->
            for ((index, line) in lines.withIndex()) {
                val fields = line.split('\t')
                val text = decoder.decode(fields[0]).toString(Charsets.UTF_8)
                val normalized = decoder.decode(fields[1]).toString(Charsets.UTF_8)
                val actual = model.score(text)
                val expected = fields[2].toDouble()
                val distance = abs(actual - expected)
                highestDelta = maxOf(highestDelta, distance)
                assertTrue("Normalization differs at row ${index + 1}", PalinText.normalize(text) == normalized)
                assertTrue("Score difference at row ${index + 1}: $distance", distance < 1e-10)
                assertEquals(expected >= PalinModel.THRESHOLD, actual >= PalinModel.THRESHOLD)
                if (fields.size > 3 && text.isNotBlank()) {
                    val guard = PalinProtection.evaluate(ClassificationText(text))
                    assertEquals("Guard at row ${index + 1}", fields[3], guard.action.name)
                    assertEquals("Veto at row ${index + 1}", fields[4].toBooleanStrict(), guard.veto)
                    vetoes++
                }
                rows++
            }
        }
        assertTrue(rows >= 34_000 && vetoes >= 4_000)
        println("PALIN parity: $rows model rows, $vetoes guard rows, maximum probability difference $highestDelta")
    }
}
