package org.persiansms.app.sms

import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticResult
import org.persiansms.app.diagnostics.DiagnosticStage
import org.persiansms.app.diagnostics.Diagnostics

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.telephony.SmsManager
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.persiansms.app.data.sms.BulkUnsubscribeDao
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.sms.UnsubscribeAttempt
import org.persiansms.app.data.sms.UnsubscribeBatch
import org.persiansms.app.data.sms.UnsubscribeCandidate
import org.persiansms.app.data.sms.UnsubscribeMatch
import org.persiansms.app.data.sms.UnsubscribeRecipient
import org.persiansms.app.data.sms.UnsubscribeSelection
import org.persiansms.app.data.sms.UnsubscribeScanInstruction
import org.persiansms.app.data.sms.UnsubscribeScanRow
import org.persiansms.app.data.sms.UnsubscribeScanState
import org.persiansms.app.data.sms.UnsubscribeSource
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.classifyOrNull
import java.util.UUID
import java.security.MessageDigest

internal const val BULK_UNSUBSCRIBE_PREFIX = "unsubscribe-"
internal const val BULK_UNSUBSCRIBE_PAGE = 30

internal enum class UnsubscribeControl { Pause, Resume, Cancel }

internal data class UnsubscribeScanSummary(val scanned: Int, val matching: Int, val rawSenders: Int)

internal data class UnsubscribeMessage(
    val id: Long,
    val date: Long,
    val body: String,
    val instruction: IntRange,
) {
    fun preview(): UnsubscribeMessage {
        var start = (instruction.first - 36).coerceAtLeast(0)
        var end = (start + 200).coerceAtMost(body.length)
        if (body[start].isLowSurrogate()) start--
        if (end < body.length && body[end].isLowSurrogate()) end++
        val prefix = if (start > 0) "…" else ""
        val text = body.substring(start, end).replace('\n', ' ').replace('\r', ' ')
        val suffix = if (end < body.length) "…" else ""
        return copy(
            body = prefix + text + suffix,
            instruction = (instruction.first - start + prefix.length)..(minOf(instruction.last, end - 1) - start + prefix.length),
        )
    }
}

internal data class UnsubscribeMessagePage(val messages: List<UnsubscribeMessage>, val next: SmsKey?)

internal data class UnsubscribeDestination(val sim: Int, val recipient: String)

internal data class UnsubscribeApproval(val selection: UnsubscribeSelection, val sim: SmsSimIdentity) {
    val destination: UnsubscribeDestination get() = UnsubscribeDestination(sim.id, selection.destinationKey)
}

internal class BulkUnsubscribeRepository(
    private val context: Context,
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val transport: SmsTransport,
) {
    private val dao = database.bulkUnsubscribe()
    private val control = Mutex()
    private val scanLock = Mutex()
    private val execution = Mutex()
    private val scanWorkers = Dispatchers.Default.limitedParallelism(2)
    private var recovered = false

    val progress = dao.progress().distinctUntilChanged()

    suspend fun settledProgress() = control.withLock {
        dao.finishDrained()
        progress.first()
    }

    fun review(after: UnsubscribeSource) = dao.review(after.sim, after.recipient, BULK_UNSUBSCRIBE_PAGE + 1).distinctUntilChanged()

    fun recipientCounts() = dao.recipientCounts().distinctUntilChanged()

    suspend fun selectionCatalog() = dao.selectionCatalog()

    val catalogChanges = dao.observeSelectionCatalog().distinctUntilChanged()
    val historyChanges = provider.unsubscribeChanges()

    suspend fun cachedSummary(): UnsubscribeScanSummary? = withContext(Dispatchers.IO) {
        control.withLock { recoverLocked() }
        scanLock.withLock {
            if (dao.scanState()?.let { it.version == SCAN_VERSION && it.checkedAt != null } == true) summary() else null
        }
    }

    suspend fun scan(): UnsubscribeScanSummary = withContext(Dispatchers.IO) {
        control.withLock { recoverLocked() }
        scanLock.withLock { refreshLocked(null) }
    }

    suspend fun refreshHistory(ids: Set<Long>?): UnsubscribeScanSummary = withContext(Dispatchers.IO) {
        scanLock.withLock { refreshLocked(ids) }
    }

    private suspend fun refreshLocked(ids: Set<Long>?): UnsubscribeScanSummary {
        check(access.snapshot().read)
        val current = dao.scanState()?.takeIf { it.version == SCAN_VERSION }
        val state = current ?: UnsubscribeScanState(version = SCAN_VERSION, checkedAt = null, salt = UUID.randomUUID().toString()).also {
            database.withTransaction {
                dao.clearScanRows()
                dao.clearCandidates()
                dao.clearMatches()
                dao.clearSenderEvidence()
                dao.clearProviderSends()
                dao.saveScanState(it)
            }
        }
        if (ids == null || state.checkedAt == null) {
            val checkedAt = System.currentTimeMillis()
            val through = provider.latestSmsId()
            var after = 0L
            while (after < through) {
                val page = provider.unsubscribeScanPage(after, through, SCAN_PAGE)
                if (page.isEmpty()) {
                    check(provider.unsubscribeScanPage(after, through, 1).isEmpty())
                    removeMissingRows(after, through, emptySet())
                    break
                }
                val next = page.last().message.id
                check(next > after)
                val pageIds = page.mapTo(hashSetOf()) { it.message.id }
                val cached = removeMissingRows(after, next, pageIds)
                updateScanRows(page, cached, state.salt)
                after = next
            }
            removeMissingRows(through, Long.MAX_VALUE, emptySet())
            dao.saveScanState(state.copy(checkedAt = checkedAt))
        } else {
            for (chunk in ids.chunked(SCAN_PAGE)) {
                updateScanRows(provider.unsubscribeScanRows(chunk), dao.scanRows(chunk), state.salt)
            }
        }
        return summary()
    }

    private suspend fun summary(): UnsubscribeScanSummary = dao.scanTotals().let {
        UnsubscribeScanSummary(it.scanned, it.matching, it.rawSenders)
    }

    private suspend fun removeMissingRows(from: Long, through: Long, present: Set<Long>): List<UnsubscribeScanRow> {
        var after = from
        val retained = mutableListOf<UnsubscribeScanRow>()
        while (after < through) {
            val cached = dao.scanRowsInRange(after, through, SCAN_PAGE)
            if (cached.isEmpty()) break
            retained += cached.filter { it.id in present }
            updateScanRows(emptyList(), cached.filter { it.id !in present }, "")
            after = cached.last().id
        }
        return retained
    }

    suspend fun previews(matches: List<UnsubscribeMatch>): Map<UnsubscribeMatch, UnsubscribeMessage> =
        withContext(Dispatchers.IO) { readMatches(matches).mapValues { (_, message) -> message.preview() } }

    suspend fun messageHistory(source: UnsubscribeSource, before: SmsKey?): UnsubscribeMessagePage = withContext(Dispatchers.IO) {
        scanLock.withLock {
            val matches = dao.matches(source.sim, source.recipient, before?.date ?: Long.MAX_VALUE, before?.id ?: Long.MAX_VALUE, HISTORY_PAGE + 1)
            val page = matches.take(HISTORY_PAGE)
            val next = if (matches.size > HISTORY_PAGE) page.last().let { SmsKey(it.sourceDate, it.sourceId) } else null
            UnsubscribeMessagePage(readMatches(page).values.toList(), next)
        }
    }

    private suspend fun readMatches(matches: List<UnsubscribeMatch>): Map<UnsubscribeMatch, UnsubscribeMessage> {
        val ids = matches.map(UnsubscribeMatch::sourceId).distinct()
        if (ids.isEmpty()) return emptyMap()
        val sources = provider.incomingScanMessages(ids)
        val state = dao.scanState()?.takeIf { it.version == SCAN_VERSION }
        val cached = dao.scanRows(ids).associateBy(UnsubscribeScanRow::id)
        val digest = MessageDigest.getInstance("SHA-256")
        val indexed = dao.indexedInstructions(ids).associateBy {
            it.candidate.let { row -> UnsubscribeMatch(row.sim, row.recipient, row.sourceDate, row.sourceId) }
        }
        return buildMap {
            for (match in matches) {
                val source = sources[match.sourceId]?.takeIf { it.date == match.sourceDate && (it.sim ?: -1) == match.sim } ?: continue
                val metadata = indexed[match]?.candidate
                val span = if (metadata != null && state != null &&
                    cached[source.id]?.fingerprint == fingerprint(UnsubscribeProviderRow(source, false, 0), state.salt, digest)
                ) {
                    metadata.spanStart until metadata.spanEnd
                } else {
                    val sender = unsubscribeSenderKey(source.address).orEmpty()
                    unsubscribeInstructions(source.body, source.address).firstOrNull {
                        candidate(source, match.sim, sender, it).recipient == match.recipient
                    }?.span ?: continue
                }
                put(match, UnsubscribeMessage(source.id, source.date, source.body, span))
            }
        }
    }

    suspend fun start(
        recipients: Collection<UnsubscribeApproval>,
        individual: UnsubscribeRecipient? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        require(recipients.isNotEmpty())
        require(individual == null || recipients.size == 1)
        scanLock.withLock {
            if (dao.scanState()?.let { it.version == SCAN_VERSION && it.checkedAt != null } != true) return@withContext false
            control.withLock {
                recoverLocked()
                val current = dao.batch()
                if (!access.snapshot().canSend || dao.hasInFlight() || (current != null && current.status in openStates)) {
                    return@withContext false
                }
                val bySource = recipients.associateBy { it.selection.key }
                if (bySource.size != recipients.size || recipients.map { it.destination }.toSet().size != recipients.size) {
                    return@withContext false
                }
                val approved = bySource.keys.groupBy(UnsubscribeSource::sim).flatMap { (sim, keys) ->
                    keys.chunked(APPROVAL_PAGE).flatMap { page ->
                        dao.eligibleCandidates(sim, page.map(UnsubscribeSource::recipient).toSet())
                    }
                }
                val subscriptions = activeSubscriptions()
                val requiredKind = if (individual == null) "bulk" else "individual"
                if (approved.size != recipients.size ||
                    approved.any { candidate ->
                        val approval = bySource.getValue(UnsubscribeSource(candidate.sim, candidate.recipient))
                        candidate.address != approval.selection.address || candidate.destinationKey != approval.selection.destinationKey ||
                            candidate.kind != requiredKind || !routeMatches(candidate.sim, approval.sim, subscriptions)
                    } ||
                    individual != null && approved.single().let {
                        it.sourceId != individual.sourceId || it.sourceDate != individual.sourceDate || it.sim != individual.sourceSim ||
                            it.spanStart != individual.spanStart || it.spanEnd != individual.spanEnd
                    }
                ) {
                    return@withContext false
                }
                for (candidate in approved) {
                    val approval = bySource.getValue(UnsubscribeSource(candidate.sim, candidate.recipient))
                    if (approval.sim.id != candidate.sim &&
                        !hasNewPromotion(approval.sim.id, candidate.destinationKey ?: return@withContext false, candidate.sourceKey)
                    ) {
                        return@withContext false
                    }
                }
                val token = UUID.randomUUID().toString()
                withContext(NonCancellable) {
                    database.withTransaction {
                        dao.saveBatch(UnsubscribeBatch(token = token, total = approved.size, status = "paused"))
                        var index = 0
                        for (page in approved.chunked(APPROVAL_PAGE)) {
                            dao.addAttempts(page.map { candidate ->
                                val sim = bySource.getValue(UnsubscribeSource(candidate.sim, candidate.recipient)).sim
                                UnsubscribeAttempt(
                                    "$BULK_UNSUBSCRIBE_PREFIX$token-${(index++).toString().padStart(10, '0')}",
                                    token, sim.id, checkNotNull(candidate.destinationKey), candidate.address, candidate.messageCount,
                                    sourceSim = candidate.sim,
                                    sourceKey = candidate.sourceKey, sourceId = candidate.sourceId, sourceDate = candidate.sourceDate,
                                    simSlot = sim.slot, simCardId = sim.cardId,
                                    kind = candidate.kind,
                                )
                            })
                        }
                    }
                    BulkUnsubscribeService.request(context, token, UnsubscribeControl.Resume)
                }
            }
        }
    }

    suspend fun change(action: UnsubscribeControl, foregroundToken: String? = null, operation: Long = 0): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        control.withLock {
            recoverLocked()
            val batch = dao.batch() ?: return@withLock false
            if (foregroundToken != null && batch.token != foregroundToken) return@withLock false
            when (action) {
                UnsubscribeControl.Pause -> dao.transition(batch.token, "running", "paused") == 1
                UnsubscribeControl.Resume -> {
                    if (batch.status != "paused" || !access.snapshot().canSend) return@withLock false
                    if (foregroundToken == null) return@withLock BulkUnsubscribeService.request(context, batch.token, action)
                    if (dao.next(batch.token)?.let { !routeMatches(it) } == true) {
                        dao.stop(batch.token, "sim_changed")
                        return@withLock false
                    }
                    if (dao.transition(batch.token, "paused", "running") != 1) {
                        return@withLock false
                    }
                    true
                }
                UnsubscribeControl.Cancel -> {
                    val cancelled = dao.cancel(batch.token)
                    if (cancelled && foregroundToken == null) {
                        BulkUnsubscribeService.request(context, batch.token, action)
                    }
                    cancelled
                }
            }
        }.also { accepted ->
            Diagnostics.record(
                DiagnosticKind.QUEUE_OPERATION, DiagnosticComponent.UNSUBSCRIBE, operationId = operation,
                stage = when (action) {
                    UnsubscribeControl.Pause -> DiagnosticStage.PAUSE
                    UnsubscribeControl.Resume -> DiagnosticStage.RESUME
                    UnsubscribeControl.Cancel -> DiagnosticStage.CANCEL
                },
                result = if (accepted) DiagnosticResult.OK else DiagnosticResult.REJECTED,
            )
        }
    }

    suspend fun runForeground(token: String, onReady: () -> Unit) = withContext(Dispatchers.IO) {
        execution.withLock {
            val operation = Diagnostics.operationId()
            try {
                val resumed = change(UnsubscribeControl.Resume, token, operation)
                onReady()
                if (resumed) runBatch(token, operation)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Diagnostics.record(
                    DiagnosticKind.QUEUE_OPERATION, DiagnosticComponent.UNSUBSCRIBE, error,
                    operationId = operation, stage = DiagnosticStage.DISPATCH, result = DiagnosticResult.FAILED,
                )
            } finally {
                onReady()
                withContext(NonCancellable) {
                    control.withLock {
                        if (dao.batch()?.let { it.token == token && (it.status == "running" || dao.hasInFlight()) } == true) {
                            dao.recover()
                        }
                    }
                }
            }
        }
    }

    private data class IndexedMessage(
        val row: UnsubscribeScanRow,
        val instructions: List<UnsubscribeScanInstruction>,
        val confirmation: Boolean,
    )

    private suspend fun updateScanRows(page: List<UnsubscribeProviderRow>, cached: List<UnsubscribeScanRow>, salt: String) {
        if (page.isEmpty() && cached.isEmpty()) return
        val byId = cached.associateBy(UnsubscribeScanRow::id)
        val changed = withContext(scanWorkers) {
            page.chunked(((page.size + 1) / 2).coerceAtLeast(1)).map { chunk ->
                async {
                    val digest = MessageDigest.getInstance("SHA-256")
                    chunk.mapNotNull { item ->
                        val fingerprint = fingerprint(item, salt, digest)
                        if (byId[item.message.id]?.fingerprint == fingerprint) null
                        else indexMessage(item, fingerprint, salt, digest)
                    }
                }
            }.awaitAll().flatten()
        }
        val present = page.mapTo(hashSetOf()) { it.message.id }
        val changedIds = changed.mapTo(hashSetOf()) { it.row.id }
        val old = cached.filter { it.id in changedIds || it.id !in present }
        val affectedIds = (changedIds + old.map(UnsubscribeScanRow::id)).toList()
        if (affectedIds.isEmpty()) return
        database.withTransaction {
            val instructions = changed.flatMap(IndexedMessage::instructions)
            val candidateKeys = dao.instructionKeys(affectedIds) +
                instructions.map { UnsubscribeSource(it.candidate.sim, it.candidate.recipient) }
            dao.deleteInstructions(affectedIds)
            dao.deleteScanRows(affectedIds)
            if (changed.isNotEmpty()) dao.saveScanRows(changed.map(IndexedMessage::row))
            if (instructions.isNotEmpty()) dao.saveInstructions(instructions)

            val affected = old + changed.map(IndexedMessage::row)
            for ((sim, rows) in affected.filter { !it.outgoing && it.recipient.isNotEmpty() }.groupBy(UnsubscribeScanRow::sim)) {
                val keys = rows.mapTo(hashSetOf(), UnsubscribeScanRow::recipient)
                dao.deleteEvidence(sim, keys)
                dao.rebuildEvidence(sim, keys)
            }
            for ((sim, rows) in affected.filter { it.outgoing && it.recipient.isNotEmpty() }.groupBy(UnsubscribeScanRow::sim)) {
                val keys = rows.mapTo(hashSetOf(), UnsubscribeScanRow::recipient)
                dao.deleteProviderSends(sim, keys)
                dao.rebuildProviderSends(sim, keys)
            }
            for ((sim, rows) in candidateKeys.groupBy(UnsubscribeSource::sim)) {
                val keys = rows.mapTo(hashSetOf(), UnsubscribeSource::recipient)
                dao.deleteCandidates(sim, keys)
                dao.rebuildCandidates(sim, keys)
            }
            for ((sim, rows) in affected.filter { !it.outgoing && it.recipient.isNotEmpty() }.groupBy(UnsubscribeScanRow::sim)) {
                dao.refreshRecommendations(sim, rows.mapTo(hashSetOf(), UnsubscribeScanRow::recipient))
            }
            for (item in changed) {
                val row = item.row
                if (item.confirmation && row.sim >= 0 && row.recipient.isNotEmpty()) {
                    dao.confirm(row.sim, row.recipient, row.id, row.date)
                }
            }
        }
    }

    private fun indexMessage(item: UnsubscribeProviderRow, fingerprint: String, salt: String, digest: MessageDigest): IndexedMessage {
        val message = item.message
        val sim = message.sim ?: -1
        val recipient = if (item.outgoing) {
            unsubscribeAddress(message.address)?.let(::unsubscribeRecipient).orEmpty()
        } else {
            unsubscribeSenderKey(message.address).orEmpty()
        }
        if (item.outgoing) {
            val row = UnsubscribeScanRow(message.id, fingerprint, sim, recipient, maxOf(message.date, item.sentAt), true,
                promotional = false, standalonePromotion = false, other = false, matching = false, rawSenderHash = null)
            return IndexedMessage(row, emptyList(), false)
        }
        val analysis = analyzeUnsubscribe(message.body, message.address)
        val decision = if (!analysis.confirmation && recipient.isNotEmpty()) {
            OfflineMessageClassifier.classifyOrNull(message.body, message.address)
        } else null
        val promotion = decision?.archive == true
        val matching = analysis.instructions.any { it.command == "11" }
        val row = UnsubscribeScanRow(
            message.id, fingerprint, sim, recipient, message.date, false,
            promotional = promotion || decision?.classification == Classification.MIXED_SERVICE_PROMOTION,
            standalonePromotion = promotion,
            other = !analysis.confirmation && !promotion && recipient.isNotEmpty(),
            matching = matching,
            rawSenderHash = message.address.takeIf { matching && it.isNotBlank() }?.let { digestHash(digest, salt, it) },
        )
        return IndexedMessage(
            row,
            analysis.instructions.map { candidate(message, sim, recipient, it) }.distinctBy(UnsubscribeCandidate::recipient)
                .map(::UnsubscribeScanInstruction),
            analysis.confirmation && unsubscribeAddress(message.address) != null,
        )
    }

    private fun fingerprint(item: UnsubscribeProviderRow, salt: String, digest: MessageDigest): String {
        val row = item.message
        val sentAt = if (item.outgoing) item.sentAt else 0L
        return digestHash(digest, salt, "${row.sim}|${row.date}|$sentAt|${item.outgoing}|${row.address.length}|${row.address}${row.body}")
    }

    private fun digestHash(digest: MessageDigest, salt: String, value: String): String {
        digest.update(salt.toByteArray())
        return android.util.Base64.encodeToString(digest.digest(value.toByteArray()), android.util.Base64.NO_WRAP)
    }

    private fun candidate(row: ScanSms, sim: Int, source: String, result: UnsubscribeInstruction): UnsubscribeCandidate {
        val kind = when (result.eligibility) {
            UnsubscribeEligibility.Bulk -> "bulk"
            UnsubscribeEligibility.Individual -> "individual"
            UnsubscribeEligibility.Review -> when (result.issue) {
                UnsubscribeIssue.UrlSuffix, UnsubscribeIssue.Conflicting -> "ambiguous"
                UnsubscribeIssue.NoReply -> "no_reply"
                UnsubscribeIssue.Alternative -> "alternative"
                else -> "invalid"
            }
        }
        val destination = result.destination?.let(::unsubscribeRecipient)
        val key = when (kind) {
            "bulk" -> checkNotNull(destination)
            "individual" -> "individual|${checkNotNull(destination)}|$source"
            else -> "review|$source|${row.id}|$kind"
        }
        return UnsubscribeCandidate(
            sim, key, result.destination.takeIf { result.eligibility != UnsubscribeEligibility.Review } ?: row.address, 1,
            destination.takeIf { result.eligibility != UnsubscribeEligibility.Review },
            source, row.address, row.id, row.date, result.span.first, result.span.last + 1, kind,
        )
    }

    private suspend fun runBatch(token: String, operation: Long) {
        val liveSends = LiveSends()
        while (true) {
            delay(SEND_INTERVAL)
            val started = if (operation != 0L) SystemClock.elapsedRealtime() else 0L
            val attempt = control.withLock { dispatchNext(token, liveSends, operation) } ?: return
            val sent = withTimeoutOrNull(SENT_TIMEOUT) {
                dao.attemptState(attempt.key).first { it != "sending" }
            }
            if (sent == null) dao.uncertain(attempt.key)
            if (Diagnostics.isEnabled()) Diagnostics.record(
                DiagnosticKind.QUEUE_OPERATION, DiagnosticComponent.UNSUBSCRIBE, operationId = operation,
                stage = DiagnosticStage.SEND,
                durationMs = if (started == 0L) null else SystemClock.elapsedRealtime() - started,
                result = when (sent) {
                    "sent" -> DiagnosticResult.OK
                    "failed" -> DiagnosticResult.FAILED
                    "skipped" -> DiagnosticResult.SKIPPED
                    else -> DiagnosticResult.TIMEOUT
                },
            )
            if (dao.finishDrained() == 1) return
        }
    }

    private suspend fun dispatchNext(token: String, liveSends: LiveSends, operation: Long): UnsubscribeAttempt? {
        dao.batch()?.takeIf { it.token == token && it.status == "running" } ?: return null
        val attempt = dao.next(token)
        if (attempt == null) {
            dao.finishDrained()
            return null
        }
        if (!access.snapshot().canSend) {
            dao.stop(token, "access")
            logQueueDispatch(operation, DiagnosticResult.DENIED)
            return null
        }
        if (!routeMatches(attempt)) {
            dao.stop(token, "sim_changed")
            logQueueDispatch(operation, DiagnosticResult.SIM_UNAVAILABLE)
            return null
        }
        val dialAddress = unsubscribeDialAddress(attempt.address)
        if (dialAddress == null) {
            dao.skip(attempt.key)
            logQueueDispatch(operation, DiagnosticResult.INVALID_DESTINATION)
            return attempt
        }
        var started = false
        try {
            val message = transport.send(dialAddress, "11", attempt.sim, attempt.key, validateSim = { routeMatches(attempt) }) {
                val through = recheck(attempt, dialAddress, liveSends) ?: return@send false
                if (!routeMatches(attempt)) throw SmsSimUnavailable()
                started = dao.begin(attempt.key, System.currentTimeMillis(), through) == 1
                started
            }
            if (message.delivery == SmsDelivery.Failed) {
                dao.uncertain(attempt.key)
                logQueueDispatch(operation, DiagnosticResult.FAILED)
                return null
            }
            logQueueDispatch(operation, DiagnosticResult.OK)
        } catch (_: SmsSendDeclined) {
            dao.skip(attempt.key)
            logQueueDispatch(operation, DiagnosticResult.SKIPPED)
        } catch (_: SmsSimUnavailable) {
            if (started) dao.stopForSimChange(attempt.key) else dao.stop(token, "sim_changed")
            logQueueDispatch(operation, DiagnosticResult.SIM_UNAVAILABLE)
            return null
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (started) dao.uncertain(attempt.key)
            else dao.stop(token, if (error is SecurityException) "access" else "verification")
            logQueueDispatch(operation, DiagnosticResult.FAILED, error)
            return null
        }
        return attempt
    }

    private fun logQueueDispatch(operation: Long, result: DiagnosticResult, error: Throwable? = null) {
        Diagnostics.record(
            DiagnosticKind.QUEUE_OPERATION, DiagnosticComponent.UNSUBSCRIBE, error,
            operationId = operation, stage = DiagnosticStage.DISPATCH, result = result,
        )
    }

    private suspend fun recheck(attempt: UnsubscribeAttempt, dialAddress: String, liveSends: LiveSends): Long? {
        val sourceId = attempt.sourceId ?: return null
        val source = sourceMessage(sourceId) ?: return null
        if (source.date != attempt.sourceDate || (source.sim ?: -1) != attempt.sourceSim ||
            unsubscribeSenderKey(source.address).orEmpty() != attempt.sourceKey ||
            !matchesApproval(source, attempt.kind, dialAddress)
        ) return null
        if (!hasNewPromotion(attempt.sim, attempt.recipient, attempt.sourceKey.orEmpty(), liveSends)) return null
        return provider.latestIncomingId()
    }

    private class LiveSends(
        var checkedAt: Long? = null,
        var cacheCheckedAt: Long? = null,
        val latest: MutableMap<UnsubscribeDestination, Long> = hashMapOf(),
    )

    private suspend fun hasNewPromotion(
        sim: Int, recipient: String, source: String, liveSends: LiveSends = LiveSends(),
    ): Boolean {
        val state = dao.scanState()?.takeIf { it.version == SCAN_VERSION }
        val now = System.currentTimeMillis()
        val accumulated = liveSends.cacheCheckedAt == state?.checkedAt && liveSends.latest.size < LIVE_SEND_LIMIT
        if (!accumulated) liveSends.latest.clear()
        val checkedAt = liveSends.checkedAt?.takeIf { accumulated } ?: state?.checkedAt
        val overlap = if (liveSends.checkedAt != null && accumulated) LIVE_OVERLAP else PROVIDER_OVERLAP
        var outgoing = SmsKey(((checkedAt ?: 0) - overlap).coerceAtLeast(0), 0)
        var observedBoundary: Long? = null
        while (true) {
            val page = provider.sentUnsubscribePage(outgoing, SCAN_PAGE)
            if (page.isEmpty()) break
            for (row in page) {
                val destination = unsubscribeSenderKey(row.address) ?: continue
                val key = UnsubscribeDestination(row.sim ?: -1, destination)
                if (destination == recipient && (row.sim == sim || row.sim == null)) {
                    observedBoundary = maxOf(observedBoundary ?: 0, row.date)
                }
                if (liveSends.latest.size < LIVE_SEND_LIMIT || key in liveSends.latest) {
                    liveSends.latest[key] = maxOf(liveSends.latest[key] ?: 0, row.date)
                }
            }
            val last = page.last()
            check(last.date > outgoing.date || last.date == outgoing.date && last.id > outgoing.id)
            outgoing = SmsKey(last.date, last.id)
        }
        liveSends.checkedAt = now
        liveSends.cacheCheckedAt = state?.checkedAt
        val boundary = listOfNotNull(
            dao.unsubscribeBoundary(sim, recipient),
            observedBoundary,
            liveSends.latest[UnsubscribeDestination(sim, recipient)],
            liveSends.latest[UnsubscribeDestination(-1, recipient)],
        ).maxOrNull() ?: return true
        var cursor = SmsKey(boundary, Long.MAX_VALUE)
        while (true) {
            val page = provider.incomingUnsubscribePage(sim, cursor, SCAN_PAGE)
            if (page.isEmpty()) return false
            val matching = page.filter { unsubscribeSenderKey(it.address) == source }
            if (matching.isNotEmpty()) {
                val cached = dao.scanRows(matching.map(ScanSms::id)).associateBy(UnsubscribeScanRow::id)
                val digest = MessageDigest.getInstance("SHA-256")
                if (matching.any { row ->
                        val indexed = cached[row.id]
                        if (state != null && indexed?.fingerprint == fingerprint(UnsubscribeProviderRow(row, false, 0), state.salt, digest)) {
                            indexed.standalonePromotion
                        } else {
                            !confirmsUnsubscribe(row.body) && OfflineMessageClassifier.classifyOrNull(row.body, row.address)?.archive == true
                        }
                    }) return true
            }
            val last = page.last()
            val next = SmsKey(last.date, last.id)
            check(next.date > cursor.date || next.date == cursor.date && next.id > cursor.id)
            cursor = next
        }
    }

    private suspend fun sourceMessage(id: Long): ScanSms? =
        provider.incomingScanPage(id - 1, id, 1, includeSim = true).singleOrNull()

    private fun matchesApproval(
        row: ScanSms,
        kind: String,
        dialAddress: String,
    ): Boolean {
        val eligibility = if (kind == "individual") UnsubscribeEligibility.Individual else UnsubscribeEligibility.Bulk
        return unsubscribeInstructions(row.body, row.address).any {
            it.command == "11" && it.eligibility == eligibility &&
                it.destination?.let(::unsubscribeDialAddress) == dialAddress
        }
    }

    private fun routeMatches(attempt: UnsubscribeAttempt): Boolean {
        val slot = attempt.simSlot ?: return false
        return routeMatches(attempt.sourceSim, SmsSimIdentity(attempt.sim, slot, attempt.simCardId), activeSubscriptions())
    }

    private fun routeMatches(source: Int, target: SmsSimIdentity, active: Map<Int, SmsSim>): Boolean =
        active[target.id]?.identity == target && (source == target.id || source !in active)

    private fun activeSubscriptions(): Map<Int, SmsSim> = try {
        access.activeSims().verifiedSubscriptions()
    } catch (_: SecurityException) {
        emptyMap()
    } catch (_: UnsupportedOperationException) {
        emptyMap()
    }

    private suspend fun recoverLocked() {
        if (!recovered) {
            dao.recover()
            recovered = true
        }
    }

    private companion object {
        const val SCAN_PAGE = 128
        const val SCAN_VERSION = UNSUBSCRIBE_PARSER_VERSION * 1_000 + OfflineMessageClassifier.VERSION
        const val PROVIDER_OVERLAP = 120_000L
        const val LIVE_OVERLAP = 2_000L
        const val LIVE_SEND_LIMIT = 1024
        const val HISTORY_PAGE = 20
        const val APPROVAL_PAGE = 200
        const val SEND_INTERVAL = 1_000L
        const val SENT_TIMEOUT = 120_000L
        val openStates = setOf("running", "paused", "stopped")
    }
}

internal suspend fun BulkUnsubscribeDao.recordUnsubscribeSent(key: String, result: Int) {
    val reason = when (result) {
        Activity.RESULT_OK,
        SmsManager.RESULT_ERROR_NULL_PDU, SmsManager.RESULT_INVALID_ARGUMENTS, SmsManager.RESULT_RIL_INVALID_ARGUMENTS,
        SmsManager.RESULT_INVALID_SMS_FORMAT, SmsManager.RESULT_RIL_INVALID_SMS_FORMAT,
        SmsManager.RESULT_ENCODING_ERROR, SmsManager.RESULT_RIL_ENCODING_ERR -> null

        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED, SmsManager.RESULT_RIL_REQUEST_RATE_LIMITED -> "rate"
        SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED, SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> "premium"

        SmsManager.RESULT_NETWORK_REJECT, SmsManager.RESULT_RIL_NETWORK_REJECT, SmsManager.RESULT_NETWORK_ERROR,
        SmsManager.RESULT_RIL_NETWORK_ERR, SmsManager.RESULT_RIL_NETWORK_NOT_READY, SmsManager.RESULT_RIL_ACCESS_BARRED,
        SmsManager.RESULT_ERROR_NO_SERVICE, SmsManager.RESULT_ERROR_RADIO_OFF, SmsManager.RESULT_RADIO_NOT_AVAILABLE,
        SmsManager.RESULT_RIL_RADIO_NOT_AVAILABLE, SmsManager.RESULT_RIL_NO_NETWORK_FOUND -> "network"

        SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE, SmsManager.RESULT_OPERATION_NOT_ALLOWED,
        SmsManager.RESULT_RIL_OPERATION_NOT_ALLOWED, SmsManager.RESULT_NO_DEFAULT_SMS_APP,
        SmsManager.RESULT_USER_NOT_ALLOWED -> "access"

        else -> "uncertain"
    }
    val state = when {
        result == Activity.RESULT_OK -> "sent"
        reason == "uncertain" -> "uncertain"
        else -> "failed"
    }
    recordSent(key, state, result, reason)
}
