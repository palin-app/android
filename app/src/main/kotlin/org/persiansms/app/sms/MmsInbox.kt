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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.data.sms.SmsMetadataDao
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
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

    suspend fun stageImage(uri: Uri): String = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val resolver = context.contentResolver
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        require(options.outWidth > 0 && options.outHeight > 0)
        options.inJustDecodeBounds = false
        options.inSampleSize = sampleSize(options.outWidth, options.outHeight)
        val image = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalArgumentException()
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
                val pdu = MmsPdu.send(destination, body, draftImage(image).readBytes(), requestKey)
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
        if (error is kotlinx.coroutines.CancellationException) throw error
        metadata.finishMmsDownload(key, attempt, "send_failed")
        false
    }

    suspend fun completeSend(key: String, attempt: String, result: Int, response: ByteArray?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val record = metadata.mms(key) ?: return@withLock
            if (!record.outgoing || record.state != "sending" || record.attempt != attempt) return@withLock
            val sent = result == Activity.RESULT_OK && (response == null || response.isEmpty() || MmsPdu.responseAccepted(response))
            metadata.finishMmsDownload(key, attempt, if (sent) "sent" else "send_failed")
            if (!sent) notifications.mmsSendFailed(key)
        }
    }

    suspend fun preview(key: String): MmsPreview? = withContext(Dispatchers.IO) {
        val record = metadata.mms(key) ?: return@withContext null
        val source = messageFile(record)?.takeIf { it.isFile && it.length() in 1..MAX_RECEIVED_BYTES } ?: return@withContext null
        val parts = MmsPdu.parts(source.readBytes())
        val text = parts.filter { it.type == "text/plain" }.joinToString("\n") { it.bytes.decodeToString().trimEnd('\u0000') }
        val picture = parts.firstOrNull { it.type.startsWith("image/") }?.bytes?.let { bytes ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) null else {
                options.inJustDecodeBounds = false
                options.inSampleSize = sampleSize(options.outWidth, options.outHeight)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            }
        }
        if (text.isEmpty() && picture == null) null else MmsPreview(text, picture)
    }

    suspend fun expirePendingSends() = withContext(Dispatchers.IO) {
        mutex.withLock { metadata.expireMmsSends(System.currentTimeMillis() - MMS_RETRY_AFTER_MILLIS) }
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        val longest = maxOf(width, height)
        while (longest / sample > MAX_IMAGE_EDGE) sample *= 2
        return sample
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
                    if (error is kotlinx.coroutines.CancellationException) throw error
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
            val notice = notice(key).readBytes()
            if (notice.size <= HEADER_SIZE) return@withLock false
            val location = contentLocation(notice.copyOfRange(HEADER_SIZE, notice.size)) ?: return@withLock false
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
            } catch (_: Exception) {
                metadata.finishMmsDownload(key, attempt, "failed")
                false
            }
        }
    }

    suspend fun complete(key: String, attempt: String, result: Int) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val record = metadata.mms(key) ?: return@withLock
            if (record.outgoing || record.attempt != attempt || record.state != "downloading") return@withLock
            if (result == Activity.RESULT_OK && downloaded(attempt).length() > 0) {
                if (metadata.rememberDownloadedMms(key, attempt) > 0) notifications.mms(key)
            } else if (record.attempt == attempt && record.state == "downloading") {
                metadata.finishMmsDownload(key, attempt, "failed")
                notifications.mms(key)
            }
        }
    }

    suspend fun export(key: String, target: Uri): Boolean = withContext(Dispatchers.IO) {
        val record = metadata.mms(key) ?: return@withContext false
        val source = messageFile(record)
        if (record.outgoing && source?.isFile != true) return@withContext false
        val output = context.contentResolver.openOutputStream(target) ?: return@withContext false
        output.use { stream ->
            if (source != null && source.exists()) {
                source.inputStream().use { it.copyTo(stream) }
            } else {
                notice(key).inputStream().use {
                    if (it.skip(HEADER_SIZE.toLong()) != HEADER_SIZE.toLong()) return@withContext false
                    it.copyTo(stream)
                }
            }
        }
        true
    }

    private suspend fun register(file: File) {
        val bytes = ByteBuffer.wrap(file.readBytes())
        val record = MmsRecord(file.nameWithoutExtension, bytes.long, bytes.int)
        if (metadata.rememberMms(record) != -1L) notifications.mms(record.key)
    }

    private fun notice(key: String) = File(notices, "$key.notice")
    private fun downloaded(attempt: String) = File(downloads, "$attempt.pdu")

    private fun contentLocation(payload: ByteArray): String? {
        if (payload.size < 3 || payload.octet(0) != 0x8c || payload.octet(1) != 0x82) return null
        var index = 2
        while (index < payload.size) {
            val header = payload.octet(index++)
            if (header < 128) return null
            if (header == 0x83) {
                if (index < payload.size && payload.octet(index) == 0x7f) index++
                val start = index
                while (index < payload.size && payload[index] != 0.toByte() && index - start <= 2048) index++
                if (index == payload.size || payload[index] != 0.toByte()) return null
                val raw = payload.decodeToString(start, index)
                val uri = try { URI(raw) } catch (_: java.net.URISyntaxException) { return null }
                return raw.takeIf {
                    uri.scheme?.lowercase(java.util.Locale.ROOT) in setOf("http", "https") &&
                        uri.host != null && uri.userInfo == null && uri.fragment == null
                }
            }
            if (index >= payload.size) return null
            when (val first = payload.octet(index++)) {
                in 0..30 -> index += first
                31 -> {
                    var length = 0
                    var count = 0
                    var octet: Int
                    do {
                        if (index >= payload.size || count++ >= 4) return null
                        octet = payload.octet(index++)
                        length = (length shl 7) or (octet and 0x7f)
                    } while ((octet and 0x80) != 0)
                    index += length
                }
                in 32..127 -> {
                    while (index < payload.size && payload.octet(index) != 0) index++
                    index++
                }
            }
        }
        return null
    }

    private fun ByteArray.octet(index: Int): Int = this[index].toInt() and 0xff

    private companion object {
        const val HEADER_SIZE = 12
        const val MAX_IMAGE_EDGE = 1280
        const val MAX_DRAFT_IMAGE_BYTES = 250 * 1024
        const val DEFAULT_MESSAGE_LIMIT = 300 * 1024
        const val MAX_RECEIVED_BYTES = 10L * 1024 * 1024
        const val MAX_TEXT_LENGTH = 10_000
        val uuid = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
        val noticeName = Regex("[a-f0-9]{64}\\.notice")
    }
}
