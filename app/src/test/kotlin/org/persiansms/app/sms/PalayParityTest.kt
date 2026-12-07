package org.persiansms.app.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.PalayModel
import org.persiansms.app.sms.classification.PalayProtection
import org.persiansms.app.sms.classification.PalayText
import java.io.File
import java.util.Base64
import kotlin.math.abs

class PalayParityTest {
    @Test
    fun kotlinMatchesFrozenPythonAndJavaCheckpoints() {
        val fixtures = File("build/palay-parity.tsv")
        assumeTrue("Generate the parity inputs with prepare_android_palay_parity.py", fixtures.isFile)
        val model = PalayModel.load(File("src/main/assets/${PalayModel.ASSET}").inputStream())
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
                assertTrue("Normalization differs at row ${index + 1}", PalayText.normalize(text) == normalized)
                assertTrue("Score difference at row ${index + 1}: $distance", distance < 1e-10)
                assertEquals(expected >= PalayModel.THRESHOLD, actual >= PalayModel.THRESHOLD)
                if (fields.size > 3 && text.isNotBlank()) {
                    val guard = PalayProtection.evaluate(ClassificationText(text))
                    assertEquals("Guard at row ${index + 1}", fields[3], guard.action.name)
                    assertEquals("Veto at row ${index + 1}", fields[4].toBooleanStrict(), guard.veto)
                    vetoes++
                }
                rows++
            }
        }
        assertTrue(rows >= 34_000 && vetoes >= 4_000)
        println("PALAY parity: $rows model rows, $vetoes guard rows, maximum probability difference $highestDelta")
    }
}
