package org.persiansms.app.sms

import android.app.Activity
import android.telephony.SmsManager
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.persiansms.app.data.sms.BulkUnsubscribeDao
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.sms.UnsubscribeAttempt
import org.persiansms.app.data.sms.UnsubscribeBatch
import org.persiansms.app.data.sms.UnsubscribeCandidate
import org.persiansms.app.data.sms.UnsubscribeHistory
import org.persiansms.app.data.sms.UnsubscribeRecipient
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.ProtectionSignal
import org.persiansms.app.sms.classification.classifyOrNull
import java.util.UUID

internal const val BULK_UNSUBSCRIBE_PREFIX = "unsubscribe-"
internal const val BULK_UNSUBSCRIBE_MAX = 100
internal const val BULK_UNSUBSCRIBE_PAGE = 30

internal enum class UnsubscribeControl { Pause, Resume, Cancel }

internal class BulkUnsubscribeRepository(
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val transport: SmsTransport,
    scope: CoroutineScope,
) {
    private val dao = database.bulkUnsubscribe()
    private val control = Mutex()
    private val scanLock = Mutex()
    private val runRequests = Channel<String>(Channel.CONFLATED)
    private var recovered = false
    private var reviewedThrough: Long? = null

    val progress = dao.progress().distinctUntilChanged()
    val attemptedSims = dao.attemptedSims().distinctUntilChanged()

    init {
        scope.launch {
            for (token in runRequests) {
                try {
                    runBatch(token)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    control.withLock {
                        recovered = false
                        try {
                            recoverLocked()
                        } catch (recoveryError: Exception) {
                            if (recoveryError is CancellationException) throw recoveryError
                        }
                    }
                }
            }
        }
    }

    fun review(sim: Int, after: String) = dao.review(sim, after, BULK_UNSUBSCRIBE_PAGE + 1).distinctUntilChanged()

    suspend fun scan() = withContext(Dispatchers.IO) {
        control.withLock { recoverLocked() }
        scanLock.withLock {
            check(access.snapshot().read)
            reviewedThrough = null
            val through = provider.latestSmsId()
            val now = System.currentTimeMillis()
            database.withTransaction {
                dao.clearCandidates()
                dao.clearHistory()
            }
            val recent = walkHistory(0, through, incoming = true) { savePage(it) }
            val outgoing = walkHistory(0, through, incoming = false) { page ->
                val commands = page.mapNotNull(::outgoingCommand).distinct()
                if (commands.isNotEmpty()) dao.saveHistory(commands)
            }
            check(recent && outgoing)
            database.withTransaction {
                dao.excludeProtected()
                dao.excludeOutgoing()
                dao.excludeExpired(now - INSTRUCTION_MAX_AGE, now)
                dao.clearHistory()
            }
            reviewedThrough = through
        }
    }

    suspend fun excerpt(sim: Int, row: UnsubscribeRecipient): String? = withContext(Dispatchers.IO) {
        val id = row.sourceId ?: return@withContext null
        val source = sourceMessage(id)?.takeIf { it.sim == sim && it.date == row.sourceDate } ?: return@withContext null
        val start = row.spanStart ?: return@withContext null
        val end = row.spanEnd ?: return@withContext null
        if (start !in source.body.indices || end !in (start + 1)..source.body.length) return@withContext null
        source.body.substring(start, minOf(source.body.length, end + 100, start + 320))
    }

    suspend fun start(
        sim: Int,
        recipients: Map<String, String>,
        individual: UnsubscribeRecipient? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        require(recipients.size in 1..BULK_UNSUBSCRIBE_MAX)
        require(individual == null || recipients.size == 1)
        scanLock.withLock {
            val through = reviewedThrough ?: return@withContext false
            control.withLock {
                recoverLocked()
                val current = dao.batch()
                if (!canUse(sim) || dao.hasInFlight() || (current != null && current.status in openStates)) {
                    return@withContext false
                }
                val approved = dao.candidates(sim, recipients.keys)
                val requiredKind = if (individual == null) "bulk" else "individual"
                val destinations = approved.mapNotNull(UnsubscribeCandidate::destinationKey).toSet()
                val attemptKeys = destinations + destinations.filter { it.startsWith("+") }.map { "00" + it.substring(1) }
                val now = System.currentTimeMillis()
                if (approved.associate { it.recipient to it.address } != recipients ||
                    destinations.size != approved.size ||
                    approved.any { it.kind != requiredKind || !isFresh(it.sourceDate, now) } ||
                    individual != null && approved.single().let {
                        it.sourceId != individual.sourceId || it.sourceDate != individual.sourceDate ||
                            it.spanStart != individual.spanStart || it.spanEnd != individual.spanEnd
                    } ||
                    dao.reservedRecipients(sim, attemptKeys).isNotEmpty()
                ) {
                    return@withContext false
                }
                val token = UUID.randomUUID().toString()
                withContext(NonCancellable) {
                    database.withTransaction {
                        dao.saveBatch(UnsubscribeBatch(token = token, sim = sim, total = approved.size))
                        dao.addAttempts(approved.mapIndexed { index, candidate ->
                            UnsubscribeAttempt(
                                "$BULK_UNSUBSCRIBE_PREFIX$token-${index.toString().padStart(3, '0')}",
                                token, sim, checkNotNull(candidate.destinationKey), candidate.address, candidate.messageCount,
                                sourceKey = candidate.sourceKey, sourceId = candidate.sourceId, sourceDate = candidate.sourceDate,
                                reviewedThrough = through, kind = candidate.kind,
                            )
                        })
                    }
                    runRequests.trySend(token)
                }
                true
            }
        }
    }

    suspend fun change(action: UnsubscribeControl): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        control.withLock {
            recoverLocked()
            val batch = dao.batch() ?: return@withLock false
            when (action) {
                UnsubscribeControl.Pause -> dao.transition(batch.token, "running", "paused") == 1
                UnsubscribeControl.Resume -> {
                    if (!canUse(batch.sim) || dao.transition(batch.token, "paused", "running") != 1) {
                        return@withLock false
                    }
                    runRequests.trySend(batch.token)
                    true
                }
                UnsubscribeControl.Cancel -> dao.cancel(batch.token)
            }
        }
    }

    private suspend fun savePage(page: List<ScanSms>) {
        val matches = mutableListOf<UnsubscribeCandidate>()
        val confirmations = mutableListOf<Pair<ScanSms, String>>()
        val sourceKeys = page.mapNotNull { unsubscribeSenderKey(it.address) }.toSet()
        val protectedSources = if (sourceKeys.isEmpty()) emptySet() else dao.protectedKeys(sourceKeys).toSet()
        val protectedOnPage = mutableSetOf<String>()
        for (row in page) {
            val source = unsubscribeSenderKey(row.address) ?: continue
            if (source !in protectedSources && source !in protectedOnPage && isProtected(row)) protectedOnPage += source
            val sim = row.sim ?: continue
            if (confirmsUnsubscribe(row.body)) {
                unsubscribeAddress(row.address)?.let { confirmations += row to unsubscribeRecipient(it) }
                continue
            }
            matches += unsubscribeInstructions(row.body, row.address)
                .map { candidate(row, sim, source, it) }.distinctBy(UnsubscribeCandidate::recipient)
        }
        if (matches.isEmpty() && confirmations.isEmpty() && protectedOnPage.isEmpty()) return
        database.withTransaction {
            if (protectedOnPage.isNotEmpty()) dao.saveHistory(protectedOnPage.map { UnsubscribeHistory(it, -1, "protected") })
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
    }

    private fun candidate(row: ScanSms, sim: Int, source: String, result: UnsubscribeInstruction): UnsubscribeCandidate {
        val kind = when (result.eligibility) {
            UnsubscribeEligibility.Bulk -> "bulk"
            UnsubscribeEligibility.Individual -> "individual"
            UnsubscribeEligibility.Review -> when (result.issue) {
                UnsubscribeIssue.UrlSuffix, UnsubscribeIssue.Conflicting -> "ambiguous"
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

    private fun outgoingCommand(row: ScanSms): UnsubscribeHistory? =
        unsubscribeAddress(row.address)?.takeIf { isUnsubscribeReply(row.body) }?.let {
            UnsubscribeHistory(unsubscribeRecipient(it), row.sim ?: -1, "outgoing")
        }

    private fun isProtected(row: ScanSms): Boolean {
        val result = OfflineMessageClassifier.classifyOrNull(row.body, row.address) ?: return true
        return result.protection.any { it in protectedSignals }
    }

    private suspend fun walkHistory(
        start: Long,
        through: Long,
        incoming: Boolean,
        maxRows: Int = Int.MAX_VALUE,
        consume: suspend (List<ScanSms>) -> Unit,
    ): Boolean {
        var after = start
        var count = 0
        while (after < through) {
            val page = if (incoming) provider.incomingScanPage(after, through, SCAN_PAGE, includeSim = true)
            else provider.unsubscribeOutgoingPage(after, through, SCAN_PAGE)
            if (page.isEmpty()) {
                return if (incoming) !provider.hasIncomingAfter(after, through)
                else !provider.hasUnsubscribeOutgoingAfter(after, through)
            }
            if (page.size > maxRows - count) return false
            consume(page)
            count += page.size
            after = page.last().id
        }
        return true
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
        val batch = dao.batch()?.takeIf { it.token == token && it.status == "running" } ?: return null
        val attempt = dao.next(token)
        if (attempt == null) {
            dao.finishDrained()
            return null
        }
        if (!canUse(batch.sim)) {
            dao.stop(token, "access")
            return null
        }
        var started = false
        try {
            val message = transport.send(attempt.address, "11", batch.sim, attempt.key) {
                val through = recheck(attempt) ?: return@send false
                started = dao.begin(attempt.key, System.currentTimeMillis(), through) == 1
                started
            }
            if (message.delivery == SmsDelivery.Failed) {
                dao.uncertain(attempt.key)
                return null
            }
        } catch (_: SmsSendDeclined) {
            dao.skip(attempt.key)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (started) dao.uncertain(attempt.key)
            else dao.stop(token, if (error is SmsSimUnavailable || error is SecurityException) "access" else "verification")
            return null
        }
        return attempt
    }

    private suspend fun recheck(attempt: UnsubscribeAttempt): Long? {
        val sourceId = attempt.sourceId ?: return null
        val sourceKey = attempt.sourceKey ?: return null
        val reviewed = attempt.reviewedThrough ?: return null
        val now = System.currentTimeMillis()
        val through = provider.latestSmsId()
        if (through < reviewed) return null
        val source = sourceMessage(sourceId) ?: return null
        if (source.date != attempt.sourceDate || source.sim != attempt.sim || !isFresh(source.date, now) ||
            unsubscribeSenderKey(source.address) != sourceKey || isProtected(source) || !matchesApproval(source, attempt)
        ) return null

        val threadId = provider.get(sourceId)?.threadId ?: return null
        val newerSource = provider.unsubscribeNewerIncoming(sourceId, through, threadId, attempt.sim, MAX_SOURCE_RECHECK + 1)
        if (newerSource.any { unsubscribeSenderKey(it.address) == sourceKey && sourceConflicts(it, attempt) }) return null
        check(newerSource.size <= MAX_SOURCE_RECHECK && !provider.hasNewerUnsubscribeIncoming(
            newerSource.lastOrNull()?.id ?: sourceId, through, threadId, attempt.sim,
        ))

        var unsafe = false
        val incomingComplete = walkHistory(reviewed, through, incoming = true, maxRows = MAX_RECHECK_ROWS, consume = { page ->
            if (!unsafe) unsafe = page.any { row ->
                val sender = unsubscribeSenderKey(row.address)
                when (sender) {
                    sourceKey, attempt.recipient -> isProtected(row) ||
                        (row.sim == attempt.sim && sender == sourceKey && row.id > sourceId && sourceConflicts(row, attempt))
                    else -> false
                }
            }
        })
        if (unsafe) return null
        check(incomingComplete)
        val outgoingComplete = walkHistory(reviewed, through, incoming = false, maxRows = MAX_RECHECK_ROWS, consume = { page ->
            if (!unsafe) unsafe = page.any { row ->
                (row.sim == attempt.sim || row.sim == null) &&
                    outgoingCommand(row)?.recipient == attempt.recipient
            }
        })
        if (unsafe) return null
        check(outgoingComplete && provider.latestSmsId() == through)
        return through
    }

    private fun sourceConflicts(row: ScanSms, attempt: UnsubscribeAttempt): Boolean {
        if (declaresNoSmsReplies(row.body) && attempt.kind == "bulk") return true
        val instructions = unsubscribeInstructions(row.body, row.address)
        return instructions.isNotEmpty() && !matchesApproval(row, attempt, instructions)
    }

    private suspend fun sourceMessage(id: Long): ScanSms? =
        provider.incomingScanPage(id - 1, id, 1, includeSim = true).singleOrNull()

    private fun matchesApproval(
        row: ScanSms,
        attempt: UnsubscribeAttempt,
        instructions: List<UnsubscribeInstruction> = unsubscribeInstructions(row.body, row.address),
    ): Boolean {
        val eligibility = if (attempt.kind == "individual") UnsubscribeEligibility.Individual else UnsubscribeEligibility.Bulk
        return instructions.any {
            it.command == "11" && it.eligibility == eligibility && it.destination == attempt.address
        }
    }

    private fun isFresh(date: Long, now: Long) = date in (now - INSTRUCTION_MAX_AGE)..now

    private fun canUse(sim: Int): Boolean = access.snapshot().canSend && access.resolveSim(sim) == sim

    private suspend fun recoverLocked() {
        if (!recovered) {
            dao.recover()
            recovered = true
        }
    }

    private companion object {
        const val SCAN_PAGE = 128
        const val MAX_RECHECK_ROWS = 512
        const val MAX_SOURCE_RECHECK = 128
        const val INSTRUCTION_MAX_AGE = 30L * 24 * 60 * 60 * 1_000
        const val SEND_INTERVAL = 1_000L
        const val SENT_TIMEOUT = 120_000L
        val openStates = setOf("running", "paused", "stopped")
        val protectedSignals = setOf(
            ProtectionSignal.AUTHENTICATION, ProtectionSignal.FINANCIAL, ProtectionSignal.SECURITY, ProtectionSignal.SERVICE,
        )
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
