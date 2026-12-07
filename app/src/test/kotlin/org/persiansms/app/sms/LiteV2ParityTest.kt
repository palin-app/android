package org.persiansms.app.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.LiteV2Model
import org.persiansms.app.sms.classification.LiteV2Protection
import org.persiansms.app.sms.classification.LiteV2Text
import java.io.File
import java.util.Base64
import kotlin.math.abs

class LiteV2ParityTest {
    @Test
    fun kotlinMatchesFrozenPythonAndJavaCheckpoints() {
        val fixtures = File("build/lite-v2-parity.tsv")
        assumeTrue("Generate the parity inputs with prepare_android_lite_parity.py", fixtures.isFile)
        val model = LiteV2Model.load(File("src/main/assets/${LiteV2Model.ASSET}").inputStream())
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
                assertTrue("Normalization differs at row ${index + 1}", LiteV2Text.normalize(text) == normalized)
                assertTrue("Score difference at row ${index + 1}: $distance", distance < 1e-10)
                assertEquals(expected >= LiteV2Model.THRESHOLD, actual >= LiteV2Model.THRESHOLD)
                if (fields.size > 3 && text.isNotBlank()) {
                    val guard = LiteV2Protection.evaluate(ClassificationText(text))
                    assertEquals("Guard at row ${index + 1}", fields[3], guard.action.name)
                    assertEquals("Veto at row ${index + 1}", fields[4].toBooleanStrict(), guard.veto)
                    vetoes++
                }
                rows++
            }
        }
        assertTrue(rows >= 34_000 && vetoes >= 4_000)
        println("Lite V2 parity: $rows model rows, $vetoes guard rows, maximum probability difference $highestDelta")
    }
}
