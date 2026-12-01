package org.persiansms.app.sms

import android.os.SystemClock
import androidx.paging.PagingData
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.persiansms.app.data.PersianSearch
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.data.sms.SmsArchiveOverride
import org.persiansms.app.data.sms.SmsClassification
import org.persiansms.app.data.sms.SmsFeedback
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.sms.SmsReview
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.data.sms.SeekPagingSource
import org.persiansms.app.data.sms.seekPages

internal data class ReviewFilter(
    val category: Classification? = null,
    val confidence: ClassificationConfidence? = null,
    val query: String = "",
)

internal data class ReviewCursor(val priority: Int, val id: Long) {
    constructor(row: SmsReview) : this(row.priority, row.smsId)
}

internal data class ReviewMessage(val review: SmsReview, val message: SmsMessageRow)
internal data class FeedbackCorrection(val category: Classification?, val spam: Boolean?)

internal class ClassificationRepository(
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val contacts: SmsContacts,
    private val classificationLock: Mutex,
    private val scope: CoroutineScope,
    private val providerChanges: Flow<Unit>,
) {
    private val dao = database.classifications()
    private val maintenance = Dispatchers.IO.limitedParallelism(1)
    private val commands = Mutex()
    private var scanner: Job? = null
    private val scanFailure = MutableStateFlow<ScanStatus?>(null)

    fun observeScan() = combine(dao.observeScan(), scanFailure) { scan, failure ->
        val current = scan?.takeIf { it.version == VERSION }
        if (current != null && failure != null && current.status == ScanStatus.RUNNING) {
            current.copy(status = failure)
        } else {
            current
        }
    }
    fun evaluationChanges() = database.invalidationTracker.createFlow("sms_classification", "sms_feedback")
    suspend fun evaluation() = dao.evaluation(VERSION)
    fun inboxChanges() = providerChanges
    suspend fun incomingCount(): Int = withContext(Dispatchers.IO) { provider.incomingCount() }

    suspend fun reconcileMissingMessages() = withContext(maintenance) {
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
            yield()
        } while (ids.size == RECONCILE_BATCH)
    }

    suspend fun start(recoverOnly: Boolean = false): Unit = withContext(Dispatchers.IO) {
        commands.withLock {
            if (scanner?.isActive == true || !access.snapshot().read) return@withLock
            val previous = dao.scan()
            if (recoverOnly && (previous == null || previous.version != VERSION || previous.status != ScanStatus.RUNNING)) {
                return@withLock
            }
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
            scanner = scope.launch(maintenance) { runScan(scan) }
        }
    }

    suspend fun stop(status: ScanStatus): Unit = withContext(Dispatchers.IO + NonCancellable) {
        commands.withLock {
            scanner?.cancelAndJoin()
            scanner = null
            dao.scan()?.takeIf { it.version == VERSION && it.status in resumable }?.let { dao.saveScan(it.copy(status = status)) }
            scanFailure.value = null
        }
    }

    private suspend fun runScan(initial: SmsScan) {
        var scan = initial
        try {
            var started = SystemClock.elapsedRealtime()
            provider.scanIncomingIds(scan.lastId, scan.upperId, SCAN_BATCH) { ids ->
                access.requireSmsRead()
                val cached = if (ids.isEmpty()) emptySet() else dao.classifiedIds(ids, VERSION).toHashSet()
                val messages = provider.incomingMessages(ids.filterNot(cached::contains))
                val predictions = withContext(Dispatchers.Default) {
                    messages.values.mapNotNull { message ->
                        currentCoroutineContext().ensureActive()
                        OfflineMessageClassifier.classifyOrNull(message.body, message.address)
                            ?.let { SmsClassification(message.id, it) }
                    }
                }
                val present = ids.filter { it in cached || it in messages }
                val finished = ids.size < SCAN_BATCH || ids.lastOrNull() == scan.upperId
                val checkpoint = scan.copy(
                    lastId = if (finished) scan.upperId else ids.last(),
                    status = if (finished) ScanStatus.COMPLETE else ScanStatus.RUNNING,
                    processed = scan.processed + cached.size + predictions.size,
                    elapsedMillis = scan.elapsedMillis + SystemClock.elapsedRealtime() - started,
                )
                classificationLock.withLock {
                    access.requireSmsRead()
                    database.withTransaction {
                        dao.saveBatch(checkpoint, scan.lastId, present, predictions)
                        archivePromotions(present)
                    }
                    scan = checkpoint
                }
                started = SystemClock.elapsedRealtime()
                yield()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: SecurityException) {
            recordStoppedScan(scan, ScanStatus.PAUSED)
        } catch (_: Exception) {
            recordStoppedScan(scan, ScanStatus.FAILED)
        }
    }

    suspend fun restoreTransactionNotices(): Int = withContext(maintenance) {
        val metadata = database.metadata()
        val before = System.currentTimeMillis()
        var after = 0L
        var restored = 0
        do {
            access.requireSmsRead()
            val ids = metadata.archiveIdsForReview(after, before, SCAN_BATCH)
            if (ids.isEmpty()) break
            val messages = provider.incomingMessages(ids)
            val matches = withContext(Dispatchers.Default) {
                messages.values.mapNotNull { message ->
                    currentCoroutineContext().ensureActive()
                    message.id.takeIf {
                        message.body.length <= ClassificationText.MAX_LENGTH &&
                            EssentialDetector.transactionNotice(ClassificationText(message.body)) != null
                    }
                }
            }
            if (matches.isNotEmpty()) {
                restored += classificationLock.withLock {
                    access.requireSmsRead()
                    database.withTransaction {
                        val eligible = metadata.archiveIdsForRestore(matches, before)
                        if (eligible.isNotEmpty()) metadata.restore(eligible)
                        eligible.size
                    }
                }
            }
            after = ids.last()
            yield()
        } while (ids.size == SCAN_BATCH)
        restored
    }

    private suspend fun archivePromotions(ids: List<Long>) {
        if (ids.isEmpty()) return
        val candidates = dao.automaticArchiveCandidates(ids, VERSION)
        val archive = contactCheckedArchive(candidates)
        if (archive.isNotEmpty()) dao.archiveAll(archive)
    }

    suspend fun restoreSavedContacts() {
        val saved = contacts.savedNumbers()?.takeIf { it.isNotEmpty() } ?: return
        val metadata = database.metadata()
        var after = 0L
        while (access.snapshot().let { it.read && it.contacts }) {
            currentCoroutineContext().ensureActive()
            val ids = classificationLock.withLock {
                val batch = metadata.archiveIdsForReview(after, Long.MAX_VALUE, SCAN_BATCH)
                if (batch.isNotEmpty()) {
                    val matches = provider.messagesByIds(batch).values
                        .filter { saved.containsContact(it.address) }
                        .map(SmsMessageRow::id)
                    if (matches.isNotEmpty()) dao.unarchive(matches)
                }
                batch
            }
            if (ids.size < SCAN_BATCH) break
            after = ids.last()
            yield()
        }
    }

    private suspend fun contactCheckedArchive(ids: List<Long>): List<ArchivedMessage> {
        if (ids.isEmpty()) return emptyList()
        val saved = contacts.savedNumbers() ?: return emptyList()
        val now = System.currentTimeMillis()
        return provider.incomingMessages(ids).values.mapNotNull { message ->
            ArchivedMessage(message.id, now, message.date).takeUnless { saved.containsContact(message.address) }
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

    @OptIn(FlowPreview::class)
    fun review(filter: ReviewFilter): Flow<PagingData<ReviewMessage>> {
        val changes = merge(
            providerChanges.drop(1),
            database.invalidationTracker.createFlow(
                "sms_classification", "sms_feedback", "archive", emitInitialState = false,
            ).map { Unit },
        ).debounce(350)
        return seekPages(changes) {
            val search = PersianSearch(filter.query)
            SeekPagingSource(keyOf = { message: ReviewMessage -> ReviewCursor(message.review) }) { boundary, newer, inclusive, limit ->
                withContext(Dispatchers.IO) { reviewWindow(filter, search, boundary, newer, inclusive, limit) }
            }
        }
    }

    private suspend fun reviewWindow(
        filter: ReviewFilter,
        search: PersianSearch,
        boundary: ReviewCursor?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
    ): List<ReviewMessage> {
        val direction = if (newer) 1 else -1
        val endId = if (newer) 0L else Long.MAX_VALUE
        var cursor = boundary ?: ReviewCursor(TOP_PRIORITY, endId)
        var include = inclusive
        val result = ArrayList<ReviewMessage>(limit)
        while (cursor.priority in 0..TOP_PRIORITY) {
            currentCoroutineContext().ensureActive()
            val rows = if (newer) {
                dao.newerReviewPage(VERSION, filter.category, filter.confidence, cursor.priority, cursor.id, REVIEW_BATCH)
            } else {
                dao.reviewPage(VERSION, filter.category, filter.confidence, cursor.priority, cursor.id, include, REVIEW_BATCH)
            }
            val messages = provider.incomingMessages(rows.map(SmsReview::smsId))
            val matching = if (search.isEmpty) messages.keys else withContext(Dispatchers.Default) {
                messages.values.mapNotNullTo(HashSet()) { message ->
                    ensureActive()
                    message.id.takeIf { search.matches(message.body) || search.matches(message.address) }
                }
            }
            for (row in rows) {
                if (row.smsId in matching) {
                    result += ReviewMessage(row, messages.getValue(row.smsId))
                    if (result.size == limit) return result
                }
            }
            cursor = if (rows.size < REVIEW_BATCH) ReviewCursor(cursor.priority + direction, endId) else ReviewCursor(rows.last())
            include = false
        }
        return result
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
        access.requireSmsRead()
        classificationLock.withLock {
            database.withTransaction {
                ids.chunked(REVIEW_BATCH).sumOf { chunk ->
                    val rows = dao.reviewRows(chunk, VERSION).filter {
                        it.canArchive && database.metadata().canAutoArchive(it.smsId)
                    }
                    val archive = contactCheckedArchive(rows.map(SmsReview::smsId))
                    if (archive.isEmpty()) 0 else dao.archiveAll(archive).count { it != -1L }
                }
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
        const val TOP_PRIORITY = 3
        val resumable = setOf(ScanStatus.RUNNING, ScanStatus.PAUSED, ScanStatus.FAILED)
    }
}
