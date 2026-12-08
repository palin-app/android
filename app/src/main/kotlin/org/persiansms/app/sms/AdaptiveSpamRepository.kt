package org.persiansms.app.sms

import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticMetric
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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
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
import org.persiansms.app.sms.classification.HistoryDecision
import org.persiansms.app.sms.classification.PalinAssessment
import org.persiansms.app.sms.classification.PalinRoutingClassifier
import org.persiansms.app.sms.classification.MessageClassifier
import org.persiansms.app.sms.classification.historyDecision
import org.persiansms.app.sms.classification.analyzeOrNull
import org.persiansms.app.sms.classification.classificationOrNull
import java.util.UUID

internal class AdaptiveSpamRepository(
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val contacts: SmsContacts,
    private val classificationLock: Mutex,
    scope: CoroutineScope,
    private val classifier: MessageClassifier = OfflineMessageClassifier,
    scheduler: HistoryScanScheduler = HistoryScanScheduler(),
) {
    private val dao = database.adaptiveSpam()
    private val metadata = database.metadata()
    private val changes = Channel<Unit>(Channel.CONFLATED)
    val palin = (classifier as? PalinRoutingClassifier)?.let {
        PalinLearningRepository(database, provider, access, contacts, classificationLock, it, scheduler, scope)
    }
    val palinRouting = palin?.let { learning ->
        PalinRoutingStore(database, learning, contacts) { results ->
            matchingBatch(results.mapNotNull { it.pattern?.candidate(it.row.id) })
                .filterValues { rules -> rules.any { it.protects } }.keys
        }.also { routing ->
            learning.review = { ids, results, saved ->
                routing.applyHistory(ids, results, saved, allowBaseArchive = false)
            }
        }
    }
    val usesPalin get() = palin != null && classifier.version == PalinRoutingClassifier.ROUTING_REVISION

    private val legacyState = combine(
        dao.observePreferences(),
        dao.observeRules(AdaptiveTemplate.VERSION),
        dao.observeCorrections(),
        dao.observeFiltered(),
        dao.observeUndo(),
    ) { preferences, rules, corrections, filtered, undo ->
        AdaptiveSpamState(preferences?.learning ?: true, preferences?.history ?: true, corrections, filtered, rules, undo)
    }

    val state = flow {
        val learning = palin?.takeIf { usesPalin }
        if (learning == null) emitAll(legacyState) else emitAll(
            combine(dao.observePreferences(), learning.overview) { prefs, summary ->
                AdaptiveSpamState(
                    learning = prefs?.learning ?: true, history = prefs?.history ?: true,
                    canUndo = summary.positive + summary.negative > 0, palin = summary,
                )
            },
        )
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
        palin?.schedule()
        if (!usesPalin) changes.trySend(Unit)
    }

    suspend fun setLearning(enabled: Boolean) {
        if (usesPalin) palin?.configure(learning = enabled) else change {
            dao.savePreferences(preferences().copy(learning = enabled))
        }
    }

    suspend fun setHistory(enabled: Boolean) {
        if (usesPalin) palin?.configure(history = enabled) else change {
            dao.savePreferences(preferences().copy(history = enabled))
        }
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

    suspend fun reset() {
        if (usesPalin) palin?.reset() else change {
            dao.recheckRules()
            dao.clearFeedback()
            dao.clearRules()
        }
    }

    suspend fun undo() {
        if (usesPalin) palin?.undo() else change {
            dao.latestFeedback()?.let { vote ->
                dao.removeFeedback(vote.id)
                dao.recheck(vote.fingerprint)
                if (!dao.hasRuleFeedback(vote.fingerprint)) dao.removeRule(vote.fingerprint)
            }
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

    suspend fun learnFrom(ids: List<Long>, spam: Boolean) {
        if (ids.isEmpty()) return
        try {
            val incoming = provider.incomingMessages(ids).values
            learnFromRows(incoming, spam)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Diagnostics.record(
                DiagnosticKind.ADAPTIVE_OPERATION, DiagnosticComponent.ADAPTIVE, error,
                stage = DiagnosticStage.LEARN, result = DiagnosticResult.FAILED,
            )
        }
    }

    private suspend fun learnFromRows(incoming: Collection<SmsMessageRow>, spam: Boolean) {
        database.withTransaction { saveLearning(incoming, spam) }
    }

    private suspend fun saveLearning(incoming: Collection<SmsMessageRow>, spam: Boolean) {
        if (incoming.isEmpty()) return
        val prefs = preferences()
        if (!prefs.learning) return
        val examples = withContext(Dispatchers.Default) {
            incoming.mapNotNull { row ->
                currentCoroutineContext().ensureActive()
                val analysis = OfflineMessageClassifier.analyzeOrNull(row.body, row.address) ?: return@mapNotNull null
                val template = analysis.template(prefs.salt) ?: return@mapNotNull null
                val sample = if (template.key == template.exactKey) template.key else
                    classificationOrNull { analysis.sample(prefs.salt) } ?: return@mapNotNull null
                template to AdaptiveFeedback(fingerprint = template.key, smsId = row.id, sample = sample, spam = spam)
            }
        }
        var learned = 0
        var limited = 0
        var duplicate = 0
        for ((template, vote) in examples) {
            val matching = if (spam) emptyList() else matchingRules(template)
            val requested = matching.firstOrNull { it.fingerprint == template.exactKey }?.fingerprint ?: template.key
            val existing = dao.rule(requested, AdaptiveTemplate.VERSION)
            val key = when {
                existing != null || dao.ruleCount() < MAX_RULES -> requested
                else -> matching.firstOrNull { it.enabled }?.fingerprint
            }
            if (key == null) {
                limited++
                continue
            }
            val last = dao.lastVote(key, vote.smsId)
            if (last != null && last.spam == vote.spam && last.sample == vote.sample) {
                duplicate++
                continue
            }
            if (dao.feedbackCount() >= MAX_FEEDBACK) {
                val oldest = if (spam) null else dao.oldestPositive()
                if (oldest == null) {
                    limited++
                    continue
                }
                dao.removeFeedback(oldest.id)
                dao.recheck(oldest.fingerprint)
                if (!dao.hasRuleFeedback(oldest.fingerprint)) dao.removeRule(oldest.fingerprint)
            }
            val rule = dao.rule(key, AdaptiveTemplate.VERSION)
            if (rule == null) {
                if (key == template.exactKey && !dao.hasExactRules()) dao.rewindCandidateIndex()
                val context = template.contextKey.takeUnless { key == template.exactKey }
                val intent = template.intentKey.takeUnless { key == template.exactKey }
                dao.addRule(AdaptiveRule(key, AdaptiveTemplate.VERSION, template.reason.name,
                    contextKey = context, contextIndexed = true, intentKey = intent, intentIndexed = true))
            }
            dao.addFeedback(vote.copy(fingerprint = key))
            dao.recheck(key)
            learned++
        }
        Diagnostics.record(
            DiagnosticKind.ADAPTIVE_OPERATION, DiagnosticComponent.ADAPTIVE, stage = DiagnosticStage.LEARN,
            result = when {
                learned > 0 -> DiagnosticResult.OK
                limited > 0 -> DiagnosticResult.LIMIT
                else -> DiagnosticResult.SKIPPED
            }, count = learned,
            metrics = mapOf(
                DiagnosticMetric.LEARNING_INELIGIBLE to (incoming.size - examples.size).toLong(),
                DiagnosticMetric.LEARNING_LIMIT to limited.toLong(),
                DiagnosticMetric.LEARNING_DUPLICATE to duplicate.toLong(),
            ),
        )
    }

    suspend fun completeIncoming(
        receipt: IncomingReceipt,
        analysis: MessageAnalysis?,
        sender: String,
        insertedAt: Long?,
        recoveredAt: Long? = null,
        operation: Long = 0,
        classifierVersion: Int = OfflineMessageClassifier.VERSION,
        palinDecision: HistoryDecision? = null,
        body: String = "",
    ): Boolean {
        if (usesPalin) {
            return checkNotNull(palinRouting).complete(receipt, palinDecision, sender, body, insertedAt ?: recoveredAt, insertedAt != null)
        }
        val blockedSender = spamSenderKey(sender)?.takeIf { metadata.hasSpamSender(it) }
        if (blockedSender != null) {
            val date = insertedAt ?: recoveredAt
            val archived = database.withTransaction {
                if (insertedAt != null || date != null && metadata.datedRouting(listOf(receipt.smsId)).any { it.smsDate != date }) {
                    metadata.clearReusedMessageRouting(receipt.smsId)
                }
                if (date != null) {
                    palin?.senderLearning?.queueSample(blockedSender, receipt.smsId, date)
                    if (metadata.canAutoArchive(receipt.smsId)) {
                        metadata.archive(ArchivedMessage(receipt.smsId, date, date, ArchivedMessage.SENDER_RULE))
                    }
                }
                metadata.completeIncoming(receipt, null, null, ArchivedMessage.SENDER_RULE)
            }
            if (date != null) palin?.schedule()
            return archived
        }
        val builtIn = analysis?.decision
        val pattern = if (analysis != null && !analysis.decision.keywordFiltered && analysis.decision.protection.isEmpty()) {
            traceSmsWork("PALIN.incomingAdaptiveTemplate") {
                val salt = dao.preferences()?.takeIf { it.version == AdaptiveTemplate.VERSION }?.salt
                salt?.let { withContext(Dispatchers.Default) { analysis.template(it) } }
            }
        } else null
        val rules = if (pattern == null) emptyList() else {
            traceSmsWork("PALIN.incomingAdaptiveLookup") { matchingRules(pattern) }
        }
        val origin = builtIn?.let { adaptiveArchiveOrigin(it, rules) }
        val staleArchive = recoveredAt != null && metadata.datedRouting(listOf(receipt.smsId))
            .any { it.smsDate != recoveredAt }
        val routeAt = insertedAt ?: recoveredAt.takeIf { staleArchive }
        val saved = if (routeAt != null && origin != null) contacts.savedNumbers() else null
        val routeBlock = when {
            routeAt == null -> null
            rules.any { it.protects } -> DiagnosticMetric.ROUTE_NEGATIVE_FEEDBACK
            origin == null -> null
            saved == null -> DiagnosticMetric.ROUTE_PERMISSION
            saved.containsContact(sender) && !(origin == ArchivedMessage.BUILT_IN && builtIn.archiveFromSavedContact) ->
                DiagnosticMetric.ROUTE_CONTACT
            builtIn.keywordFiltered && receipt.smsId !in provider.incomingIdsWithoutSentReply(listOf(receipt.smsId)) ->
                DiagnosticMetric.ROUTE_REPLIED
            else -> null
        }
        return traceSmsWork("PALIN.incomingRoom") {
            Diagnostics.measure(DiagnosticKind.DATABASE_OPERATION, DiagnosticComponent.DATABASE, DiagnosticStage.ROUTE, operation) {
                database.withTransaction {
                    if (routeAt != null) metadata.clearReusedMessageRouting(receipt.smsId)
                    if (pattern != null) {
                        dao.index(listOf(pattern.candidate(receipt.smsId).copy(pending = false)))
                    }
                    val blocked = routeBlock ?: DiagnosticMetric.ROUTE_MANUAL_KEEP.takeIf {
                        routeAt != null && origin != null && !metadata.canAutoArchive(receipt.smsId)
                    }
                    if (blocked != null) Diagnostics.record(
                        DiagnosticKind.ADAPTIVE_OPERATION, DiagnosticComponent.ADAPTIVE,
                        stage = DiagnosticStage.ROUTE, operationId = operation, decision = builtIn,
                        result = DiagnosticResult.SKIPPED, metrics = mapOf(blocked to 1L),
                    )
                    metadata.completeIncoming(
                        receipt,
                        builtIn?.let { SmsClassification(receipt.smsId, it, classifierVersion) },
                        routeAt.takeIf { origin != null && blocked == null },
                        origin ?: ArchivedMessage.BUILT_IN,
                    )
                }
            }
        }
    }

    data class HistoryResult(
        val row: ScanSms, val decision: ClassificationDecision, val pattern: AdaptiveTemplate?,
        val palin: PalinAssessment? = null,
    )

    suspend fun scanSalt(): String? = if (usesPalin) null else dao.historyScanSalt(AdaptiveTemplate.VERSION)

    data class ScanRouting(val protectedIds: Set<Long> = emptySet(), val matchedIds: Set<Long> = emptySet(), val added: Int = 0)

    suspend fun processRequestedScan(results: List<HistoryResult>, saved: Set<String>, apply: Boolean = true): ScanRouting {
        val candidates = results.mapNotNull { it.pattern?.candidate(it.row.id) }
        if (candidates.isEmpty()) return ScanRouting()
        indexCandidates(candidates)
        val matches = matchingBatch(candidates)
        val matching = results.filter { it.row.id in matches }
        val added = if (apply && matching.isNotEmpty()) {
            val ids = matching.map { it.row.id }
            val reviewed = dao.manuallyReviewed(ids).toHashSet()
            val count = persistReconsidered(matching.filterNot { it.row.id in reviewed }, saved, matches)
            dao.complete(ids)
            count
        } else 0
        return ScanRouting(matches.filterValues { rules -> rules.any { it.protects } }.keys, matches.keys, added)
    }

    private suspend fun reclassifyHistory() {
        if (usesPalin) return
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
                AdaptiveCandidateKeys(it.smsId, it.fingerprint, it.contextKey, it.intentKey, it.exactKey)
        }
        if (changed.isNotEmpty()) dao.updateCandidateKeys(changed)
    }

    private suspend fun candidatesWithRules(candidates: List<AdaptiveCandidate>): List<AdaptiveCandidate> {
        val keys = dao.ruleKeys(AdaptiveTemplate.VERSION).toHashSet()
        val contexts = dao.contextKeys(AdaptiveTemplate.VERSION).toHashSet()
        val intents = dao.intentKeys(AdaptiveTemplate.VERSION).toHashSet()
        return candidates.filter { it.fingerprint in keys || it.exactKey in keys || it.contextKey in contexts || it.intentKey in intents }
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
                classifier.historyDecision(row.body, salt)?.pattern?.candidate(row.id)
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
                val result = classifier.historyDecision(row.body, salt) ?: return@mapNotNull null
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
            candidates.flatMap { listOfNotNull(it.fingerprint, it.exactKey) }.distinct(),
            candidates.mapNotNull(AdaptiveCandidate::contextKey).distinct(),
            candidates.mapNotNull(AdaptiveCandidate::intentKey).distinct(),
        )
        val exact = rules.associateBy(AdaptiveRuleSummary::fingerprint)
        val contextual = rules.filter { it.contextKey != null }.groupBy(AdaptiveRuleSummary::contextKey)
        val intents = rules.filter { it.intentKey != null }.groupBy(AdaptiveRuleSummary::intentKey)
        return buildMap {
            for (candidate in candidates) {
                val matches = listOfNotNull(exact[candidate.fingerprint], exact[candidate.exactKey]).distinct() +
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
            val archive = archives[row.id]
            if (base.keywordFiltered || row.id in overrides || archive != null && archive.smsDate != row.date) continue
            val rules = matches[row.id].orEmpty()
            val target = adaptiveArchiveOrigin(base, rules)?.takeIf {
                !contacts.containsContact(row.address) || (it == ArchivedMessage.BUILT_IN && base.archiveFromSavedContact)
            }
            val old = archive?.origin
            when {
                old == null && target != null && rules.any { it.filters } ->
                    added += ArchivedMessage(row.id, now, row.date, target)
                target == null && (old == ArchivedMessage.LEARNED || old == ArchivedMessage.BUILT_IN) &&
                    (classifier.version != PalinRoutingClassifier.ROUTING_REVISION ||
                        base.supportsRestoration || rules.any { it.protects }) -> removed += row.id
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
        AdaptiveCandidate(id, key, contextKey = contextKey, intentKey = intentKey, exactKey = exactKey)

    private suspend fun matchingRules(pattern: AdaptiveTemplate): List<AdaptiveRuleSummary> =
        dao.matchingRules(pattern.key, pattern.contextKey, pattern.intentKey, pattern.exactKey, AdaptiveTemplate.VERSION)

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
        const val MAX_RULES = 2048
        const val MAX_FEEDBACK = 8192
    }
}

internal fun adaptiveArchiveOrigin(base: ClassificationDecision, rules: List<AdaptiveRuleSummary>): String? = when {
    base.protection.isNotEmpty() || rules.any { it.protects } -> null
    base.archive -> ArchivedMessage.BUILT_IN
    base.classification == Classification.UNKNOWN && rules.any { it.filters } -> ArchivedMessage.LEARNED
    else -> null
}
