package org.persiansms.app.sms

import android.os.SystemClock
import android.os.Trace
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.data.sms.SmsClassification
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticResult
import org.persiansms.app.diagnostics.ScanDiagnostics
import org.persiansms.app.diagnostics.Diagnostics
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.EssentialDetector
import org.persiansms.app.sms.classification.HistoryRuleChange
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.classifyOrNull
import java.util.concurrent.atomic.AtomicInteger

internal class ClassificationRepository(
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val contacts: SmsContacts,
    private val classificationLock: Mutex,
    private val scope: CoroutineScope,
    private val adaptiveSpam: AdaptiveSpamRepository,
    private val scanScheduler: HistoryScanScheduler = HistoryScanScheduler(),
) {
    private val dao = database.classifications()
    private val maintenance = Dispatchers.IO.limitedParallelism(1)
    private val classificationWorkers = Dispatchers.Default.limitedParallelism(4)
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
    }.distinctUntilChanged().conflate().transform { scan ->
        emit(scan)
        if (scan?.status == ScanStatus.RUNNING) delay(PROGRESS_INTERVAL_MILLIS)
    }

    suspend fun start(recoverOnly: Boolean = false): Unit = withContext(Dispatchers.IO) {
        commands.withLock {
            if (scanner?.isActive == true || !access.canReadSms()) return@withLock
            val previous = dao.scan()
            if (recoverOnly) {
                val interrupted = previous?.version == VERSION && previous.status == ScanStatus.RUNNING
                val upgrade = access.canReadContacts() && previous != null && previous.version < VERSION &&
                    (previous.status == ScanStatus.COMPLETE || previous.status == ScanStatus.RUNNING)
                if (!interrupted && !upgrade) return@withLock
            }
            val scan = if (previous != null && previous.version == VERSION && previous.status in resumable) {
                previous.copy(status = ScanStatus.RUNNING)
            } else {
                val upper = classificationLock.withLock {
                    maxOf(provider.latestIncomingId(), dao.latestPredictionId() ?: 0)
                }
                val ruleChange = previous?.takeIf { recoverOnly && it.status == ScanStatus.COMPLETE }
                    ?.let { HistoryRuleChange.from(it.version) }
                SmsScan(
                    version = VERSION,
                    upperId = upper,
                    lastCompletedAt = previous?.lastCompletedAt,
                    ruleUpdateFrom = ruleChange?.previousVersion,
                )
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
        var telemetry = ScanDiagnostics.forSession(null, initial.processed)
        val ruleChange = initial.ruleUpdateFrom?.let { HistoryRuleChange.from(it) }
        try {
            val started = SystemClock.elapsedRealtime()
            do {
                scanScheduler.yieldToIncoming()
                scanScheduler.refreshPowerPolicy()
                access.requireSmsRead()
                val limit = scanScheduler.pageSize
                val rows = traceSmsWork("PersianSMS.historyRead") {
                    provider.incomingScanPage(scan.lastId, scan.upperId, limit)
                }
                val page = ScanPage(scan.lastId, historyPageEnd(rows.lastOrNull()?.id, scan.upperId), limit, rows)
                val batch = prepare(page, adaptiveSpam.scanSalt(), ruleChange)
                telemetry = ScanDiagnostics.forSession(telemetry, scan.processed)
                scan = persistBatch(scan, batch, started, initial.elapsedMillis, telemetry, ruleChange)
                telemetry?.publish(scan.processed, DiagnosticResult.OK.takeIf { scan.status == ScanStatus.COMPLETE })
                if (scan.status == ScanStatus.RUNNING) yield()
            } while (scan.status == ScanStatus.RUNNING)
        } catch (error: CancellationException) {
            telemetry?.publish(scan.processed, DiagnosticResult.CANCELLED)
            throw error
        } catch (error: SecurityException) {
            telemetry?.publish(scan.processed, DiagnosticResult.PAUSED, error)
            recordStoppedScan(scan, ScanStatus.PAUSED)
        } catch (error: Exception) {
            telemetry?.publish(scan.processed, DiagnosticResult.FAILED, error)
            recordStoppedScan(scan, ScanStatus.FAILED)
        }
    }

    private data class ScanPage(val after: Long, val through: Long, val limit: Int, val rows: List<ScanSms>)

    private data class PreparedPage(
        val page: ScanPage,
        val salt: String?,
        val checkedIds: Set<Long>?,
        val results: List<AdaptiveSpamRepository.HistoryResult>,
        val cacheHits: Int,
        val workers: Int,
        val throttled: Boolean,
    ) {
        val predictions = results.map { SmsClassification(it.row.id, it.decision) }
        val needsContacts = results.any { it.decision.archive || it.pattern != null }
    }

    private suspend fun prepare(
        page: ScanPage,
        salt: String?,
        ruleChange: HistoryRuleChange?,
        previous: PreparedPage? = null,
    ): PreparedPage {
        val rows = if (ruleChange != null && page.rows.isNotEmpty()) {
            val known = dao.reusableHistoryPredictions(page.rows.map(ScanSms::id), ruleChange.previousVersion, VERSION)
                .associateBy { it.smsId }
            page.rows.filter { row ->
                val existing = known[row.id]
                existing == null || existing.archivedDate?.let { it != row.date } == true || ruleChange.mayAffect(row.body)
            }
        } else page.rows
        val indices = HashMap<String, Int>(rows.size)
        val bodies = ArrayList<String>(rows.size)
        for (row in rows) {
            indices.getOrPut(row.body) {
                bodies.add(row.body)
                bodies.lastIndex
            }
        }
        val computed = arrayOfNulls<OfflineMessageClassifier.HistoryDecision>(bodies.size)
        var reused = 0
        if (previous != null && previous.salt == salt) {
            previous.results.forEach { (row, decision, pattern) ->
                val index = indices[row.body]
                if (index != null && computed[index] == null) {
                    computed[index] = OfflineMessageClassifier.HistoryDecision(decision, pattern)
                    reused++
                }
            }
        }
        val next = AtomicInteger()
        val workers = minOf(scanScheduler.workerCount(), (bodies.size - reused + 7) / 8)
        val throttled = scanScheduler.throttled
        coroutineScope {
            repeat(workers) { worker ->
                launch(classificationWorkers) {
                    while (true) {
                        scanScheduler.yieldToIncoming()
                        Trace.beginSection("PersianSMS.classifyHistory")
                        try {
                            while (!scanScheduler.hasIncoming) {
                                ensureActive()
                                if (worker >= scanScheduler.workerCount()) return@launch
                                val index = next.getAndIncrement()
                                if (index >= bodies.size) return@launch
                                if (computed[index] == null) {
                                    computed[index] = OfflineMessageClassifier.classifyHistory(bodies[index], salt)
                                }
                            }
                        } finally {
                            Trace.endSection()
                        }
                    }
                }
            }
        }
        val results = rows.mapNotNull { row ->
            computed[indices.getValue(row.body)]?.let { AdaptiveSpamRepository.HistoryResult(row, it.decision, it.pattern) }
        }
        return PreparedPage(
            page, salt, ruleChange?.let { rows.mapTo(HashSet(rows.size), ScanSms::id) }, results,
            page.rows.size - bodies.size + reused, workers, throttled || scanScheduler.throttled,
        )
    }

    private suspend fun persistBatch(
        scan: SmsScan, initial: PreparedPage, started: Long, elapsed: Long, telemetry: ScanDiagnostics?,
        ruleChange: HistoryRuleChange?,
    ): SmsScan {
        var batch = initial
        var waitedForIncoming = false
        while (true) {
            if (telemetry != null && scanScheduler.hasIncoming) waitedForIncoming = true
            scanScheduler.yieldToIncoming()
            val page = batch.page
            val contactRevision = contacts.revision.value
            val saved = if (batch.needsContacts && access.canReadContacts()) contacts.savedNumbers() else null
            val updated = classificationLock.withLock {
                if (scanScheduler.hasIncoming) {
                    if (telemetry != null) waitedForIncoming = true
                    return@withLock null
                }
                if (saved != null && contactRevision != contacts.revision.value) return@withLock null
                access.requireSmsRead()
                val current = traceSmsWork("PersianSMS.historyValidate") {
                    provider.incomingScanPage(page.after, page.through, page.limit, previous = page.rows)
                }
                val currentSalt = adaptiveSpam.scanSalt()
                if (current == page.rows && currentSalt == batch.salt) {
                    if (current.isEmpty() && page.through == scan.upperId) {
                        verifyHistoryTail(provider.hasIncomingAfter(page.after, page.through))
                    }
                    if (scanScheduler.hasIncoming) {
                        if (telemetry != null) waitedForIncoming = true
                        return@withLock null
                    }
                    if (saved != null && contactRevision != contacts.revision.value) return@withLock null
                    val routingContacts = saved?.takeIf { access.canReadContacts() }
                    val ids = current.map(ScanSms::id)
                    val complete = page.through == scan.upperId
                    val checkpoint = scan.copy(
                        lastId = page.through,
                        status = if (complete) ScanStatus.COMPLETE else ScanStatus.RUNNING,
                        processed = scan.processed + ids.size,
                        elapsedMillis = elapsed + SystemClock.elapsedRealtime() - started,
                        lastCompletedAt = if (complete) System.currentTimeMillis() else scan.lastCompletedAt,
                    )
                    val dbStarted = if (telemetry == null) 0L else SystemClock.elapsedRealtime()
                    val committed = traceSmsWork("PersianSMS.historyPersist") {
                        database.withTransaction {
                            val checkedIds = batch.checkedIds
                            if (ids.isNotEmpty()) {
                                val dates = current.associate { it.id to it.date }
                                val metadata = database.metadata()
                                val routing = metadata.datedRouting(ids)
                                val stale = routing.mapNotNull { (id, date) -> id.takeIf { dates[id] != date } }
                                if (checkedIds != null && stale.any { it !in checkedIds }) return@withTransaction false
                                if (stale.isNotEmpty()) {
                                    metadata.clearReusedMessageRouting(stale)
                                }
                                if (checkedIds != null && ruleChange != null) {
                                    val reusedIds = ids.filterNot(checkedIds::contains)
                                    if (reusedIds.isNotEmpty()) {
                                        dao.confirmHistoryPredictionVersions(reusedIds, ruleChange.previousVersion, VERSION)
                                    }
                                }
                            }
                            dao.saveBatch(checkpoint, scan.lastId, ids, batch.predictions)
                            archivePromotions(checkedIds?.toList() ?: ids, batch.results, routingContacts)
                            true
                        }
                    }
                    if (!committed) return@withLock current to currentSalt
                    telemetry?.checkpoint(
                        ids.size, batch.cacheHits, batch.workers, SystemClock.elapsedRealtime() - dbStarted,
                        waitedForIncoming || batch.throttled,
                    )
                    return checkpoint
                }
                current to currentSalt
            } ?: continue
            val (rows, salt) = updated
            val through = if (rows.size == page.limit) rows.last().id else page.through
            batch = prepare(page.copy(through = through, rows = rows), salt, ruleChange, previous = batch)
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

    private suspend fun archivePromotions(
        ids: List<Long>, results: List<AdaptiveSpamRepository.HistoryResult>, saved: Set<String>?,
    ) {
        if (ids.isEmpty()) return
        val metadata = database.metadata()
        val protected = dao.protectedAutomaticArchives(ids, VERSION)
        if (protected.isNotEmpty()) metadata.unarchive(protected)
        val blocked = if (saved == null) emptySet() else adaptiveSpam.processRequestedScan(results, saved)
        val (eligible, keepVisible) = results.partition { (row, decision) ->
            decision.archive && row.id !in blocked &&
                (saved == null || !saved.containsContact(row.address) || decision.archiveFromSavedContact)
        }
        val restoreIds = keepVisible.mapNotNull { (row, _, pattern) -> row.id.takeIf { saved != null || pattern == null } }
        if (restoreIds.isNotEmpty()) {
            val unsupported = dao.builtInArchivesForReclassification(restoreIds)
            if (unsupported.isNotEmpty()) metadata.unarchive(unsupported)
        }
        if (saved == null || eligible.isEmpty()) return
        val candidates = dao.automaticArchiveCandidates(eligible.map { it.row.id }, VERSION).toHashSet()
        val now = System.currentTimeMillis()
        val archive = eligible.mapNotNull { (row) ->
            if (row.id in candidates) ArchivedMessage(row.id, now, row.date, ArchivedMessage.BUILT_IN) else null
        }
        if (archive.isNotEmpty()) metadata.archiveAll(archive)
    }

    suspend fun restoreSavedContacts(saved: Set<String>) {
        val metadata = database.metadata()
        var after = 0L
        while (access.canReadSms() && access.canReadContacts()) {
            scanScheduler.yieldToIncoming()
            val limit = scanScheduler.pageSize
            val ids = classificationLock.withLock {
                if (scanScheduler.hasIncoming) return@withLock null
                val batch = metadata.automaticArchiveIdsForContactReview(after, limit)
                if (batch.isEmpty()) return@withLock batch
                val messages = provider.messagesByIds(batch).values.filter { saved.containsContact(it.address) }
                val restore = withContext(Dispatchers.Default) {
                    messages.mapNotNull { message ->
                        currentCoroutineContext().ensureActive()
                        val decision = OfflineMessageClassifier.classifyOrNull(message.body, message.address)
                        message.id.takeUnless { decision?.archiveFromSavedContact == true }
                    }
                }
                if (restore.isNotEmpty()) metadata.unarchive(restore)
                batch
            } ?: continue
            if (ids.size < limit) break
            after = ids.last()
            yield()
        }
    }

    private suspend fun recordStoppedScan(scan: SmsScan, status: ScanStatus) {
        try {
            val stored = dao.scan()?.takeIf { it.version == scan.version && it.upperId == scan.upperId } ?: scan
            if (stored.status == ScanStatus.RUNNING) dao.saveScan(stored.copy(status = status))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            scanFailure.value = status
        }
    }

    private fun SmsAccessManager.requireSmsRead() {
        if (!canReadSms()) throw SecurityException()
    }

    private companion object {
        const val VERSION = OfflineMessageClassifier.VERSION
        const val SCAN_BATCH = 128
        const val PROGRESS_INTERVAL_MILLIS = 150L
        val resumable = setOf(ScanStatus.RUNNING, ScanStatus.PAUSED, ScanStatus.FAILED)
    }
}

internal fun historyPageEnd(lastVisibleId: Long?, upperId: Long): Long = lastVisibleId ?: upperId

internal fun verifyHistoryTail(hasMore: Boolean) {
    check(!hasMore)
}
