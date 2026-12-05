package org.persiansms.app.diagnostics

import org.persiansms.app.diagnostics.performance.perfOperation

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.AtomicFile
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.persiansms.app.sms.classification.ClassificationDecision
import java.io.File
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.random.Random

internal enum class DiagnosticFormat(val extension: String, val mime: String) {
    JSON("json", "application/json"), TXT("txt", "text/plain"),
}

internal enum class DiagnosticPeriod(val days: Int) { WEEK(7), THREE_DAYS(3), DAY(1) }

private val diagnosticTermSeparator = Regex("\\s+")

internal data class DiagnosticFilter(
    val query: String = "",
    val severity: DiagnosticSeverity? = null,
    val category: DiagnosticCategory? = null,
    val period: DiagnosticPeriod = DiagnosticPeriod.WEEK,
    val component: DiagnosticComponent? = null,
) {
    private val terms = diagnosticTermSeparator.split(query.trim()).filter(String::isNotEmpty).take(12)

    fun matches(event: DiagnosticEvent, now: Long): Boolean =
        event.timestamp >= now - TimeUnit.DAYS.toMillis(period.days.toLong()) &&
            (severity == null || event.severity == severity) &&
            (category == null || event.kind.category == category) &&
            (component == null || event.component == component) &&
            (terms.isEmpty() || event.searchText().let { fields -> terms.all { fields.contains(it, ignoreCase = true) } })
}

internal data class DiagnosticPage(val events: List<DiagnosticEvent>, val hasNextPage: Boolean)

private const val ENABLED_SINCE = "structured_recording_since"

internal class Diagnostics private constructor(private val context: Context) {
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val prefs by lazy { context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE) }
    private val files by lazy { DiagnosticFiles(File(context.noBackupFilesDir, "diagnostics")) }
    private val shareDir by lazy { File(context.cacheDir, "diagnostic-reports") }
    private val pendingCrash by lazy { AtomicFile(File(context.noBackupFilesDir, "diagnostic-crash")) }
    private data class QueuedEvent(
        val generation: Long,
        val timestamp: Long,
        val kind: DiagnosticKind,
        val component: DiagnosticComponent,
        val failure: DiagnosticError?,
        val exception: WeakReference<Throwable>?,
        val decision: ClassificationDecision?,
        val archived: Boolean?,
        val durationMs: Long?,
        val count: Int?,
        val operationId: Long?,
        val stage: DiagnosticStage?,
        val result: DiagnosticResult?,
        val metrics: Map<DiagnosticMetric, Long>,
    ) {
        fun event() = DiagnosticEvent.create(
            kind, component, timestamp, error = exception?.get(), classification = decision?.classification,
            rules = decision?.reasons?.toList().orEmpty(), archived = archived, durationMs = durationMs,
            count = count, operationId = operationId, stage = stage, result = result, metrics = metrics, failure = failure,
        )
    }

    private val dropped = AtomicInteger()
    private val regular = Channel<QueuedEvent>(256, BufferOverflow.DROP_OLDEST) { dropped.incrementAndGet() }
    private val critical = Channel<QueuedEvent>(64, BufferOverflow.DROP_OLDEST) { dropped.incrementAndGet() }
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val urgent = Channel<Unit>(Channel.CONFLATED)
    private val operationIds by lazy { AtomicLong(Random.nextLong(1L shl 44, 1L shl 60)) }
    @Volatile private var generation = 0L
    private val crashing = AtomicBoolean()
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()

    init {
        scope.launch {
            runCatching {
                val enabledSince = prefs.getLong(ENABLED_SINCE, -1L).takeIf { it >= 0L }
                    ?: System.currentTimeMillis().also { prefs.edit().putLong(ENABLED_SINCE, it).apply() }
                _enabled.value = enabledSince > 0L
                maintain()
                if (_enabled.value) {
                    recoverExits(enabledSince)
                    log(DiagnosticKind.LIFECYCLE, DiagnosticComponent.APP, stage = DiagnosticStage.CREATE)
                }
            }
            _revision.update { it + 1 }
            writeQueuedEvents()
        }
        scope.launch {
            while (true) {
                delay(TimeUnit.HOURS.toMillis(1))
                runCatching { maintain() }
                _revision.update { it + 1 }
            }
        }
        installCrashHandler()
    }

    suspend fun setEnabled(enabled: Boolean) = withContext(worker) {
        if (_enabled.value == enabled) return@withContext
        generation++
        dropped.set(0)
        check(prefs.edit().putLong(ENABLED_SINCE, if (enabled) System.currentTimeMillis() else 0L).commit())
        _enabled.value = enabled
    }

    private fun log(
        kind: DiagnosticKind,
        component: DiagnosticComponent,
        error: Throwable? = null,
        decision: ClassificationDecision? = null,
        archived: Boolean? = null,
        durationMs: Long? = null,
        count: Int? = null,
        operationId: Long = 0,
        stage: DiagnosticStage? = null,
        result: DiagnosticResult? = null,
        metrics: Map<DiagnosticMetric, Long> = emptyMap(),
    ) {
        val epoch = generation
        if (!_enabled.value || error is CancellationException) return
        val actualKind = when (error) {
            is SecurityException -> DiagnosticKind.PERMISSION_DENIED
            is android.database.sqlite.SQLiteException -> DiagnosticKind.DATABASE_FAILED
            else -> kind
        }
        val priority = actualKind.severity >= DiagnosticSeverity.ERROR || result == DiagnosticResult.FAILED
        val queued = QueuedEvent(
            epoch, System.currentTimeMillis(), actualKind, component, error?.let { DiagnosticError.of(it) },
            error?.takeIf { priority }?.let { WeakReference(it) }, decision, archived, durationMs, count,
            operationId.takeIf { it != 0L }, stage, result, metrics,
        )
        if (priority) {
            critical.trySend(queued)
            urgent.trySend(Unit)
        } else regular.trySend(queued)
        wake.trySend(Unit)
    }

    private suspend fun writeQueuedEvents() {
        val admission = DiagnosticAdmission()
        var epoch = generation
        for (ignored in wake) {
            val first = critical.tryReceive().getOrNull()
            if (first == null && _enabled.value) withTimeoutOrNull(120) { urgent.receive() }
            if (epoch != generation) {
                epoch = generation
                admission.reset()
            }
            val batch = buildList {
                first?.let { add(it) }
                while (size < 64) {
                    val next = critical.tryReceive().getOrNull() ?: regular.tryReceive().getOrNull() ?: break
                    add(next)
                }
            }
            if (batch.size == 64) wake.trySend(Unit)
            if (!_enabled.value) continue
            val now = SystemClock.elapsedRealtime()
            val events = buildList {
                for (queued in batch) {
                    if (queued.generation != epoch) continue
                    if (admission.accept(queued.kind, queued.component, queued.stage, queued.result, queued.failure, queued.operationId, now)) {
                        add(queued.event())
                    }
                }
                val overflow = dropped.getAndSet(0).toLong().coerceAtLeast(0)
                val suppressed = admission.takeSuppressed()
                if (overflow > 0 || suppressed > 0) add(DiagnosticEvent.create(
                    DiagnosticKind.LOG_AGGREGATE, DiagnosticComponent.APP, stage = DiagnosticStage.BUFFER,
                    metrics = mapOf(DiagnosticMetric.DROPPED to overflow, DiagnosticMetric.SUPPRESSED to suppressed),
                ))
            }
            if (events.isNotEmpty()) {
                runCatching { files.append(events) }
                _revision.update { it + 1 }
            }
        }
    }

    suspend fun page(filter: DiagnosticFilter, index: Int, pageSize: Int): DiagnosticPage = withContext(worker) {
        val now = System.currentTimeMillis()
        val page = files.read { events ->
            events.filter { filter.matches(it, now) }.drop(index * pageSize).take(pageSize + 1).toList()
        }
        DiagnosticPage(page.take(pageSize), page.size > pageSize)
    }

    suspend fun clear() = withContext(worker) {
        generation++
        dropped.set(0)
        val now = System.currentTimeMillis()
        check(prefs.edit().putLong("last_exit", now).commit())
        files.clear()
        pendingCrash.delete()
        clearSharedReports()
        _revision.update { it + 1 }
    }

    suspend fun export(uri: Uri, format: DiagnosticFormat, filter: DiagnosticFilter) = withContext(worker) {
        require(uri.scheme == "content")
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { writeExport(it, format, filter) }
    }

    suspend fun shareLogs(format: DiagnosticFormat, filter: DiagnosticFilter): Intent = withContext(worker) {
        shareFile("diagnostics", format) { writeExport(it, format, filter) }
    }

    suspend fun shareClassification(report: ClassificationFeedback): Intent = withContext(worker) {
        shareFile("classification-report", DiagnosticFormat.JSON) {
            it.write(report.toJson().toString(2).toByteArray(Charsets.UTF_8))
        }
    }

    private fun writeExport(output: OutputStream, format: DiagnosticFormat, filter: DiagnosticFilter) {
        val now = System.currentTimeMillis()
        val writer = output.bufferedWriter(Charsets.UTF_8)
        val json = format == DiagnosticFormat.JSON
        val utc = if (json) null else SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        if (json) writer.appendLine("[")
        var first = true
        files.read { events ->
            events.filter { filter.matches(it, now) }.forEach { event ->
                if (json) {
                    if (!first) writer.appendLine(",")
                    writer.append(event.json().toString())
                } else {
                    val fields = event.json().apply { remove("timestamp"); remove("severity"); remove("event"); remove("component") }
                    writer.appendLine("${checkNotNull(utc).format(Date(event.timestamp))} ${event.severity.name} ${event.component.name}/${event.kind.name}")
                    fields.keys().forEach { key -> writer.appendLine("  $key: ${fields.get(key)}") }
                    writer.appendLine()
                }
                first = false
            }
        }
        if (json) writer.appendLine().appendLine("]")
        writer.flush()
    }

    private fun shareFile(label: String, format: DiagnosticFormat, write: (OutputStream) -> Unit): Intent {
        check(shareDir.isDirectory || shareDir.mkdirs())
        pruneShares()
        val file = File.createTempFile("$label-", ".${format.extension}", shareDir)
        try {
            file.outputStream().use(write)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.diagnostics", file)
            return Intent(Intent.ACTION_SEND).apply {
                type = format.mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(label, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    private fun maintain() {
        val now = System.currentTimeMillis()
        files.prune(now)
        if (pendingCrash.baseFile.lastModified() in 1L until (now - DIAGNOSTIC_RETENTION)) pendingCrash.delete()
        pruneShares()
    }

    private fun pruneShares() {
        val cutoff = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24)
        val recent = shareDir.listFiles().orEmpty().sortedByDescending(File::lastModified)
        recent.forEachIndexed { index, file -> if (index >= 3 || file.lastModified() < cutoff) deleteSharedFile(file) }
    }

    private fun clearSharedReports() {
        shareDir.listFiles().orEmpty().forEach(::deleteSharedFile)
    }

    private fun deleteSharedFile(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.diagnostics", file)
            context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        file.delete()
    }

    private fun recoverExits(enabledSince: Long) {
        val since = maxOf(
            enabledSince, prefs.getLong("last_exit", 0), System.currentTimeMillis() - DIAGNOSTIC_RETENTION,
        )
        val marker = runCatching { DiagnosticEvent.decode(pendingCrash.readFully().toString(Charsets.UTF_8)) }
            .getOrNull()?.takeIf { it.timestamp >= since }
        if (Build.VERSION.SDK_INT >= 30) {
            recoverSystemExits(since, marker)
        } else if (marker != null) files.append(listOf(marker))
        pendingCrash.delete()
    }

    @RequiresApi(30)
    private fun recoverSystemExits(since: Long, marker: DiagnosticEvent?) {
        val exits = runCatching {
            context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(context.packageName, 0, 32)
                .orEmpty().filter { it.timestamp > since }
        }.getOrDefault(emptyList())
        val matched = marker?.let { local ->
            exits.filter { it.reason == ApplicationExitInfo.REASON_CRASH && abs(it.timestamp - local.timestamp) <= 5_000 }
                .minByOrNull { abs(it.timestamp - local.timestamp) }
        }
        val events = buildList {
            marker?.let { add(it) }
            for (exit in exits) {
                if (exit === matched) continue
                val result = when (exit.reason) {
                    ApplicationExitInfo.REASON_ANR -> DiagnosticResult.ANR
                    ApplicationExitInfo.REASON_CRASH -> DiagnosticResult.JAVA_CRASH
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> DiagnosticResult.NATIVE_CRASH
                    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> DiagnosticResult.INITIALIZATION_FAILURE
                    else -> continue
                }
                val kind = if (result == DiagnosticResult.ANR) DiagnosticKind.ANR else DiagnosticKind.CRASH
                add(DiagnosticEvent.create(kind, DiagnosticComponent.APP, exit.timestamp, stage = DiagnosticStage.EXIT, result = result))
            }
        }
        files.append(events)
        if (exits.isNotEmpty()) prefs.edit().putLong("last_exit", exits.maxOf { it.timestamp }).apply()
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (_enabled.value && crashing.compareAndSet(false, true)) {
                    val writer = Thread {
                        runCatching {
                            val bytes = DiagnosticEvent.create(
                                DiagnosticKind.CRASH, DiagnosticComponent.APP, error = error,
                                stage = DiagnosticStage.EXIT, result = DiagnosticResult.JAVA_CRASH,
                            )
                                .json().toString().toByteArray(Charsets.UTF_8)
                            val stream = pendingCrash.startWrite()
                            try {
                                stream.write(bytes)
                                pendingCrash.finishWrite(stream)
                            } catch (_: Exception) {
                                pendingCrash.failWrite(stream)
                            }
                        }
                    }
                    writer.start()
                    writer.join(100)
                }
            } catch (_: Throwable) {
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
    }

    companion object {
        @Volatile private var instance: Diagnostics? = null

        fun get(context: Context): Diagnostics =
            instance ?: synchronized(this) {
                instance ?: Diagnostics(context.applicationContext).also { instance = it }
            }

        fun record(
            kind: DiagnosticKind,
            component: DiagnosticComponent,
            error: Throwable? = null,
            decision: ClassificationDecision? = null,
            archived: Boolean? = null,
            durationMs: Long? = null,
            count: Int? = null,
            operationId: Long = 0,
            stage: DiagnosticStage? = null,
            result: DiagnosticResult? = null,
            metrics: Map<DiagnosticMetric, Long> = emptyMap(),
        ) {
            instance?.let { store ->
                perfOperation("diagnostics.log_enqueue") {
                    store.log(kind, component, error, decision, archived, durationMs, count, operationId, stage, result, metrics)
                }
            }
        }

        fun isEnabled(): Boolean = instance?._enabled?.value == true

        fun recordingSession(): Long = instance?.takeIf { it._enabled.value }?.generation ?: -1L

        fun operationId(): Long = instance?.takeIf { it._enabled.value }?.operationIds?.incrementAndGet() ?: 0L

        inline fun <T> measure(
            kind: DiagnosticKind,
            component: DiagnosticComponent,
            stage: DiagnosticStage,
            operationId: Long = 0,
            outcome: (T) -> DiagnosticResult = { DiagnosticResult.OK },
            block: () -> T,
        ): T {
            if (!isEnabled()) return block()
            val id = if (operationId == 0L) Diagnostics.operationId() else operationId
            val start = SystemClock.elapsedRealtime()
            return try {
                block().also {
                    record(kind, component, durationMs = SystemClock.elapsedRealtime() - start,
                        operationId = id, stage = stage, result = outcome(it))
                }
            } catch (error: Exception) {
                if (error !is CancellationException) {
                    record(kind, component, error, durationMs = SystemClock.elapsedRealtime() - start,
                        operationId = id, stage = stage, result = DiagnosticResult.FAILED)
                }
                throw error
            }
        }
    }
}

class PersianSmsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Diagnostics.get(this)
    }
}

class DiagnosticFileProvider : FileProvider()
