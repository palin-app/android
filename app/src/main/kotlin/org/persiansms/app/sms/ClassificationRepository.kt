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
import kotlinx.coroutines.flow.map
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
import org.persiansms.app.sms.classification.ClassificationDecision
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.EssentialDetector
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.classifyOrNull

internal class ClassificationRepository(
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val contacts: SmsContacts,
    private val classificationLock: Mutex,
    private val scope: CoroutineScope,
    private val adaptiveSpam: AdaptiveSpamRepository,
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

    suspend fun start(recoverOnly: Boolean = false): Unit = withContext(Dispatchers.IO) {
        commands.withLock {
            val permission = access.snapshot()
            if (scanner?.isActive == true || !permission.read) return@withLock
            val previous = dao.scan()
            if (recoverOnly) {
                val interrupted = previous?.version == VERSION && previous.status == ScanStatus.RUNNING
                val upgrade = permission.contacts && previous != null && previous.version < VERSION &&
                    (previous.status == ScanStatus.COMPLETE || previous.status == ScanStatus.RUNNING)
                if (!interrupted && !upgrade) return@withLock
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
                val decisions = withContext(Dispatchers.Default) {
                    messages.values.mapNotNull { message ->
                        currentCoroutineContext().ensureActive()
                        OfflineMessageClassifier.classifyOrNull(message.body, message.address)
                            ?.let { message to it }
                    }.toMap()
                }
                val predictions = decisions.map { (message, decision) -> SmsClassification(message.id, decision) }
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
                        archivePromotions(present, decisions)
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

    private suspend fun archivePromotions(ids: List<Long>, decisions: Map<SmsMessageRow, ClassificationDecision>) {
        if (ids.isEmpty()) return
        val metadata = database.metadata()
        val protected = dao.protectedAutomaticArchives(ids, VERSION)
        if (protected.isNotEmpty()) metadata.unarchive(protected)
        val saved = contacts.savedNumbers() ?: return
        adaptiveSpam.processRequestedScan(ids, saved, decisions)
        val candidates = dao.automaticArchiveCandidates(ids, VERSION)
        val archive = contactCheckedArchive(candidates, saved)
        if (archive.isNotEmpty()) metadata.archiveAll(archive)
    }

    suspend fun restoreSavedContacts(saved: Set<String>) {
        val metadata = database.metadata()
        var after = 0L
        while (access.snapshot().let { it.read && it.contacts }) {
            currentCoroutineContext().ensureActive()
            val ids = classificationLock.withLock {
                val batch = metadata.automaticArchiveIdsForContactReview(after, SCAN_BATCH)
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
            }
            if (ids.size < SCAN_BATCH) break
            after = ids.last()
            yield()
        }
    }

    private suspend fun contactCheckedArchive(ids: List<Long>, saved: Set<String>): List<ArchivedMessage> {
        if (ids.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val messages = provider.incomingMessages(ids).values
        val fromContacts = messages.filter { saved.containsContact(it.address) }.map(SmsMessageRow::id).toSet()
        val explicit = if (fromContacts.isEmpty()) emptySet() else {
            dao.predictions(fromContacts.toList()).filter(SmsClassification::archiveFromSavedContact)
                .mapTo(HashSet(), SmsClassification::smsId)
        }
        return messages.mapNotNull { message ->
            if ((message.id in fromContacts && message.id !in explicit) || adaptiveSpam.blocksBuiltIn(message)) null
            else ArchivedMessage(message.id, now, message.date, ArchivedMessage.BUILT_IN)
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

    private fun SmsAccessManager.requireSmsRead() {
        if (!snapshot().read) throw SecurityException()
    }

    private companion object {
        const val VERSION = OfflineMessageClassifier.VERSION
        const val SCAN_BATCH = 128
        val resumable = setOf(ScanStatus.RUNNING, ScanStatus.PAUSED, ScanStatus.FAILED)
    }
}
