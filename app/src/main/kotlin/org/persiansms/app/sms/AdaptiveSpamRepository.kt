package org.persiansms.app.sms

import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticResult
import org.persiansms.app.diagnostics.DiagnosticStage
import org.persiansms.app.diagnostics.Diagnostics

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
import org.persiansms.app.data.sms.AdaptiveCandidateKeys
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
import org.persiansms.app.sms.classification.MessageAnalysis
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.analyzeOrNull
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
            dao.recheck(vote.fingerprint)
            if (!dao.hasRuleFeedback(vote.fingerprint)) dao.removeRule(vote.fingerprint)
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
        Diagnostics.record(
            DiagnosticKind.ADAPTIVE_OPERATION, DiagnosticComponent.ADAPTIVE,
            stage = DiagnosticStage.FEEDBACK, result = DiagnosticResult.OK, count = ids.size,
        )
    }

    suspend fun learnFrom(incoming: Collection<SmsMessageRow>, spam: Boolean) {
        if (incoming.isEmpty()) return
        val prefs = preferences()
        if (!prefs.learning) return
        val examples = withContext(Dispatchers.Default) {
            incoming.mapNotNull { row ->
                currentCoroutineContext().ensureActive()
                val analysis = OfflineMessageClassifier.analyzeOrNull(row.body, row.address) ?: return@mapNotNull null
                val template = analysis.template(prefs.salt) ?: return@mapNotNull null
                template to AdaptiveFeedback(
                    fingerprint = template.key,
                    smsId = row.id,
                    sample = analysis.sample(prefs.salt),
                    spam = spam,
                )
            }
        }
        var learned = 0
        for ((template, vote) in examples) {
            val existing = dao.rule(template.key, AdaptiveTemplate.VERSION)
            val key = if (existing == null && dao.ruleCount() >= MAX_RULES) {
                if (spam) continue
                matchingRules(template).firstOrNull { it.enabled }?.fingerprint ?: continue
            } else template.key
            val last = dao.lastVote(key, vote.smsId)
            if (last != null && last.spam == vote.spam && last.sample == vote.sample) continue
            if (dao.feedbackCount() >= MAX_FEEDBACK) {
                if (spam) continue
                val oldest = dao.oldestPositive() ?: continue
                dao.removeFeedback(oldest.id)
                dao.recheck(oldest.fingerprint)
                if (!dao.hasRuleFeedback(oldest.fingerprint)) dao.removeRule(oldest.fingerprint)
            }
            dao.addRule(
                AdaptiveRule(
                    key, AdaptiveTemplate.VERSION, template.reason.name,
                    contextKey = template.contextKey, contextIndexed = true,
                    intentKey = template.intentKey, intentIndexed = true,
                ),
            )
            if (template.contextKey != null) dao.saveRuleContext(key, template.contextKey)
            if (template.intentKey != null) dao.saveRuleIntent(key, template.intentKey)
            dao.addFeedback(vote.copy(fingerprint = key))
            dao.recheck(key)
            learned++
        }
        Diagnostics.record(
            DiagnosticKind.ADAPTIVE_OPERATION, DiagnosticComponent.ADAPTIVE, stage = DiagnosticStage.LEARN,
            result = if (learned > 0) DiagnosticResult.OK else DiagnosticResult.SKIPPED, count = learned,
        )
    }

    suspend fun completeIncoming(
        receipt: IncomingReceipt,
        analysis: MessageAnalysis?,
        sender: String,
        insertedAt: Long?,
        recoveredAt: Long? = null,
        operation: Long = 0,
    ): Boolean {
        val senderRule = spamSenderKey(sender)?.let { metadata.hasSpamSender(it) } == true
        if (senderRule) {
            val date = insertedAt ?: recoveredAt
            return database.withTransaction {
                if (insertedAt != null || date != null && metadata.datedRouting(listOf(receipt.smsId)).any { it.smsDate != date }) {
                    metadata.clearReusedMessageRouting(receipt.smsId)
                }
                if (date != null) metadata.archive(ArchivedMessage(receipt.smsId, date, date, ArchivedMessage.SENDER_RULE))
                metadata.completeIncoming(receipt, null, null, ArchivedMessage.SENDER_RULE)
            }
        }
        val builtIn = analysis?.decision
        val pattern = if (analysis != null && !analysis.decision.keywordFiltered && analysis.decision.protection.isEmpty()) {
            traceSmsWork("PersianSMS.incomingAdaptiveTemplate") {
                val salt = dao.preferences()?.takeIf { it.version == AdaptiveTemplate.VERSION }?.salt
                salt?.let { withContext(Dispatchers.Default) { analysis.template(it) } }
            }
        } else null
        val rules = if (pattern == null) emptyList() else {
            traceSmsWork("PersianSMS.incomingAdaptiveLookup") { matchingRules(pattern) }
        }
        val origin = builtIn?.let { archiveOrigin(it, rules) }
        val staleArchive = recoveredAt != null && metadata.datedRouting(listOf(receipt.smsId))
            .any { it.smsDate != recoveredAt }
        val routeAt = insertedAt ?: recoveredAt.takeIf { staleArchive }
        val saved = if (routeAt != null && origin != null) contacts.savedNumbers() else null
        val shouldArchive = saved != null && (!saved.containsContact(sender) ||
            (origin == ArchivedMessage.BUILT_IN && builtIn.archiveFromSavedContact)) &&
            (builtIn?.keywordFiltered != true || receipt.smsId in provider.incomingIdsWithoutSentReply(listOf(receipt.smsId)))
        return traceSmsWork("PersianSMS.incomingRoom") {
            Diagnostics.measure(DiagnosticKind.DATABASE_OPERATION, DiagnosticComponent.DATABASE, DiagnosticStage.ROUTE, operation) {
                database.withTransaction {
                    if (routeAt != null) metadata.clearReusedMessageRouting(receipt.smsId)
                    if (pattern != null) {
                        dao.index(listOf(pattern.candidate(receipt.smsId).copy(pending = false)))
                    }
                    metadata.completeIncoming(
                        receipt,
                        builtIn?.let { SmsClassification(receipt.smsId, it) },
                        routeAt.takeIf { shouldArchive },
                        origin ?: ArchivedMessage.BUILT_IN,
                    )
                }
            }
        }
    }

    data class HistoryResult(val row: ScanSms, val decision: ClassificationDecision, val pattern: AdaptiveTemplate?)

    suspend fun scanSalt(): String? = dao.historyScanSalt(AdaptiveTemplate.VERSION)

    data class ScanRouting(val protectedIds: Set<Long> = emptySet(), val added: Int = 0)

    suspend fun processRequestedScan(results: List<HistoryResult>, saved: Set<String>): ScanRouting {
        val candidates = results.mapNotNull { it.pattern?.candidate(it.row.id) }
        if (candidates.isEmpty()) return ScanRouting()
        indexCandidates(candidates)
        val matches = matchingBatch(candidates)
        val matching = results.filter { it.row.id in matches }
        val added = if (matching.isNotEmpty()) {
            val ids = matching.map { it.row.id }
            val reviewed = dao.manuallyReviewed(ids).toHashSet()
            val count = persistReconsidered(matching.filterNot { it.row.id in reviewed }, saved, matches)
            dao.complete(ids)
            count
        } else 0
        return ScanRouting(matches.filterValues { rules -> rules.any { it.protects } }.keys, added)
    }

    private suspend fun reclassifyHistory() {
        if (!access.snapshot().read) return
        val initial = dao.preferences() ?: return
        if (initial.version != AdaptiveTemplate.VERSION) {
            classificationLock.withLock { database.withTransaction { preferences() } }
        }
        upgradeRuleKeys(initial.salt)
        if (!access.snapshot().let { it.read && it.contacts }) return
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
                        indexCandidates(candidates)
                        val matching = candidatesWithRules(candidates)
                        if (matching.isNotEmpty()) dao.recheckCandidates(matching.map(AdaptiveCandidate::smsId))
                    }
                    dao.advanceIndex(if (ids.size < BATCH) upper else ids.last())
                }
            }
        }
    }

    private suspend fun indexCandidates(candidates: List<AdaptiveCandidate>) {
        val current = dao.candidates(candidates.map(AdaptiveCandidate::smsId)).associateBy(AdaptiveCandidate::smsId)
        val fresh = candidates.filter { it.smsId !in current }
        if (fresh.isNotEmpty()) dao.index(fresh.map { it.copy(pending = false) })
        val changed = candidates.mapNotNull {
            val old = current[it.smsId] ?: return@mapNotNull null
            if (old.copy(pending = it.pending) == it) null else
                AdaptiveCandidateKeys(it.smsId, it.fingerprint, it.contextKey, it.intentKey)
        }
        if (changed.isNotEmpty()) dao.updateCandidateKeys(changed)
    }

    private suspend fun candidatesWithRules(candidates: List<AdaptiveCandidate>): List<AdaptiveCandidate> {
        val keys = dao.ruleKeys(AdaptiveTemplate.VERSION).toHashSet()
        val contexts = dao.contextKeys(AdaptiveTemplate.VERSION).toHashSet()
        val intents = dao.intentKeys(AdaptiveTemplate.VERSION).toHashSet()
        return candidates.filter { it.fingerprint in keys || it.contextKey in contexts || it.intentKey in intents }
    }

    private suspend fun upgradeRuleKeys(salt: String) {
        while (access.snapshot().read) {
            val keys = dao.rulesWithoutKeys(AdaptiveTemplate.VERSION, BATCH)
            if (keys.isEmpty()) return
            for (key in keys) {
                currentCoroutineContext().ensureActive()
                val rows = provider.incomingMessages(dao.exampleIds(key, CONTEXT_EXAMPLES)).values
                val examples = buildCandidates(rows, salt).filter { it.fingerprint == key }
                val context = examples.firstNotNullOfOrNull { it.contextKey }
                val intent = examples.firstNotNullOfOrNull { it.intentKey }
                classificationLock.withLock {
                    database.withTransaction {
                        dao.saveRuleContext(key, context)
                        dao.saveRuleIntent(key, intent)
                        dao.recheck(key)
                    }
                }
            }
            yield()
        }
    }

    private suspend fun buildCandidates(rows: Collection<SmsMessageRow>, salt: String): List<AdaptiveCandidate> =
        withContext(Dispatchers.Default) {
            rows.mapNotNull { row ->
                currentCoroutineContext().ensureActive()
                OfflineMessageClassifier.classifyHistory(row.body, salt)?.pattern?.candidate(row.id)
            }
        }

    private suspend fun reconsider(batch: List<AdaptiveCandidate>, contacts: Set<String>, salt: String) {
        val ids = batch.map(AdaptiveCandidate::smsId)
        val indexed = batch.associateBy(AdaptiveCandidate::smsId)
        val rows = provider.incomingMessages(ids)
        val reviewed = dao.manuallyReviewed(ids).toHashSet()
        val results = withContext(Dispatchers.Default) {
            batch.mapNotNull { item ->
                currentCoroutineContext().ensureActive()
                val row = rows[item.smsId] ?: return@mapNotNull null
                if (row.id in reviewed) return@mapNotNull null
                val result = OfflineMessageClassifier.classifyHistory(row.body, salt) ?: return@mapNotNull null
                HistoryResult(ScanSms(row.id, row.address, row.body, row.date), result.decision, result.pattern)
            }
        }
        database.withTransaction {
            val updated = results.filter { (row, _, pattern) -> indexed[row.id] != pattern?.candidate(row.id) }
            val removed = ids.filterNot(rows::containsKey) + updated.filter { it.pattern == null }.map { it.row.id }
            if (removed.isNotEmpty()) dao.removeCandidates(removed)
            val refreshed = updated.mapNotNull { it.pattern?.candidate(it.row.id) }
            if (refreshed.isNotEmpty()) indexCandidates(refreshed)
            val matches = matchingBatch(results.mapNotNull { it.pattern?.candidate(it.row.id) })
            persistReconsidered(results, contacts, matches)
            dao.complete(ids)
        }
    }

    private suspend fun matchingBatch(candidates: List<AdaptiveCandidate>): Map<Long, List<AdaptiveRuleSummary>> {
        if (candidates.isEmpty()) return emptyMap()
        val rules = dao.matchingBatchRules(
            AdaptiveTemplate.VERSION,
            candidates.map(AdaptiveCandidate::fingerprint).distinct(),
            candidates.mapNotNull(AdaptiveCandidate::contextKey).distinct(),
            candidates.mapNotNull(AdaptiveCandidate::intentKey).distinct(),
        )
        val exact = rules.associateBy(AdaptiveRuleSummary::fingerprint)
        val contextual = rules.filter { it.contextKey != null }.groupBy(AdaptiveRuleSummary::contextKey)
        val intents = rules.filter { it.intentKey != null }.groupBy(AdaptiveRuleSummary::intentKey)
        return buildMap {
            for (candidate in candidates) {
                val matches = listOfNotNull(exact[candidate.fingerprint]) +
                    contextual[candidate.contextKey].orEmpty() + intents[candidate.intentKey].orEmpty()
                if (matches.isNotEmpty()) put(candidate.smsId, matches)
            }
        }
    }

    private suspend fun persistReconsidered(
        results: List<HistoryResult>,
        contacts: Set<String>,
        matches: Map<Long, List<AdaptiveRuleSummary>>,
    ): Int {
        if (results.isEmpty()) return 0
        val ids = results.map { it.row.id }
        val archives = dao.archives(ids).associateBy(ArchivedMessage::smsId)
        val overrides = metadata.autoArchiveExcludedIds(ids).toHashSet()
        val added = ArrayList<ArchivedMessage>()
        val removed = ArrayList<Long>()
        val builtIn = ArrayList<Long>()
        val learned = ArrayList<Long>()
        val now = System.currentTimeMillis()
        for ((row, base) in results) {
            if (base.keywordFiltered) continue
            val rules = matches[row.id].orEmpty()
            val target = archiveOrigin(base, rules)?.takeIf {
                !contacts.containsContact(row.address) || (it == ArchivedMessage.BUILT_IN && base.archiveFromSavedContact)
            }
            val old = archives[row.id]?.origin
            when {
                old == null && target != null && rules.any { it.filters } && row.id !in overrides ->
                    added += ArchivedMessage(row.id, now, row.date, target)
                target == null && (old == ArchivedMessage.LEARNED || old == ArchivedMessage.BUILT_IN) -> removed += row.id
                old == ArchivedMessage.LEARNED && target == ArchivedMessage.BUILT_IN -> builtIn += row.id
                old == ArchivedMessage.BUILT_IN && target == ArchivedMessage.LEARNED -> learned += row.id
            }
        }
        if (added.isNotEmpty()) metadata.archiveAll(added)
        if (removed.isNotEmpty()) metadata.unarchive(removed)
        if (builtIn.isNotEmpty()) dao.updateOrigins(builtIn, ArchivedMessage.BUILT_IN)
        if (learned.isNotEmpty()) dao.updateOrigins(learned, ArchivedMessage.LEARNED)
        return added.size
    }

    private fun AdaptiveTemplate.candidate(id: Long): AdaptiveCandidate =
        AdaptiveCandidate(id, key, contextKey = contextKey, intentKey = intentKey)

    private suspend fun matchingRules(pattern: AdaptiveTemplate): List<AdaptiveRuleSummary> =
        dao.matchingRules(pattern.key, pattern.contextKey, pattern.intentKey, AdaptiveTemplate.VERSION)

    private fun archiveOrigin(base: ClassificationDecision, rules: List<AdaptiveRuleSummary>): String? {
        if (base.protection.isNotEmpty()) return null
        return when {
            rules.any { it.protects } -> null
            base.archive -> ArchivedMessage.BUILT_IN
            base.classification == Classification.UNKNOWN && rules.any { it.filters } -> ArchivedMessage.LEARNED
            else -> null
        }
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
        Diagnostics.measure(DiagnosticKind.ADAPTIVE_OPERATION, DiagnosticComponent.ADAPTIVE, DiagnosticStage.RULE_UPDATE) {
            classificationLock.withLock { database.withTransaction { block() } }
        }
        schedule()
    }

    private companion object {
        const val BATCH = 64
        const val CONTEXT_EXAMPLES = 8
        const val MAX_RULES = 256
        const val MAX_FEEDBACK = 4096
    }
}
