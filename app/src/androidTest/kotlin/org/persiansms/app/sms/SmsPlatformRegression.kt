package org.persiansms.app.sms

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Telephony.Sms
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.data.NotificationOption
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.json.JSONObject
import java.io.File

internal class SmsPlatformRegression(private val context: Context) {
    private val provider = SmsProvider(context)
    private val sender = "+15550100101"
    private val firstPart = "کد ورود آزمایشی شما: "
    private val secondPart = "۴۸۲۶۹۱. این کد را با کسی به اشتراک نگذارید."
    private val protectedBody = firstPart + secondPart
    private val promotion = "پیشنهاد ویژه خرید کفش ورزشی و پوشاک زمستانی با تخفیف ۴۰ درصد. همین حالا سفارش دهید https://example.invalid"
    private val outgoingBody = "آ".repeat(90)
    private val recoveredBody = "Journal recovery fixture"

    suspend fun run() {
        requireEmptyEmulator()
        val access = SmsAccessManager(context)
        check(access.snapshot().let { it.canSend && it.contacts && it.sims && it.notifications })
        val sim = access.activeSims().first()
        val settings = SettingsRepository(context)
        val previousPreviews = settings.load().notifications.previews
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val lock = Mutex()
        val journalContext = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir(): File = File(cacheDir, "sms-regression")
        }
        try {
            Room.inMemoryDatabaseBuilder(context, SmsMetadataDatabase::class.java).build().useDatabase { db ->
                val contacts = SmsContacts(context)
                val adaptive = AdaptiveSpamRepository(db, access, provider, contacts, lock, scope)
                adaptive.setHistory(false)
                val notifications = SmsNotifications(context, access, provider, db.metadata(), contacts, settings)
                val submissions = mutableListOf<String>()
                val transport = SmsTransport(journalContext, access, provider, db, notifications, lock, adaptive,
                    submit = { _, destination, parts, sent, delivered ->
                        check(destination == sender && parts.size == 2 && sent.size == 2 && delivered.size == 2)
                        submissions += parts.joinToString("")
                    },
                )
                val scanner = ClassificationRepository(db, access, provider, contacts, lock, scope, adaptive)
                settings.setNotificationOption(NotificationOption.Previews, true)
                val incoming = receiveMultipart(transport, sim.id)
                val backup = SmsBackupMessage(incoming.address, incoming.body, incoming.date, 0, 1, false, -1)
                val candidates = setOf(
                    backup.identity,
                    backup.copy(read = true, spam = true).identity,
                    backup.copy(date = incoming.date - 1).identity,
                    backup.copy(type = 2).identity,
                    backup.copy(body = "Different synthetic message").identity,
                )
                check(provider.backup.existingBackupMessages(candidates) == setOf(backup.identity))
                checkNotification(incoming, notifications, settings)
                checkOutgoingCallbacks(transport, sim)
                check(submissions == listOf(outgoingBody))
                checkHistory(scanner, db, sim.id)
                checkJournalRecovery(journalContext, transport, db, sim.id)
            }
        } finally {
            scope.cancel()
            withContext(NonCancellable) {
                settings.setNotificationOption(NotificationOption.Previews, previousPreviews)
                for (row in provider.messageWindow(null, newer = false, inclusive = false, limit = 8)) {
                    if (row.address == sender && row.body in setOf(protectedBody, promotion, outgoingBody, recoveredBody)) {
                        provider.deleteMessages(row.threadId, setOf(row.id))
                    }
                }
            }
        }
    }

    suspend fun largeHistory() = withContext(Dispatchers.IO) {
        requireEmptyEmulator()
        val resolver = context.contentResolver
        val columns = Sms.Inbox.CONTENT_URI
        val address = "+15550100102"
        val body = "PALIN large synthetic history fixture"
        val size = 4_096
        val batchSize = 128
        try {
            repeat(size / batchSize) { batch ->
                currentCoroutineContext().ensureActive()
                val values = Array(batchSize) { offset ->
                    ContentValues().apply {
                        put(Sms.ADDRESS, address)
                        put(Sms.BODY, body)
                        put(Sms.DATE, (batch * batchSize + offset) / 4L + 1)
                        put(Sms.READ, offset % 2)
                    }
                }
                check(resolver.bulkInsert(columns, values) == batchSize)
            }
            val started = SystemClock.elapsedRealtime()
            val retainedBefore = usedHeap()
            val ids = HashSet<Long>()
            var boundary: SmsKey? = null
            withTimeout(12_000) {
                do {
                    val page = provider.messageWindow(boundary, newer = false, inclusive = false, limit = batchSize)
                    check(page.size <= batchSize)
                    for (row in page) check(row.body == body && ids.add(row.id))
                    boundary = page.lastOrNull()?.key
                } while (page.size == batchSize)
            }
            check(ids.size == size)
            val elapsed = SystemClock.elapsedRealtime() - started
            val heapDelta = usedHeap() - retainedBefore
            android.util.Log.i("SmsRegression", "Paged $size synthetic rows in ${elapsed}ms; used-heap delta ${heapDelta / 1024} KiB")
            check(provider.unreadWindow(null, null, 0, batchSize).size == batchSize)
        } finally {
            resolver.delete(Sms.CONTENT_URI, "${Sms.ADDRESS}=? AND ${Sms.BODY}=?", arrayOf(address, body))
        }
    }

    private suspend fun requireEmptyEmulator() {
        check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "Emulator required" }
        check(provider.messageWindow(null, newer = false, inclusive = false, limit = 1).isEmpty()) {
            "Empty synthetic SMS provider required"
        }
    }

    private fun usedHeap(): Long = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }

    private suspend fun checkJournalRecovery(
        journalContext: Context,
        transport: SmsTransport,
        db: SmsMetadataDatabase,
        subscription: Int,
    ) {
        val key = "a".repeat(64)
        val journal = File(journalContext.noBackupFilesDir, "incoming_sms/$key.json")
        check(journal.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        journal.writeText(JSONObject().put("address", sender).put("body", recoveredBody)
            .put("sentAt", 200).put("receivedAt", 201).put("subscriptionId", subscription).toString())
        try {
            check(transport.replayPending())
            val id = checkNotNull(db.metadata().receivedSmsId(key))
            check(provider.get(id)?.body == recoveredBody && !journal.exists())
            check(transport.replayPending() && db.metadata().receivedSmsId(key) == id)
        } finally {
            journal.delete()
        }
    }

    private suspend fun receiveMultipart(transport: SmsTransport, subscription: Int): SmsMessageRow {
        check(!transport.receive(Intent().putExtra("pdus", arrayOf(ByteArray(4097)))))
        val intent = Intent().putExtra("format", "3gpp").putExtra("subscription", subscription)
            .putExtra("pdus", arrayOf(pdu(firstPart, 1), pdu(secondPart, 2)))
        check(transport.receive(intent))
        check(transport.receive(intent))
        val row = provider.messageWindow(null, newer = false, inclusive = false, limit = 2).single()
        check(row.body == protectedBody && row.address == sender && !row.read)
        check(transport.originalSubscription(row.id) == subscription)
        return row
    }

    private suspend fun checkNotification(row: SmsMessageRow, notifications: SmsNotifications, settings: SettingsRepository) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val active = awaitNotification(manager, row.threadId, protectedBody)
        check(active.number == 1)
        check(active.contentView == null)
        check(active.extras.getString(Notification.EXTRA_TEMPLATE) == Notification.MessagingStyle::class.java.name)
        check(active.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() == protectedBody)
        check(active.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() != protectedBody)
        check(active.actions.any { !it.remoteInputs.isNullOrEmpty() })
        check(active.actions.any { it.title == notifications.localizedContext().getText(R.string.sms_copy_otp) })
        check(manager.activeNotifications.none { it.tag in setOf("sms-conversations-summary", "sms-launcher-badge") })
        settings.setNotificationOption(NotificationOption.Previews, false)
        notifications.reconcile(refresh = true)
        val redacted = awaitNotification(manager, row.threadId, notifications.localizedContext().getString(R.string.sms_notification_body))
        check(redacted.actions.none { it.title == notifications.localizedContext().getText(R.string.sms_copy_otp) })
        check(redacted.actions.any { !it.remoteInputs.isNullOrEmpty() })
        notifications.markRead(row.threadId, row.id, row.id, replied = false)
        check(provider.get(row.id)?.read == true)
    }

    private suspend fun awaitNotification(manager: NotificationManager, threadId: Long, preview: String): Notification {
        repeat(50) {
            val active = manager.activeNotifications.firstOrNull { it.tag == "sms-thread-$threadId" }?.notification
            if (active?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() == preview) return active
            delay(40)
        }
        error("Notification did not update")
    }

    private suspend fun checkOutgoingCallbacks(transport: SmsTransport, sim: SmsSim) {
        check(smsDestination("https://example.invalid") == null)
        check(smsDestination(sender) == sender)
        val key = "simulated-multipart"
        val row = transport.send(sender, outgoingBody, sim.id, key)
        val id = row.id
        check(row.delivery == SmsDelivery.Sending && transport.originalSubscription(id) == sim.id)
        check(transport.send(sender, outgoingBody, sim.id, key).id == id)
        fun report(action: String, part: Int, requestKey: String?) = Intent("org.persiansms.app.$action")
            .setData(Uri.Builder().scheme("persiansms").authority(action)
                .appendPath(id.toString()).appendPath(part.toString()).apply { requestKey?.let(::appendPath) }.build())
        transport.recordStatus(report("SMS_SENT", 0, "wrong-key"), Activity.RESULT_OK)
        check(provider.get(id)?.delivery == SmsDelivery.Sending)
        transport.recordStatus(report("SMS_SENT", 0, null), Activity.RESULT_CANCELED)
        check(provider.get(id)?.delivery == SmsDelivery.Sending)
        transport.recordStatus(report("SMS_SENT", 0, key), Activity.RESULT_OK)
        check(provider.get(id)?.delivery == SmsDelivery.Sending)
        transport.recordStatus(report("SMS_SENT", 1, key), Activity.RESULT_OK)
        check(provider.get(id)?.delivery == SmsDelivery.DeliveryPending)
        transport.recordStatus(report("SMS_DELIVERED", 1, key), Activity.RESULT_CANCELED)
        check(provider.get(id)?.delivery == SmsDelivery.DeliveryFailed)
    }

    private suspend fun checkHistory(scanner: ClassificationRepository, db: SmsMetadataDatabase, subscription: Int) {
        val id = provider.insertIncoming(IncomingSms("history", sender, promotion, 0, 100, subscription))
        val dao = db.classifications()
        dao.saveScan(SmsScan(version = OfflineMessageClassifier.VERSION, upperId = id))
        scanner.stop(ScanStatus.PAUSED)
        check(dao.scan()?.status == ScanStatus.PAUSED)
        scanner.start()
        val complete = scanner.observeScan().first { it?.status != null && it.status != ScanStatus.RUNNING }
        check(complete?.status == ScanStatus.COMPLETE)
        val metadata = db.metadata()
        check(metadata.archivedIds(listOf(id)) == listOf(id))
        metadata.restore(listOf(id))
        check(metadata.archivedIds(listOf(id)).isEmpty())
        check(!metadata.canAutoArchive(id))
        check(provider.get(id)?.body == promotion)
    }

    private fun pdu(text: String, segment: Int): ByteArray {
        val digits = sender.drop(1)
        val address = (digits + "F").chunked(2).map { it.reversed().toInt(16).toByte() }.toByteArray()
        val payload = byteArrayOf(5, 0, 3, 42, 2, segment.toByte()) + text.toByteArray(Charsets.UTF_16BE)
        val timestamp = byteArrayOf(0x62, 0x21, 0x20, 0x21, 0, 0, 0)
        return byteArrayOf(0, 0x40, digits.length.toByte(), 0x91.toByte()) + address +
            byteArrayOf(0, 8) + timestamp + payload.size.toByte() + payload
    }
}
