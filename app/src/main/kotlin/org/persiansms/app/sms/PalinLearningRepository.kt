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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.persiansms.app.data.sms.AdaptivePreferences
import org.persiansms.app.data.sms.PalinCandidate
import org.persiansms.app.data.sms.PalinDecisionRecord
import org.persiansms.app.data.sms.PalinFeedback
import org.persiansms.app.data.sms.PalinLearningState
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.sms.classification.AdaptiveTemplate
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.HistoryDecision
import org.persiansms.app.sms.classification.PalinAdaptiveExample
import org.persiansms.app.sms.classification.PalinAdaptiveModel
import org.persiansms.app.sms.classification.PalinAdaptiveVector
import org.persiansms.app.sms.classification.PalinFingerprints
import org.persiansms.app.sms.classification.PalinModel
import org.persiansms.app.sms.classification.PalinPersonalization
import org.persiansms.app.sms.classification.PalinRoutingClassifier
import org.persiansms.app.sms.classification.PalinText
import org.persiansms.app.sms.classification.classificationOrNull
import org.json.JSONObject
import java.util.UUID

internal data class PalinLearningOverview(
    val positive: Int,
    val negative: Int,
    val full: Boolean,
    val effective: Int,
    val influenced: Int,
    val trainedAt: Long?,
    val updating: Boolean,
)

internal data class PalinFeedbackEntry(val id: Long, val spam: Boolean, val reviewedAt: Long, val body: String?)

internal class PalinLearningRepository(
    private val database: SmsMetadataDatabase,
    private val provider: SmsProvider,
    private val access: SmsAccessManager,
    private val contacts: SmsContacts,
    private val lock: Mutex,
    private val classifier: PalinRoutingClassifier,
    private val scheduler: HistoryScanScheduler,
    scope: CoroutineScope,
) {
    val dao = database.palinLearning()
    private val legacy = database.adaptiveSpam()
    private val initialization = Mutex()
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val featureSpace = "text:${PalinAdaptiveVector.VERSION}"
    val senderLearning = PalinSenderLearning(database, provider, access, lock, scheduler, ::bump)

    data class Runtime(val personalization: PalinPersonalization, val epoch: Long, val legacySalt: String?)

    @Volatile
    private var runtime: Runtime? = null

    var review: suspend (List<Long>, List<AdaptiveSpamRepository.HistoryResult>, Set<String>?) -> Unit = { _, _, _ -> }

    val overview = combine(dao.feedbackStats(MAX_LEDGER), dao.summary(), dao.influenced()) { stats, state, influenced ->
        PalinLearningOverview(
            stats.positive, stats.negative, stats.atCapacity, state?.effective ?: 0, influenced, state?.trainedAt,
            state != null && state.revision != state.trainedRevision,
        )
    }

    init {
        scope.launch {
            for (ignored in changes) {
                try {
                    senderLearning.process(ready().personalization.fingerprints)
                    if (classifier.version != PalinRoutingClassifier.ROUTING_REVISION) continue
                    rebuild()
                    reviewHistory()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
        }
    }

    fun schedule() {
        changes.trySend(Unit)
    }

    suspend fun preserveFeedback(rows: Map<Long, SmsMessageRow>) {
        val fingerprints = ready().personalization.fingerprints
        val labels = dao.missingFeatures(rows.keys.toList(), featureSpace)
        val features = extractFeatures(labels, rows, fingerprints)
        for ((id, sample, vector) in features) {
            dao.saveFeatures(id, vector, sample, 0, featureSpace)
        }
        if (features.isNotEmpty()) bump()
        senderLearning.preservePendingSamples(rows, fingerprints)
    }

    suspend fun ready(): Runtime = runtime ?: initialization.withLock {
        runtime ?: database.withTransaction {
            val prefs = legacy.preferences() ?: AdaptivePreferences(
                salt = UUID.randomUUID().toString(), version = AdaptiveTemplate.VERSION,
            ).also { legacy.savePreferences(it) }
            val state = dao.state()
            val model = state?.takeIf { prefs.learning && it.trainedRevision == it.revision && compatible(it) }?.let(::decode)
            Runtime(
                PalinPersonalization(PalinFingerprints(prefs.salt), model), 0L,
                prefs.salt.takeIf { prefs.version == AdaptiveTemplate.VERSION && legacy.ruleCount() != 0 },
            )
        }.also { runtime = it }
    }

    fun inspect(body: String, snapshot: Runtime): HistoryDecision? = classificationOrNull {
        val inspected = classifier.inspect(body, "", snapshot.personalization, legacySalt = snapshot.legacySalt)
        HistoryDecision(inspected.analysis.decision, inspected.legacyTemplate, inspected.adaptive)
    }

    suspend fun recordExplicit(rows: List<SmsMessageRow>, spam: Boolean, now: Long): Boolean {
        if (rows.isEmpty()) return false
        val fingerprints = ready().personalization.fingerprints
        val identities = withContext(Dispatchers.Default) {
            rows.associate { it.id to fingerprints.message(it.id, it.date, it.address, it.body) }
        }
        val ids = rows.map(SmsMessageRow::id)
        val past = dao.activeFeedback(ids).groupBy(PalinFeedback::smsId)
        val decisions = dao.decisions(ids).associateBy(PalinDecisionRecord::smsId)
        var available = (MAX_LEDGER - dao.count()).coerceAtLeast(0)
        val additions = rows.mapNotNull { row ->
            val identity = identities.getValue(row.id)
            val previous = past[row.id].orEmpty().firstOrNull { it.smsDate == row.date && it.fingerprint == identity }
            if (previous?.spam == spam) return@mapNotNull null
            val before = if (previous != null) previous.before else decisions[row.id]?.takeIf {
                it.smsDate == row.date && it.fingerprint == identity
            }?.exportContext()
            previous to PalinFeedback(smsId = row.id, smsDate = row.date, fingerprint = identity, spam = spam,
                reviewedAt = now, previousId = previous?.id, before = before, family = previous?.family ?: 0,
                sample = previous?.sample, vector = previous?.vector, featureSpace = previous?.featureSpace)
        }
        var stored = 0
        for ((previous, row) in additions) {
            if (previous != null) {
                previous.previousId?.let { dao.deleteFeedback(it) }
                dao.supersede(previous.id)
            } else {
                if (available == 0) continue
                available--
            }
            dao.insertFeedback(row)
            stored++
        }
        if (stored > 0 || dao.hasSenderSamples(ids)) bump()
        return additions.size > stored
    }

    suspend fun manualCommitted() {
        val state = dao.state() ?: return
        if (state.revision != state.trainedRevision) {
            publish(null)
            schedule()
        }
    }

    fun senderRuleRevoked() {
        publish(runtime?.personalization?.model?.copy(senderExamples = emptyMap()))
    }

    suspend fun configure(learning: Boolean? = null, history: Boolean? = null) = withContext(Dispatchers.IO) {
        ready()
        lock.withLock {
            database.withTransaction {
                val prefs = checkNotNull(legacy.preferences())
                legacy.savePreferences(prefs.copy(learning = learning ?: prefs.learning, history = history ?: prefs.history))
                if (learning != null && learning != prefs.learning) {
                    dao.state()?.let(::decode)?.changedKeys(PalinAdaptiveModel())?.let { enqueue(it) }
                }
            }
            if (learning != null) {
                val state = dao.state()
                val trained = state?.takeIf { learning && it.trainedRevision == it.revision && compatible(it) }?.let(::decode)
                publish(trained)
            }
        }
        schedule()
    }

    suspend fun remove(id: Long) = edit {
        dao.feedbackById(id)?.takeIf(PalinFeedback::active)?.let {
            dao.removeFeedback(it.smsId, it.smsDate, it.fingerprint)
        }
    }

    suspend fun undo() = edit {
        dao.feedback(1).firstOrNull()?.let { row ->
            dao.deleteFeedback(row.id)
            row.previousId?.let { dao.setActive(it, true) }
        }
    }

    suspend fun reset() {
        ready()
        lock.withLock {
            database.withTransaction {
                val state = dao.state() ?: PalinLearningState()
                decode(state)?.changedKeys(PalinAdaptiveModel())?.let { enqueue(it) }
                dao.clearFeedback()
                dao.clearSenderSamples()
                dao.clearInfluence()
                dao.saveState(state.copy(
                    revision = state.revision + 1, trainedRevision = state.revision + 1,
                    baseVersion = PalinModel.RELEASE_VERSION, baseHash = PalinModel.SOURCE_SHA256,
                    featureVersion = PalinAdaptiveVector.VERSION, adaptiveVersion = PalinAdaptiveModel.VERSION,
                    weights = null, effective = 0, trainedAt = null,
                ))
                legacy.clearFeedback()
                legacy.clearRules()
                legacy.recheckIndex()
            }
            runtime = runtime?.copy(legacySalt = null)
            publish(null)
        }
        schedule()
    }

    private suspend fun edit(action: suspend () -> Unit) {
        ready()
        lock.withLock {
            database.withTransaction {
                action()
                bump()
            }
            publish(null)
        }
        schedule()
    }

    private suspend fun bump() {
        val state = dao.state() ?: PalinLearningState()
        dao.saveState(state.copy(revision = state.revision + 1))
    }

    private fun publish(model: PalinAdaptiveModel?) {
        val current = checkNotNull(runtime)
        runtime = current.copy(personalization = current.personalization.copy(model = model), epoch = current.epoch + 1)
    }

    private fun compatible(state: PalinLearningState) =
        state.featureVersion == PalinAdaptiveVector.VERSION &&
            state.adaptiveVersion in PalinAdaptiveModel.PREVIOUS_VERSION..PalinAdaptiveModel.VERSION

    private fun decode(state: PalinLearningState): PalinAdaptiveModel? =
        state.weights?.let { runCatching { PalinAdaptiveModel.decode(it) }.getOrNull() }

    private suspend fun rebuild() {
        if (legacy.preferences()?.learning != true) return
        val state = dao.state() ?: return
        if (compatible(state) && state.revision == state.trainedRevision &&
            (runtime?.personalization?.model != null || state.weights == null && dao.count() == 0)
        ) return
        val snapshot = ready()
        if (access.canReadSms()) materialize(snapshot.personalization.fingerprints)
        else if (dao.pending(featureSpace, 0, 1).isNotEmpty()) return
        val feedback = dao.feedback(MAX_LEDGER)
        val senderPatterns = dao.senderPatterns(PalinAdaptiveModel.MAX_EXAMPLES)
        val model = withContext(Dispatchers.Default) {
            val examples = feedback.asReversed().mapNotNull { row ->
                currentCoroutineContext().ensureActive()
                if (row.featureSpace != featureSpace) return@mapNotNull null
                val sample = row.sample ?: return@mapNotNull null
                val vector = row.vector?.let { runCatching { PalinAdaptiveVector.decode(it) }.getOrNull() }
                    ?: return@mapNotNull null
                PalinAdaptiveExample(sample, row.spam, vector)
            }
            val senderExamples = senderPatterns.mapNotNull { pattern ->
                runCatching { PalinAdaptiveVector.decode(pattern.vector) }.getOrNull()?.let { pattern.sample to it }
            }.toMap()
            PalinAdaptiveModel.train(examples, senderExamples)
        }
        val old = decode(state) ?: PalinAdaptiveModel()
        val changed = model.changedKeys(old)
        val encoded = model.encode()
        lock.withLock {
            database.withTransaction {
                val current = dao.state() ?: return@withTransaction
                if (current.revision != state.revision || legacy.preferences()?.learning != true) return@withTransaction
                val rebound = !compatible(current)
                dao.saveState(current.copy(
                    trainedRevision = current.revision, baseVersion = PalinModel.RELEASE_VERSION, baseHash = PalinModel.SOURCE_SHA256,
                    featureVersion = PalinAdaptiveVector.VERSION, adaptiveVersion = PalinAdaptiveModel.VERSION,
                    weights = encoded, effective = model.effective, trainedAt = System.currentTimeMillis(),
                    indexedThrough = if (rebound) 0 else current.indexedThrough,
                ))
                enqueue(changed)
            }
            if (dao.state()?.trainedRevision == state.revision && dao.state()?.revision == state.revision &&
                legacy.preferences()?.learning == true
            ) publish(model)
        }
    }

    private suspend fun materialize(fingerprints: PalinFingerprints) {
        var after = 0L
        while (access.canReadSms()) {
            scheduler.yieldToIncoming()
            val page = dao.pending(featureSpace, after, HISTORY_BATCH)
            if (page.isEmpty()) return
            val rows = provider.messagesByIds(page.map(PalinFeedback::smsId))
            val extracted = extractFeatures(page, rows, fingerprints)
            database.withTransaction {
                for ((id, sample, training) in extracted) {
                    dao.saveFeatures(id, training, sample, 0, featureSpace)
                }
                if (access.canReadSms()) {
                    val complete = extracted.mapTo(HashSet()) { it.first }
                    for (feedback in page) {
                        if (feedback.id !in complete && feedback.featureSpace == null) {
                            dao.markUnavailable(feedback.id, featureSpace)
                        }
                    }
                }
            }
            after = page.last().id
            yield()
        }
    }

    private suspend fun extractFeatures(
        labels: List<PalinFeedback>, rows: Map<Long, SmsMessageRow>, fingerprints: PalinFingerprints,
    ) = withContext(Dispatchers.Default) {
        labels.mapNotNull { feedback ->
            currentCoroutineContext().ensureActive()
            val row = verified(rows[feedback.smsId], feedback, fingerprints) ?: return@mapNotNull null
            val sample = fingerprints.sample(row.body)
            val normalized = row.body.takeIf { it.length <= ClassificationText.MAX_LENGTH }?.let(PalinText::normalize).orEmpty()
            Triple(feedback.id, sample, PalinAdaptiveVector.from(normalized, fingerprints).encode())
        }
    }

    suspend fun index(results: List<AdaptiveSpamRepository.HistoryResult>, replace: Boolean = true) {
        if (results.isEmpty()) return
        if (replace) dao.clearCandidates(results.map { it.row.id })
        val candidates = results.flatMap { result ->
            result.palin?.candidateKeys.orEmpty().map { PalinCandidate(it, result.row.id) }
        }
        if (candidates.isNotEmpty()) dao.index(candidates)
    }

    private suspend fun enqueue(keys: Set<String>) {
        for (batch in keys.chunked(400)) dao.enqueue(batch)
    }

    private suspend fun reviewHistory() {
        if (!access.canReadSms()) return
        val fullHistory = legacy.preferences()?.history == true
        val start = ready()
        val model = start.personalization.model
        val keys = model?.changedKeys(PalinAdaptiveModel()).orEmpty()
        if (keys.isEmpty() && start.legacySalt == null && dao.scheduled(1).isEmpty()) return
        val upper = if (!fullHistory || keys.isEmpty()) 0L else provider.latestIncomingId()
        var savedRevision = contacts.revision.value
        var saved = contacts.savedNumbers()
        var retries = 0
        while (access.canReadSms() && (legacy.preferences()?.history == true) == fullHistory) {
            scheduler.yieldToIncoming()
            val revision = contacts.revision.value
            if (savedRevision != revision) {
                saved = contacts.savedNumbers()
                savedRevision = revision
            }
            val snapshot = ready()
            if (snapshot.epoch != start.epoch) return
            val scheduled = if (fullHistory) dao.scheduled(HISTORY_BATCH) else dao.scheduledLearned(HISTORY_BATCH)
            val legacyPending = if (fullHistory && scheduled.isEmpty() && snapshot.legacySalt != null) {
                legacy.pending(HISTORY_BATCH).map { it.smsId }
            } else emptyList()
            val cursor = dao.state()?.indexedThrough ?: 0
            val bootstrap = scheduled.isEmpty() && legacyPending.isEmpty() && cursor < upper
            val ids = if (bootstrap) provider.incomingIdPage(cursor, upper, HISTORY_BATCH) else scheduled.ifEmpty { legacyPending }
            if (ids.isEmpty() && (!bootstrap || provider.hasIncomingAfter(cursor, upper))) return
            val rows = provider.incomingMessages(ids)
            val results = withContext(Dispatchers.Default) {
                ids.mapNotNull { id ->
                    currentCoroutineContext().ensureActive()
                    val row = rows[id] ?: return@mapNotNull null
                    val decision = inspect(row.body, snapshot) ?: return@mapNotNull null
                    AdaptiveSpamRepository.HistoryResult(
                        ScanSms(row.id, row.address, row.body, row.date), decision.decision, decision.pattern, decision.palin,
                    )
                }
            }
            val prepared = if (bootstrap) results.filter { row -> row.palin?.candidateKeys.orEmpty().any { it in keys } } else results
            val applied = lock.withLock {
                if (scheduler.hasIncoming || snapshot.epoch != ready().epoch || (legacy.preferences()?.history == true) != fullHistory ||
                    !access.canReadSms() || contacts.revision.value != savedRevision
                ) return@withLock false
                if (provider.incomingMessages(ids) != rows) return@withLock false
                if (bootstrap && provider.incomingIdPage(cursor, upper, HISTORY_BATCH) != ids) return@withLock false
                database.withTransaction {
                    review(ids, prepared, saved)
                    if (bootstrap) {
                        index(results)
                        dao.advanceIndex(ids.lastOrNull() ?: upper)
                    }
                    dao.complete(ids)
                    if (legacyPending.isNotEmpty()) legacy.complete(legacyPending)
                    true
                }
            }
            if (applied) {
                retries = 0
            } else {
                if (snapshot.epoch != ready().epoch || ++retries >= 3) return
                delay(250)
            }
            yield()
        }
    }

    suspend fun history(before: Long): List<PalinFeedbackEntry> {
        val entries = dao.feedbackPage(before, HISTORY_BATCH)
        val verified = verifiedRows(entries, incomingOnly = false)
        return entries.map { PalinFeedbackEntry(it.id, it.spam, it.reviewedAt, verified[it.id]?.body) }
    }

    suspend fun verifiedRows(feedback: List<PalinFeedback>, incomingOnly: Boolean = true): Map<Long, SmsMessageRow> {
        if (!access.canReadSms()) return emptyMap()
        val fingerprints = ready().personalization.fingerprints
        val ids = feedback.map(PalinFeedback::smsId)
        val rows = if (incomingOnly) provider.incomingMessages(ids) else provider.messagesByIds(ids)
        return withContext(Dispatchers.Default) {
            feedback.mapNotNull { label -> verified(rows[label.smsId], label, fingerprints)?.let { label.id to it } }.toMap()
        }
    }

    private fun verified(row: SmsMessageRow?, feedback: PalinFeedback, fingerprints: PalinFingerprints): SmsMessageRow? =
        row?.takeIf {
            it.date == feedback.smsDate && fingerprints.message(it.id, it.date, it.address, it.body) == feedback.fingerprint
        }

    private companion object {
        const val HISTORY_BATCH = 64
        const val MAX_LEDGER = PalinAdaptiveModel.MAX_EXAMPLES
    }
}

private fun PalinDecisionRecord.exportContext(): String = JSONObject().apply {
    put("baseCategory", category)
    put("baseDecision", if (baseSpam) "spam" else "ham")
    put("baseProbability", baseProbability)
    put("adaptiveLogitDelta", adaptiveDelta)
    put("finalDecision", if (finalSpam) "spam" else "ham")
    put("reason", reason)
    put("protection", guard)
    put("decisionOrigin", origin)
    put("baseModelVersion", baseVersion)
    put("baseModelHash", baseHash)
    put("routingVersion", routingVersion)
}.toString()
