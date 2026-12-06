package org.persiansms.app.diagnostics

import android.os.SystemClock

internal class ScanDiagnostics private constructor(private val operation: Long, private val session: Long) {
    private var since = SystemClock.elapsedRealtime()
    private var rows = 0L
    private var lookups = 0L
    private var hits = 0L
    private var workers = 0L
    private var databaseMs = 0L
    private var throttledPages = 0L
    private val routing = mutableMapOf<DiagnosticMetric, Long>()

    fun route(metric: DiagnosticMetric, count: Int) {
        if (count > 0) routing[metric] = (routing[metric] ?: 0L) + count
    }

    fun checkpoint(processed: Int, cacheHits: Int, workerCount: Int, commitMs: Long, throttled: Boolean) {
        rows += processed
        lookups += processed
        hits += cacheHits
        workers = maxOf(workers, workerCount.toLong())
        databaseMs += commitMs
        if (throttled) throttledPages++
    }

    fun publish(processed: Int, result: DiagnosticResult? = null, error: Throwable? = null) {
        if (Diagnostics.recordingSession() != session) return
        val now = SystemClock.elapsedRealtime()
        val duration = now - since
        if (result == null && (duration < 2_000 || rows == 0L)) return
        val runtime = Runtime.getRuntime()
        Diagnostics.record(
            DiagnosticKind.HISTORY_PROGRESS, DiagnosticComponent.HISTORY, error,
            operationId = operation, stage = DiagnosticStage.SCAN, result = result, count = processed,
            durationMs = duration,
            metrics = mapOf(
                DiagnosticMetric.ROWS_PER_SECOND to rows * 1_000 / duration.coerceAtLeast(1),
                DiagnosticMetric.WORKERS to workers,
                DiagnosticMetric.CACHE_HITS to hits,
                DiagnosticMetric.CACHE_LOOKUPS to lookups,
                DiagnosticMetric.DATABASE_MS to databaseMs,
                DiagnosticMetric.HEAP_MIB to ((runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0) shr 20),
                DiagnosticMetric.THROTTLED_PAGES to throttledPages,
            ) + routing,
        )
        since = now
        rows = 0
        lookups = 0
        hits = 0
        workers = 0
        databaseMs = 0
        throttledPages = 0
        routing.clear()
    }

    companion object {
        fun forSession(previous: ScanDiagnostics?, processed: Int): ScanDiagnostics? {
            val session = Diagnostics.recordingSession()
            if (session < 0L) return null
            if (previous?.session == session) return previous
            val operation = Diagnostics.operationId()
            return if (operation == 0L) null else ScanDiagnostics(operation, session).also {
                it.publish(processed, DiagnosticResult.STARTED)
            }
        }
    }
}
