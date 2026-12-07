package org.persiansms.app.sms.classification

import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlin.math.sqrt

internal class PalinFingerprints(salt: String) {
    private val key = SecretKeySpec(salt.toByteArray(Charsets.UTF_8), "HmacSHA256")
    private val mac = object : ThreadLocal<Mac>() {
        override fun initialValue(): Mac = Mac.getInstance("HmacSHA256").apply { init(key) }
    }

    fun message(id: Long, date: Long, address: String, body: String): String =
        digest("message", id.toString(), date.toString(), address, body)

    fun sample(normalized: String): String = digest("sample", normalized)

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

internal data class PalinCampaign(val family: Int, val action: Int, val details: Int) {
    companion object {
        private val offers = listOf(
            Regex("تخفیف|حراج|کوپن|فروش ویژه|discount|coupon|clearance"),
            Regex("جایزه|پاداش|هدیه|کش بک|بازگشت وجه|cashback|reward|bonus|giveaway"),
            Regex("تسهیلات|وام|اعتبار خرید|خرید اقساطی|loan|installment"),
            Regex("طرح ویژه|پیشنهاد ویژه|بسته ویژه|رایگان|free trial|special offer"),
        )
        private val actions = listOf(
            Regex("بخری[دیم]|بخر|خرید (?:کن|آنلاین|اینترنتی)|سفارش (?:آنلاین|ثبت|بده|ده|کن)|ثبت سفارش|لینک (?:خرید|سفارش)|buy now|order now|checkout"),
            Regex("ثبت ?نام (?:کن|از|در)|فعال ?سازی|فعال کنید|درخواست (?:ده|بده)|رزرو (?:کن|از)|apply now|sign up|activate"),
            Regex("کد.{0,30}(?:وارد|استفاده) (?:کن|شود)|(?:دریافت|گرفتن) (?:کد|کوپن|هدیه|پاداش)|redeem|use (?:this )?code|claim"),
        )
        private val time = Regex("مهلت|اعتبار تا|فقط تا|تا پایان|تا امشب|انقضا|expires|until")
        private val code = Regex("کد (?:تخفیف|خرید)|کوپن|coupon|promo code")
        private val terms = Regex("درصد|تومان|تومن|ریال|[%٪]|percent")

        fun find(text: ClassificationText): PalinCampaign? {
            val content = text.marketingText
            for ((index, offer) in offers.withIndex()) {
                for (benefit in offer.findAll(content)) {
                    for ((actionIndex, expression) in actions.withIndex()) {
                        val action = expression.findAll(content).any {
                            !it.overlaps(benefit) && maxOf(it.range.first, benefit.range.first) -
                                minOf(it.range.last, benefit.range.last) <= 180
                        }
                        if (!action) continue
                        val details = listOf(
                            text.hasLink, time.containsMatchIn(content), code.containsMatchIn(content), terms.containsMatchIn(content),
                        ).foldIndexed(0) { bit, mask, present -> if (present) mask or (1 shl bit) else mask }
                        if (details != 0 || text.promotionEvidence.archive) {
                            return PalinCampaign(index + 1, actionIndex + 1, details)
                        }
                    }
                }
            }
            return null
        }
    }
}

internal class PalinAdaptiveVector private constructor(val logit: Double, val features: List<PalinModel.SparseFeature>) {
    fun encode(): ByteArray = ByteBuffer.allocate(8 + features.size * 8).apply {
        putDouble(logit)
        for (feature in features) {
            putInt(feature.index)
            putFloat(feature.value.toFloat())
        }
    }.array()

    companion object {
        const val VERSION = 1
        private const val MAX_TERMS = 96
        private const val SEMANTIC = 210042

        fun from(evaluation: PalinModel.Evaluation, campaign: PalinCampaign?): PalinAdaptiveVector {
            val values = evaluation.features.sortedWith(
                compareByDescending<PalinModel.SparseFeature> { it.value }.thenBy { it.index },
            ).take(MAX_TERMS).toMutableList()
            if (campaign != null) {
                values += PalinModel.SparseFeature(SEMANTIC + campaign.action, 0.6)
                for (bit in 0..3) {
                    if (campaign.details and (1 shl bit) == 0) continue
                    values += PalinModel.SparseFeature(SEMANTIC + 4 + bit, 0.44)
                    values += PalinModel.SparseFeature(SEMANTIC + 8 + campaign.action * 4 + bit, 0.72)
                }
            }
            val norm = sqrt(values.sumOf { it.value * it.value }).coerceAtLeast(1.0)
            return PalinAdaptiveVector(evaluation.logit, values.map {
                it.copy(value = (it.value / norm).toFloat().toDouble())
            })
        }

        fun decode(bytes: ByteArray): PalinAdaptiveVector {
            check(bytes.size in 8..(8 + (MAX_TERMS + 9) * 8) && bytes.size % 8 == 0)
            val source = ByteBuffer.wrap(bytes)
            val logit = source.double.also { check(it.isFinite()) }
            return PalinAdaptiveVector(logit, List(source.remaining() / 8) {
                val index = source.int.also { check(it in 0..SEMANTIC + 23) }
                val value = source.float.toDouble().also { check(it.isFinite() && it in 0.0..1.0) }
                PalinModel.SparseFeature(index, value)
            })
        }
    }
}

internal data class PalinAdaptiveExample(
    val family: Int,
    val sample: String,
    val spam: Boolean,
    val vector: PalinAdaptiveVector,
)

internal data class PalinAdaptiveModel(
    val weights: Map<Int, Map<Int, Double>> = emptyMap(),
    val negativeSamples: Set<String> = emptySet(),
    val effective: Int = 0,
) {
    fun delta(family: Int, vector: PalinAdaptiveVector?): Double {
        val group = weights[family] ?: return 0.0
        return vector?.features.orEmpty().sumOf { it.value * (group[it.index] ?: 0.0) }.coerceIn(-MAX_DELTA, MAX_DELTA)
    }

    fun changedKeys(previous: PalinAdaptiveModel): Set<String> = buildSet {
        for (key in weights.keys + previous.weights.keys) {
            if (key != 0 && weights[key] != previous.weights[key]) add("campaign:$key")
        }
        for (sample in negativeSamples + previous.negativeSamples) {
            if ((sample in negativeSamples) != (sample in previous.negativeSamples)) add("sample:$sample")
        }
    }

    fun encode(): ByteArray {
        val buffer = ByteBuffer.allocate(8 + weights.values.sumOf { 8 + it.size * 12 } + negativeSamples.size * HASH_LENGTH)
        buffer.putInt(effective).putInt(weights.size)
        for ((family, group) in weights) {
            buffer.putInt(family).putInt(group.size)
            for ((feature, weight) in group) buffer.putInt(feature).putDouble(weight)
        }
        for (sample in negativeSamples) buffer.put(sample.toByteArray(Charsets.US_ASCII))
        return buffer.array()
    }

    companion object {
        const val VERSION = 1
        const val MAX_EXAMPLES = 4096
        private const val HASH_LENGTH = 64
        private const val MAX_DELTA = 1.25
        private const val MAX_WEIGHT = 1.0
        private const val MAX_FEATURES = 768
        private const val GROUP_LIMIT = 128

        fun train(examples: List<PalinAdaptiveExample>): PalinAdaptiveModel {
            val negatives = examples.filterNot { it.spam }.mapTo(linkedSetOf(), PalinAdaptiveExample::sample)
            val unique = examples.asReversed().filterNot { it.spam && it.sample in negatives }
                .distinctBy(PalinAdaptiveExample::sample)
                .groupBy(PalinAdaptiveExample::family)
                .mapValues { (_, rows) -> rows.sortedBy { it.spam }.take(GROUP_LIMIT).asReversed() }
            val weights = unique.mapValues { (_, rows) ->
                val group = mutableMapOf<Int, Double>()
                repeat(2) {
                    for (row in rows) {
                        val current = row.vector.features.sumOf { it.value * (group[it.index] ?: 0.0) }
                        val probability = PalinModel.probability(row.vector.logit + current.coerceIn(-MAX_DELTA, MAX_DELTA))
                        val gradient = 0.95 * ((if (row.spam) 1.0 else 0.0) - probability)
                        for ((index, value) in row.vector.features) {
                            val estimate = 0.985 * (group[index] ?: 0.0) + gradient * value
                            group[index] = estimate.coerceIn(-MAX_WEIGHT, MAX_WEIGHT)
                        }
                        if (group.size > MAX_FEATURES * 2) retainStrongest(group)
                    }
                }
                retainStrongest(group)
                group.toSortedMap()
            }
            return PalinAdaptiveModel(weights, negatives, unique.values.sumOf { it.count { row -> row.vector.features.isNotEmpty() } })
        }

        private fun retainStrongest(group: MutableMap<Int, Double>) {
            if (group.size > MAX_FEATURES) {
                val excess = group.entries.sortedWith(compareBy({ abs(it.value) }, { it.key })).take(group.size - MAX_FEATURES)
                for (entry in excess) group.remove(entry.key)
            }
        }

        fun decode(bytes: ByteArray): PalinAdaptiveModel {
            val buffer = ByteBuffer.wrap(bytes)
            val effective = buffer.int.also { check(it in 0..MAX_EXAMPLES) }
            val groups = buffer.int.also { check(it in 0..4 + 1) }
            val weights = buildMap {
                repeat(groups) {
                    val family = buffer.int.also { check(it in 0..4 && it !in this) }
                    val size = buffer.int.also { check(it in 0..MAX_FEATURES) }
                    put(family, buildMap {
                        repeat(size) {
                            val index = buffer.int.also { check(it in 0..210065 && it !in this) }
                            put(index, buffer.double.also { check(it.isFinite() && it in -MAX_WEIGHT..MAX_WEIGHT) })
                        }
                    })
                }
            }
            check(buffer.remaining() % HASH_LENGTH == 0 && buffer.remaining() / HASH_LENGTH <= MAX_EXAMPLES)
            val negatives = buildSet {
                while (buffer.hasRemaining()) {
                    add(ByteArray(HASH_LENGTH).also { buffer.get(it) }.toString(Charsets.US_ASCII).also {
                        check(it.all { digit -> digit in '0'..'9' || digit in 'a'..'f' })
                    })
                }
            }
            return PalinAdaptiveModel(weights, negatives, effective)
        }
    }
}
