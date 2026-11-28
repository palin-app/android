package org.persiansms.app.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.data.sms.SmsMetadataDao
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.util.UUID

class MmsFileProvider : FileProvider()

internal class MmsInbox(
    private val context: Context,
    private val access: SmsAccessManager,
    private val metadata: SmsMetadataDao,
    private val notifications: SmsNotifications,
) {
    private val mutex = Mutex()
    private val notices = File(context.noBackupFilesDir, "mms_notices")
    private val downloads = File(context.filesDir, "mms/downloads")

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
            val record = metadata.mms(key) ?: return@withLock false
            val notice = notice(key).readBytes()
            if (notice.size <= HEADER_SIZE) return@withLock false
            val location = contentLocation(notice.copyOfRange(HEADER_SIZE, notice.size)) ?: return@withLock false
            val subscription = record.subscriptionId.takeIf { it >= 0 } ?: access.resolveSim(null)
                ?: throw SmsSimUnavailable()
            val attempt = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            if (metadata.startMmsDownload(key, attempt, now, now - RETRY_AFTER_MILLIS) == 0) return@withLock false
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
        val source = record.attempt?.takeIf { record.state == "ready" }?.let(::downloaded)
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
        const val RETRY_AFTER_MILLIS = 15 * 60 * 1000L
        val noticeName = Regex("[a-f0-9]{64}\\.notice")
    }
}
