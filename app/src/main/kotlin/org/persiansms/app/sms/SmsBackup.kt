package org.persiansms.app.sms

import android.content.ContentResolver
import android.net.Uri
import java.io.BufferedReader
import javax.crypto.AEADBadTagException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.SmsMetadataDao
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.Diagnostics

internal data class SmsBackupMessage(
    val address: String,
    val body: String,
    val date: Long,
    val sentAt: Long,
    val type: Int,
    val read: Boolean,
    val status: Int,
    val spam: Boolean = false,
) {
    val identity: SmsBackupIdentity get() = SmsBackupIdentity(address, body, date, type)

    fun encode(): String = JSONObject()
        .put("address", address)
        .put("body", body)
        .put("date", date)
        .put("sentAt", sentAt)
        .put("type", type)
        .put("read", read)
        .put("status", status)
        .put("spam", spam)
        .toString()

    companion object {
        fun decode(json: JSONObject): SmsBackupMessage = SmsBackupMessage(
            json.getString("address"), json.getString("body"), json.getLong("date"), json.getLong("sentAt"),
            json.getInt("type"), json.getBoolean("read"), json.getInt("status"), json.getBoolean("spam"),
        ).also {
            require(it.address.length <= 512 && it.address.none(Char::isISOControl))
            require(it.body.length <= MAX_LINE_LENGTH && it.date in 0..MAX_TIMESTAMP && it.sentAt in 0..MAX_TIMESTAMP)
            require(it.type in listOf(1, 2, 5) && it.status in -1..255)
        }
    }
}

internal data class SmsBackupIdentity(val address: String, val body: String, val date: Long, val type: Int)

internal data class SmsBackupResult(
    val importing: Boolean,
    val messages: Int,
    val duplicates: Int = 0,
    val failed: Boolean = false,
    val passwordRejected: Boolean = false,
)

internal class SmsBackup(
    private val resolver: ContentResolver,
    private val provider: SmsProvider,
    private val metadata: SmsMetadataDao,
    private val access: SmsAccessManager,
    private val classificationLock: Mutex,
) {
    suspend fun export(
        uri: Uri, spamOnly: Boolean, password: CharArray, onProgress: (Int) -> Unit,
    ): SmsBackupResult = withContext(Dispatchers.IO) {
        var saved = 0
        try {
            check(access.snapshot().read)
            require(password.size in 1..128 && password.any { it != ' ' } && password.all(::isBackupPasswordCharacter))
            val encryption = SmsBackupEncryption.create(password)
            ensureActive()
            val through = provider.latestSmsId()
            val total = provider.countBackupRows(through).toLong()
            var scanned = 0L
            onProgress(0)
            checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.appendLine(encryption.header)
                var after = 0L
                while (after < through) {
                    ensureActive()
                    val rows = classificationLock.withLock {
                        val page = provider.backupRows(after, through, PAGE_SIZE)
                        if (page.isEmpty()) return@withLock emptyList()
                        val archived = metadata.archivedIds(page.map { it.first }).toHashSet()
                        page.map { (id, message) -> id to message.copy(spam = id in archived) }
                    }
                    if (rows.isEmpty()) break
                    for ((_, message) in rows) {
                        ensureActive()
                        if (!spamOnly || message.spam) {
                            check(saved < MAX_ROWS)
                            val line = message.encode()
                            check(line.length <= MAX_LINE_LENGTH)
                            writer.appendLine(encryption.encrypt(line))
                            saved++
                        }
                    }
                    scanned += rows.size
                    onProgress(backupPercent(scanned, total))
                    after = rows.last().first
                }
                ensureActive()
                writer.appendLine(encryption.encrypt(JSONObject().put("end", saved).toString()))
            }
            onProgress(100)
            SmsBackupResult(importing = false, messages = saved)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Diagnostics.record(DiagnosticKind.APP_ERROR, DiagnosticComponent.BACKUP, error)
            SmsBackupResult(importing = false, messages = 0, failed = true)
        }
    }

    suspend fun requiresPassword(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        checkNotNull(resolver.openInputStream(uri)).bufferedReader(Charsets.UTF_8).use { reader ->
            val header = checkNotNull(reader.readBackupLine(limit = 128))
            require(header == BACKUP_HEADER || header.startsWith(SmsBackupEncryption.PREFIX))
            header != BACKUP_HEADER
        }
    }

    suspend fun import(
        uri: Uri, password: CharArray? = null, onProgress: (Int) -> Unit,
    ): SmsBackupResult = withContext(Dispatchers.IO) {
        var added = 0
        var duplicates = 0
        try {
            access.requireSmsWrite()
            val descriptor = checkNotNull(resolver.openAssetFileDescriptor(uri, "r"))
            val total = descriptor.length
            val stream = try {
                descriptor.createInputStream()
            } catch (error: Exception) {
                descriptor.close()
                throw error
            }
            stream.bufferedReader(Charsets.UTF_8).use { reader ->
                val header = checkNotNull(reader.readBackupLine(limit = 128))
                val encryption = if (password == null) {
                    require(header == BACKUP_HEADER)
                    null
                } else SmsBackupEncryption.open(header, password)
                var processed = header.length.toLong() + 1
                val pending = ArrayList<SmsBackupMessage>(PAGE_SIZE)
                var pendingBytes = 0L
                suspend fun flush() {
                    if (pending.isEmpty()) return
                    restoreBatch(pending) { inserted ->
                        if (inserted) added++ else duplicates++
                    }
                    processed += pendingBytes
                    if (total > 0) onProgress(backupPercent(processed, total))
                    pending.clear()
                    pendingBytes = 0L
                }
                if (total > 0) onProgress(0)
                val lineLimit = if (encryption == null) MAX_LINE_LENGTH else MAX_ENCRYPTED_LINE_LENGTH
                while (true) {
                    ensureActive()
                    val stored = checkNotNull(reader.readBackupLine(lineLimit))
                    val json = encryption?.decrypt(stored) ?: stored
                    require(json.length <= MAX_LINE_LENGTH)
                    val record = JSONObject(json)
                    if (record.has("end")) {
                        require(record.getInt("end") == added + duplicates + pending.size && reader.read() == -1)
                        flush()
                        break
                    }
                    require(added + duplicates + pending.size < MAX_ROWS)
                    pending += SmsBackupMessage.decode(record)
                    pendingBytes += if (encryption != null) stored.length + 1 else stored.toByteArray(Charsets.UTF_8).size + 1
                    if (pending.size >= PAGE_SIZE || pendingBytes >= MAX_BATCH_BYTES) flush()
                }
            }
            onProgress(100)
            SmsBackupResult(importing = true, messages = added, duplicates = duplicates)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Diagnostics.record(DiagnosticKind.APP_ERROR, DiagnosticComponent.BACKUP, error)
            SmsBackupResult(
                importing = true, messages = added, duplicates = duplicates, failed = true,
                passwordRejected = error is AEADBadTagException && added + duplicates == 0,
            )
        }
    }

    private suspend fun restoreBatch(messages: List<SmsBackupMessage>, onRestored: (Boolean) -> Unit) {
        classificationLock.withLock {
            access.requireSmsWrite()
            val candidates = messages.mapTo(HashSet(), SmsBackupMessage::identity)
            val seen = provider.existingBackupMessages(candidates)
            val senderRules = HashMap<String, Boolean>()
            for (message in messages) {
                currentCoroutineContext().ensureActive()
                if (!seen.add(message.identity)) {
                    onRestored(false)
                    continue
                }
                val senderRule = spamSenderKey(message.address)?.let { sender ->
                    senderRules.getOrPut(sender) { metadata.hasSpamSender(sender) }
                } == true
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    access.requireSmsWrite()
                    val id = provider.insertBackedUpSms(message)
                    metadata.clearReusedMessageRouting(id)
                    if (message.spam || senderRule) {
                        val origin = if (senderRule) ArchivedMessage.SENDER_RULE else ArchivedMessage.MANUAL
                        metadata.archive(ArchivedMessage(id, System.currentTimeMillis(), message.date, origin))
                    }
                    onRestored(true)
                }
            }
        }
    }
}

private fun backupPercent(processed: Long, total: Long): Int =
    if (total > 0) (100.0 * processed / total).toInt().coerceIn(0, 99) else 0

private fun BufferedReader.readBackupLine(limit: Int): String? {
    val line = StringBuilder()
    while (true) {
        val next = read()
        if (next == -1) return line.takeIf { it.isNotEmpty() }?.toString()?.removeSuffix("\r")
        if (next == '\n'.code) return line.toString().removeSuffix("\r")
        require(line.length < limit)
        line.append(next.toChar())
    }
}

private const val BACKUP_HEADER = "PersianSMS Backup 1"
internal fun isBackupPasswordCharacter(character: Char): Boolean = character in ' '..'~'
private const val PAGE_SIZE = 100
private const val MAX_BATCH_BYTES = 2_000_000L
private const val MAX_ROWS = 500_000
private const val MAX_LINE_LENGTH = 2_000_000
private const val MAX_ENCRYPTED_LINE_LENGTH = ((MAX_LINE_LENGTH * 3 + 16 + 2) / 3) * 4
private const val MAX_TIMESTAMP = 253_402_300_799_999L
