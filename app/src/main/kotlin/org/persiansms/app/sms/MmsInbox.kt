package org.persiansms.app.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.telephony.SmsManager
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.data.sms.SmsMetadataDao
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.UUID

internal const val MMS_RETRY_AFTER_MILLIS = 15 * 60 * 1000L

class MmsFileProvider : FileProvider()

internal data class MmsPreview(val text: String, val image: Bitmap?)

internal class MmsInbox(
    private val context: Context,
    private val access: SmsAccessManager,
    private val metadata: SmsMetadataDao,
    private val notifications: SmsNotifications,
) {
    private val mutex = Mutex()
    private val notices = File(context.noBackupFilesDir, "mms_notices")
    private val downloads = File(context.filesDir, "mms/downloads")
    private val draftImages = File(context.noBackupFilesDir, "mms_draft_images")

    fun observe() = metadata.observeMms()

    suspend fun stageImage(uri: Uri): String = withContext(Dispatchers.IO) {
        require(uri.scheme == "content" && !uri.authority.isNullOrEmpty() &&
            uri.authority != "${context.packageName}.mms-files")
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)
        require(mime == null || mime.startsWith("image/"))
        // Inspect and decode the same bounded snapshot. A provider can return different bytes on a second open.
        val source = resolver.openInputStream(uri)?.use { it.readBounded(MAX_PICKED_IMAGE_BYTES) }
        val image = requireNotNull(source?.let(::decodeImage))
        try {
            val bytes = ByteArrayOutputStream()
            var quality = 88
            do {
                bytes.reset()
                check(image.compress(Bitmap.CompressFormat.JPEG, quality, bytes))
                quality -= 12
            } while (bytes.size() > MAX_DRAFT_IMAGE_BYTES && quality >= 28)
            require(bytes.size() <= MAX_DRAFT_IMAGE_BYTES)
            val id = UUID.randomUUID().toString()
            writeAtomically(draftImage(id), bytes.toByteArray())
            id
        } finally {
            image.recycle()
        }
    }

    suspend fun removeDraftImage(id: String) = withContext(Dispatchers.IO) { draftImage(id).delete() }

    suspend fun send(address: String, body: String, image: String, subscriptionId: Int, requestKey: String): Boolean =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                check(access.snapshot().canSend)
                val destination = requireNotNull(smsDestination(address))
                val key = "out-$requestKey"
                val previous = metadata.mms(key)
                if (previous != null) return@withLock previous.state in setOf("sending", "sent")
                require(body.length <= MAX_TEXT_LENGTH)
                val draft = draftImage(image).inputStream().use { it.readBounded(MAX_DRAFT_IMAGE_BYTES) }
                val pdu = MmsPdu.send(destination, body, requireNotNull(draft), requestKey)
                val manager = access.manager(subscriptionId)
                val limit = manager.carrierConfigValues.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, DEFAULT_MESSAGE_LIMIT)
                require(pdu.size <= (limit.takeIf { it > 0 } ?: DEFAULT_MESSAGE_LIMIT))
                val attempt = UUID.randomUUID().toString()
                val now = System.currentTimeMillis()
                writeAtomically(outbound(key), pdu)
                metadata.rememberMms(MmsRecord(key, now, subscriptionId, "sending", attempt, now))
                submit(manager, key, attempt)
            }
        }

    suspend fun retrySend(key: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(access.snapshot().canSend)
            val record = metadata.mms(key)?.takeIf(MmsRecord::outgoing) ?: return@withLock false
            val subscription = access.resolveSim(record.subscriptionId) ?: access.resolveSim(null)
                ?: throw SmsSimUnavailable()
            if (!outbound(key).isFile) return@withLock false
            val attempt = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            if (metadata.retryMmsSend(key, attempt, now, now - MMS_RETRY_AFTER_MILLIS) == 0) return@withLock false
            submit(access.manager(subscription), key, attempt)
        }
    }

    private suspend fun submit(manager: SmsManager, key: String, attempt: String): Boolean = try {
        val content = FileProvider.getUriForFile(context, "${context.packageName}.mms-files", outbound(key))
        val data = Uri.Builder().scheme("persiansms").authority("mms-send").appendPath(key).appendPath(attempt).build()
        val intent = Intent(context, MmsResultReceiver::class.java).setData(data)
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val callback = PendingIntent.getBroadcast(context, 0, intent, flags)
        manager.sendMultimediaMessage(context, content, null, null, callback)
        true
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        metadata.finishMmsDownload(key, attempt, "send_failed")
        false
    }

    suspend fun completeSend(key: String, attempt: String, result: Int, response: ByteArray?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val record = metadata.mms(key) ?: return@withLock
            if (!record.outgoing || record.state != "sending" || record.attempt != attempt) return@withLock
            val sent = result == Activity.RESULT_OK && (response == null || response.isEmpty() ||
                response.size <= MAX_NOTICE_BYTES && MmsPdu.responseAccepted(response))
            metadata.finishMmsDownload(key, attempt, if (sent) "sent" else "send_failed")
            if (!sent) notifications.mmsSendFailed(key)
        }
    }

    suspend fun preview(key: String): MmsPreview? = withContext(Dispatchers.IO) {
        val record = metadata.mms(key) ?: return@withContext null
        val source = messageFile(record)?.takeIf { it.isFile && it.length() in 1L..MAX_RECEIVED_BYTES.toLong() }
            ?: return@withContext null
        val pdu = source.inputStream().use { it.readBounded(MAX_RECEIVED_BYTES) } ?: return@withContext null
        val parts = MmsPdu.parts(pdu)
        val text = parts.filter { it.type == "text/plain" }.joinToString("\n") { it.bytes.decodeToString().trimEnd('\u0000') }
        val picture = parts.firstOrNull { it.type.startsWith("image/") }?.bytes?.let(::decodeImage)
        if (text.isEmpty() && picture == null) null else MmsPreview(text, picture)
    }

    suspend fun expirePendingSends() = withContext(Dispatchers.IO) {
        mutex.withLock { metadata.expireMmsSends(System.currentTimeMillis() - MMS_RETRY_AFTER_MILLIS) }
    }

    private fun decodeImage(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val width = options.outWidth
        val height = options.outHeight
        if (width <= 0 || height <= 0 || width.toLong() * height > MAX_IMAGE_PIXELS ||
            options.outMimeType?.startsWith("image/") != true
        ) return null
        var sample = 1
        val longest = maxOf(width, height)
        while (longest / sample > MAX_IMAGE_EDGE) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun messageFile(record: MmsRecord): File? =
        if (record.outgoing) outbound(record.key) else record.attempt?.takeIf { record.state == "ready" }?.let(::downloaded)

    private fun draftImage(id: String): File {
        require(uuid.matches(id))
        return File(draftImages, "$id.jpg")
    }

    private fun outbound(key: String): File {
        require(key.startsWith("out-") && uuid.matches(key.removePrefix("out-")))
        return File(downloads, "$key.pdu")
    }

    suspend fun receive(payload: ByteArray, subscriptionId: Int) = withContext(Dispatchers.IO) {
        require(payload.size in 1..MAX_NOTICE_BYTES)
        val key = fingerprint(listOf(subscriptionId.toString().toByteArray(), payload))
        mutex.withLock {
            val file = notice(key)
            if (!file.exists()) {
                val bytes = ByteBuffer.allocate(HEADER_SIZE + payload.size)
                    .putLong(System.currentTimeMillis()).putInt(subscriptionId).put(payload).array()
                writeAtomically(file, bytes)
            }
            register(file)
        }
    }

    suspend fun replayNotices(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            metadata.expireMmsSends(System.currentTimeMillis() - MMS_RETRY_AFTER_MILLIS)
            val registered = metadata.mmsKeys().toHashSet()
            var stored = true
            for (file in notices.listFiles().orEmpty().filter { it.name.matches(noticeName) }) {
                if (file.nameWithoutExtension in registered) continue
                try {
                    register(file)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    stored = false
                    notifications.problem()
                }
            }
            stored
        }
    }

    suspend fun download(key: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!access.isDefault()) return@withLock false
            val record = metadata.mms(key)?.takeUnless(MmsRecord::outgoing) ?: return@withLock false
            val notice = notice(key).inputStream().use { it.readBounded(HEADER_SIZE + MAX_NOTICE_BYTES) } ?: return@withLock false
            if (notice.size <= HEADER_SIZE) return@withLock false
            val location = MmsPdu.contentLocation(notice.copyOfRange(HEADER_SIZE, notice.size)) ?: return@withLock false
            val subscription = record.subscriptionId.takeIf { it >= 0 } ?: access.resolveSim(null)
                ?: throw SmsSimUnavailable()
            val attempt = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            if (metadata.startMmsDownload(key, attempt, now, now - MMS_RETRY_AFTER_MILLIS) == 0) return@withLock false
            try {
                downloads.mkdirs()
                val file = downloaded(attempt)
                check(file.createNewFile())
                val target = FileProvider.getUriForFile(context, "${context.packageName}.mms-files", file)
                val callbackUri = Uri.Builder().scheme("persiansms").authority("mms-result")
                    .appendPath(key).appendPath(attempt).build()
                val callback = Intent(context, MmsResultReceiver::class.java).setData(callbackUri)
                val pending = PendingIntent.getBroadcast(context, 0, callback, PendingIntent.FLAG_IMMUTABLE)
                access.manager(subscription).downloadMultimediaMessage(context, location, target, null, pending)
                true
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                metadata.finishMmsDownload(key, attempt, "failed")
                false
            }
        }
    }

    suspend fun complete(key: String, attempt: String, result: Int) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val record = metadata.mms(key) ?: return@withLock
            if (record.outgoing || record.attempt != attempt || record.state != "downloading") return@withLock
            val file = downloaded(attempt)
            if (result == Activity.RESULT_OK && file.length() in 1L..MAX_RECEIVED_BYTES.toLong()) {
                if (metadata.rememberDownloadedMms(key, attempt) > 0) notifications.mms(key)
            } else if (record.attempt == attempt && record.state == "downloading") {
                if (file.length() > MAX_RECEIVED_BYTES) file.delete()
                metadata.finishMmsDownload(key, attempt, "failed")
                notifications.mms(key)
            }
        }
    }

    suspend fun export(key: String, target: Uri): Boolean = withContext(Dispatchers.IO) {
        if (target.scheme != "content" || target.authority == "${context.packageName}.mms-files") return@withContext false
        val record = metadata.mms(key) ?: return@withContext false
        val source = messageFile(record)
        if (record.outgoing && source?.isFile != true) return@withContext false
        val bytes = if (source?.isFile == true) {
            source.inputStream().use { it.readBounded(MAX_RECEIVED_BYTES) }
        } else {
            notice(key).inputStream().use { input ->
                input.readBounded(HEADER_SIZE + MAX_NOTICE_BYTES)?.takeIf { it.size > HEADER_SIZE }
                    ?.let { it.copyOfRange(HEADER_SIZE, it.size) }
            }
        } ?: return@withContext false
        val output = context.contentResolver.openOutputStream(target) ?: return@withContext false
        output.use { it.write(bytes) }
        true
    }

    private suspend fun register(file: File) {
        val data = file.inputStream().use { it.readBounded(HEADER_SIZE + MAX_NOTICE_BYTES) }
        val bytes = ByteBuffer.wrap(requireNotNull(data?.takeIf { it.size > HEADER_SIZE }))
        val record = MmsRecord(file.nameWithoutExtension, bytes.long, bytes.int)
        if (metadata.rememberMms(record) != -1L) notifications.mms(record.key)
    }

    private fun notice(key: String): File {
        val name = "$key.notice"
        require(noticeName.matches(name))
        return File(notices, name)
    }

    private fun downloaded(attempt: String): File {
        require(uuid.matches(attempt))
        return File(downloads, "$attempt.pdu")
    }

    private suspend fun InputStream.readBounded(maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        val caller = currentCoroutineContext()
        while (true) {
            caller.ensureActive()
            val count = read(buffer, 0, minOf(buffer.size, maxBytes - output.size() + 1))
            if (count < 0) return output.toByteArray()
            if (count == 0 || count > maxBytes - output.size()) return null
            output.write(buffer, 0, count)
        }
    }

    private companion object {
        const val HEADER_SIZE = 12
        const val MAX_IMAGE_EDGE = 1280
        const val MAX_IMAGE_PIXELS = 50_000_000L
        const val MAX_PICKED_IMAGE_BYTES = 16 * 1024 * 1024
        const val MAX_DRAFT_IMAGE_BYTES = 250 * 1024
        const val DEFAULT_MESSAGE_LIMIT = 300 * 1024
        const val MAX_RECEIVED_BYTES = 10 * 1024 * 1024
        const val MAX_NOTICE_BYTES = 64 * 1024
        const val MAX_TEXT_LENGTH = 10_000
        val uuid = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
        val noticeName = Regex("[a-f0-9]{64}\\.notice")
    }
}
