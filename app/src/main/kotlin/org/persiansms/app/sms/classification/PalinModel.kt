package org.persiansms.app.sms.classification

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import org.persiansms.app.BuildConfig
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

internal class PalinModel private constructor(
    private val words: Features,
    private val characters: Features,
    private val intercept: Double,
    private val slope: Double,
    private val offset: Double,
) {
    fun score(input: String): Double {
        return probability(evaluate(input, false).logit)
    }

    data class SparseFeature(val index: Int, val value: Double)

    data class Evaluation(val logit: Double, val normalized: String, val features: List<SparseFeature>)

    fun evaluate(input: String, includeFeatures: Boolean): Evaluation {
        val normalized = PalinText.normalize(input).lowercase(Locale.ROOT)
        val vector = if (includeFeatures) ArrayList<SparseFeature>() else null
        val wordScore = words.dot(wordCounts(normalized), vector, 0)
        val characterScore = characters.dot(characterCounts(normalized), vector, WORD_FEATURES)
        val raw = intercept + wordScore + characterScore
        return Evaluation(slope * raw + offset, normalized, vector.orEmpty())
    }

    private fun wordCounts(text: String): Map<Int, Int> {
        val tokens = PalinText.words.findAll(text).map { it.value }.toList()
        val counts = HashMap<Int, Int>()
        for (start in tokens.indices) {
            var gram = tokens[start]
            for (end in start until minOf(start + 3, tokens.size)) {
                if (end > start) gram += " " + tokens[end]
                counts.add(words.indexOf(gram, 0, gram.length, gram.hashCode()))
            }
        }
        return counts
    }

    private fun characterCounts(normalized: String): Map<Int, Int> {
        val text = PalinText.characters(normalized)
        val counts = HashMap<Int, Int>()
        var start = 0
        while (start < text.length) {
            var end = start
            var hash = 0
            for (length in 1..5) {
                if (end >= text.length) break
                val size = Character.charCount(text.codePointAt(end))
                repeat(size) { hash = hash * 31 + text[end++].code }
                if (length >= 2) counts.add(characters.indexOf(text, start, end, hash))
            }
            start += Character.charCount(text.codePointAt(start))
        }
        return counts
    }

    private fun MutableMap<Int, Int>.add(index: Int) {
        if (index >= 0) this[index] = (this[index] ?: 0) + 1
    }

    private class Features(stream: DataInputStream, expected: Int, expectedScale: Double) {
        private val scale = stream.readDouble().also { check(it == expectedScale) }
        private val keys: Array<String>
        private val idf: DoubleArray
        private val coefficients: DoubleArray
        private val table: IntArray

        init {
            check(stream.readInt() == expected)
            idf = DoubleArray(expected)
            coefficients = DoubleArray(expected)
            val bytes = ByteArray(65535)
            keys = Array(expected) { index ->
                val length = stream.readUnsignedShort()
                check(length > 0)
                stream.readFully(bytes, 0, length)
                val token = String(bytes, 0, length, Charsets.UTF_8)
                idf[index] = stream.readDouble().also { check(it.isFinite() && it > 0) }
                coefficients[index] = stream.readDouble().also { check(it.isFinite()) }
                token
            }
            table = IntArray(Integer.highestOneBit(expected * 2 - 1) * 2)
            for ((index, key) in keys.withIndex()) {
                var cell = slot(key.hashCode())
                while (table[cell] != 0) cell = (cell + 1) and table.lastIndex
                table[cell] = index + 1
            }
        }

        private fun slot(hash: Int): Int = (hash xor (hash ushr 16)) and table.lastIndex

        fun indexOf(text: String, start: Int, end: Int, hash: Int): Int {
            var cell = slot(hash)
            while (table[cell] != 0) {
                val index = table[cell] - 1
                val key = keys[index]
                if (key.length == end - start && text.regionMatches(start, key, 0, key.length)) return index
                cell = (cell + 1) and table.lastIndex
            }
            return -1
        }

        fun dot(counts: Map<Int, Int>, vector: MutableList<SparseFeature>?, startIndex: Int): Double {
            if (counts.isEmpty()) return 0.0
            var squared = 0.0
            var product = 0.0
            for ((index, count) in counts) {
                val value = (commonTf.getOrNull(count) ?: (1 + ln(count.toDouble()))) * idf[index]
                squared += value * value
                product += value * coefficients[index]
                vector?.add(SparseFeature(startIndex + index, value))
            }
            val norm = sqrt(squared)
            if (vector != null) {
                for (i in vector.size - counts.size until vector.size) {
                    val feature = vector[i]
                    vector[i] = feature.copy(value = feature.value * scale / norm)
                }
            }
            return product * scale / norm
        }
    }

    companion object {
        const val ASSET = "palin.pack"
        const val ID = "palin"
        val RELEASE_VERSION = if (BuildConfig.PALIN_REVIEW_MODEL) "1.3" else "1.2"
        private const val WORD_FEATURES = 83855
        private val commonTf = DoubleArray(17) { count -> if (count == 0) 0.0 else 1 + ln(count.toDouble()) }
        const val THRESHOLD = 0.8296217775156474
        private const val RELEASE_SOURCE_SHA256 = "bed55618e852227ff4ccc6b6c28dad9d6be189d22786025d714b453e250fa1d0"
        private const val REVIEW_SOURCE_SHA256 = "b1171178cb461e9b5d36a180332578ae63198da9e99fd04c68ed8c7d81d04e9a"
        val SOURCE_SHA256 = if (BuildConfig.PALIN_REVIEW_MODEL) REVIEW_SOURCE_SHA256 else RELEASE_SOURCE_SHA256
        val previousCompatibleSourceHashes = setOf(
            "9a3353c7fd2fff0ba163af83818ce7b1a513a5c68ffbfe74a1970e4de40d9e11",
            "5b5c70bb6bdfd76f1193ea7605f87c3e74071e4fe04d735cd81d33e3585dcff5",
            RELEASE_SOURCE_SHA256,
        )
        fun probability(logit: Double): Double = 1.0 / (1.0 + exp(-logit))
        private val MAGIC = byteArrayOf(80, 83, 76, 50, 1)
        private val SOURCE_HASH = SOURCE_SHA256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        fun load(input: InputStream): PalinModel = input.use { source ->
            DataInputStream(BufferedInputStream(GZIPInputStream(source), 65536)).use { data ->
                check(ByteArray(MAGIC.size).also(data::readFully).contentEquals(MAGIC))
                check(ByteArray(SOURCE_HASH.size).also(data::readFully).contentEquals(SOURCE_HASH))
                check(data.readDouble() == THRESHOLD)
                val intercept = data.readDouble().also { check(it.isFinite()) }
                val slope = data.readDouble().also { check(it.isFinite() && it > 0) }
                val offset = data.readDouble().also { check(it.isFinite()) }
                val words = Features(data, WORD_FEATURES, 1.0)
                val characters = Features(data, 126187, 0.9)
                check(data.read() == -1)
                PalinModel(words, characters, intercept, slope, offset)
            }
        }
    }
}
