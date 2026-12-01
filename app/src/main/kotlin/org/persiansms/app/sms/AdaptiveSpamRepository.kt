package org.persiansms.app.sms

import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.persiansms.app.data.sms.AdaptiveCandidate
import org.persiansms.app.data.sms.AdaptiveFeedback
import org.persiansms.app.data.sms.AdaptivePreferences
import org.persiansms.app.data.sms.AdaptiveRule
import org.persiansms.app.data.sms.AdaptiveRuleSummary
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.IncomingReceipt
import org.persiansms.app.data.sms.SmsClassification
import org.persiansms.app.data.sms.SmsFeedback
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.sms.classification.AdaptiveTemplate
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.ClassificationDecision
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.classifyOrNull
import java.util.UUID

internal class AdaptiveSpamRepository(
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val contacts: SmsContacts,
    private val classificationLock: Mutex,
    scope: CoroutineScope,
) {
    private val dao = database.adaptiveSpam()
    private val metadata = database.metadata()
    private val changes = Channel<Unit>(Channel.CONFLATED)

    val state = combine(
        dao.observePreferences(),
        dao.observeRules(AdaptiveTemplate.VERSION),
        dao.observeCorrections(),
        dao.observeFiltered(),
        dao.observeUndo(),
    ) { preferences, rules, corrections, filtered, undo ->
        AdaptiveSpamState(preferences?.learning ?: true, preferences?.history ?: true, corrections, filtered, rules, undo)
    }

    init {
        scope.launch {
            changes.receiveAsFlow().collect {
                delay(750)
                changes.tryReceive()
                try {
                    reclassifyHistory()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
        }
    }

    fun schedule() {
        changes.trySend(Unit)
    }

    suspend fun setLearning(enabled: Boolean) = change {
        dao.savePreferences(preferences().copy(learning = enabled))
    }

    suspend fun setHistory(enabled: Boolean) = change {
        dao.savePreferences(preferences().copy(history = enabled))
    }

    suspend fun setEnabled(key: String, enabled: Boolean) = change {
        dao.enableRule(key, enabled)
        dao.recheck(key)
    }

    suspend fun remove(key: String) = change {
        dao.recheck(key)
        dao.removeRuleFeedback(key)
        dao.removeRule(key)
    }

    suspend fun reset() = change {
        dao.recheckRules()
        dao.clearFeedback()
        dao.clearRules()
    }

    suspend fun undo() = change {
        dao.latestFeedback()?.let { vote ->
            dao.removeFeedback(vote.id)
            if (!dao.hasRuleFeedback(vote.fingerprint)) dao.removeRule(vote.fingerprint)
            dao.recheck(vote.fingerprint)
        }
    }

    suspend fun recordManual(ids: List<Long>, spam: Boolean) {
        if (ids.isEmpty()) return
        val saved = database.classifications().predictions(ids).associateBy(SmsClassification::smsId)
        val now = System.currentTimeMillis()
        dao.saveCorrections(ids.map { id ->
            val prediction = saved[id]
            SmsFeedback(id, null, spam, now, prediction?.classification ?: Classification.UNKNOWN, prediction?.version ?: 0)
        })
    }

    suspend fun learnFrom(incoming: Collection<SmsMessageRow>, spam: Boolean) {
        if (incoming.isEmpty()) return
        val prefs = preferences()
        if (!prefs.learning) return
        val examples = withContext(Dispatchers.Default) {
            incoming.mapNotNull { row ->
                currentCoroutineContext().ensureActive()
                val base = OfflineMessageClassifier.classifyOrNull(row.body, row.address) ?: return@mapNotNull null
                val template = template(row.body, base, prefs.salt) ?: return@mapNotNull null
                template to AdaptiveFeedback(fingerprint = template.key, smsId = row.id, sample = AdaptiveTemplate.sample(row.body, prefs.salt), spam = spam)
            }
        }
        for ((template, vote) in examples) {
            val last = dao.lastVote(template.key, vote.smsId)
            if (last != null && last.spam == vote.spam && last.sample == vote.sample) continue
            val existing = dao.rule(template.key, AdaptiveTemplate.VERSION)
            if (existing == null && dao.ruleCount() >= MAX_RULES) continue
            if (dao.feedbackCount() >= MAX_FEEDBACK) {
                if (spam) continue
                val oldest = dao.oldestPositive() ?: continue
                dao.removeFeedback(oldest.id)
                dao.recheck(oldest.fingerprint)
                if (!dao.hasRuleFeedback(oldest.fingerprint)) dao.removeRule(oldest.fingerprint)
            }
            dao.addRule(AdaptiveRule(template.key, AdaptiveTemplate.VERSION, template.reason.name))
            dao.addFeedback(vote)
            dao.recheck(template.key)
        }
    }

    suspend fun completeIncoming(
        receipt: IncomingReceipt,
        builtIn: ClassificationDecision?,
        body: String,
        sender: String,
        archiveAt: Long?,
    ): Boolean {
        val prefs = dao.preferences()?.takeIf { it.version == AdaptiveTemplate.VERSION }
        val pattern = if (prefs != null && builtIn != null) {
            withContext(Dispatchers.Default) { template(body, builtIn, prefs.salt) }
        } else null
        val rule = pattern?.let { dao.rule(it.key, AdaptiveTemplate.VERSION) }
        val origin = builtIn?.let { archiveOrigin(it, rule) }
        val shouldArchive = archiveAt != null && origin != null && contacts.savedNumbers()?.containsContact(sender) == false
        return database.withTransaction {
            if (pattern != null) dao.index(listOf(AdaptiveCandidate(receipt.smsId, pattern.key, pending = false)))
            metadata.completeIncoming(
                receipt,
                builtIn?.let { SmsClassification(receipt.smsId, it) },
                archiveAt.takeIf { shouldArchive },
                origin ?: ArchivedMessage.BUILT_IN,
            )
        }
    }

    suspend fun blocksBuiltIn(row: SmsMessageRow): Boolean {
        val prefs = dao.preferences()?.takeIf { it.version == AdaptiveTemplate.VERSION } ?: return false
        val indexed = dao.candidate(row.id)
        if (indexed != null) return dao.rule(indexed.fingerprint, AdaptiveTemplate.VERSION)?.protects == true
        val pattern = withContext(Dispatchers.Default) {
            val base = OfflineMessageClassifier.classifyOrNull(row.body, row.address) ?: return@withContext null
            template(row.body, base, prefs.salt)
        } ?: return false
        return dao.rule(pattern.key, AdaptiveTemplate.VERSION)?.protects == true
    }

    suspend fun processRequestedScan(ids: List<Long>, saved: Set<String>) {
        val prefs = dao.preferences()?.takeIf { it.version == AdaptiveTemplate.VERSION } ?: return
        val keys = dao.ruleKeys(AdaptiveTemplate.VERSION).toHashSet()
        if (keys.isEmpty()) return
        val candidates = buildCandidates(provider.incomingMessages(ids).values, prefs.salt)
        if (candidates.isEmpty()) return
        dao.index(candidates.map { it.copy(pending = false) })
        val matching = candidates.filter { it.fingerprint in keys }
        if (matching.isNotEmpty()) reconsider(matching, saved, prefs.salt)
    }

    private suspend fun reclassifyHistory() {
        if (!access.snapshot().let { it.read && it.contacts }) return
        val initial = dao.preferences() ?: return
        if (initial.version != AdaptiveTemplate.VERSION) {
            classificationLock.withLock { database.withTransaction { preferences() } }
        }
        if (!initial.history) return
        val upper = provider.latestIncomingId()
        while (true) {
            currentCoroutineContext().ensureActive()
            val prefs = dao.preferences()?.takeIf { it.history } ?: return
            if (!access.snapshot().let { it.read && it.contacts }) return
            val progressed = classificationLock.withLock {
                if (dao.preferences()?.history != true) return@withLock false
                val pending = dao.pending(BATCH)
                if (pending.isEmpty()) return@withLock false
                val saved = contacts.savedNumbers() ?: return
                reconsider(pending, saved, prefs.salt)
                true
            }
            val indexed = prefs.indexedThrough < upper && dao.ruleCount() != 0
            if (indexed) indexBatch(prefs, upper)
            if (!progressed && !indexed) return
            yield()
        }
    }

    private suspend fun indexBatch(prefs: AdaptivePreferences, upper: Long) {
        val ids = provider.incomingIdPage(prefs.indexedThrough, upper, BATCH)
        val candidates = buildCandidates(provider.incomingMessages(ids).values, prefs.salt)
        classificationLock.withLock {
            database.withTransaction {
                val current = dao.preferences()
                if (current?.history == true && current.salt == prefs.salt && current.indexedThrough == prefs.indexedThrough) {
                    if (candidates.isNotEmpty()) {
                        val keys = dao.ruleKeys(AdaptiveTemplate.VERSION).toHashSet()
                        dao.index(candidates.map { it.copy(pending = it.fingerprint in keys) })
                    }
                    dao.advanceIndex(if (ids.size < BATCH) upper else ids.last())
                }
            }
        }
    }

    private suspend fun buildCandidates(rows: Collection<SmsMessageRow>, salt: String): List<AdaptiveCandidate> =
        withContext(Dispatchers.Default) {
            rows.mapNotNull { row ->
                currentCoroutineContext().ensureActive()
                val base = OfflineMessageClassifier.classifyOrNull(row.body, row.address) ?: return@mapNotNull null
                template(row.body, base, salt)?.let { AdaptiveCandidate(row.id, it.key) }
            }
        }

    private suspend fun reconsider(batch: List<AdaptiveCandidate>, contacts: Set<String>, salt: String) {
        val ids = batch.map(AdaptiveCandidate::smsId)
        val indexed = batch.associateBy(AdaptiveCandidate::smsId)
        val rows = provider.incomingMessages(ids)
        val reviewed = dao.manuallyReviewed(ids).toHashSet()
        val archives = dao.archives(ids).associateBy(ArchivedMessage::smsId)
        val results = withContext(Dispatchers.Default) {
            batch.mapNotNull { item ->
                currentCoroutineContext().ensureActive()
                val row = rows[item.smsId] ?: return@mapNotNull null
                if (row.id in reviewed || contacts.containsContact(row.address)) return@mapNotNull null
                val decision = OfflineMessageClassifier.classifyOrNull(row.body, row.address) ?: return@mapNotNull null
                Triple(row, decision, template(row.body, decision, salt))
            }
        }
        database.withTransaction {
            val missing = ids.filterNot(rows::containsKey)
            if (missing.isNotEmpty()) dao.removeCandidates(missing)
            val now = System.currentTimeMillis()
            for ((row, base, pattern) in results) {
                val rule = pattern?.let { dao.rule(it.key, AdaptiveTemplate.VERSION) }
                val target = archiveOrigin(base, rule)
                val archive = archives[row.id]
                val oldPattern = indexed[row.id]
                if (oldPattern?.fingerprint != pattern?.key) {
                    dao.removeCandidates(listOf(row.id))
                    if (pattern != null) dao.index(listOf(AdaptiveCandidate(row.id, pattern.key, pending = false)))
                }
                when {
                    archive == null && target != null && rule?.filters == true && metadata.canAutoArchive(row.id) ->
                        metadata.archive(ArchivedMessage(row.id, now, row.date, target))
                    target == null && (archive?.origin == ArchivedMessage.LEARNED || archive?.origin == ArchivedMessage.BUILT_IN) ->
                        metadata.unarchive(listOf(row.id))
                    archive?.origin == ArchivedMessage.LEARNED && target == ArchivedMessage.BUILT_IN ->
                        dao.updateOrigin(row.id, ArchivedMessage.BUILT_IN)
                    archive?.origin == ArchivedMessage.BUILT_IN && target == ArchivedMessage.LEARNED ->
                        dao.updateOrigin(row.id, ArchivedMessage.LEARNED)
                }
            }
            dao.complete(ids)
        }
    }

    private fun archiveOrigin(base: ClassificationDecision, rule: AdaptiveRuleSummary?): String? {
        if (base.protection.isNotEmpty()) return null
        return when {
            rule?.protects == true -> null
            base.archive -> ArchivedMessage.BUILT_IN
            base.classification == Classification.UNKNOWN && rule?.filters == true -> ArchivedMessage.LEARNED
            else -> null
        }
    }

    private fun template(body: String, base: ClassificationDecision, salt: String): AdaptiveTemplate? = try {
        AdaptiveTemplate.create(body, base, salt)
    } catch (_: StackOverflowError) {
        null
    }

    private suspend fun preferences(): AdaptivePreferences {
        val prefs = dao.preferences()
        if (prefs != null) {
            if (prefs.version == AdaptiveTemplate.VERSION) return prefs
            dao.recheckIndex()
            dao.clearFeedback()
            dao.clearRules()
            return prefs.copy(version = AdaptiveTemplate.VERSION, indexedThrough = 0)
                .also { dao.savePreferences(it) }
        }
        return AdaptivePreferences(salt = UUID.randomUUID().toString(), version = AdaptiveTemplate.VERSION)
            .also { dao.savePreferences(it) }
    }

    private suspend fun change(block: suspend () -> Unit) = withContext(Dispatchers.IO) {
        classificationLock.withLock { database.withTransaction { block() } }
        schedule()
    }

    private companion object {
        const val BATCH = 64
        const val MAX_RULES = 256
        const val MAX_FEEDBACK = 4096
    }
}
