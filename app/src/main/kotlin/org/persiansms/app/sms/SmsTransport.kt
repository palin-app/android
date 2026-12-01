package org.persiansms.app.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Trace
import android.provider.Telephony.Sms.Intents
import android.provider.Telephony.TextBasedSmsColumns as Columns
import android.telephony.PhoneNumberUtils
import android.telephony.SmsMessage
import android.telephony.SubscriptionManager
import android.util.AtomicFile
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.persiansms.app.data.sms.IncomingReceipt
import org.persiansms.app.data.sms.OutgoingRequest
import org.persiansms.app.data.sms.SmsMetadataDao
import java.io.File
import java.io.IOException
import java.io.Serializable
import java.security.MessageDigest
import org.persiansms.app.sms.classification.MessageClassifier
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.analyzeOrNull
import java.util.Locale

internal const val MAX_OUTGOING_SMS_LENGTH = 255 * 160

internal class SmsTransport(
    private val context: Context,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val metadata: SmsMetadataDao,
    private val notifications: SmsNotifications,
    private val classificationLock: Mutex,
    private val adaptiveSpam: AdaptiveSpamRepository,
    private val classifier: MessageClassifier = OfflineMessageClassifier,
) {
    private val mutex = Mutex()
    private val pendingDirectory = File(context.noBackupFilesDir, "incoming_sms")

    fun originalSubscription(id: Long): Int? = provider.messageSubscription(id)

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
        mutex.withLock {
            val pending = File(pendingDirectory, "$key.json")
            val journal = AtomicFile(pending)
            val saved = if (pending.exists() || File(pending.path + ".bak").exists()) {
                readPending(pending)
            } else {
                if (receivedId(key) != null) return@withLock
                writeAtomically(pending, encode(message))
                message
            }
            SmsRecoveryService.schedule(context)
            persist(saved, journal, recover = saved !== message)
        }
        true
    }

    suspend fun replayPending(): Boolean = withContext(Dispatchers.IO) {
        val state = access.snapshot()
        if (!state.held || !state.read) return@withContext true
        mutex.withLock {
            var stored = true
            val files = pendingDirectory.listFiles().orEmpty()
            val names = files.map { it.name.removeSuffix(".bak") }
                .filter(receiptFileName::matches)
                .distinct()
            for (name in names) {
                val file = File(pendingDirectory, name)
                try {
                    if (!persist(readPending(file), AtomicFile(file))) stored = false
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    stored = false
                    notifications.problem()
                }
            }
            for (id in metadata.pendingOutgoingUpdates()) {
                syncOutgoing(id)
            }
            stored
        }
    }

    suspend fun send(address: String, body: String, selectedSim: Int?, requestKey: String): SmsMessageRow =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val normalized = requireNotNull(smsDestination(address))
                require(body.length <= MAX_OUTGOING_SMS_LENGTH && body.isNotBlank())
                check(access.snapshot().canSend)
                val subscriptionId = access.resolveSim(selectedSim) ?: throw SmsSimUnavailable()
                val manager = access.manager(subscriptionId)
                val parts = manager.divideMessage(body)
                require(parts.size in 1..255)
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
                    if (parts.size == 1) {
                        manager.sendTextMessage(normalized, null, parts.single(), sent.single(), delivered.single())
                    } else {
                        manager.sendMultipartTextMessage(normalized, null, parts, sent, delivered)
                    }
                    message
                } catch (error: Exception) {
                    // Finish the local failure state before propagating cancellation to the caller.
                    withContext(NonCancellable) {
                        metadata.failUnsubmittedParts(id)
                        provider.updateOutgoing(id, Columns.MESSAGE_TYPE_FAILED, Columns.STATUS_NONE)
                        metadata.finishOutgoingUpdate(id)
                    }
                    if (error is CancellationException) throw error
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
            if (path.size == 3 && metadata.outgoingRequestKey(id) != path[2]) return@withLock
            when (intent.action) {
                SENT -> metadata.recordSent(id, part, result == Activity.RESULT_OK)
                DELIVERED -> deliveryResult(intent, result)?.let { metadata.recordDelivery(id, part, it) }
                else -> return@withLock
            }
            if (!access.isDefault()) return@withLock
            syncOutgoing(id)
        }
    }

    private suspend fun syncOutgoing(id: Long) {
        val parts = metadata.parts(id)
        if (parts.none { it.syncPending }) return
        val previous = provider.get(id)
        if (previous == null || previous.delivery == SmsDelivery.Received || previous.delivery == SmsDelivery.Draft) {
            metadata.finishOutgoingUpdate(id)
            return
        }
        if (parts.any { it.sent == false }) {
            provider.updateOutgoing(id, Columns.MESSAGE_TYPE_FAILED, Columns.STATUS_NONE)
            if (previous.delivery != SmsDelivery.Failed &&
                metadata.outgoingRequestKey(id)?.startsWith(SmsNotificationActionReceiver.REPLY_KEY) == true
            ) notifications.replyFailed(previous.threadId)
        } else if (parts.all { it.sent == true || it.delivered != null }) {
            val status = when {
                parts.any { it.delivered == false } -> Columns.STATUS_FAILED
                parts.all { it.delivered == true } -> Columns.STATUS_COMPLETE
                else -> Columns.STATUS_PENDING
            }
            val sentAt = if (previous.delivery == SmsDelivery.Sending) System.currentTimeMillis() else 0L
            provider.updateOutgoing(id, Columns.MESSAGE_TYPE_SENT, status, sentAt)
        }
        metadata.finishOutgoingUpdate(id)
    }

    private suspend fun persist(message: IncomingSms, journal: AtomicFile, recover: Boolean = true): Boolean {
        val complete = classificationLock.withLock {
            val receiptId = receivedId(message.key)
            if (receiptId != null && provider.recoverIncoming(message) != receiptId) return@withLock true
            var inserted = false
            val id = receiptId ?: traceSmsWork("PersianSMS.incomingTelephony") {
                (if (recover) provider.recoverIncoming(message) else null)
                    ?: provider.insertIncoming(message).also { inserted = true }
            }
            val excluded = try {
                if (receiptId != null) {
                    metadata.notificationExcludedIds(listOf(id)).isNotEmpty()
                } else {
                    val analysis = traceSmsWork("PersianSMS.incomingClassifier") {
                        withContext(Dispatchers.Default) { classifier.analyzeOrNull(message.body, message.address) }
                    }
                    adaptiveSpam.completeIncoming(
                        IncomingReceipt(message.key, id),
                        analysis,
                        message.address,
                        message.receivedAt.takeIf { inserted },
                        recoveredAt = message.receivedAt.takeUnless { inserted },
                    )
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
            if (excluded == false || (excluded == null && inserted)) {
                traceSmsWork("PersianSMS.incomingNotification") {
                    provider.get(id)?.takeUnless(SmsMessageRow::read)?.let { notifications.incoming(it) }
                }
            }
            excluded != null
        }
        if (complete) journal.delete()
        return complete
    }

    private suspend fun receivedId(key: String): Long? = try {
        metadata.receivedSmsId(key)
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        null
    }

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

    private fun readPending(file: File): IncomingSms {
        val value = JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8))
        return IncomingSms(
            file.nameWithoutExtension, value.getString("address"), value.getString("body"),
            value.getLong("sentAt"), value.getLong("receivedAt"), value.getInt("subscriptionId"),
        )
    }

    private fun deliveryResult(intent: Intent, result: Int): Boolean? {
        if (result != Activity.RESULT_OK) return false
        val pdu = intent.getByteArrayExtra("pdu") ?: return null
        val format = intent.getStringExtra("format") ?: return null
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
        val receiptFileName = Regex("[a-f0-9]{64}\\.json")
    }
}

internal suspend inline fun <T> traceSmsWork(name: String, block: () -> T): T {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !Trace.isEnabled()) return block()
    Trace.beginAsyncSection(name, 0)
    try {
        return block()
    } finally {
        Trace.endAsyncSection(name, 0)
    }
}

internal class SmsSimUnavailable : IllegalStateException()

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
