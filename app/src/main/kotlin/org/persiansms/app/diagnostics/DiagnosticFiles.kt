package org.persiansms.app.diagnostics

import java.io.File
import java.io.FileOutputStream
import java.io.BufferedOutputStream
import java.util.concurrent.TimeUnit

internal val DIAGNOSTIC_RETENTION = TimeUnit.DAYS.toMillis(7)
private val segmentPeriod = TimeUnit.HOURS.toMillis(1)
private const val segmentBytes = 192_000L
private const val logBytes = 4_990_000L

internal class DiagnosticFiles(private val directory: File) {
    private data class Segment(val file: File, val hour: Long, val part: Int)

    fun append(events: List<DiagnosticEvent>) {
        if (events.isEmpty()) return
        val now = System.currentTimeMillis()
        if (!directory.exists()) check(directory.mkdirs())
        val records = events.asSequence().filter { it.timestamp >= now - DIAGNOSTIC_RETENTION }
            .sortedBy(DiagnosticEvent::timestamp).map { event ->
                val hour = event.timestamp.coerceAtMost(now) / segmentPeriod
                hour to "\n${event.json()}".toByteArray(Charsets.UTF_8)
            }.toList()
        prune(now, reserve = records.sumOf { it.second.size.toLong() })
        val activeSegments = segments().distinctBy(Segment::hour).associateByTo(HashMap(), Segment::hour)
        var stream: BufferedOutputStream? = null
        var current: Segment? = null
        var length = 0L
        try {
            for ((hour, bytes) in records) {
                if (hour * segmentPeriod < now - DIAGNOSTIC_RETENTION) continue
                if (current?.hour != hour || length + bytes.size > segmentBytes) {
                    stream?.close()
                    val active = activeSegments[hour]
                    val existing = active?.file?.length() ?: 0L
                    val segment = if (current?.hour != hour && active != null && existing + bytes.size <= segmentBytes) {
                        active
                    } else {
                        val part = (active?.part ?: -1) + 1
                        Segment(File(directory, "$hour-$part.jsonl"), hour, part)
                    }
                    current = segment
                    activeSegments[hour] = segment
                    length = segment.file.length()
                    stream = FileOutputStream(segment.file, true).buffered()
                }
                checkNotNull(stream).write(bytes)
                length += bytes.size
            }
        } finally {
            stream?.close()
        }
    }

    fun <T> read(consume: (Sequence<DiagnosticEvent>) -> T): T {
        val now = System.currentTimeMillis()
        prune(now)
        val cutoff = now - DIAGNOSTIC_RETENTION
        val events = segments().asSequence().flatMap { segment ->
            segment.file.readLines().asReversed().asSequence().mapNotNull(DiagnosticEvent::decode)
        }.filter { it.timestamp >= cutoff }
        return consume(events)
    }

    fun clear() = segments().forEach { check(it.file.delete() || !it.file.exists()) }

    fun prune(now: Long, reserve: Long = 0L) {
        val cutoff = now - DIAGNOSTIC_RETENTION
        var total = 0L
        for (segment in segments()) {
            total += segment.file.length()
            if (segment.hour * segmentPeriod < cutoff || total + reserve > logBytes) {
                total -= segment.file.length()
                check(segment.file.delete() || !segment.file.exists())
            }
        }
    }

    private fun segments(): List<Segment> = directory.listFiles().orEmpty().mapNotNull { file ->
        if (!file.name.endsWith(".jsonl")) return@mapNotNull null
        val name = file.name.removeSuffix(".jsonl")
        val hour = name.substringBefore('-').toLongOrNull() ?: return@mapNotNull null
        val part = name.substringAfter('-').toIntOrNull() ?: return@mapNotNull null
        Segment(file, hour, part)
    }.sortedWith(compareByDescending<Segment> { it.hour }.thenByDescending { it.part })
}
