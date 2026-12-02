package org.persiansms.app.sms

import android.content.ContentResolver
import android.net.Uri
import java.io.BufferedReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.SmsMetadataDao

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

internal data class SmsBackupResult(val importing: Boolean, val messages: Int, val duplicates: Int = 0, val failed: Boolean = false)

internal class SmsBackup(
    private val resolver: ContentResolver,
    private val provider: SmsProvider,
    private val metadata: SmsMetadataDao,
    private val access: SmsAccessManager,
    private val classificationLock: Mutex,
) {
    suspend fun export(uri: Uri, spamOnly: Boolean): SmsBackupResult = withContext(Dispatchers.IO) {
        var saved = 0
        try {
            check(access.snapshot().read)
            checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.appendLine(BACKUP_HEADER)
                val through = provider.latestSmsId()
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
                        if (!spamOnly || message.spam) {
                            check(saved < MAX_ROWS)
                            val line = message.encode()
                            check(line.length <= MAX_LINE_LENGTH)
                            writer.appendLine(line)
                            saved++
                        }
                    }
                    after = rows.last().first
                }
                writer.appendLine(JSONObject().put("end", saved).toString())
            }
            SmsBackupResult(importing = false, messages = saved)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            SmsBackupResult(importing = false, messages = 0, failed = true)
        }
    }

    suspend fun import(uri: Uri): SmsBackupResult = withContext(Dispatchers.IO) {
        var added = 0
        var duplicates = 0
        try {
            access.requireSmsWrite()
            checkNotNull(resolver.openInputStream(uri)).bufferedReader(Charsets.UTF_8).use { reader ->
                require(reader.readBackupLine() == BACKUP_HEADER)
                while (true) {
                    ensureActive()
                    val record = JSONObject(checkNotNull(reader.readBackupLine()))
                    if (record.has("end")) {
                        require(record.getInt("end") == added + duplicates && reader.readBackupLine() == null)
                        break
                    }
                    require(added + duplicates < MAX_ROWS)
                    val message = SmsBackupMessage.decode(record)
                    val inserted = classificationLock.withLock {
                        access.requireSmsWrite()
                        val previous = provider.findBackedUpSms(message)
                        if (previous != null) return@withLock false
                        val id = provider.insertBackedUpSms(message)
                        metadata.clearReusedMessageRouting(id)
                        val senderRule = spamSenderKey(message.address)?.let { metadata.hasSpamSender(it) } == true
                        if (message.spam || senderRule) {
                            val origin = if (senderRule) ArchivedMessage.SENDER_RULE else ArchivedMessage.MANUAL
                            metadata.archive(ArchivedMessage(id, System.currentTimeMillis(), message.date, origin))
                        }
                        true
                    }
                    if (inserted) added++ else duplicates++
                }
            }
            SmsBackupResult(importing = true, messages = added, duplicates = duplicates)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            SmsBackupResult(importing = true, messages = added, duplicates = duplicates, failed = true)
        }
    }
}

private fun BufferedReader.readBackupLine(): String? {
    val line = StringBuilder()
    while (true) {
        val next = read()
        if (next == -1) return line.takeIf { it.isNotEmpty() }?.toString()?.removeSuffix("\r")
        if (next == '\n'.code) return line.toString().removeSuffix("\r")
        require(line.length < MAX_LINE_LENGTH)
        line.append(next.toChar())
    }
}

private const val BACKUP_HEADER = "PersianSMS Backup 1"
private const val PAGE_SIZE = 100
private const val MAX_ROWS = 500_000
private const val MAX_LINE_LENGTH = 2_000_000
private const val MAX_TIMESTAMP = 253_402_300_799_999L
