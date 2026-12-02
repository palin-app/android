package org.persiansms.app.sms

import android.app.Activity
import android.content.Context
import android.telephony.SmsManager
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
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
import org.persiansms.app.data.sms.UnsubscribeSenderEvidence
import org.persiansms.app.data.sms.UnsubscribeSource
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.classifyOrNull
import java.util.UUID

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

internal data class UnsubscribeSelectAll(
    val recipients: List<UnsubscribeSelection>,
    val refreshed: UnsubscribeScanSummary?,
)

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
    private val outgoingLock = Mutex()
    private val execution = Mutex()
    private var recovered = false
    private var scannedThrough: Long? = null
    private var outgoingCheckedAt: Long? = null
    private var scanSummary = UnsubscribeScanSummary(0, 0, 0)
    private val rawSenders = hashSetOf<String>()

    val progress = dao.progress().distinctUntilChanged()

    suspend fun settledProgress() = control.withLock {
        dao.finishDrained()
        progress.first()
    }

    fun review(after: UnsubscribeSource) = dao.review(after.sim, after.recipient, BULK_UNSUBSCRIBE_PAGE + 1).distinctUntilChanged()

    fun recipientCounts() = dao.recipientCounts().distinctUntilChanged()

    suspend fun selectionCatalog() = dao.selectionCatalog()

    val catalogChanges = dao.observeSelectionCatalog().distinctUntilChanged()
    val historyChanges = provider.changes()

    suspend fun scan() = withContext(Dispatchers.IO) {
        control.withLock { recoverLocked() }
        scanLock.withLock { scanLocked() }
    }

    suspend fun selectAll() = withContext(Dispatchers.IO) {
        scanLock.withLock {
            val refreshed = refreshLocked()
            UnsubscribeSelectAll(dao.selectionCatalog(), refreshed)
        }
    }

    private suspend fun scanLocked(): UnsubscribeScanSummary {
        scannedThrough = null
        check(access.snapshot().read)
        refreshProviderSends(full = true)
        rawSenders.clear()
        scanSummary = UnsubscribeScanSummary(0, 0, 0)
        database.withTransaction {
            dao.clearCandidates()
            dao.clearMatches()
            dao.clearSenderEvidence()
        }
        return extendScan(0, provider.latestIncomingId())
    }

    suspend fun refreshHistory(): UnsubscribeScanSummary? = withContext(Dispatchers.IO) {
        scanLock.withLock { refreshLocked() }
    }

    private suspend fun refreshLocked(): UnsubscribeScanSummary? {
        val after = scannedThrough ?: return null
        refreshProviderSends()
        val through = provider.latestIncomingId()
        return when {
            through > after -> extendScan(after, through)
            through < after -> scanLocked()
            else -> null
        }
    }

    private suspend fun extendScan(from: Long, through: Long): UnsubscribeScanSummary {
        var after = from
        var scanned = scanSummary.scanned
        var matching = scanSummary.matching
        while (after < through) {
            val page = provider.incomingScanPage(after, through, SCAN_PAGE, includeSim = true)
            if (page.isEmpty()) {
                check(!provider.hasIncomingAfter(after, through))
                break
            }
            matching += savePage(page, rawSenders)
            scanned += page.size
            after = page.last().id
            scannedThrough = after
            scanSummary = UnsubscribeScanSummary(scanned, matching, rawSenders.size)
        }
        dao.recommendPromotionalCandidates()
        scannedThrough = through
        return scanSummary
    }

    private suspend fun refreshProviderSends(full: Boolean = false) = outgoingLock.withLock {
        val now = System.currentTimeMillis()
        val checked = outgoingCheckedAt
        var cursor = SmsKey(if (full || checked == null) 0 else (checked - PROVIDER_OVERLAP).coerceAtLeast(0), 0)
        if (full || checked == null) dao.clearProviderSends()
        while (true) {
            val page = provider.sentUnsubscribePage(cursor, SCAN_PAGE)
            if (page.isEmpty()) break
            database.withTransaction {
                for (row in page) {
                    val address = unsubscribeAddress(row.address) ?: continue
                    dao.saveProviderSend(row.sim ?: -1, unsubscribeRecipient(address), row.date)
                }
            }
            val last = page.last()
            val next = SmsKey(last.date, last.id)
            check(next.date > cursor.date || next.date == cursor.date && next.id > cursor.id)
            cursor = next
        }
        outgoingCheckedAt = now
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
        val sources = provider.incomingScanMessages(matches.map(UnsubscribeMatch::sourceId).distinct())
        return buildMap {
            for (match in matches) {
                val source = sources[match.sourceId]?.takeIf { it.date == match.sourceDate && (it.sim ?: -1) == match.sim } ?: continue
                val sender = unsubscribeSenderKey(source.address).orEmpty()
                val instruction = unsubscribeInstructions(source.body, source.address).firstOrNull {
                    candidate(source, match.sim, sender, it).recipient == match.recipient
                } ?: continue
                put(match, UnsubscribeMessage(source.id, source.date, source.body, instruction.span))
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
            if (scannedThrough == null) return@withContext false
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
                        dao.candidates(sim, page.map(UnsubscribeSource::recipient).toSet())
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
                refreshProviderSends()
                for (candidate in approved) {
                    val approval = bySource.getValue(UnsubscribeSource(candidate.sim, candidate.recipient))
                    if (!hasNewPromotion(approval.sim.id, candidate.destinationKey ?: return@withContext false, candidate.sourceKey)) {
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

    suspend fun change(action: UnsubscribeControl, foregroundToken: String? = null): Boolean = withContext(Dispatchers.IO + NonCancellable) {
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
        }
    }

    suspend fun runForeground(token: String, onReady: () -> Unit) = withContext(Dispatchers.IO) {
        execution.withLock {
            try {
                val resumed = change(UnsubscribeControl.Resume, token)
                onReady()
                if (resumed) runBatch(token)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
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

    private suspend fun savePage(page: List<ScanSms>, rawSenders: MutableSet<String>): Int {
        val matches = mutableListOf<UnsubscribeCandidate>()
        val confirmations = mutableListOf<Pair<ScanSms, String>>()
        var matchingMessages = 0
        val evidence = mutableMapOf<UnsubscribeSource, UnsubscribeSenderEvidence>()
        for (row in page) {
            val source = unsubscribeSenderKey(row.address).orEmpty()
            val sim = row.sim ?: -1
            val confirmation = confirmsUnsubscribe(row.body)
            if (source.isNotEmpty() && !confirmation) {
                val key = UnsubscribeSource(sim, source)
                val prior = evidence[key]
                val decision = OfflineMessageClassifier.classifyOrNull(row.body, row.address)
                val promotional = decision?.archive == true
                evidence[key] = UnsubscribeSenderEvidence(
                    sim, source,
                    promotional = prior?.promotional == true || promotional ||
                        decision?.classification == Classification.MIXED_SERVICE_PROMOTION,
                    other = prior?.other == true || !promotional,
                    latestPromotion = if (promotional) maxOf(row.date, prior?.latestPromotion ?: 0) else prior?.latestPromotion,
                )
            }
            if (row.sim != null && confirmation) {
                unsubscribeAddress(row.address)?.let { confirmations += row to unsubscribeRecipient(it) }
            }
            val instructions = unsubscribeInstructions(row.body, row.address)
            if (instructions.any { it.command == "11" }) {
                matchingMessages++
                if (row.address.isNotBlank()) rawSenders += row.address
            }
            matches += instructions.map { candidate(row, sim, source, it) }.distinctBy(UnsubscribeCandidate::recipient)
        }
        if (matches.isEmpty() && confirmations.isEmpty() && evidence.isEmpty()) return matchingMessages
        database.withTransaction {
            for ((sim, rows) in evidence.values.groupBy(UnsubscribeSenderEvidence::sim)) {
                val keys = rows.mapTo(mutableSetOf(), UnsubscribeSenderEvidence::recipient)
                val previous = dao.senderEvidence(sim, keys).associateBy(UnsubscribeSenderEvidence::recipient)
                dao.saveSenderEvidence(rows.map { row ->
                    val prior = previous[row.recipient]
                    row.copy(
                        promotional = row.promotional || prior?.promotional == true,
                        other = row.other || prior?.other == true,
                        latestPromotion = listOfNotNull(row.latestPromotion, prior?.latestPromotion).maxOrNull(),
                    )
                })
            }
            if (matches.isNotEmpty()) {
                dao.saveMatches(matches.map { UnsubscribeMatch(it.sim, it.recipient, it.sourceDate, it.sourceId) })
            }
            for ((sim, rows) in matches.groupBy(UnsubscribeCandidate::sim)) {
                val byRecipient = rows.groupBy(UnsubscribeCandidate::recipient)
                val previous = dao.candidates(sim, byRecipient.keys).associateBy(UnsubscribeCandidate::recipient)
                dao.saveCandidates(byRecipient.map { (recipient, matching) ->
                    val prior = previous[recipient]
                    val latest = (matching + listOfNotNull(prior)).maxWith(
                        compareBy(UnsubscribeCandidate::sourceDate, UnsubscribeCandidate::sourceId),
                    )
                    latest.copy(messageCount = (prior?.messageCount ?: 0L) + matching.size)
                })
            }
            for ((row, recipient) in confirmations) {
                dao.confirm(checkNotNull(row.sim), recipient, row.id, row.date)
            }
        }
        return matchingMessages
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

    private suspend fun runBatch(token: String) {
        while (true) {
            delay(SEND_INTERVAL)
            val attempt = control.withLock { dispatchNext(token) } ?: return
            val sent = withTimeoutOrNull(SENT_TIMEOUT) {
                dao.attemptState(attempt.key).first { it != "sending" }
            }
            if (sent == null) dao.uncertain(attempt.key)
            if (dao.finishDrained() == 1) return
        }
    }

    private suspend fun dispatchNext(token: String): UnsubscribeAttempt? {
        dao.batch()?.takeIf { it.token == token && it.status == "running" } ?: return null
        val attempt = dao.next(token)
        if (attempt == null) {
            dao.finishDrained()
            return null
        }
        if (!access.snapshot().canSend) {
            dao.stop(token, "access")
            return null
        }
        if (!routeMatches(attempt)) {
            dao.stop(token, "sim_changed")
            return null
        }
        val dialAddress = unsubscribeDialAddress(attempt.address)
        if (dialAddress == null) {
            dao.skip(attempt.key)
            return attempt
        }
        var started = false
        try {
            val message = transport.send(dialAddress, "11", attempt.sim, attempt.key, validateSim = { routeMatches(attempt) }) {
                val through = recheck(attempt, dialAddress) ?: return@send false
                if (!routeMatches(attempt)) throw SmsSimUnavailable()
                started = dao.begin(attempt.key, System.currentTimeMillis(), through) == 1
                started
            }
            if (message.delivery == SmsDelivery.Failed) {
                dao.uncertain(attempt.key)
                return null
            }
        } catch (_: SmsSendDeclined) {
            dao.skip(attempt.key)
        } catch (_: SmsSimUnavailable) {
            if (started) dao.stopForSimChange(attempt.key) else dao.stop(token, "sim_changed")
            return null
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (started) dao.uncertain(attempt.key)
            else dao.stop(token, if (error is SecurityException) "access" else "verification")
            return null
        }
        return attempt
    }

    private suspend fun recheck(attempt: UnsubscribeAttempt, dialAddress: String): Long? {
        val sourceId = attempt.sourceId ?: return null
        val source = sourceMessage(sourceId) ?: return null
        if (source.date != attempt.sourceDate || (source.sim ?: -1) != attempt.sourceSim ||
            unsubscribeSenderKey(source.address).orEmpty() != attempt.sourceKey ||
            !matchesApproval(source, attempt.kind, dialAddress)
        ) return null
        refreshProviderSends()
        if (!hasNewPromotion(attempt.sim, attempt.recipient, attempt.sourceKey.orEmpty())) return null
        return provider.latestIncomingId()
    }

    private suspend fun hasNewPromotion(sim: Int, recipient: String, source: String): Boolean {
        val boundary = dao.unsubscribeBoundary(sim, recipient) ?: return true
        var cursor = SmsKey(boundary, Long.MAX_VALUE)
        while (true) {
            val page = provider.incomingUnsubscribePage(sim, cursor, SCAN_PAGE)
            if (page.isEmpty()) return false
            if (page.any { row ->
                    unsubscribeSenderKey(row.address) == source && !confirmsUnsubscribe(row.body) &&
                        OfflineMessageClassifier.classifyOrNull(row.body, row.address)?.archive == true
                }
            ) return true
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
        const val PROVIDER_OVERLAP = 120_000L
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
