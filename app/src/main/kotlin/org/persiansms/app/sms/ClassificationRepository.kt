package org.persiansms.app.sms

import android.os.SystemClock
import android.os.Trace
import android.util.LruCache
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
import org.persiansms.app.diagnostics.DiagnosticMetric
import org.persiansms.app.diagnostics.DiagnosticResult
import org.persiansms.app.diagnostics.ScanDiagnostics
import org.persiansms.app.diagnostics.Diagnostics
import org.persiansms.app.sms.classification.BlockedKeywords
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.EssentialDetector
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.PalinRoutingClassifier
import org.persiansms.app.sms.classification.MessageClassifier
import org.persiansms.app.sms.classification.HistoryDecision
import org.persiansms.app.sms.classification.historyDecision
import org.persiansms.app.sms.classification.classifyOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

internal data class HistoryScanProgress(val scan: SmsScan, val remainingMinutes: Int?, val percent: Int? = null)

internal class ClassificationRepository(
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val contacts: SmsContacts,
    private val classificationLock: Mutex,
    private val scope: CoroutineScope,
    private val adaptiveSpam: AdaptiveSpamRepository,
    private val scanScheduler: HistoryScanScheduler = HistoryScanScheduler(),
    private val classifier: MessageClassifier = OfflineMessageClassifier,
) {
    private val version get() = classifier.version
    private val palinRouting get() = version == PalinRoutingClassifier.ROUTING_REVISION
    private val dao = database.classifications()
    private val maintenance = Dispatchers.IO.limitedParallelism(1)
    private val classificationWorkers = Dispatchers.Default.limitedParallelism(scanScheduler.workerLimit)
    private val commands = Mutex()
    private var scanner: Job? = null
    private val scanFailure = MutableStateFlow<ScanStatus?>(null)
    private val estimatedMinutes = MutableStateFlow<Int?>(null)
    private val scanTotal = MutableStateFlow<Long?>(null)

    fun observeArchiveCount() = database.metadata().observeArchiveCount().distinctUntilChanged()

    fun observeScan() = combine(dao.observeScan(), scanFailure) { scan, failure ->
        val current = scan?.takeIf { it.version == version }
        if (current != null && failure != null && current.status == ScanStatus.RUNNING) {
            current.copy(status = failure)
        } else {
            current
        }
    }.distinctUntilChanged().conflate().transform { scan ->
        emit(scan)
        if (scan?.status == ScanStatus.RUNNING) delay(PROGRESS_INTERVAL_MILLIS)
    }

    fun observeScanProgress() = combine(observeScan(), estimatedMinutes, scanTotal) { scan, estimate, total ->
        scan?.let {
            val running = scan.status == ScanStatus.RUNNING
            val percent = total?.takeIf { running && it > 0 }?.let { count ->
                (scan.processed.toLong() * 100 / count).coerceIn(0, 99).toInt()
            }
            HistoryScanProgress(scan, estimate.takeIf { running }, percent)
        }
    }

    suspend fun start(recoverOnly: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        commands.withLock {
            if (!access.canReadSms()) return@withLock false
            if (scanner?.isActive == true) return@withLock true
            val previous = dao.scan()
            if (recoverOnly && !(previous?.version == version && previous.status == ScanStatus.RUNNING)) return@withLock false
            val scan = if (previous != null && previous.version == version && previous.status in resumable) {
                previous.copy(status = ScanStatus.RUNNING)
            } else {
                val upper = classificationLock.withLock {
                    maxOf(provider.latestIncomingId(), dao.latestPredictionId() ?: 0)
                }
                SmsScan(version = version, upperId = upper, lastCompletedAt = previous?.lastCompletedAt, addedToSpam = 0)
            }
            estimatedMinutes.value = null
            scanTotal.value = null
            dao.saveScan(scan)
            scanFailure.value = null
            scanner = scope.launch(maintenance) { runScan(scan) }
            true
        }
    }

    suspend fun stop(status: ScanStatus): Unit = withContext(Dispatchers.IO + NonCancellable) {
        commands.withLock {
            scanner?.cancelAndJoin()
            scanner = null
            dao.scan()?.takeIf { it.version == version && it.status in resumable }?.let { dao.saveScan(it.copy(status = status)) }
            scanFailure.value = null
        }
    }

    private suspend fun runScan(initial: SmsScan) {
        var scan = initial
        val cache = ScanCache()
        var telemetry = ScanDiagnostics.forSession(null, initial.processed)
        try {
            scanScheduler.yieldToIncoming()
            val remainingAtStart = try {
                provider.countIncomingForScan(initial.lastId, initial.upperId)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            scanTotal.value = remainingAtStart?.let { initial.processed.toLong() + it }
            val started = SystemClock.elapsedRealtime()
            do {
                scanScheduler.yieldToIncoming()
                scanScheduler.refreshPowerPolicy()
                access.requireSmsRead()
                val limit = scanScheduler.pageSize
                val rows = traceSmsWork("PALIN.historyRead") {
                    provider.incomingScanPage(scan.lastId, scan.upperId, limit)
                }
                val page = ScanPage(scan.lastId, historyPageEnd(rows.lastOrNull()?.id, scan.upperId), limit, rows)
                val batch = prepare(page, adaptiveSpam.scanSalt(), cache)
                telemetry = ScanDiagnostics.forSession(telemetry, scan.processed)
                scan = persistBatch(scan, batch, started, initial.elapsedMillis, telemetry, cache)
                val processed = scan.processed - initial.processed
                val elapsed = scan.elapsedMillis - initial.elapsedMillis
                if (remainingAtStart != null && processed > 0 && elapsed >= 2_500) {
                    val remainingMillis = (remainingAtStart - processed).coerceAtLeast(0) * (elapsed.toDouble() / processed)
                    estimatedMinutes.value = if (remainingMillis < 60_000) 0 else (remainingMillis / 60_000).roundToInt()
                }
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
        } finally {
            estimatedMinutes.value = null
        }
    }

    private data class ScanPage(val after: Long, val through: Long, val limit: Int, val rows: List<ScanSms>)

    private data class ScanContacts(val revision: Long, val loadedAt: Long, val numbers: Set<String>)

    private class ScanCache {
        var salt: String? = null
        var adaptiveEpoch: Long? = null
        var contacts: ScanContacts? = null
        val decisions = object : LruCache<String, HistoryDecision>(SCAN_CACHE_BYTES) {
            override fun sizeOf(key: String, value: HistoryDecision): Int =
                512 + key.length * 2
        }
    }

    private data class PreparedPage(
        val page: ScanPage,
        val salt: String?,
        val adaptiveEpoch: Long?,
        val results: List<AdaptiveSpamRepository.HistoryResult>,
        val cacheHits: Int,
        val workers: Int,
        val throttled: Boolean,
    ) {
        val needsContacts = results.any { it.decision.archive || it.pattern != null || it.palin?.base?.archive == true }
    }

    private suspend fun prepare(page: ScanPage, salt: String?, cache: ScanCache, previous: PreparedPage? = null): PreparedPage {
        val palin = adaptiveSpam.palin?.takeIf { palinRouting }
        val snapshot = palin?.ready()
        if (cache.salt != salt || cache.adaptiveEpoch != snapshot?.epoch) {
            cache.decisions.evictAll()
            cache.salt = salt
            cache.adaptiveEpoch = snapshot?.epoch
        }
        val indices = HashMap<String, Int>(page.rows.size)
        val bodies = ArrayList<String>(page.rows.size)
        for (row in page.rows) {
            indices.getOrPut(row.body) {
                bodies.add(row.body)
                bodies.lastIndex
            }
        }
        val computed = Array<HistoryDecision?>(bodies.size) { cache.decisions[bodies[it]] }
        if (previous != null && previous.salt == salt && previous.adaptiveEpoch == snapshot?.epoch) {
            previous.results.forEach { (row, decision, pattern, assessment) ->
                val index = indices[row.body]
                if (index != null && computed[index] == null) {
                    computed[index] = HistoryDecision(decision, pattern, assessment)
                }
            }
        }
        val missing = bodies.indices.filter { computed[it] == null }
        val next = AtomicInteger()
        val workers = minOf(scanScheduler.workerCount(), (missing.size + 7) / 8)
        val throttled = scanScheduler.throttled
        coroutineScope {
            repeat(workers) { worker ->
                launch(classificationWorkers) {
                    while (true) {
                        scanScheduler.yieldToIncoming()
                        Trace.beginSection("PALIN.classifyHistory")
                        try {
                            while (!scanScheduler.hasIncoming) {
                                ensureActive()
                                if (worker >= scanScheduler.workerCount()) return@launch
                                val index = missing.getOrNull(next.getAndIncrement()) ?: return@launch
                                computed[index] = if (snapshot != null) {
                                    palin.inspect(bodies[index], snapshot)
                                } else classifier.historyDecision(bodies[index], salt)
                            }
                        } finally {
                            Trace.endSection()
                        }
                    }
                }
            }
        }
        for (index in missing) computed[index]?.let { cache.decisions.put(bodies[index], it) }
        val results = page.rows.mapNotNull { row ->
            computed[indices.getValue(row.body)]?.let {
                AdaptiveSpamRepository.HistoryResult(row, it.decision, it.pattern, it.palin)
            }
        }
        return PreparedPage(page, salt, snapshot?.epoch, results, page.rows.size - missing.size, workers, throttled || scanScheduler.throttled)
    }

    private suspend fun persistBatch(
        scan: SmsScan, initial: PreparedPage, started: Long, elapsed: Long, telemetry: ScanDiagnostics?, cache: ScanCache,
    ): SmsScan {
        var batch = initial
        var waitedForIncoming = false
        while (true) {
            if (telemetry != null && scanScheduler.hasIncoming) waitedForIncoming = true
            scanScheduler.yieldToIncoming()
            val page = batch.page
            val contactRevision = contacts.revision.value
            val saved = if (batch.needsContacts) scanContacts(cache, contactRevision) else null
            val updated = classificationLock.withLock {
                if (scanScheduler.hasIncoming) {
                    if (telemetry != null) waitedForIncoming = true
                    return@withLock null
                }
                if (saved != null && contactRevision != contacts.revision.value) return@withLock null
                access.requireSmsRead()
                val current = traceSmsWork("PALIN.historyValidate") {
                    provider.incomingScanPage(page.after, page.through, page.limit, previous = page.rows)
                }
                val currentSalt = adaptiveSpam.scanSalt()
                val adaptiveEpoch = adaptiveSpam.palin?.takeIf { palinRouting }?.ready()?.epoch
                if (current == page.rows && currentSalt == batch.salt && adaptiveEpoch == batch.adaptiveEpoch) {
                    if (!palinRouting) check(batch.results.size == current.size)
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
                    val committed = traceSmsWork("PALIN.historyPersist") {
                        database.withTransaction {
                            if (ids.isNotEmpty()) {
                                val dates = current.associate { it.id to it.date }
                                val metadata = database.metadata()
                                val routing = metadata.datedRouting(ids)
                                val stale = routing.mapNotNull { (id, date) -> id.takeIf { dates[id] != date } }.distinct()
                                if (stale.isNotEmpty()) {
                                    metadata.clearReusedMessageRouting(stale)
                                }
                            }
                            val predictions = batch.results.map { SmsClassification(it.row.id, it.decision, scan.version) }
                            dao.saveHistoryPredictions(page.through, scan.lastId, ids, predictions)
                            adaptiveSpam.palin?.takeIf { palinRouting }?.let { learning ->
                                learning.dao.pruneDecisions(scan.lastId, page.through, ids)
                                learning.dao.pruneCandidates(scan.lastId, page.through, ids)
                                learning.index(batch.results)
                            }
                            val routing = archivePromotions(ids, batch.results, routingContacts, telemetry != null)
                            val next = checkpoint.copy(addedToSpam = scan.addedToSpam?.plus(routing.added))
                            dao.saveScan(next)
                            next to routing
                        }
                    }
                    telemetry?.checkpoint(
                        ids.size, batch.cacheHits, batch.workers, SystemClock.elapsedRealtime() - dbStarted,
                        waitedForIncoming || batch.throttled,
                    )
                    if (telemetry != null) {
                        telemetry.route(DiagnosticMetric.ROUTE_ADDED, committed.second.added)
                        telemetry.route(DiagnosticMetric.ROUTE_RESTORED, committed.second.restored)
                        committed.second.blocks.forEach { (metric, count) -> telemetry.route(metric, count) }
                    }
                    return committed.first
                }
                current to currentSalt
            } ?: continue
            val (rows, salt) = updated
            val through = if (rows.size == page.limit) rows.last().id else page.through
            batch = prepare(page.copy(through = through, rows = rows), salt, cache, previous = batch)
        }
    }

    private suspend fun scanContacts(cache: ScanCache, revision: Long): Set<String>? {
        if (!access.canReadContacts()) {
            cache.contacts = null
            return null
        }
        val now = SystemClock.elapsedRealtime()
        cache.contacts?.takeIf { it.revision == revision && now - it.loadedAt < CONTACT_SNAPSHOT_MILLIS }?.let {
            return it.numbers
        }
        val numbers = contacts.savedNumbers()
        cache.contacts = numbers?.let { ScanContacts(revision, now, it) }
        return numbers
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
                            EssentialDetector.isRestorableNotice(ClassificationText(message.body))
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

    private data class ArchiveResult(
        val added: Int = 0,
        val restored: Int = 0,
        val blocks: Map<DiagnosticMetric, Int> = emptyMap(),
    )

    private suspend fun archivePromotions(
        ids: List<Long>, results: List<AdaptiveSpamRepository.HistoryResult>, saved: Set<String>?,
        recordMetrics: Boolean,
    ): ArchiveResult {
        if (ids.isEmpty()) return ArchiveResult()
        if (palinRouting) {
            val changes = checkNotNull(adaptiveSpam.palinRouting).applyHistory(ids, results, saved, allowBaseArchive = true)
            return ArchiveResult(changes.added, changes.restored)
        }
        val metadata = database.metadata()
        val protected = dao.protectedAutomaticArchives(ids, version)
        if (protected.isNotEmpty()) metadata.unarchive(protected)
        var restored = protected.size
        val routing = saved?.let { adaptiveSpam.processRequestedScan(results, it) }
        val keywordCandidates = if (saved == null) emptyList() else results.mapNotNull { (row, decision) ->
            row.id.takeIf { decision.keywordFiltered && !saved.containsContact(row.address) }
        }
        val withoutReply = provider.incomingIdsWithoutSentReply(keywordCandidates)
        val (eligible, keepVisible) = results.partition { (row, decision) ->
            decision.archive && (routing == null || row.id !in routing.protectedIds) &&
                (!decision.keywordFiltered || row.id in withoutReply) &&
                (saved == null || !saved.containsContact(row.address) || decision.archiveFromSavedContact)
        }
        val restoreIds = keepVisible.mapNotNull { (row, _, pattern) ->
            row.id.takeIf { saved != null || pattern == null }
        }
        if (restoreIds.isNotEmpty()) {
            val unsupported = dao.builtInArchivesForReclassification(restoreIds)
            if (unsupported.isNotEmpty()) {
                metadata.unarchive(unsupported)
                restored += unsupported.size
            }
        }
        if (routing != null) {
            val unsupported = restoreIds.filterNot { it in routing.matchedIds }
            if (unsupported.isNotEmpty()) {
                val stale = dao.learnedArchivesForReclassification(unsupported)
                if (stale.isNotEmpty()) {
                    metadata.unarchive(stale)
                    restored += stale.size
                }
            }
        }
        val added = routing?.added ?: 0
        val blocks = if (recordMetrics) {
            val promotions = results.filter { it.decision.archive }
            val manual = metadata.autoArchiveExcludedIds(promotions.map { it.row.id }).toHashSet()
            promotions.groupingBy { (row, decision) ->
                when {
                    row.id in manual -> DiagnosticMetric.ROUTE_MANUAL_KEEP
                    row.id in routing?.protectedIds.orEmpty() -> DiagnosticMetric.ROUTE_NEGATIVE_FEEDBACK
                    saved == null -> DiagnosticMetric.ROUTE_PERMISSION
                    saved.containsContact(row.address) && !decision.archiveFromSavedContact -> DiagnosticMetric.ROUTE_CONTACT
                    decision.keywordFiltered && row.id !in withoutReply -> DiagnosticMetric.ROUTE_REPLIED
                    else -> DiagnosticMetric.ROUTE_PROMOTION
                }
            }.eachCount()
        } else emptyMap()
        if (saved == null || eligible.isEmpty()) return ArchiveResult(added, restored, blocks)
        val candidates = dao.automaticArchiveCandidates(eligible.map { it.row.id }, version).toHashSet()
        val now = System.currentTimeMillis()
        val archive = eligible.mapNotNull { (row) ->
            if (row.id in candidates) ArchivedMessage(row.id, now, row.date, ArchivedMessage.BUILT_IN) else null
        }
        if (archive.isNotEmpty()) metadata.archiveAll(archive)
        return ArchiveResult(added + archive.size, restored, blocks)
    }

    suspend fun restoreSavedContacts(saved: Set<String>) {
        val metadata = database.metadata()
        val palin = adaptiveSpam.palin?.takeIf { palinRouting }
        val revision = contacts.revision.value
        var after = 0L
        while (access.canReadSms() && access.canReadContacts()) {
            scanScheduler.yieldToIncoming()
            val limit = minOf(64, scanScheduler.pageSize)
            if (palin != null) {
                if (revision != contacts.revision.value) return
                val batch = metadata.automaticArchiveIdsForContactReview(after, limit)
                if (batch.isEmpty()) return
                val messages = provider.incomingMessages(batch).filterValues { saved.containsContact(it.address) }
                val snapshot = palin.ready()
                val results = withContext(Dispatchers.Default) {
                    messages.values.mapNotNull { message ->
                        currentCoroutineContext().ensureActive()
                        val decision = palin.inspect(message.body, snapshot) ?: return@mapNotNull null
                        AdaptiveSpamRepository.HistoryResult(
                            ScanSms(message.id, message.address, message.body, message.date),
                            decision.decision, decision.pattern, decision.palin,
                        )
                    }
                }
                val applied = classificationLock.withLock {
                    if (scanScheduler.hasIncoming || !access.canReadContacts() || revision != contacts.revision.value ||
                        snapshot.epoch != palin.ready().epoch || provider.incomingMessages(batch)
                            .filterValues { saved.containsContact(it.address) } != messages
                    ) return@withLock false
                    database.withTransaction {
                        checkNotNull(adaptiveSpam.palinRouting).applyHistory(batch, results, saved, allowBaseArchive = false)
                    }
                    true
                }
                if (applied) {
                    if (batch.size < limit) return
                    after = batch.last()
                }
                yield()
                continue
            }
            val ids = classificationLock.withLock {
                if (scanScheduler.hasIncoming) return@withLock null
                val batch = metadata.automaticArchiveIdsForContactReview(after, limit)
                if (batch.isEmpty()) return@withLock batch
                val messages = provider.messagesByIds(batch).values.filter { saved.containsContact(it.address) }
                val restore = withContext(Dispatchers.Default) {
                    messages.mapNotNull { message ->
                        currentCoroutineContext().ensureActive()
                        val decision = classifier.classifyOrNull(message.body, message.address)
                        message.id.takeUnless { decision?.archiveFromSavedContact == true && !decision.keywordFiltered }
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
        const val SCAN_CACHE_BYTES = 768 * 1024
        const val CONTACT_SNAPSHOT_MILLIS = 2_000L
        const val PROGRESS_INTERVAL_MILLIS = 150L
        val resumable = setOf(ScanStatus.RUNNING, ScanStatus.PAUSED, ScanStatus.FAILED)
    }
}

internal fun historyPageEnd(lastVisibleId: Long?, upperId: Long): Long = lastVisibleId ?: upperId

internal fun verifyHistoryTail(hasMore: Boolean) {
    check(!hasMore)
}
