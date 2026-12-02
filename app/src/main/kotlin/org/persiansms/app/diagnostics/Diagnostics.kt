package org.persiansms.app.diagnostics

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import org.persiansms.app.sms.classification.ClassificationDecision
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal enum class DiagnosticFormat(val extension: String, val mime: String) {
    JSON("json", "application/json"), TXT("txt", "text/plain"),
}

internal enum class DiagnosticPeriod(val days: Int) { WEEK(7), THREE_DAYS(3), DAY(1) }

internal data class DiagnosticFilter(
    val query: String = "",
    val severity: DiagnosticSeverity? = null,
    val category: DiagnosticCategory? = null,
    val period: DiagnosticPeriod = DiagnosticPeriod.WEEK,
) {
    fun matches(event: DiagnosticEvent, now: Long): Boolean =
        event.timestamp >= now - TimeUnit.DAYS.toMillis(period.days.toLong()) &&
            (severity == null || event.kind.severity == severity) &&
            (category == null || event.kind.category == category) &&
            (query.isBlank() || event.searchText().contains(query.trim(), ignoreCase = true))
}

internal data class DiagnosticPage(val events: List<DiagnosticEvent>, val hasNextPage: Boolean)

private const val ENABLED_SINCE = "enabled_since"

internal class Diagnostics private constructor(private val context: Context) {
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val prefs by lazy { context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE) }
    private val files by lazy { DiagnosticFiles(File(context.noBackupFilesDir, "diagnostics")) }
    private val shareDir by lazy { File(context.cacheDir, "diagnostic-reports") }
    private val pendingCrash by lazy { AtomicFile(File(context.noBackupFilesDir, "diagnostic-crash")) }
    private data class QueuedEvent(val generation: Long, val event: DiagnosticEvent)
    private val queue = Channel<QueuedEvent>(256, BufferOverflow.DROP_OLDEST)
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
                    ?: System.currentTimeMillis().also { check(prefs.edit().putLong(ENABLED_SINCE, it).commit()) }
                _enabled.value = enabledSince > 0L
                maintain()
                if (_enabled.value) recoverExits(enabledSince)
            }
            _revision.update { it + 1 }
            for (first in queue) {
                val batch = buildList {
                    add(first)
                    repeat(63) { add(queue.tryReceive().getOrNull() ?: return@buildList) }
                }
                if (_enabled.value) {
                    val current = batch.filter { it.generation == generation }.map { it.event }
                    if (current.isNotEmpty()) {
                        runCatching { files.append(current) }
                        _revision.update { it + 1 }
                    }
                }
            }
        }
        scope.launch {
            while (true) {
                delay(TimeUnit.HOURS.toMillis(1))
                runCatching { maintain() }
                _revision.update { it + 1 }
            }
        }
        if (Build.VERSION.SDK_INT < 30) installCrashHandler()
    }

    suspend fun setEnabled(enabled: Boolean) = withContext(worker) {
        if (_enabled.value == enabled) return@withContext
        generation++
        check(prefs.edit().putLong(ENABLED_SINCE, if (enabled) System.currentTimeMillis() else 0L).commit())
        _enabled.value = enabled
    }

    fun log(
        kind: DiagnosticKind,
        component: DiagnosticComponent,
        error: Throwable? = null,
        decision: ClassificationDecision? = null,
        archived: Boolean? = null,
        durationMs: Long? = null,
        count: Int? = null,
    ) {
        val epoch = generation
        if (!_enabled.value || error is CancellationException) return
        val actualKind = when (error) {
            is SecurityException -> DiagnosticKind.PERMISSION_DENIED
            is android.database.sqlite.SQLiteException -> DiagnosticKind.DATABASE_FAILED
            else -> kind
        }
        queue.trySend(QueuedEvent(epoch, DiagnosticEvent.create(
            actualKind, component, error = error, classification = decision?.classification,
            rules = decision?.reasons?.toList().orEmpty(), archived = archived, durationMs = durationMs, count = count,
        )))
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
        if (json) writer.appendLine("[")
        var first = true
        files.read { events ->
            events.filter { filter.matches(it, now) }.forEach { event ->
                if (json) {
                    if (!first) writer.appendLine(",")
                    writer.append(event.json().toString())
                } else {
                    val fields = event.json()
                    writer.appendLine(fields.keys().asSequence().joinToString(" | ") { key -> "$key=${fields.get(key)}" })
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
        files.prune(System.currentTimeMillis())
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
        if (Build.VERSION.SDK_INT >= 30) {
            recoverSystemExits(enabledSince)
        } else {
            val event = runCatching { DiagnosticEvent.decode(pendingCrash.readFully().toString(Charsets.UTF_8)) }.getOrNull()
            if (event != null && event.timestamp > prefs.getLong("last_exit", 0L)) files.append(listOf(event))
            pendingCrash.delete()
        }
    }

    @RequiresApi(30)
    private fun recoverSystemExits(enabledSince: Long) {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return
        val since = maxOf(
            enabledSince, prefs.getLong("last_exit", 0),
            System.currentTimeMillis() - DIAGNOSTIC_RETENTION,
        )
        val exits = manager.getHistoricalProcessExitReasons(context.packageName, 0, 32).filter { it.timestamp > since }
        val events = exits.mapNotNull { exit ->
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_ANR -> DiagnosticKind.ANR
                ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> DiagnosticKind.CRASH
                else -> return@mapNotNull null
            }
            DiagnosticEvent.create(kind, DiagnosticComponent.APP, exit.timestamp)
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
                            val bytes = DiagnosticEvent.create(DiagnosticKind.CRASH, DiagnosticComponent.APP, error = error)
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
        ) {
            instance?.log(kind, component, error, decision, archived, durationMs, count)
        }

        fun isEnabled(): Boolean = instance?._enabled?.value == true
    }
}

class PersianSmsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Diagnostics.get(this)
    }
}

class DiagnosticFileProvider : FileProvider()
