package org.persiansms.app.sms

import android.os.Process
import java.nio.ByteBuffer
import java.security.MessageDigest
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.NativePromotionScorer
import org.persiansms.app.sms.classification.PromotionDetector

object DeviceClassifierBaseline {
    @JvmStatic
    fun main(args: Array<String>) {
        val parity = args.contentEquals(arrayOf("promotion-parity"))
        val expectedNative = when (args.singleOrNull()) {
            "speed-kotlin" -> false
            "speed-rust" -> true
            else -> null
        }
        check((args.isEmpty() || parity || expectedNative != null) && Process.myUid() == 2000)
        if (expectedNative != null) {
            val nativeLoaded = NativePromotionScorer.available
            check(nativeLoaded == expectedNative) { "Unexpected promotion scorer" }
            println("native_scorer=$nativeLoaded")
        }
        val rows = ArrayList<String>()
        val providerRow = Regex("""Row: \d+ _id=(\d+), hex\(body\)=([0-9A-Fa-f]*)""")
        val digest = MessageDigest.getInstance("SHA-256")
        val number = ByteBuffer.allocate(Long.SIZE_BYTES)
        fun hash(value: Long) {
            digest.update(number.putLong(0, value).array())
        }
        fun hash(value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            hash(bytes.size.toLong())
            digest.update(bytes)
        }
        val readStarted = System.nanoTime()
        var previousId = 0L
        System.`in`.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { line ->
                val match = checkNotNull(providerRow.matchEntire(line)) { "Unexpected provider row format" }
                val id = match.groupValues[1].toLong()
                check(id > previousId)
                previousId = id
                val hex = match.groupValues[2]
                check(hex.length % 2 == 0)
                val body = ByteArray(hex.length / 2) { index ->
                    val offset = index * 2
                    (hex[offset].digitToInt(16) * 16 + hex[offset + 1].digitToInt(16)).toByte()
                }.toString(Charsets.UTF_8)
                hash(id)
                hash(body)
                rows += body
            }
        }
        check(rows.isNotEmpty())
        println("runtime=${System.getProperty("java.vm.name")} ${System.getProperty("java.vm.version")}")
        println("classifier_version=${OfflineMessageClassifier.VERSION}")
        println("dataset_inbox_sha256=${digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }}")
        println("incoming=${rows.size}")
        println("highest_incoming_id=$previousId")
        println("snapshot_and_hash_wall_ns=${System.nanoTime() - readStarted}")
        if (parity) {
            val mismatches = rows.count { !PromotionDetector.nativeScoringMatches(it) }
            println("promotion_scoring_mismatches=$mismatches")
            check(mismatches == 0)
            return
        }
        val warmupStride = (rows.size / 1500).coerceAtLeast(1)
        for (index in rows.indices step warmupStride) OfflineMessageClassifier.classifyHistory(rows[index], null)
        println("pass\tmessages\twall_ns\tthread_cpu_ns\tarchived\tfail_open\tclasses")
        repeat(if (expectedNative == null) 5 else 1) { pass ->
            val counts = sortedMapOf<String, Int>()
            var archived = 0
            var failed = 0
            val wallStart = System.nanoTime()
            val cpuStart = android.os.Debug.threadCpuTimeNanos()
            for (row in rows) {
                val result = OfflineMessageClassifier.classifyHistory(row, null)?.decision
                if (result == null) {
                    failed++
                    continue
                }
                if (result.archive) archived++
                val name = result.classification.name
                counts[name] = counts.getOrDefault(name, 0) + 1
            }
            val cpu = android.os.Debug.threadCpuTimeNanos() - cpuStart
            println("${pass + 1}\t${rows.size}\t${System.nanoTime() - wallStart}\t$cpu\t$archived\t$failed\t$counts")
        }
    }
}
