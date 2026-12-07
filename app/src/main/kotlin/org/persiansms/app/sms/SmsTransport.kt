package org.persiansms.app.sms

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Trace
import android.os.SystemClock
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticResult
import org.persiansms.app.diagnostics.DiagnosticStage
import org.persiansms.app.diagnostics.Diagnostics
import android.provider.Telephony.Sms.Intents
import android.provider.Telephony.TextBasedSmsColumns as Columns
import android.telephony.PhoneNumberUtils
import android.telephony.SmsMessage
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.AtomicFile
import androidx.core.content.IntentCompat
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.persiansms.app.data.sms.IncomingReceipt
import org.persiansms.app.data.sms.OutgoingRequest
import org.persiansms.app.data.sms.OutgoingSync
import org.persiansms.app.data.sms.SmsMetadataDatabase
import java.io.File
import java.io.IOException
import java.io.Serializable
import java.nio.file.Files
import java.security.MessageDigest
import org.persiansms.app.sms.classification.MessageClassifier
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.analyzeForRoutingOrNull
import java.util.Locale

internal const val MAX_OUTGOING_SMS_LENGTH = 255 * 160

internal class SmsTransport(
    private val context: Context,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val database: SmsMetadataDatabase,
    private val notifications: SmsNotifications,
    private val classificationLock: Mutex,
    private val adaptiveSpam: AdaptiveSpamRepository,
    private val classifier: MessageClassifier = OfflineMessageClassifier,
    private val submit: (SmsManager, String, ArrayList<String>, ArrayList<PendingIntent>, ArrayList<PendingIntent>) -> Unit = ::submitSms,
    private val historyScanScheduler: HistoryScanScheduler = HistoryScanScheduler(),
) {
    private val metadata = database.metadata()
    private val bulkUnsubscribe = database.bulkUnsubscribe()
    private val mutex = Mutex()
    private val recoveryMutex = Mutex()
    private var recoveryGeneration = 0L
    private var recoveredGeneration = -1L
    private val pendingDirectory = File(context.noBackupFilesDir, "incoming_sms")

    fun originalSubscription(id: Long): Int? = provider.messageSubscription(id)

    suspend fun analyzeIncoming(body: String, sender: String) = withContext(Dispatchers.Default) {
        classifier.analyzeForRoutingOrNull(body, sender)
    }

    suspend fun receive(intent: Intent): Boolean = withContext(Dispatchers.IO) {
        val rawPdus = IntentCompat.getSerializableExtra(intent, "pdus", Serializable::class.java) as? Array<*>
            ?: return@withContext false
        if (rawPdus.size !in 1..255 || rawPdus.any { it !is ByteArray || it.size !in 1..MAX_SMS_PDU_BYTES }) {
            return@withContext false
        }
        val parts = Intents.getMessagesFromIntent(intent).orEmpty()
        val first = parts.firstOrNull() ?: return@withContext false
        val sender = first.originatingAddress ?: return@withContext false
        if (parts.any { it.originatingAddress != sender || it.messageBody == null }) return@withContext false
        val subscriptionId = intent.incomingSubscription()
        val pdus = rawPdus.filterIsInstance<ByteArray>()
        if (pdus.size != parts.size) return@withContext false
        val key = fingerprint(listOf(subscriptionId.toString().toByteArray()) + pdus)
        val message = IncomingSms(
            key, sender, parts.joinToString("") { it.messageBody }, first.timestampMillis,
            System.currentTimeMillis(), subscriptionId,
        )
        historyScanScheduler.prioritizeIncoming {
            mutex.withLock {
                val pending = File(pendingDirectory, "$key.json")
                val journal = AtomicFile(pending)
                val exists = pending.hasJournal()
                val receiptChecked = if (exists) false else try {
                    if (metadata.receivedSmsId(key) != null) return@withLock
                    true
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    false
                }
                recoverOnInterrupt {
                    val operation = Diagnostics.operationId()
                    Diagnostics.measure(
                        DiagnosticKind.SMS_OPERATION, DiagnosticComponent.TRANSPORT, DiagnosticStage.RECEIVE, operation,
                        outcome = { stored -> if (stored) DiagnosticResult.OK else DiagnosticResult.RETRY },
                    ) {
                        val saved = if (exists) readPending(journal) else {
                            writeAtomically(pending, encode(message))
                            message
                        }
                        persist(saved, journal, recover = !receiptChecked, operation = operation)
                    }
                }
            }
        }
        true
    }

    suspend fun replayPending(): Boolean = withContext(Dispatchers.IO) {
        recoveryMutex.withLock {
            val generation = mutex.withLock { recoveryGeneration.takeUnless { it == recoveredGeneration } }
                ?: return@withLock true
            if (!access.isDefault() ||
                context.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED
            ) return@withLock true
            val incomingStored = try {
                replayIncoming()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                false
            }
            val outgoingStored = replayOutgoing()
            val complete = mutex.withLock {
                if (incomingStored && outgoingStored && generation == recoveryGeneration) {
                    recoveredGeneration = generation
                    true
                } else {
                    SmsRecoveryService.scheduleSms(context)
                    false
                }
            }
            if (!incomingStored || !outgoingStored) notifications.problem()
            complete
        }
    }

    private suspend fun replayIncoming(): Boolean {
        if (!pendingDirectory.exists()) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Files.newDirectoryStream(pendingDirectory.toPath()).use { entries ->
                return replayIncoming(entries.iterator().asSequence().map { it.fileName.toString() })
            }
        }
        val names = pendingDirectory.list() ?: throw IOException()
        return replayIncoming(names.asSequence())
    }

    private suspend fun replayIncoming(names: Sequence<String>): Boolean {
        var complete = true
        for (name in names) {
            val base = name.removeSuffix(".bak")
            if (!receiptFileName.matches(base)) continue
            val file = File(pendingDirectory, base)
            val stored = mutex.withLock {
                val journal = AtomicFile(file)
                if ((base != name && file.exists()) || !file.hasJournal()) return@withLock true
                try {
                    persist(readPending(journal), journal)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    false
                }
            }
            if (!stored) complete = false
            yield()
        }
        return complete
    }

    private suspend fun replayOutgoing(): Boolean {
        var after = 0L
        var complete = true
        do {
            val updates = mutex.withLock {
                val batch = metadata.pendingOutgoingUpdates(after, Long.MAX_VALUE, RECOVERY_BATCH)
                val synced = ArrayList<Long>(batch.size)
                for (update in batch) {
                    try {
                        syncOutgoing(update)
                        synced.add(update.smsId)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        complete = false
                    }
                }
                if (synced.isNotEmpty()) metadata.finishOutgoingUpdates(synced)
                batch
            }
            if (updates.isEmpty()) break
            after = updates.last().smsId
            yield()
        } while (updates.size == RECOVERY_BATCH)
        return complete
    }

    private suspend inline fun recoverOnInterrupt(schedule: Boolean = true, operation: () -> Boolean) {
        if (schedule) SmsRecoveryService.scheduleSms(context)
        var complete = false
        try {
            complete = operation()
        } finally {
            if (!complete) recoveryGeneration++
            else if (schedule && recoveryGeneration == recoveredGeneration) SmsRecoveryService.cancelSms(context)
        }
    }

    suspend fun send(
        address: String,
        body: String,
        selectedSim: Int?,
        requestKey: String,
        validateSim: (() -> Boolean)? = null,
        beforeSend: (suspend () -> Boolean)? = null,
    ): SmsMessageRow =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val normalized = requireNotNull(smsDestination(address))
                require(body.length <= MAX_OUTGOING_SMS_LENGTH && body.isNotBlank())
                access.requireSmsSend()
                val subscriptionId = access.resolveSim(selectedSim) ?: throw SmsSimUnavailable()
                val manager = access.manager(subscriptionId)
                val parts = manager.divideMessage(body)
                require(parts.size in 1..255)
                if (beforeSend?.invoke() == false) throw SmsSendDeclined()
                if (metadata.reserveSend(OutgoingRequest(requestKey)) == -1L) {
                    val prior = metadata.outgoingSmsId(requestKey)
                    return@withLock checkNotNull(prior?.let(provider::get))
                }
                val id = try {
                    provider.insertOutgoing(normalized, body, subscriptionId)
                } catch (error: Exception) {
                    withContext(NonCancellable) { metadata.releaseUnattachedSend(requestKey) }
                    throw error
                }
                try {
                    metadata.startSend(requestKey, id, parts.size)
                    val message = checkNotNull(provider.get(id))
                    val sent = ArrayList(parts.indices.map { callback(id, it, false, requestKey) })
                    val delivered = ArrayList(parts.indices.map { callback(id, it, true, requestKey) })
                    if (validateSim?.invoke() == false) throw SmsSimUnavailable()
                    access.requireSmsSend()
                    Diagnostics.measure(DiagnosticKind.SMS_OPERATION, DiagnosticComponent.TRANSPORT, DiagnosticStage.SEND) {
                        submit(manager, normalized, parts, sent, delivered)
                    }
                    message
                } catch (error: Exception) {
                    // Finish the local failure state before propagating cancellation to the caller.
                    withContext(NonCancellable) {
                        recoverOnInterrupt {
                            metadata.failUnsubmittedParts(id)
                            val stored = provider.updateOutgoing(id, Columns.MESSAGE_TYPE_FAILED, Columns.STATUS_NONE) == 1
                            if (stored) metadata.finishOutgoingUpdates(listOf(id))
                            stored
                        }
                    }
                    if (error is CancellationException || error is SmsSimUnavailable) throw error
                    Diagnostics.record(DiagnosticKind.SMS_SEND_FAILED, DiagnosticComponent.TRANSPORT, error)
                    checkNotNull(provider.get(id))
                }
            }
        }

    suspend fun recordStatus(intent: Intent, result: Int) = withContext(Dispatchers.IO) {
        val uri = intent.data?.takeIf { it.scheme == "persiansms" && it.authority == intent.action?.substringAfterLast('.') }
            ?: return@withContext
        val path = uri.pathSegments
        if (path.size !in 2..3) return@withContext
        val id = path[0].toLongOrNull()?.takeIf { it > 0 } ?: return@withContext
        val part = path[1].toIntOrNull()?.takeIf { it in 0 until 255 } ?: return@withContext
        mutex.withLock {
            val requestKey = path.getOrNull(2)
            if (metadata.outgoingRequestKey(id) != requestKey) return@withLock
            val sent = intent.action == SENT
            val success = when (intent.action) {
                SENT -> result == Activity.RESULT_OK
                DELIVERED -> deliveryResult(intent, result) ?: return@withLock
                else -> return@withLock
            }
            val canSync = access.isDefault()
            recoverOnInterrupt(schedule = canSync) {
                val changed = storeStatus(id, part, sent, success, result, requestKey)
                if (changed == 0) return@recoverOnInterrupt true
                if (Diagnostics.isEnabled()) Diagnostics.record(
                    when {
                        success -> DiagnosticKind.SMS_OPERATION
                        sent -> DiagnosticKind.SMS_SEND_FAILED
                        else -> DiagnosticKind.SMS_DELIVERY_FAILED
                    },
                    DiagnosticComponent.TRANSPORT,
                    stage = if (sent) DiagnosticStage.SEND else DiagnosticStage.DELIVERY,
                    result = when {
                        success -> DiagnosticResult.OK
                        !sent -> DiagnosticResult.FAILED
                        result == SmsManager.RESULT_ERROR_NO_SERVICE -> DiagnosticResult.NO_SERVICE
                        result == SmsManager.RESULT_ERROR_RADIO_OFF -> DiagnosticResult.RADIO_OFF
                        result == SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> DiagnosticResult.LIMIT
                        else -> DiagnosticResult.FAILED
                    },
                )
                if (!canSync) return@recoverOnInterrupt false
                val update = metadata.pendingOutgoingUpdates(id - 1, id, 1).singleOrNull()
                if (update != null) {
                    syncOutgoing(update)
                    metadata.finishOutgoingUpdates(listOf(id))
                }
                true
            }
        }
    }

    private suspend fun storeStatus(id: Long, part: Int, sent: Boolean, success: Boolean, result: Int, key: String?): Int {
        val store: suspend () -> Int = {
            if (sent) metadata.recordSent(id, part, success) else metadata.recordDelivery(id, part, success)
        }
        if (key == null || !key.startsWith(BULK_UNSUBSCRIBE_PREFIX) || part != 0) return store()
        return database.withTransaction {
            val changed = store()
            if (sent) bulkUnsubscribe.recordUnsubscribeSent(key, result)
            else bulkUnsubscribe.recordDelivery(key, success)
            changed
        }
    }

    private suspend fun syncOutgoing(update: OutgoingSync) {
        if (!update.failed && !update.submitted) return
        val id = update.smsId
        val previous = provider.get(id) ?: return
        if (previous.delivery == SmsDelivery.Received || previous.delivery == SmsDelivery.Draft) return
        if (update.failed) {
            check(provider.updateOutgoing(id, Columns.MESSAGE_TYPE_FAILED, Columns.STATUS_NONE, expectedDate = previous.date) == 1)
            if (previous.delivery != SmsDelivery.Failed &&
                metadata.outgoingRequestKey(id)?.startsWith(SmsNotificationActionReceiver.REPLY_KEY) == true
            ) notifications.replyFailed(previous.threadId)
        } else {
            val status = when {
                update.deliveryFailed -> Columns.STATUS_FAILED
                update.delivered -> Columns.STATUS_COMPLETE
                else -> Columns.STATUS_PENDING
            }
            val sentAt = if (previous.delivery == SmsDelivery.Sending) System.currentTimeMillis() else 0L
            check(provider.updateOutgoing(id, Columns.MESSAGE_TYPE_SENT, status, sentAt, previous.date) == 1)
        }
    }

    private suspend fun persist(
        message: IncomingSms, journal: AtomicFile, recover: Boolean = true, operation: Long = 0,
    ): Boolean {
        var storedId: Long? = null
        val complete = classificationLock.withLock {
            val receiptId = if (recover) metadata.receivedSmsId(message.key) else null
            val recovered = if (recover) provider.recoverIncoming(message) else null
            if (receiptId != null && recovered?.id != receiptId) return@withLock true
            val id = recovered?.id ?: traceSmsWork("PersianSMS.incomingTelephony") {
                Diagnostics.measure(DiagnosticKind.SMS_OPERATION, DiagnosticComponent.TELEPHONY, DiagnosticStage.PREPARE, operation) {
                    provider.insertIncoming(message)
                }
            }
            val inserted = recovered == null
            storedId = id
            val excluded = try {
                if (receiptId != null) {
                    metadata.notificationExcludedIds(listOf(id)).isNotEmpty()
                } else {
                    val palay = adaptiveSpam.palay?.takeIf { adaptiveSpam.usesPalay }
                    val history = palay?.let {
                        val snapshot = it.ready()
                        withContext(Dispatchers.Default) { it.inspect(message.body, snapshot) }
                    }
                    val analysis = if (palay == null) traceSmsWork("PersianSMS.incomingClassifier") {
                        analyzeIncoming(message.body, message.address)
                    } else null
                    val decision = history?.decision ?: analysis?.decision
                    if (decision == null) Diagnostics.record(
                        DiagnosticKind.CLASSIFIER_FAILED, DiagnosticComponent.CLASSIFIER,
                        operationId = operation, stage = DiagnosticStage.ROUTE,
                    )
                    val routed = adaptiveSpam.completeIncoming(
                        IncomingReceipt(message.key, id),
                        analysis,
                        message.address,
                        message.receivedAt.takeIf { inserted },
                        recoveredAt = message.receivedAt.takeUnless { inserted },
                        operation = operation,
                        classifierVersion = classifier.version,
                        palayDecision = history,
                        body = message.body,
                    )
                    if (decision != null) Diagnostics.record(
                        DiagnosticKind.CLASSIFIER_DECISION, DiagnosticComponent.CLASSIFIER,
                        decision = decision, archived = routed.takeIf { inserted },
                        operationId = operation, stage = DiagnosticStage.ROUTE, result = DiagnosticResult.OK,
                    )
                    routed
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Diagnostics.record(DiagnosticKind.SMS_RECEIVE_FAILED, DiagnosticComponent.TRANSPORT, error)
                null
            }
            if (excluded == false || (excluded == null && inserted)) {
                traceSmsWork("PersianSMS.incomingNotification") {
                    (recovered ?: provider.get(id))?.takeUnless(SmsMessageRow::read)?.let { notifications.incoming(it, operation) }
                }
            }
            excluded != null
        }
        val id = storedId
        if (id != null && message.subscriptionId >= 0) {
            try {
                if (confirmsUnsubscribe(message.body)) {
                    unsubscribeAddress(message.address)?.let { address ->
                        bulkUnsubscribe.confirm(message.subscriptionId, unsubscribeRecipient(address), id, message.receivedAt)
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            }
        }
        if (!complete) return false
        journal.delete()
        return !journal.baseFile.hasJournal()
    }

    private fun File.hasJournal(): Boolean = exists() || File("$path.bak").exists()

    private fun callback(id: Long, part: Int, delivery: Boolean, requestKey: String): PendingIntent {
        val action = if (delivery) DELIVERED else SENT
        val uri = Uri.Builder().scheme("persiansms").authority(action.substringAfterLast('.'))
            .appendPath(id.toString()).appendPath(part.toString()).appendPath(requestKey).build()
        val intent = Intent(action, uri, context, SmsStatusReceiver::class.java)
        val flags = when {
            !delivery -> PendingIntent.FLAG_IMMUTABLE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> PendingIntent.FLAG_MUTABLE
            else -> 0
        }
        return PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    private fun encode(value: IncomingSms): ByteArray =
        JSONObject().put("address", value.address).put("body", value.body)
            .put("sentAt", value.sentAt).put("receivedAt", value.receivedAt)
            .put("subscriptionId", value.subscriptionId).toString().toByteArray()

    private fun readPending(journal: AtomicFile): IncomingSms {
        val value = journal.openRead().use { input ->
            if (input.channel.size() > MAX_JOURNAL_BYTES) throw IOException()
            JSONObject(input.reader(Charsets.UTF_8).readText())
        }
        return IncomingSms(
            journal.baseFile.nameWithoutExtension, value.getString("address"), value.getString("body"),
            value.getLong("sentAt"), value.getLong("receivedAt"), value.getInt("subscriptionId"),
        )
    }

    private fun deliveryResult(intent: Intent, result: Int): Boolean? {
        if (result != Activity.RESULT_OK) return false
        val pdu = intent.getByteArrayExtra("pdu")?.takeIf { it.size in 1..MAX_SMS_PDU_BYTES } ?: return null
        val format = intent.getStringExtra("format")?.takeIf { it == "3gpp" || it == "3gpp2" } ?: return null
        val report = SmsMessage.createFromPdu(pdu, format) ?: return null
        val status = report.status
        return if (format == "3gpp2") {
            when {
                status == (2 shl 16) -> true
                ((status ushr 24) and 3) == 3 -> false
                else -> null
            }
        } else {
            when {
                status == 0 -> true
                status >= 64 -> false
                else -> null
            }
        }
    }

    private companion object {
        const val SENT = "org.persiansms.app.SMS_SENT"
        const val DELIVERED = "org.persiansms.app.SMS_DELIVERED"
        const val MAX_SMS_PDU_BYTES = 4096
        const val MAX_JOURNAL_BYTES = 255L * MAX_SMS_PDU_BYTES * 8 + 4096
        const val RECOVERY_BATCH = 32
        val receiptFileName = Regex("[a-f0-9]{64}\\.json")
    }
}

internal suspend inline fun <T> traceSmsWork(name: String, block: () -> T): T {
    val tracing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && Trace.isEnabled()
    val timing = Diagnostics.isEnabled()
    if (!tracing && !timing) return block()
    val started = if (timing) SystemClock.elapsedRealtime() else 0
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && tracing) Trace.beginAsyncSection(name, 0)
    try {
        return block()
    } finally {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && tracing) Trace.endAsyncSection(name, 0)
        if (timing) {
            val duration = SystemClock.elapsedRealtime() - started
            if (duration >= 250) {
                val component = when {
                    name.contains("history", ignoreCase = true) -> DiagnosticComponent.HISTORY
                    name.contains("classifier", ignoreCase = true) || name.contains("adaptive", ignoreCase = true) ->
                        DiagnosticComponent.CLASSIFIER
                    else -> DiagnosticComponent.TRANSPORT
                }
                Diagnostics.record(DiagnosticKind.SLOW_OPERATION, component, durationMs = duration)
            }
        }
    }
}

internal class SmsSimUnavailable : IllegalStateException()
internal class SmsSendDeclined : IllegalStateException()

private fun submitSms(
    manager: SmsManager,
    address: String,
    parts: ArrayList<String>,
    sent: ArrayList<PendingIntent>,
    delivered: ArrayList<PendingIntent>,
) {
    if (parts.size == 1) {
        manager.sendTextMessage(address, null, parts.single(), sent.single(), delivered.single())
    } else {
        manager.sendMultipartTextMessage(address, null, parts, sent, delivered)
    }
}

internal fun smsDestination(address: String): String? {
    val destination = address.trim()
    if (!destination.all { it.isDigit() || it in "+ -().\u00a0" }) return null
    if (destination.count { it == '+' } != if (destination.startsWith("+")) 1 else 0) return null
    return PhoneNumberUtils.normalizeNumber(destination).takeIf { it.any(Char::isDigit) }
}

internal fun Intent.incomingSubscription(): Int =
    getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, getIntExtra("subscription", -1))

internal fun fingerprint(parts: List<ByteArray>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (part in parts) {
        digest.update(java.nio.ByteBuffer.allocate(Int.SIZE_BYTES).putInt(part.size).array())
        digest.update(part)
    }
    return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
}

internal fun writeAtomically(file: File, bytes: ByteArray) {
    file.parentFile?.mkdirs()
    val atomic = AtomicFile(file)
    val stream = atomic.startWrite()
    try {
        stream.write(bytes)
        atomic.finishWrite(stream)
    } catch (error: IOException) {
        atomic.failWrite(stream)
        throw error
    }
}
