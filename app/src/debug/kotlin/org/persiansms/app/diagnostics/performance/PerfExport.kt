package org.persiansms.app.diagnostics.performance

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import java.util.PriorityQueue
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil

private val frameColumns = listOf(
    "callback_ns", "screen", "interaction_id", "scroll", "refresh_hz",
    "intended_vsync_ns", "vsync_ns", "total_ns", "input_ns", "animation_ns", "layout_measure_ns",
    "draw_ns", "sync_ns", "command_ns", "swap_ns", "unknown_delay_ns", "first_draw",
    "gpu_ns", "budget_ns", "budget_source",
)

private val resourceColumns = listOf(
    "at_ns", "process_cpu_percent_one_core", "java_heap_bytes", "native_heap_bytes", "available_bytes",
    "pss_kib", "graphics_kib", "art_gc_count", "art_gc_cumulative_ms", "thermal_status", "battery_tenths_c",
    "power_saver", "refresh_hz", "java_thread_group_threads_estimate",
)

internal class PerfFiles(folder: File) : Closeable {
    private val frames = File(folder, "frames.csv").bufferedWriter()
    private val events = File(folder, "events.jsonl").bufferedWriter()
    private val resources = File(folder, "resources.csv").bufferedWriter()
    private val stalls = File(folder, "stalls.jsonl").bufferedWriter()

    init {
        frames.appendLine(frameColumns.joinToString(","))
        resources.appendLine(resourceColumns.joinToString(","))
    }

    fun write(record: Record, origin: Long): Long {
        val at = record.at - origin
        return when (record) {
            is Frame -> {
                val timings = record.timings.mapIndexed { index, value ->
                    if (value < 0) null else if (index < 2) value - origin else value
                }
                val fields = listOf(at, record.attribution.screen, record.attribution.interaction, record.attribution.scroll,
                    record.attribution.refreshHz.takeIf { it > 0 }) + timings + listOf(
                    record.gpu.takeIf { it >= 0 }, record.budget.takeIf { it > 0 },
                    when {
                        record.actualDeadline -> "android_deadline"
                        record.budget > 0 -> "estimated_refresh_budget"
                        else -> null
                    },
                )
                val bytes = frames.line(csv(fields))
                if (record.budget > 0 && record.timings[2] > record.budget) {
                    bytes + stalls.line(JSONObject().put("at_ns", at).put("kind", "long_frame")
                        .put("duration_ns", record.timings[2]).put("screen", record.attribution.screen)
                        .put("interaction_id", record.attribution.interaction).toString())
                } else bytes
            }
            is Event -> events.line(JSONObject().put("at_ns", at).put("name", record.name)
                .put("screen", record.attribution.screen).put("interaction_id", record.attribution.interaction)
                .put("id", record.id).put("parent_id", record.parent).put("thread_id", record.threadId)
                .put("count", record.count).put("status", record.status).put("duration_ns", record.duration)
                .put("details", record.extra).toString())
            is Stall -> stalls.line(JSONObject().put("at_ns", at).put("kind", record.kind)
                .put("duration_ns", record.duration).put("stack_sample", record.stack?.let { JSONArray(it) }).toString())
        }
    }

    fun resource(at: Long, values: ResourceValues): Long = resources.line(csv(listOf(
        at, values.cpu, values.javaBytes, values.nativeBytes, values.availableBytes, values.pssKiB,
        values.graphicsKiB, values.gcCount, values.gcMs, values.thermal, values.batteryTenthsC,
        values.saver, values.refreshHz, values.threads,
    )))

    fun flush() {
        frames.flush()
        events.flush()
        resources.flush()
        stalls.flush()
    }

    override fun close() {
        try {
            frames.close()
        } finally {
            try {
                events.close()
            } finally {
                try {
                    resources.close()
                } finally {
                    stalls.close()
                }
            }
        }
    }
}

private fun csv(fields: List<Any?>): String = fields.joinToString(",") { it?.toString().orEmpty() }
private fun java.io.BufferedWriter.line(line: String): Long {
    appendLine(line)
    return line.toByteArray(Charsets.UTF_8).size.toLong() + 1
}

internal fun readPerfMetadata(folder: File): JSONObject? = try {
    JSONObject(AtomicFile(File(folder, "session.json")).readFully().toString(Charsets.UTF_8))
} catch (_: IOException) {
    null
} catch (_: org.json.JSONException) {
    null
}

private class Distribution {
    private val durations = ArrayList<Long>()
    val count get() = durations.size
    var missed = 0
    var budgeted = 0
    var estimated = 0
    var estimatedMissed = 0
    private var first = Long.MAX_VALUE
    private var last = Long.MIN_VALUE

    fun frame(duration: Long, time: Long, deadline: Long?, isEstimate: Boolean) {
        durations.add(duration)
        first = minOf(first, time)
        last = maxOf(last, time)
        if (deadline != null) {
            budgeted++
            if (isEstimate) estimated++
            if (duration > deadline) {
                missed++
                if (isEstimate) estimatedMissed++
            }
        }
    }

    fun add(duration: Long) {
        durations.add(duration)
    }

    fun json(frames: Boolean = false): JSONObject {
        durations.sort()
        fun percentile(part: Double): Long? =
            if (durations.isEmpty()) null else durations[ceil(durations.size * part).toInt() - 1]
        val result = JSONObject().put("count", count).put("p50_ns", percentile(.50)).put("p90_ns", percentile(.90))
            .put("p95_ns", percentile(.95)).put("p99_ns", percentile(.99)).put("max_ns", durations.lastOrNull())
        if (frames) {
            result.put("fps_observed_span", if (count > 1 && last > first) (count - 1) * 1_000_000_000.0 / (last - first) else null)
                .put("budgeted_frames", budgeted).put("estimated_budget_frames", estimated)
                .put("over_budget", missed).put("jank_percent", if (budgeted > 0) 100.0 * missed / budgeted else null)
                .put("android_deadline_frames", budgeted - estimated).put("android_deadline_overruns", missed - estimatedMissed)
                .put("estimated_budget_overruns", estimatedMissed)
        }
        return result
    }
}

private data class Worst(val name: String, val at: Long, val duration: Long, val id: Long? = null)
private class Slowest {
    private val values = PriorityQueue<Worst>(compareBy(Worst::duration))

    fun add(item: Worst) {
        values.add(item)
        if (values.size > 10) values.poll()
    }

    fun json() = JSONArray(values.sortedByDescending(Worst::duration).map {
        JSONObject().put("name", it.name).put("at_ns", it.at).put("duration_ns", it.duration).put("id", it.id)
    })

    fun markdown(): String = values.sortedByDescending(Worst::duration).joinToString("\n") {
        "- ${it.name} at ${ms(it.at)} ms, ${ms(it.duration)} ms" + (it.id?.let { id -> " (span $id)" } ?: "")
    }
}

private fun ms(value: Long) = String.format(Locale.ROOT, "%.2f", value / 1_000_000.0)

internal fun exportPerfZip(folder: File, output: OutputStream) {
    val session = readPerfMetadata(folder) ?: throw IOException("Missing recording")
    val screens = linkedMapOf<String, Distribution>()
    val interactions = linkedMapOf<String, Distribution>()
    val operations = linkedMapOf<String, Distribution>()
    val outcomes = linkedMapOf<String, Int>()
    val counters = linkedMapOf<String, Int>()
    val total = Distribution()
    val worstFrames = Slowest()
    val worstOperations = Slowest()
    val frames = File(folder, "frames.csv")
    if (frames.exists()) frames.useLines { lines ->
        lines.drop(1).forEach { line ->
            val cells = line.split(',')
            if (cells.size != frameColumns.size) return@forEach
            val callback = cells[0].toLongOrNull() ?: return@forEach
            val duration = cells[7].toLongOrNull() ?: return@forEach
            val budget = cells[18].toLongOrNull()
            val timestamp = cells[5].toLongOrNull() ?: cells[6].toLongOrNull() ?: callback
            val estimate = cells[19] == "estimated_refresh_budget"
            total.frame(duration, timestamp, budget, estimate)
            screens.getOrPut(cells[1], ::Distribution).frame(duration, timestamp, budget, estimate)
            if (cells[2] != "0") interactions.getOrPut(cells[2], ::Distribution).frame(duration, timestamp, budget, estimate)
            worstFrames.add(Worst(cells[1], timestamp, duration))
        }
    }
    val events = File(folder, "events.jsonl")
    if (events.exists()) events.useLines { lines ->
        lines.forEach { line ->
            val event = try { JSONObject(line) } catch (_: org.json.JSONException) { return@forEach }
            val name = event.optString("name")
            val status = event.optString("status")
            counters[name] = (counters[name] ?: 0) + 1
            if (status.isNotBlank()) {
                val key = "$name:$status"
                outcomes[key] = (outcomes[key] ?: 0) + 1
            }
            if (event.has("duration_ns") && status != "cancelled" && status != "invalidated" && status != "error") {
                val elapsed = event.getLong("duration_ns")
                operations.getOrPut(name, ::Distribution).add(elapsed)
                worstOperations.add(Worst(name, event.getLong("at_ns"), elapsed, event.optLong("id")))
            }
        }
    }
    val frameSummary = total.json(frames = true)
    val screenSummaries = screens.mapValues { it.value.json(frames = true) }
    val summary = JSONObject()
        .put("frames", frameSummary)
        .put("screens", JSONObject(screenSummaries))
        .put("interactions", JSONObject(interactions.mapValues { it.value.json(frames = true) }))
        .put("operations_inclusive", JSONObject(operations.mapValues { it.value.json() }))
        .put("event_counts", JSONObject(counters))
        .put("event_outcomes", JSONObject(outcomes))
        .put("worst_frames", worstFrames.json())
        .put("slowest_operations", worstOperations.json())
        .put("lost_frame_reports", session.optLong("lost_frame_reports"))
        .put("dropped_queue_events", session.optLong("dropped_queue_events"))
        .put("writer_cpu_ns", session.optLong("writer_cpu_ns"))
        .put("recording_mode", session.optString("recording_mode", "detailed"))
        .put("frame_attribution", session.optString("frame_attribution", "callback"))
        .put("component_timings", session.optJSONObject("component_timings") ?: JSONObject())
        .put("operation_counters", session.optJSONObject("operation_counters") ?: JSONObject())
        .put("physical_presentation_available", false)
        .put("total_recorder_overhead_available", false)

    ZipOutputStream(output.buffered()).use { zip ->
        fun entry(name: String, contents: (ZipOutputStream) -> Unit) {
            zip.putNextEntry(ZipEntry(name))
            contents(zip)
            zip.closeEntry()
        }
        for (name in listOf("session.json", "frames.csv", "events.jsonl", "resources.csv", "stalls.jsonl")) {
            entry(name) { stream ->
                val source = File(folder, name)
                if (source.exists()) source.inputStream().buffered().use { it.copyTo(stream) }
                else when (name) {
                    "frames.csv" -> stream.write((frameColumns.joinToString(",") + "\n").toByteArray())
                    "resources.csv" -> stream.write((resourceColumns.joinToString(",") + "\n").toByteArray())
                    else -> Unit
                }
            }
        }
        entry("summary.json") { it.write(summary.toString(2).toByteArray()) }
        entry("summary.md") { stream ->
            stream.write(buildString {
                appendLine("# PersianSMS performance recording")
                appendLine()
                appendLine("- Status: ${session.optString("status")}")
                appendLine("- Mode: ${summary.optString("recording_mode")}")
                appendLine("- Frames: ${total.count}")
                appendLine("- Android deadline overruns: ${total.missed - total.estimatedMissed} of ${total.budgeted - total.estimated}")
                appendLine("- Estimated refresh-budget overruns: ${total.estimatedMissed} of ${total.estimated}")
                frameSummary.optLong("p95_ns", -1).takeIf { it >= 0 }?.let { appendLine("- Frame P95: ${ms(it)} ms") }
                appendLine("- Callback reports lost: ${session.optLong("lost_frame_reports")}")
                appendLine("- Queue events dropped at last checkpoint: ${session.optLong("dropped_queue_events")}")
                appendLine("- Writer CPU: ${ms(session.optLong("writer_cpu_ns"))} ms. Total probe and sampling overhead is unavailable.")
                appendLine("- FPS spans observed timestamps and may include idle time. No frames are inferred during idle.")
                appendLine("- Frame attribution: ${summary.optString("frame_attribution")}. Physical presentation is unavailable.")
                appendLine("- Next-draw latency and main-thread stacks are samples. Stack collection is enabled in detailed mode.")
                appendLine("- Span durations are inclusive and are not summed across nested operations. Empty values are unavailable.")
                appendLine("- Startup recording attaches when the one-shot setting is read. Initial frame callbacks may precede attachment.")
                appendLine()
                appendLine("## Screens")
                for ((name, stats) in screenSummaries) {
                    appendLine("- $name: ${stats.getInt("count")} frames, P95 ${ms(stats.getLong("p95_ns"))} ms, " +
                        "${stats.getInt("over_budget")} of ${stats.getInt("budgeted_frames")} over budget")
                }
                appendLine()
                appendLine("## Slowest operations")
                appendLine(worstOperations.markdown())
                appendLine()
                appendLine("## Worst frames")
                appendLine(worstFrames.markdown())
            }.toByteArray())
        }
    }
}

