package org.persiansms.app.diagnostics.performance

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.util.AtomicFile
import android.view.FrameMetrics
import android.view.Window
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.persiansms.app.BuildConfig
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReferenceArray
import java.util.concurrent.locks.LockSupport

internal fun perfNow(): Long = System.nanoTime()

internal enum class PerfMode { Lightweight, Detailed }

internal data class PerfLive(
    val seconds: Long = 0,
    val frames: Long = 0,
    val fps: Double? = null,
    val deadlineOverruns: Double? = null,
    val estimatedOverruns: Double? = null,
    val cpu: Double? = null,
    val javaBytes: Long? = null,
    val nativeBytes: Long? = null,
)

internal data class PerfRecording(val id: String, val timestampMs: Long, val partial: Boolean) {
    val zipName: String get() = "PersianSMS-Performance-" +
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(timestampMs)) + ".zip"
}

internal data class Attribution(
    val screen: String = "startup",
    val interaction: Long = 0,
    val scroll: String = "idle",
    val refreshHz: Float = 0f,
)

private data class AttributionChange(val at: Long, val value: Attribution)

internal object PerformanceRecorder {
    private const val ATTRIBUTION_CAPACITY = 512
    const val SLOW_NS = 8_000_000L
    private const val MAX_NS = 30L * 60 * 1_000_000_000
    private const val MAX_BYTES = 100L * 1024 * 1024
    private const val QUEUE_SIZE = 8192
    private val unavailableAttribution = Attribution(screen = "unavailable")
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "sms-perf-writer") }
    private val sampler = Executors.newSingleThreadScheduledExecutor { Thread(it, "sms-perf-sampler") }
    private val main = Handler(Looper.getMainLooper())
    private val gate = Mutex()
    private val initialized = AtomicBoolean()
    private val liveState = MutableStateFlow(PerfLive())
    private val runningState = MutableStateFlow(false)
    private val runningModeState = MutableStateFlow<PerfMode?>(null)
    private val preferredModeState = MutableStateFlow(PerfMode.Lightweight)
    private val armedState = MutableStateFlow(false)
    private val inventoryRevision = MutableStateFlow(0)
    val live = liveState.asStateFlow()
    val running = runningState.asStateFlow()
    val runningMode = runningModeState.asStateFlow()
    val preferredMode = preferredModeState.asStateFlow()
    val enabled: Boolean get() = active?.accepting?.get() == true
    val detailed: Boolean get() = active?.mode == PerfMode.Detailed
    val armed = armedState.asStateFlow()
    val revision = inventoryRevision.asStateFlow()

    @Volatile private var active: Session? = null
    @Volatile private var attribution = Attribution()
    private var currentScreen = "startup"
    private var window: Window? = null
    private var listener: Window.OnFrameMetricsAvailableListener? = null
    private var frameThread: HandlerThread? = null
    private var displayManager: DisplayManager? = null
    private var firstDrawPending = false
    private var inputAt = 0L
    private var lastIme: Boolean? = null
    private var startupAt = 0L
    private val displayObserver = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) = refreshDisplayRate()
    }
    private val layoutObserver = android.view.ViewTreeObserver.OnGlobalLayoutListener {
        val view = window?.decorView
        val ime = view?.let(ViewCompat::getRootWindowInsets)?.isVisible(WindowInsetsCompat.Type.ime())
        if (ime != lastIme && ime != null) {
            lastIme = ime
            event("ime.visibility", status = if (ime) "visible" else "hidden")
        }
    }
    private val drawObserver = android.view.ViewTreeObserver.OnDrawListener {
        val session = active
        val currentWindow = window
        if (session != null && currentWindow != null && session.accepting.get()) {
            val now = perfNow()
            if (firstDrawPending) {
                firstDrawPending = false
                event("screen.first_draw")
            }
            if (inputAt != 0L) {
                event("input.to_next_draw", duration = now - inputAt)
                inputAt = 0L
            }
        }
    }

    fun attach(activity: Activity) {
        removeFrameListener()
        window = activity.window
        if (initialized.compareAndSet(false, true)) {
            startupAt = perfNow()
            val app = activity.applicationContext
            worker.execute {
                if (prefs(app).getBoolean("next_startup", false)) {
                    val mode = savedMode(app)
                    prefs(app).edit().remove("next_startup").commit()
                    runCatching { startSession(app, startup = true, mode = mode) }
                }
            }
        }
        bindWindow()
        event("activity.create")
    }

    fun detach(activity: Activity) {
        if (window !== activity.window) return
        event("activity.destroy")
        removeFrameListener()
        window = null
    }

    private fun bindWindow() {
        val target = window ?: return
        val session = active ?: return
        if (!session.accepting.get() || listener != null) return
        val thread = HandlerThread("sms-perf-frames", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        val callback = Window.OnFrameMetricsAvailableListener { _, metrics, lost ->
            if (lost > 0) session.frameReportLoss.addAndGet(lost.toLong())
            if (session.accepting.get()) {
                val timings = LongArray(FRAME_METRICS.size) {
                    if (it < 2 && Build.VERSION.SDK_INT < 26) -1 else metrics.getMetric(FRAME_METRICS[it])
                }
                val callbackAt = perfNow()
                val captured = session.attributionAt(timings[0], attribution)
                val deadline = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE) else -1
                val gpu = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.GPU_DURATION) else -1
                val budget = if (deadline > 0) deadline else
                    if (captured.refreshHz > 0) (1_000_000_000.0 / captured.refreshHz).toLong() else -1
                session.offer(Frame(callbackAt, captured, timings, gpu, budget, deadline > 0))
            }
        }
        listener = callback
        frameThread = thread
        firstDrawPending = true
        lastIme = null
        refreshDisplayRate()
        displayManager = target.context.getSystemService(DisplayManager::class.java)?.also {
            it.registerDisplayListener(displayObserver, main)
        }
        target.decorView.viewTreeObserver.addOnGlobalLayoutListener(layoutObserver)
        target.decorView.viewTreeObserver.addOnDrawListener(drawObserver)
        target.addOnFrameMetricsAvailableListener(callback, Handler(thread.looper))
    }

    private fun removeFrameListener() {
        val callback = listener ?: return
        window?.removeOnFrameMetricsAvailableListener(callback)
        window?.decorView?.viewTreeObserver?.takeIf { it.isAlive }?.let {
            it.removeOnDrawListener(drawObserver)
            it.removeOnGlobalLayoutListener(layoutObserver)
        }
        displayManager?.unregisterDisplayListener(displayObserver)
        displayManager = null
        listener = null
        frameThread?.quitSafely()
        frameThread = null
        inputAt = 0L
    }

    @Suppress("DEPRECATION")
    private fun refreshDisplayRate() {
        val hz = window?.windowManager?.defaultDisplay?.refreshRate ?: return
        if (hz != attribution.refreshHz) updateAttribution(attribution.copy(refreshHz = hz))
    }

    private fun updateAttribution(value: Attribution) {
        if (attribution == value) return
        active?.recordAttribution(value)
        attribution = value
    }

    fun screen(name: String) {
        if (currentScreen == name) return
        currentScreen = name
        if (!enabled) return
        updateAttribution(attribution.copy(screen = name, interaction = 0, scroll = "idle"))
        firstDrawPending = true
        inputAt = 0L
        event("screen.enter")
    }

    fun input() {
        val session = active ?: return
        if (inputAt == 0L && session.accepting.get()) inputAt = perfNow()
    }

    fun scroll(screen: String, interaction: Long, state: String) {
        if (enabled && attribution.screen == screen && (attribution.interaction != interaction || attribution.scroll != state)) {
            updateAttribution(attribution.copy(interaction = interaction, scroll = state))
        }
    }

    fun interactionId(): Long = active?.ids?.incrementAndGet() ?: 0

    fun event(
        name: String,
        count: Int? = null,
        status: String? = null,
        duration: Long? = null,
        extra: String? = null,
        id: Long? = null,
    ) {
        val session = active ?: return
        if (!session.accepting.get()) return
        if (session.mode == PerfMode.Lightweight && name.endsWith(".cache")) {
            session.recordComponent(if (status == "hit") name + ".hit" else name + ".miss", 0)
            return
        }
        val parent = if (session.mode == PerfMode.Detailed) Perf.parents.get() else null
        session.offer(Event(perfNow(), name, attribution, id ?: session.ids.incrementAndGet(), parent,
            Process.myTid().toLong(), count, status, duration, extra))
    }

    fun counter(name: String, count: Int, status: String?) {
        val session = active ?: return
        if (!session.accepting.get()) return
        if (session.mode == PerfMode.Lightweight) {
            session.recordCounter(if (status == null) name else "$name.$status", count)
        } else {
            event(name, count, status)
        }
    }

    fun duration(name: String, duration: Long, status: String) {
        val session = active ?: return
        if (!session.accepting.get()) return
        if (session.mode == PerfMode.Lightweight) {
            session.recordComponent(if (status == "ok") name else "$name.$status", duration)
            if (duration < SLOW_NS) return
        }
        event(name, duration = duration, status = status)
    }

    fun beginViewportWait(): ViewportWait? = active?.beginViewportWait(attribution)

    internal class ViewportWait(private val session: Session, private val id: Long) {
        fun end(disposed: Boolean = false) = session.endViewportWait(id, if (disposed) "disposed" else null)
    }

    fun begin(name: String, parent: Long?): Span? {
        val session = active ?: return null
        if (!session.accepting.get()) return null
        val span = Span(session, name, attribution, session.ids.incrementAndGet(), parent, perfNow())
        if (session.mode == PerfMode.Detailed) {
            session.offer(Event(span.started, name, span.subject, span.id, parent, Process.myTid().toLong(), status = "start"))
        }
        return span
    }

    internal class Span internal constructor(
        private val session: Session,
        private val name: String,
        private val context: Attribution,
        val id: Long,
        private val parent: Long?,
        val started: Long,
    ) {
        private val threadId = if (session.mode == PerfMode.Detailed) Process.myTid().toLong() else 0
        internal val subject get() = context

        fun finish(status: String, count: Int? = null) {
            val now = perfNow()
            val elapsed = now - started
            val detailed = session.mode == PerfMode.Detailed
            if (!detailed && elapsed < SLOW_NS && status != "error" &&
                !name.startsWith("paging.") && name != "navigation.animation" && !name.endsWith(".visible")
            ) return
            val finishingThread = Process.myTid().toLong()
            session.offer(Event(now, name, context, id, parent, finishingThread, count, status, elapsed,
                if (!detailed || threadId == finishingThread) null else "start_thread_id=$threadId"))
        }
    }

    suspend fun start(context: Context) = withContext(Dispatchers.IO) {
        gate.withLock { startSession(context.applicationContext, startup = false, mode = preferredModeState.value) }
    }

    @Synchronized
    private fun startSession(context: Context, startup: Boolean, mode: PerfMode) {
        if (active != null) return
        val stamp = System.currentTimeMillis()
        val recording = PerfRecording("$stamp-${UUID.randomUUID()}", stamp, partial = true)
        val folder = File(root(context), recording.id)
        if (!folder.mkdirs()) throw IOException("Could not create session")
        val session = Session(context, folder, recording, if (startup) startupAt else perfNow(), startup, mode)
        session.writeMetadata()
        active = session
        liveState.value = PerfLive()
        runningModeState.value = mode
        runningState.value = true
        main.post {
            val initial = Attribution(screen = currentScreen, refreshHz = attribution.refreshHz)
            attribution = initial
            session.recordAttribution(initial)
            bindWindow()
            event("screen.enter")
        }
        val samples = sampler.scheduleWithFixedDelay({ session.heartbeat() }, 0, 250, TimeUnit.MILLISECONDS)
        worker.execute {
            try {
                session.write()
            } finally {
                samples.cancel(false)
                synchronized(this) {
                    active = null
                    runningModeState.value = null
                    runningState.value = false
                    inventoryRevision.value++
                    main.post {
                        removeFrameListener()
                        bindWindow()
                    }
                }
                session.finished.complete(Unit)
            }
        }
    }

    suspend fun stop(): PerfRecording? {
        val session = active ?: return null
        session.requestStop("user")
        session.finished.await()
        return session.recording
    }

    suspend fun recordings(context: Context): List<PerfRecording> = withContext(Dispatchers.IO) {
        root(context).listFiles().orEmpty().filter { it.isDirectory && it != active?.folder }.mapNotNull { folder ->
            readPerfMetadata(folder)?.let { json ->
                PerfRecording(folder.name, json.getLong("wall_start_ms"), json.getString("status") != "complete")
            }
        }.sortedByDescending(PerfRecording::timestampMs)
    }

    suspend fun setArmed(context: Context, armed: Boolean) = withContext(Dispatchers.IO) {
        if (!prefs(context).edit().putBoolean("next_startup", armed).commit()) throw IOException("Could not save setting")
        armedState.value = armed
    }

    suspend fun loadArmed(context: Context) = withContext(Dispatchers.IO) {
        armedState.value = prefs(context).getBoolean("next_startup", false)
        preferredModeState.value = savedMode(context)
    }

    suspend fun setMode(context: Context, mode: PerfMode) = withContext(Dispatchers.IO) {
        if (!prefs(context).edit().putString("mode", mode.name).commit()) throw IOException("Could not save setting")
        preferredModeState.value = mode
    }

    private fun savedMode(context: Context): PerfMode =
        if (prefs(context).getString("mode", null) == PerfMode.Detailed.name) PerfMode.Detailed else PerfMode.Lightweight

    suspend fun delete(context: Context, recording: PerfRecording) = withContext(Dispatchers.IO) {
        val target = folderFor(context, recording)
        if (target == active?.folder || target.exists() && !target.deleteRecursively()) throw IOException("Could not delete recording")
        inventoryRevision.value++
    }

    suspend fun export(context: Context, recording: PerfRecording, uri: android.net.Uri) = withContext(Dispatchers.IO) {
        val folder = folderFor(context, recording)
        if (folder == active?.folder) throw IOException("Recording is active")
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Missing export destination")
        output.use { exportPerfZip(folder, it) }
    }

    private fun folderFor(context: Context, recording: PerfRecording): File {
        require(recording.id.matches(Regex("[0-9]+-[a-f0-9-]{36}")))
        return File(root(context), recording.id)
    }

    private fun root(context: Context) = File(context.noBackupFilesDir, "performance")
    private fun prefs(context: Context) = context.getSharedPreferences("debug_performance", Context.MODE_PRIVATE)

    fun component(name: String, duration: Long = 0) {
        val session = active ?: return
        if (session.mode != PerfMode.Lightweight || !session.accepting.get()) return
        session.recordComponent(name, duration)
        if (duration >= SLOW_NS) event(name, duration = duration, status = "slow")
    }

    private class ComponentTiming {
        private val calls = AtomicLong()
        private val total = AtomicLong()
        private val max = AtomicLong()

        fun add(duration: Long) {
            calls.incrementAndGet()
            if (duration > 0) {
                total.addAndGet(duration)
                if (duration > max.get()) max.accumulateAndGet(duration, ::maxOf)
            }
        }

        fun json() = JSONObject().put("count", calls.get()).put("total_ns", total.get()).put("max_ns", max.get())
    }

    internal class Session(
        private val context: Context,
        val folder: File,
        val recording: PerfRecording,
        private val started: Long,
        private val startup: Boolean,
        val mode: PerfMode,
    ) {
        private val components = ConcurrentHashMap<String, ComponentTiming>()
        private val counters = ConcurrentHashMap<String, AtomicLong>()
        private val viewportWaits = LinkedHashMap<Long, Event>()
        private val timeline = AtomicReferenceArray<AttributionChange>(ATTRIBUTION_CAPACITY)
        @Volatile private var attributionCount = 0L
        private val queue = ConcurrentLinkedQueue<Record>()
        private val queueSize = AtomicInteger()
        private val dropped = AtomicLong()
        val frameReportLoss = AtomicLong()
        val ids = AtomicLong()
        val finished = CompletableDeferred<Unit>()
        val accepting = AtomicBoolean(true)
        private val heartbeatPending = AtomicLong()
        private val sampledHeartbeat = AtomicLong()
        @Volatile private var reason = "interrupted"
        private var writerCpuNs = 0L
        private var rawBytes = 0L
        private var written = 0L

        fun recordCounter(name: String, count: Int) {
            val counter = counters[name] ?: if (counters.size < 256) counters.getOrPut(name, ::AtomicLong) else return
            counter.addAndGet(count.toLong())
        }

        @Synchronized
        fun beginViewportWait(subject: Attribution): ViewportWait? {
            if (!accepting.get() || viewportWaits.size >= 32) return null
            val start = Event(
                perfNow(), "paging.viewport_wait", subject, ids.incrementAndGet(), null,
                Process.myTid().toLong(), status = "start",
            )
            viewportWaits[start.id] = start
            offer(start)
            return ViewportWait(this, start.id)
        }

        @Synchronized
        fun endViewportWait(id: Long, reason: String?) {
            val start = viewportWaits.remove(id) ?: return
            val now = perfNow()
            offer(start.copy(at = now, status = "end", duration = now - start.at, extra = reason))
        }

        fun recordComponent(name: String, duration: Long) {
            val timing = components[name] ?: if (components.size < 256) {
                components.getOrPut(name, ::ComponentTiming)
            } else return
            timing.add(duration)
        }

        fun recordAttribution(value: Attribution) {
            val index = attributionCount
            timeline.set((index % ATTRIBUTION_CAPACITY).toInt(), AttributionChange(perfNow(), value))
            attributionCount = index + 1
        }

        fun attributionAt(at: Long, fallback: Attribution): Attribution {
            if (at <= 0) return fallback
            val count = attributionCount
            val oldest = maxOf(0, count - ATTRIBUTION_CAPACITY)
            var cursor = count - 1
            while (cursor >= oldest) {
                val change = timeline.get((cursor % ATTRIBUTION_CAPACITY).toInt()) ?: break
                if (change.at <= at) return change.value
                cursor--
            }
            return unavailableAttribution
        }

        fun offer(record: Record) {
            val size = queueSize.incrementAndGet()
            if (accepting.get()) {
                if (size <= QUEUE_SIZE) {
                    queue.offer(record)
                    return
                }
                dropped.incrementAndGet()
            }
            queueSize.decrementAndGet()
        }

        private fun poll(): Record? = queue.poll()?.also { queueSize.decrementAndGet() }

        @Synchronized
        fun requestStop(value: String) {
            if (!accepting.get()) return
            reason = value
            for (id in viewportWaits.keys.toList()) endViewportWait(id, value)
            accepting.set(false)
        }

        fun heartbeat() {
            if (!accepting.get()) return
            val now = perfNow()
            val pending = heartbeatPending.get()
            if (pending == 0L && heartbeatPending.compareAndSet(0, now)) {
                main.post {
                    heartbeatPending.compareAndSet(now, 0)
                    val elapsed = perfNow() - now
                    if (elapsed >= 100_000_000) {
                        offer(Stall(perfNow(), "main_heartbeat", elapsed))
                    }
                }
            } else if (mode == PerfMode.Detailed && pending != 0L && now - pending >= 500_000_000 && sampledHeartbeat.getAndSet(pending) != pending) {
                val stack = Looper.getMainLooper().thread.stackTrace.take(32).map { "${it.className}.${it.methodName}" }
                offer(Stall(now, "main_stack_sample", now - pending, stack))
            }
        }

        fun writeMetadata(complete: Boolean = false) {
            val file = AtomicFile(File(folder, "session.json"))
            val output = file.startWrite()
            try {
                val data = JSONObject()
                    .put("schema_version", 1)
                    .put("id", recording.id)
                    .put("wall_start_ms", recording.timestampMs)
                    .put("monotonic_origin_ns", started)
                    .put("device_manufacturer", Build.MANUFACTURER)
                    .put("device_model", Build.MODEL)
                    .put("android_version", Build.VERSION.RELEASE)
                    .put("android_sdk", Build.VERSION.SDK_INT)
                    .put("apk_version", BuildConfig.VERSION_NAME)
                    .put("apk_version_code", BuildConfig.VERSION_CODE)
                    .put("apk_revision", BuildConfig.PERF_REVISION)
                    .put("build_type", BuildConfig.BUILD_TYPE)
                    .put("status", if (complete) "complete" else "partial")
                    .put("stop_reason", if (complete) reason else "interrupted_or_active")
                    .put("duration_ns", (perfNow() - started).coerceAtLeast(0))
                    .put("startup_requested", startup)
                    .put("max_duration_ns", MAX_NS)
                    .put("max_raw_bytes", MAX_BYTES)
                    .put("event_queue_capacity", QUEUE_SIZE)
                    .put("dropped_queue_events", dropped.get())
                    .put("lost_frame_reports", frameReportLoss.get())
                    .put("written_events", written)
                    .put("writer_cpu_ns", writerCpuNs)
                    .put("recording_mode", mode.name.lowercase(Locale.ROOT))
                    .put("component_timings", JSONObject(components.mapValues { it.value.json() }))
                    .put("operation_counters", JSONObject(counters.mapValues { it.value.get() }))
                    .put("frame_attribution", if (Build.VERSION.SDK_INT >= 26) "intended_vsync_with_callback_fallback" else "callback")
                    .put("physical_presentation_available", false)
                    .put("total_recorder_overhead_available", false)
                    .put("deadline_api_available", Build.VERSION.SDK_INT >= 31)
                    .put("vsync_timestamps_api_available", Build.VERSION.SDK_INT >= 26)
                    .put("gpu_duration_api_available", Build.VERSION.SDK_INT >= 31)
                    .put("thermal_status_api_available", Build.VERSION.SDK_INT >= 29)
                output.write(data.toString(2).toByteArray(Charsets.UTF_8))
                file.finishWrite(output)
            } catch (error: Exception) {
                file.failWrite(output)
                throw error
            }
        }

        fun write() {
            val resources = ResourceSampler(context)
            var nextSample = perfNow()
            var samples = 0
            var totalFrames = 0L
            var deadlineMisses = 0L
            var deadlines = 0L
            var estimatedMisses = 0L
            var estimates = 0L
            var intervalFrames = 0L
            try {
                PerfFiles(folder).use { files ->
                    while (accepting.get() || queueSize.get() > 0) {
                        val cycle = perfNow()
                        if (cycle - started >= MAX_NS) requestStop("duration_limit")
                        val first = poll()
                        if (first == null) LockSupport.parkNanos(25_000_000)
                        val cpuStart = Debug.threadCpuTimeNanos()
                        var record = first
                        for (index in 0 until 256) {
                            val current = record ?: break
                            if (rawBytes >= MAX_BYTES) {
                                requestStop("size_limit")
                                dropped.incrementAndGet()
                                while (poll() != null) dropped.incrementAndGet()
                                break
                            }
                            rawBytes += files.write(current, started)
                            written++
                            if (current is Frame && current.timings[2] >= 0) {
                                totalFrames++
                                intervalFrames++
                                if (current.budget > 0) {
                                    val over = current.timings[2] > current.budget
                                    if (current.actualDeadline) {
                                        deadlines++
                                        if (over) deadlineMisses++
                                    } else {
                                        estimates++
                                        if (over) estimatedMisses++
                                    }
                                }
                            }
                            record = if (index < 255) poll() else null
                        }
                        val now = perfNow()
                        if (now >= nextSample && accepting.get()) {
                            val values = resources.sample(now, samples++ % 5 == 0, attribution.refreshHz)
                            rawBytes += files.resource(now - started, values)
                            liveState.value = PerfLive(
                                (now - started) / 1_000_000_000, totalFrames, resources.fps(now, intervalFrames),
                                if (deadlines == 0L) null else 100.0 * deadlineMisses / deadlines,
                                if (estimates == 0L) null else 100.0 * estimatedMisses / estimates,
                                values.cpu, values.javaBytes, values.nativeBytes,
                            )
                            intervalFrames = 0
                            nextSample = now + 1_000_000_000
                            files.flush()
                            writeMetadata()
                        }
                        writerCpuNs += (Debug.threadCpuTimeNanos() - cpuStart).coerceAtLeast(0)
                    }
                }
                writeMetadata(complete = true)
            } catch (_: IOException) {
                requestStop("write_error")
            }
        }
    }
}

internal sealed interface Record { val at: Long }

internal data class Frame(
    override val at: Long,
    val attribution: Attribution,
    val timings: LongArray,
    val gpu: Long,
    val budget: Long,
    val actualDeadline: Boolean,
) : Record

internal data class Event(
    override val at: Long,
    val name: String,
    val attribution: Attribution,
    val id: Long,
    val parent: Long?,
    val threadId: Long,
    val count: Int? = null,
    val status: String? = null,
    val duration: Long? = null,
    val extra: String? = null,
) : Record

internal data class Stall(override val at: Long, val kind: String, val duration: Long, val stack: List<String>? = null) : Record

private val FRAME_METRICS = intArrayOf(
    FrameMetrics.INTENDED_VSYNC_TIMESTAMP, FrameMetrics.VSYNC_TIMESTAMP, FrameMetrics.TOTAL_DURATION,
    FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION, FrameMetrics.LAYOUT_MEASURE_DURATION,
    FrameMetrics.DRAW_DURATION, FrameMetrics.SYNC_DURATION, FrameMetrics.COMMAND_ISSUE_DURATION,
    FrameMetrics.SWAP_BUFFERS_DURATION, FrameMetrics.UNKNOWN_DELAY_DURATION, FrameMetrics.FIRST_DRAW_FRAME,
)

internal data class ResourceValues(
    val cpu: Double?,
    val javaBytes: Long,
    val nativeBytes: Long,
    val availableBytes: Long,
    val pssKiB: Int?,
    val graphicsKiB: Long?,
    val gcCount: String?,
    val gcMs: String?,
    val thermal: Int?,
    val batteryTenthsC: Int?,
    val saver: Boolean,
    val refreshHz: Float?,
    val threads: Int?,
)

private class ResourceSampler(private val context: Context) {
    private val manager = context.getSystemService(ActivityManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private var previousAt = 0L
    private var previousCpu = 0L
    private var previousFps = 0L

    fun fps(now: Long, frames: Long): Double? {
        val interval = now - previousFps
        val fps = if (previousFps > 0 && interval > 0) frames * 1_000_000_000.0 / interval else null
        previousFps = now
        return fps
    }

    fun sample(now: Long, expensive: Boolean, hz: Float): ResourceValues {
        val cpu = Process.getElapsedCpuTime()
        val percent = if (previousAt > 0 && now > previousAt) (cpu - previousCpu) * 100_000_000.0 / (now - previousAt) else null
        previousAt = now
        previousCpu = cpu
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val detailed = if (expensive) Debug.MemoryInfo().also(Debug::getMemoryInfo) else null
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val runtime = Runtime.getRuntime()
        return ResourceValues(
            percent, runtime.totalMemory() - runtime.freeMemory(), Debug.getNativeHeapAllocatedSize(), memory.availMem,
            detailed?.totalPss, detailed?.getMemoryStat("summary.graphics")?.toLongOrNull()?.takeIf { it > 0 },
            Debug.getRuntimeStat("art.gc.gc-count"), Debug.getRuntimeStat("art.gc.gc-time"),
            if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else null,
            battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeUnless { it == Int.MIN_VALUE },
            power.isPowerSaveMode, hz.takeIf { it > 0 }, if (expensive) Thread.activeCount() else null,
        )
    }
}

