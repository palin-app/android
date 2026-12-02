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
            val through = provider.latestIncomingId()
            dao.clearCandidates()
            var after = 0L
            while (after < through) {
                val page = provider.incomingScanPage(after, through, SCAN_PAGE, includeSim = true)
                if (page.isEmpty()) {
                    check(!provider.hasIncomingAfter(after, through))
                    break
                }
                savePage(page)
                after = page.last().id
            }
        }
    }

    suspend fun start(sim: Int, recipients: Map<String, String>): Boolean = withContext(Dispatchers.IO) {
        require(recipients.size in 1..BULK_UNSUBSCRIBE_MAX)
        scanLock.withLock {
            control.withLock {
                recoverLocked()
                val current = dao.batch()
                if (!canUse(sim) || dao.hasInFlight() || (current != null && current.status in openStates)) {
                    return@withContext false
                }
                val approved = dao.candidates(sim, recipients.keys)
                if (approved.associate { it.recipient to it.address } != recipients ||
                    dao.reservedRecipients(sim, recipients.keys).isNotEmpty()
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
                                token, sim, candidate.recipient, candidate.address, candidate.messageCount,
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
        for (row in page) {
            val sim = row.sim ?: continue
            val address = smsDestination(row.address)?.takeIf { it.length <= 21 } ?: continue
            val evidence = unsubscribeEvidence(row.body, address)
            val recipient = unsubscribeRecipient(address)
            if (evidence.confirmation) confirmations += row to recipient
            if (evidence.instruction && !evidence.confirmation) matches += UnsubscribeCandidate(sim, recipient, address, 1)
        }
        if (matches.isEmpty() && confirmations.isEmpty()) return
        database.withTransaction {
            for ((sim, rows) in matches.groupBy(UnsubscribeCandidate::sim)) {
                val byRecipient = rows.groupBy(UnsubscribeCandidate::recipient)
                val previous = dao.candidates(sim, byRecipient.keys).associateBy(UnsubscribeCandidate::recipient)
                dao.saveCandidates(byRecipient.map { (recipient, matching) ->
                    val prior = previous[recipient]?.messageCount ?: 0L
                    matching.last().copy(messageCount = prior + matching.size)
                })
            }
            for ((row, recipient) in confirmations) {
                dao.confirm(checkNotNull(row.sim), recipient, row.id, row.date)
            }
        }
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
        val through = provider.latestIncomingId()
        check(dao.begin(attempt.key, System.currentTimeMillis(), through) == 1)
        try {
            val message = transport.send(attempt.address, "11", batch.sim, attempt.key)
            if (message.delivery == SmsDelivery.Failed) {
                dao.uncertain(attempt.key)
                return null
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            dao.uncertain(attempt.key)
            return null
        }
        return attempt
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
