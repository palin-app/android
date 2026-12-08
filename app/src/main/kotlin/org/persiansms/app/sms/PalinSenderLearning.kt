package org.persiansms.app.sms

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.PalinSenderSample
import org.persiansms.app.data.sms.PalinSenderScan
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.sms.SpamSender
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.PalinAdaptiveVector
import org.persiansms.app.sms.classification.PalinFingerprints
import org.persiansms.app.sms.classification.PalinText

internal class PalinSenderLearning(
    private val database: SmsMetadataDatabase,
    private val provider: SmsProvider,
    private val access: SmsAccessManager,
    private val lock: Mutex,
    private val scheduler: HistoryScanScheduler,
    private val samplesChanged: suspend () -> Unit,
) {
    private val metadata = database.metadata()
    private val dao = database.palinLearning()

    var reconcileNotifications: suspend (Set<Long>) -> Unit = {}

    suspend fun setRule(sender: String, enabled: Boolean): Boolean = database.withTransaction {
        if (metadata.hasSpamSender(sender) == enabled) return@withTransaction false
        if (enabled) metadata.addSpamSender(SpamSender(sender)) else {
            metadata.removeSpamSender(sender)
            dao.removeSenderSamples(sender)
            samplesChanged()
        }
        dao.scheduleSender(PalinSenderScan(sender = sender, enabled = enabled))
        true
    }

    suspend fun queueSample(sender: String, id: Long, date: Long) {
        dao.saveSenderSamples(listOf(PalinSenderSample(id, date, sender)))
    }

    suspend fun preservePendingSamples(rows: Map<Long, SmsMessageRow>, fingerprints: PalinFingerprints) {
        val pending = dao.pendingSenderSamples(rows.keys.toList())
        val samples = featuresForReceipts(pending, rows, fingerprints)
        if (samples.isNotEmpty()) {
            dao.saveSenderSamples(samples)
            samplesChanged()
        }
    }

    suspend fun process(fingerprints: PalinFingerprints) {
        while (access.canReadSms()) {
            scheduler.yieldToIncoming()
            scheduler.refreshPowerPolicy()
            val limit = minOf(scheduler.pageSize, 64)
            val pending = dao.pendingSenderSamples(limit)
            if (pending.isNotEmpty()) processReceipts(pending, fingerprints)
            else {
                val scan = dao.nextSenderScan() ?: return
                if (!processPage(scan, limit, fingerprints)) return
            }
            yield()
        }
    }

    private suspend fun processReceipts(pending: List<PalinSenderSample>, fingerprints: PalinFingerprints) {
        val ids = pending.map(PalinSenderSample::smsId)
        val rows = provider.incomingMessages(ids)
        val samples = featuresForReceipts(pending, rows, fingerprints)
        lock.withLock {
            if (scheduler.hasIncoming || !access.canReadSms() || provider.incomingMessages(ids) != rows) return
            database.withTransaction {
                val current = dao.pendingSenderSamples(ids.size).filter { it in pending }
                val keys = current.mapTo(HashSet(), PalinSenderSample::smsId)
                val valid = samples.filter { it.smsId in keys && metadata.hasSpamSender(it.sender) }
                dao.removeSenderSamples(current.map(PalinSenderSample::smsId))
                if (valid.isNotEmpty()) {
                    dao.saveSenderSamples(valid)
                    samplesChanged()
                }
            }
        }
    }

    private suspend fun featuresForReceipts(
        pending: List<PalinSenderSample>, rows: Map<Long, SmsMessageRow>, fingerprints: PalinFingerprints,
    ) = withContext(Dispatchers.Default) {
        pending.mapNotNull { item ->
            rows[item.smsId]?.takeIf {
                it.delivery == SmsDelivery.Received && it.date == item.smsDate && spamSenderKey(it.address) == item.sender
            }?.let { features(it, item.sender, fingerprints) }
        }
    }

    private suspend fun processPage(scan: PalinSenderScan, limit: Int, fingerprints: PalinFingerprints): Boolean {
        val through = scan.throughId ?: provider.latestSmsId()
        val page = provider.senderPositions(scan.afterId, through, limit)
        if (page.isEmpty() && provider.hasSmsAfter(scan.afterId, through)) return false
        val matching = page.filter { spamSenderKey(it.second) == scan.sender }.associate { it.first.smsId to it.first.smsDate }
        val ids = matching.keys.toList()
        val rows = if (ids.isEmpty()) emptyMap() else provider.messagesByIds(ids)
        val current = rows.values.filter { matching[it.id] == it.date && spamSenderKey(it.address) == scan.sender }
        val incoming = current.filter { it.delivery == SmsDelivery.Received }
        val samples = if (scan.enabled) withContext(Dispatchers.Default) {
            incoming.map { features(it, scan.sender, fingerprints) }
        } else emptyList()
        val changed = lock.withLock {
            if (scheduler.hasIncoming || !access.canReadSms()) return true
            if (dao.senderScan(scan.id) != scan || (ids.isNotEmpty() && provider.messagesByIds(ids) != rows)) return true
            database.withTransaction {
                if (scan.enabled && incoming.isNotEmpty()) {
                    val dates = incoming.associate { it.id to it.date }
                    val stale = metadata.datedRouting(dates.keys.toList()).filter { dates[it.smsId] != it.smsDate }
                    if (stale.isNotEmpty()) metadata.clearReusedMessageRouting(stale.map { it.smsId }.distinct())
                }
                val dated = database.adaptiveSpam().archives(ids).associateBy(ArchivedMessage::smsId)
                val manual = metadata.autoArchiveExcludedIds(ids).toHashSet()
                val remove = current.filter { row ->
                    (!scan.enabled || row.delivery != SmsDelivery.Received) && dated[row.id]?.let {
                        it.origin == ArchivedMessage.SENDER_RULE && it.smsDate == row.date
                    } == true
                }
                val add = if (scan.enabled) incoming.filter { it.id !in manual && it.id !in dated } else emptyList()
                if (remove.isNotEmpty()) metadata.unarchiveSenderRows(remove.map(SmsMessageRow::id))
                if (add.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    metadata.archiveAll(add.map { ArchivedMessage(it.id, now, it.date, ArchivedMessage.SENDER_RULE) })
                }
                if (samples.isNotEmpty()) {
                    dao.saveSenderSamples(samples)
                    samplesChanged()
                }
                if (page.isEmpty()) dao.finishSenderScan(scan.id)
                else dao.advanceSenderScan(scan.id, page.last().first.smsId, through)
                (remove + add).mapTo(HashSet(), SmsMessageRow::threadId)
            }
        }
        if (changed.isNotEmpty()) reconcileNotifications(changed)
        return true
    }

    private fun features(row: SmsMessageRow, sender: String, fingerprints: PalinFingerprints): PalinSenderSample {
        val normalized = row.body.takeIf { it.length <= ClassificationText.MAX_LENGTH }?.let(PalinText::normalize).orEmpty()
        return PalinSenderSample(row.id, row.date, sender, fingerprints.sample(row.body),
            PalinAdaptiveVector.from(normalized, fingerprints).encode())
    }
}
