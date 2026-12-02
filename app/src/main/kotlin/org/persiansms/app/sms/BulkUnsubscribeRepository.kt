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
import org.persiansms.app.data.sms.UnsubscribeRecipient
import org.persiansms.app.data.sms.UnsubscribeSelection
import org.persiansms.app.data.sms.UnsubscribeServiceSender
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.ProtectionSignal
import org.persiansms.app.sms.classification.classifyOrNull
import java.util.UUID

internal const val BULK_UNSUBSCRIBE_PREFIX = "unsubscribe-"
internal const val BULK_UNSUBSCRIBE_PAGE = 30

internal enum class UnsubscribeControl { Pause, Resume, Cancel }

internal data class UnsubscribeScanSummary(val scanned: Int, val matching: Int, val rawSenders: Int)

internal data class UnsubscribeSelectAll(
    val recipients: List<UnsubscribeSelection>,
    val refreshed: UnsubscribeScanSummary?,
)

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
    private var scannedThrough: Long? = null

    val progress = dao.progress().distinctUntilChanged()
    val reviewSims = dao.reviewSims().distinctUntilChanged()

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

    fun recipientCounts(sim: Int) = dao.recipientCounts(sim).distinctUntilChanged()

    suspend fun scan() = withContext(Dispatchers.IO) {
        control.withLock { recoverLocked() }
        scanLock.withLock { scanLocked() }
    }

    suspend fun selectAll(sim: Int) = withContext(Dispatchers.IO) {
        scanLock.withLock {
            val refreshed = if (scannedThrough != provider.latestIncomingId()) scanLocked() else null
            UnsubscribeSelectAll(dao.selectAll(sim), refreshed)
        }
    }

    private suspend fun scanLocked(): UnsubscribeScanSummary {
        scannedThrough = null
        check(access.snapshot().read)
        val through = provider.latestIncomingId()
        database.withTransaction {
            dao.clearCandidates()
            dao.clearServiceSenders()
        }
        val rawSenders = hashSetOf<String>()
        var scanned = 0
        var matching = 0
        var after = 0L
        while (after < through) {
            val page = provider.incomingScanPage(after, through, SCAN_PAGE, includeSim = true)
            if (page.isEmpty()) {
                check(!provider.hasIncomingAfter(after, through))
                break
            }
            matching += savePage(page, rawSenders)
            scanned += page.size
            after = page.last().id
        }
        database.withTransaction {
            dao.markMixedUse()
            dao.clearServiceSenders()
        }
        scannedThrough = through
        return UnsubscribeScanSummary(scanned, matching, rawSenders.size)
    }

    suspend fun excerpt(row: UnsubscribeRecipient): String? = withContext(Dispatchers.IO) {
        val id = row.sourceId ?: return@withContext null
        val source = sourceMessage(id)?.takeIf { (it.sim ?: -1) == row.sourceSim && it.date == row.sourceDate }
            ?: return@withContext null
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
        require(recipients.isNotEmpty())
        require(individual == null || recipients.size == 1)
        scanLock.withLock {
            if (scannedThrough == null) return@withContext false
            control.withLock {
                recoverLocked()
                val current = dao.batch()
                if (!canUse(sim) || dao.hasInFlight() || (current != null && current.status in openStates)) {
                    return@withContext false
                }
                val approved = recipients.keys.chunked(APPROVAL_PAGE).flatMap {
                    dao.approvedCandidates(sim, it.toSet())
                }
                val requiredKind = if (individual == null) "bulk" else "individual"
                val destinations = approved.mapNotNull(UnsubscribeCandidate::destinationKey).toSet()
                if (approved.associate { it.recipient to it.address } != recipients ||
                    destinations.size != approved.size ||
                    approved.any { it.kind != requiredKind } ||
                    individual != null && approved.single().let {
                        it.sourceId != individual.sourceId || it.sourceDate != individual.sourceDate || it.sim != individual.sourceSim ||
                            it.spanStart != individual.spanStart || it.spanEnd != individual.spanEnd
                    }
                ) {
                    return@withContext false
                }
                val token = UUID.randomUUID().toString()
                withContext(NonCancellable) {
                    database.withTransaction {
                        dao.saveBatch(UnsubscribeBatch(token = token, sim = sim, total = approved.size))
                        var index = 0
                        for (page in approved.chunked(APPROVAL_PAGE)) {
                            dao.addAttempts(page.map { candidate ->
                                UnsubscribeAttempt(
                                    "$BULK_UNSUBSCRIBE_PREFIX$token-${(index++).toString().padStart(10, '0')}",
                                    token, sim, checkNotNull(candidate.destinationKey), candidate.address, candidate.messageCount,
                                    sourceSim = candidate.sim,
                                    sourceKey = candidate.sourceKey, sourceId = candidate.sourceId, sourceDate = candidate.sourceDate,
                                    kind = candidate.kind,
                                )
                            })
                        }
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

    private suspend fun savePage(page: List<ScanSms>, rawSenders: MutableSet<String>): Int {
        val matches = mutableListOf<UnsubscribeCandidate>()
        val confirmations = mutableListOf<Pair<ScanSms, String>>()
        var matchingMessages = 0
        val sourceKeys = page.mapNotNull { unsubscribeSenderKey(it.address) }.toSet()
        val knownServiceSenders = if (sourceKeys.isEmpty()) emptySet() else dao.serviceSenders(sourceKeys).toSet()
        val serviceSenders = mutableSetOf<String>()
        for (row in page) {
            val source = unsubscribeSenderKey(row.address).orEmpty()
            if (source.isNotEmpty() && source !in knownServiceSenders && source !in serviceSenders && hasServiceEvidence(row)) {
                serviceSenders += source
            }
            val sim = row.sim ?: -1
            if (row.sim != null && confirmsUnsubscribe(row.body)) {
                unsubscribeAddress(row.address)?.let { confirmations += row to unsubscribeRecipient(it) }
            }
            val instructions = unsubscribeInstructions(row.body, row.address)
            if (instructions.any { it.command == "11" }) {
                matchingMessages++
                if (row.address.isNotBlank()) rawSenders += row.address
            }
            matches += instructions.map { candidate(row, sim, source, it) }.distinctBy(UnsubscribeCandidate::recipient)
        }
        if (matches.isEmpty() && confirmations.isEmpty() && serviceSenders.isEmpty()) return matchingMessages
        database.withTransaction {
            if (serviceSenders.isNotEmpty()) dao.saveServiceSenders(serviceSenders.map(::UnsubscribeServiceSender))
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

    private fun hasServiceEvidence(row: ScanSms): Boolean =
        OfflineMessageClassifier.classifyOrNull(row.body, row.address)?.protection?.any { it in serviceSignals } == true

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
        val dialAddress = unsubscribeDialAddress(attempt.address)
        if (dialAddress == null) {
            dao.skip(attempt.key)
            return attempt
        }
        var started = false
        try {
            val message = transport.send(dialAddress, "11", batch.sim, attempt.key) {
                val through = recheck(attempt, dialAddress) ?: return@send false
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

    private suspend fun recheck(attempt: UnsubscribeAttempt, dialAddress: String): Long? {
        val sourceId = attempt.sourceId ?: return null
        val source = sourceMessage(sourceId) ?: return null
        if (source.date != attempt.sourceDate || (source.sim ?: -1) != attempt.sourceSim ||
            unsubscribeSenderKey(source.address).orEmpty() != attempt.sourceKey ||
            !matchesApproval(source, attempt.kind, dialAddress)
        ) return null
        return provider.latestIncomingId()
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

    private fun canUse(sim: Int): Boolean = access.snapshot().canSend && access.resolveSim(sim) == sim

    private suspend fun recoverLocked() {
        if (!recovered) {
            dao.recover()
            recovered = true
        }
    }

    private companion object {
        const val SCAN_PAGE = 128
        const val APPROVAL_PAGE = 200
        const val SEND_INTERVAL = 1_000L
        const val SENT_TIMEOUT = 120_000L
        val openStates = setOf("running", "paused", "stopped")
        val serviceSignals = setOf(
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
