package org.persiansms.app.sms

import android.os.SystemClock
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.persiansms.app.data.PersianSearch
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.data.sms.SmsArchiveOverride
import org.persiansms.app.data.sms.SmsClassification
import org.persiansms.app.data.sms.SmsFeedback
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.sms.SmsReview
import org.persiansms.app.data.sms.SmsScan

internal data class ReviewFilter(
    val category: Classification? = null,
    val confidence: ClassificationConfidence? = null,
    val query: String = "",
)

internal data class ReviewCursor(val priority: Int, val id: Long) {
    constructor(row: SmsReview) : this(row.priority, row.smsId)
}

internal data class ReviewMessage(val review: SmsReview, val message: SmsMessageRow)
internal data class ReviewPage(val rows: List<ReviewMessage>, val next: ReviewCursor? = null)
internal data class FeedbackCorrection(val category: Classification?, val spam: Boolean?)

internal class ClassificationRepository(
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val classificationLock: Mutex,
    private val scope: CoroutineScope,
) {
    private val dao = database.classifications()
    private val commands = Mutex()
    private var scanner: Job? = null
    private val scanFailure = MutableStateFlow<ScanStatus?>(null)

    fun observeScan() = combine(dao.observeScan(), scanFailure) { scan, failure ->
        if (scan != null && failure != null && scan.status == ScanStatus.RUNNING) scan.copy(status = failure) else scan
    }
    fun evaluationChanges() = database.invalidationTracker.createFlow("sms_classification", "sms_feedback")
    suspend fun evaluation() = dao.evaluation(VERSION)
    fun inboxChanges() = provider.changes()
    suspend fun incomingCount(): Int = withContext(Dispatchers.IO) { provider.incomingCount() }

    suspend fun reconcileMissingMessages() = withContext(Dispatchers.IO) {
        var after = 0L
        do {
            currentCoroutineContext().ensureActive()
            val ids = classificationLock.withLock {
                val ids = dao.predictionIds(after, RECONCILE_BATCH)
                val present = provider.presentIncomingIds(ids).toHashSet()
                val missing = ids.filterNot(present::contains)
                if (missing.isNotEmpty()) dao.removePredictions(missing)
                ids
            }
            after = ids.lastOrNull() ?: break
        } while (ids.size == RECONCILE_BATCH)
    }

    suspend fun start(recoverOnly: Boolean = false): Unit = withContext(Dispatchers.IO) {
        commands.withLock {
            if (scanner?.isActive == true || !access.snapshot().read) return@withLock
            val previous = dao.scan()
            if (recoverOnly && previous?.status != ScanStatus.RUNNING) return@withLock
            val scan = if (previous != null && previous.version == VERSION && previous.status in resumable) {
                previous.copy(status = ScanStatus.RUNNING)
            } else {
                val upper = classificationLock.withLock {
                    maxOf(provider.latestIncomingId(), dao.latestPredictionId() ?: 0)
                }
                SmsScan(version = VERSION, upperId = upper)
            }
            dao.saveScan(scan)
            scanFailure.value = null
            scanner = scope.launch { runScan(scan) }
        }
    }

    suspend fun stop(status: ScanStatus): Unit = withContext(Dispatchers.IO + NonCancellable) {
        commands.withLock {
            scanner?.cancelAndJoin()
            scanner = null
            dao.scan()?.takeIf { it.status in resumable }?.let { dao.saveScan(it.copy(status = status)) }
            scanFailure.value = null
        }
    }

    private suspend fun runScan(initial: SmsScan) {
        var scan = initial
        try {
            var started = SystemClock.elapsedRealtime()
            provider.scanIncomingIds(scan.lastId, scan.upperId, SCAN_BATCH) { ids ->
                access.requireSmsRead()
                scan = classificationLock.withLock {
                    val cached = if (ids.isEmpty()) emptySet() else dao.classifiedIds(ids, VERSION).toHashSet()
                    val messages = provider.incomingMessages(ids.filterNot(cached::contains))
                    val predictions = withContext(Dispatchers.Default) {
                        messages.values.map { message ->
                            currentCoroutineContext().ensureActive()
                            SmsClassification(message.id, OfflineMessageClassifier.classify(message.body))
                        }
                    }
                    val finished = ids.size < SCAN_BATCH || ids.lastOrNull() == scan.upperId
                    val checkpoint = scan.copy(
                        lastId = if (finished) scan.upperId else ids.last(),
                        status = if (finished) ScanStatus.COMPLETE else ScanStatus.RUNNING,
                        processed = scan.processed + predictions.size,
                        elapsedMillis = scan.elapsedMillis + SystemClock.elapsedRealtime() - started,
                    )
                    dao.saveBatch(checkpoint, scan.lastId, ids.filter { it in cached || it in messages }, predictions)
                    checkpoint
                }
                started = SystemClock.elapsedRealtime()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: SecurityException) {
            recordStoppedScan(scan, ScanStatus.PAUSED)
        } catch (_: Exception) {
            recordStoppedScan(scan, ScanStatus.FAILED)
        }
    }

    private suspend fun recordStoppedScan(scan: SmsScan, status: ScanStatus) {
        try {
            dao.saveScan(scan.copy(status = status))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            scanFailure.value = status
        }
    }

    suspend fun review(filter: ReviewFilter, cursor: ReviewCursor?): ReviewPage = withContext(Dispatchers.IO) {
        val search = PersianSearch(filter.query)
        var before = cursor ?: ReviewCursor(TOP_PRIORITY, Long.MAX_VALUE)
        val result = mutableListOf<ReviewMessage>()
        while (before.priority >= 0) {
            currentCoroutineContext().ensureActive()
            val rows = dao.reviewPage(VERSION, filter.category, filter.confidence, before.priority, before.id, REVIEW_BATCH)
            val messages = provider.incomingMessages(rows.map { it.smsId })
            for (row in rows) {
                currentCoroutineContext().ensureActive()
                val sms = messages[row.smsId] ?: continue
                if (search.matches(sms.body) || search.matches(sms.address)) {
                    if (result.size == PAGE_SIZE) {
                        return@withContext ReviewPage(result, ReviewCursor(result.last().review))
                    }
                    result += ReviewMessage(row, sms)
                }
            }
            before = if (rows.size < REVIEW_BATCH) ReviewCursor(before.priority - 1, Long.MAX_VALUE) else ReviewCursor(rows.last())
        }
        ReviewPage(result)
    }

    suspend fun correct(ids: Set<Long>, correction: FeedbackCorrection): Int = withContext(Dispatchers.IO) {
        val present = presentIds(ids)
        val now = System.currentTimeMillis()
        database.withTransaction {
            present.chunked(REVIEW_BATCH).sumOf { chunk ->
                val rows = dao.reviewRows(chunk, VERSION)
                val feedback = rows.map {
                    val category = correction.category ?: it.correctedCategory?.takeUnless { previous -> previous == Classification.PROMOTION }
                    SmsFeedback(it.smsId, category, correction.spam, now, it.prediction, it.version)
                }
                if (feedback.isNotEmpty()) dao.saveFeedback(feedback)
                if (correction.spam == false && feedback.isNotEmpty()) {
                    dao.rememberRestored(feedback.map { SmsArchiveOverride(it.smsId) })
                    dao.unarchive(feedback.map { it.smsId })
                }
                feedback.size
            }
        }
    }

    suspend fun archiveConfirmed(ids: Set<Long>): Int = withContext(Dispatchers.IO) {
        val present = presentIds(ids)
        val now = System.currentTimeMillis()
        database.withTransaction {
            present.chunked(REVIEW_BATCH).sumOf { chunk ->
                val rows = dao.reviewRows(chunk, VERSION).filter(SmsReview::canArchive)
                if (rows.isEmpty()) 0 else dao.archiveAll(rows.map { ArchivedMessage(it.smsId, now) }).count { it != -1L }
            }
        }
    }

    private fun presentIds(ids: Set<Long>): List<Long> {
        access.requireSmsRead()
        return ids.chunked(REVIEW_BATCH).flatMap { provider.presentIncomingIds(it) }
    }

    private fun SmsAccessManager.requireSmsRead() {
        if (!snapshot().read) throw SecurityException()
    }

    private companion object {
        const val VERSION = OfflineMessageClassifier.VERSION
        const val SCAN_BATCH = 128
        const val RECONCILE_BATCH = 500
        const val REVIEW_BATCH = 80
        const val PAGE_SIZE = 30
        const val TOP_PRIORITY = 3
        val resumable = setOf(ScanStatus.RUNNING, ScanStatus.PAUSED, ScanStatus.FAILED)
    }
}
