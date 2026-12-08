package org.persiansms.app.sms.classification

import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal class PalinFingerprints(salt: String) {
    private val key = SecretKeySpec(salt.toByteArray(Charsets.UTF_8), "HmacSHA256")
    private val mac = object : ThreadLocal<Mac>() {
        override fun initialValue(): Mac = Mac.getInstance("HmacSHA256").apply { init(key) }
    }

    fun message(id: Long, date: Long, address: String, body: String): String =
        digest("message", id.toString(), date.toString(), address, body)

    fun sample(body: String): String = digest("exact", body)

    fun phrase(text: String): Long = ByteBuffer.wrap(checkNotNull(mac.get())
        .doFinal(text.toByteArray(Charsets.UTF_8))).long

    private fun digest(vararg parts: String): String {
        val hash = checkNotNull(mac.get())
        for (part in parts) {
            val bytes = part.toByteArray(Charsets.UTF_8)
            hash.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(bytes.size).array())
            hash.update(bytes)
        }
        val bytes = hash.doFinal()
        return CharArray(bytes.size * 2).apply {
            for (index in bytes.indices) {
                val value = bytes[index].toInt() and 255
                this[index * 2] = HEX[value ushr 4]
                this[index * 2 + 1] = HEX[value and 15]
            }
        }.concatToString()
    }

    private companion object {
        const val HEX = "0123456789abcdef"
    }
}

internal data class PalinAdaptiveVector(val phrases: Set<Long>) {
    val anchors: List<Long> = if (phrases.size >= 4) phrases.sorted().take(6) else emptyList()

    fun similarTo(other: PalinAdaptiveVector): Boolean {
        val common = phrases.count(other.phrases::contains)
        return common >= 4 && common * 5 >= (phrases.size + other.phrases.size - common) * 4
    }

    fun encode(): ByteArray = ByteBuffer.allocate(phrases.size * Long.SIZE_BYTES).apply {
        phrases.forEach(::putLong)
    }.array()

    companion object {
        const val VERSION = 2
        private const val MAX_PHRASES = 48
        private val placeholders = setOf("url", "email", "number", "amount", "percent", "date", "time",
            "private_code", "private_field", "person_name", "phone_number", "card_number", "iban")
        private val negation = setOf("نه", "نیست", "نیستند", "نبود", "نشد", "نشده", "نکنید", "نکن",
            "ندارید", "ندارد", "نمی", "not", "no", "never")

        fun from(normalized: String, fingerprints: PalinFingerprints): PalinAdaptiveVector {
            val words = PalinText.words.findAll(normalized.lowercase(java.util.Locale.ROOT)).map { it.value }.toList()
            if (words.any { it in negation }) return PalinAdaptiveVector(emptySet())
            val phrases = words.windowed(3).asSequence()
                .filter { phrase -> phrase.count { it.length >= 3 && it !in placeholders } >= 2 &&
                    phrase.none { it in placeholders } }
                .map { fingerprints.phrase(it.joinToString(" ")) }
                .toSortedSet()
            return PalinAdaptiveVector(phrases.take(MAX_PHRASES).toSet())
        }

        fun decode(bytes: ByteArray): PalinAdaptiveVector {
            check(bytes.size % Long.SIZE_BYTES == 0 && bytes.size <= MAX_PHRASES * Long.SIZE_BYTES)
            val buffer = ByteBuffer.wrap(bytes)
            return PalinAdaptiveVector(List(bytes.size / Long.SIZE_BYTES) { buffer.long }.toSet())
        }
    }
}

internal data class PalinAdaptiveExample(val sample: String, val spam: Boolean, val vector: PalinAdaptiveVector)

internal enum class PalinFeedbackMatch(val spam: Boolean, val exact: Boolean) {
    EXACT_SPAM(true, true), EXACT_HAM(false, true), SIMILAR_SPAM(true, false), SIMILAR_HAM(false, false),
}

internal data class PalinAdaptiveModel(
    val examples: Map<String, PalinAdaptiveExample> = emptyMap(),
    private val legacyKeys: Set<String> = emptySet(),
) {
    val effective: Int get() = examples.size
    private val indexed = buildMap<Long, MutableList<PalinAdaptiveExample>> {
        for (example in examples.values) {
            for (anchor in example.vector.anchors) getOrPut(anchor) { ArrayList() }.add(example)
        }
    }

    fun match(sample: String, vector: PalinAdaptiveVector): PalinFeedbackMatch? {
        examples[sample]?.let { return if (it.spam) PalinFeedbackMatch.EXACT_SPAM else PalinFeedbackMatch.EXACT_HAM }
        var matchesSpam = false
        for (anchor in vector.anchors) {
            for (example in indexed[anchor].orEmpty()) {
                if (!example.vector.similarTo(vector)) continue
                if (!example.spam) return PalinFeedbackMatch.SIMILAR_HAM
                matchesSpam = true
            }
        }
        return PalinFeedbackMatch.SIMILAR_SPAM.takeIf { matchesSpam }
    }

    fun changedKeys(previous: PalinAdaptiveModel): Set<String> = buildSet {
        addAll(previous.legacyKeys)
        addAll(legacyKeys)
        for (sample in examples.keys + previous.examples.keys) {
            val before = previous.examples[sample]
            val after = examples[sample]
            if (before == after) continue
            add("exact:$sample")
            for (anchor in before?.vector?.anchors.orEmpty() + after?.vector?.anchors.orEmpty()) add("phrase:$anchor")
        }
    }

    fun encode(): ByteArray {
        val entries = examples.values.map { it to it.vector.encode() }
        return ByteBuffer.allocate(8 + entries.sumOf { HASH_LENGTH + 5 + it.second.size }).apply {
            putInt(FORMAT).putInt(entries.size)
            for ((example, encoded) in entries) {
                put(example.sample.toByteArray(Charsets.US_ASCII))
                put(if (example.spam) 1 else 0)
                putInt(encoded.size).put(encoded)
            }
        }.array()
    }

    companion object {
        const val VERSION = 2
        const val MAX_EXAMPLES = 4096
        private const val FORMAT = -2
        private const val HASH_LENGTH = 64

        fun train(examples: List<PalinAdaptiveExample>): PalinAdaptiveModel {
            val latest = LinkedHashMap<String, PalinAdaptiveExample>()
            for (example in examples) latest[example.sample] = example
            return PalinAdaptiveModel(latest)
        }

        fun decode(bytes: ByteArray): PalinAdaptiveModel {
            val buffer = ByteBuffer.wrap(bytes)
            val magic = buffer.int
            val count = buffer.int
            if (magic != FORMAT) return decodeLegacy(magic, count, buffer)
            check(count in 0..MAX_EXAMPLES)
            val examples = buildMap {
                repeat(count) {
                    val sample = readHash(buffer)
                    val spam = buffer.get().toInt().also { check(it in 0..1) } == 1
                    val size = buffer.int.also { check(it in 0..384 && it <= buffer.remaining()) }
                    val vector = PalinAdaptiveVector.decode(ByteArray(size).also(buffer::get))
                    check(put(sample, PalinAdaptiveExample(sample, spam, vector)) == null)
                }
            }
            check(!buffer.hasRemaining())
            return PalinAdaptiveModel(examples)
        }

        private fun decodeLegacy(effective: Int, groups: Int, buffer: ByteBuffer): PalinAdaptiveModel {
            check(effective in 0..MAX_EXAMPLES && groups in 0..5)
            val keys = buildSet {
                repeat(groups) {
                    val family = buffer.int.also { check(it in 0..4) }
                    val size = buffer.int.also { check(it in 0..768) }
                    buffer.position(buffer.position() + size * 12)
                    if (family != 0) add("campaign:$family")
                }
                check(buffer.remaining() % HASH_LENGTH == 0 && buffer.remaining() / HASH_LENGTH <= MAX_EXAMPLES)
                while (buffer.hasRemaining()) add("sample:${readHash(buffer)}")
            }
            return PalinAdaptiveModel(legacyKeys = keys)
        }

        private fun readHash(buffer: ByteBuffer): String =
            ByteArray(HASH_LENGTH).also(buffer::get).toString(Charsets.US_ASCII).also {
                check(it.all { digit -> digit in '0'..'9' || digit in 'a'..'f' })
            }
    }
}

