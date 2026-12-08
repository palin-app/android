package org.persiansms.app.sms

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Telephony.TextBasedSmsColumns
import java.io.File
import java.io.Reader
import java.nio.ByteBuffer
import java.security.MessageDigest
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
    val training: TrainingBackupSummary? = null,
    val trainingContactsUnavailable: Boolean = false,
)

internal enum class SmsBackupMode { All, Spam, Training }

internal data class TrainingBackupSummary(
    val scanned: Int,
    val nonIncoming: Int,
    val savedContacts: Int,
    val twoWayMessages: Int,
    val twoWayNumbers: Int,
    val archived: Int,
    val bytes: Long,
)

internal data class TrainingBackupRow(val id: Long, val date: Long, val address: String, val type: Int)

internal class SmsBackup(
    private val resolver: ContentResolver,
    private val provider: SmsProvider,
    private val metadata: SmsMetadataDao,
    private val access: SmsAccessManager,
    private val classificationLock: Mutex,
    private val contacts: SmsContacts,
    private val cacheDir: File,
    private val learning: PalinLearningRepository,
) {
    suspend fun export(
        uri: Uri, mode: SmsBackupMode, password: CharArray, onProgress: (Int) -> Unit,
    ): SmsBackupResult = withContext(Dispatchers.IO) {
        if (mode == SmsBackupMode.Training) return@withContext exportTraining(uri, password, onProgress)
        var saved = 0
        try {
            check(access.snapshot().read)
            require(password.size in 1..128 && password.any { it != ' ' } && password.all(::isBackupPasswordCharacter))
            val encryption = SmsBackupEncryption.create(password)
            ensureActive()
            val through = provider.latestSmsId()
            val total = provider.backup.countBackupRows(through).toLong()
            var scanned = 0L
            onProgress(0)
            checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.appendLine(encryption.header)
                var after = 0L
                while (after < through) {
                    ensureActive()
                    val rows = classificationLock.withLock {
                        val page = provider.backup.backupRows(after, through, PAGE_SIZE)
                        if (page.isEmpty()) return@withLock emptyList()
                        val archived = metadata.archivedIds(page.map { it.first }).toHashSet()
                        page.map { (id, message) -> id to message.copy(spam = id in archived) }
                    }
                    if (rows.isEmpty()) break
                    for ((_, message) in rows) {
                        ensureActive()
                        if (mode == SmsBackupMode.All || message.spam) {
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

    private suspend fun exportTraining(
        uri: Uri, password: CharArray, onProgress: (Int) -> Unit,
    ): SmsBackupResult {
        var staging: File? = null
        var complete = false
        try {
            require(password.size in 1..128 && password.any { it != ' ' } && password.all(::isBackupPasswordCharacter))
            val contactRevision = contacts.revision.value
            checkTrainingAccess(contactRevision)
            val saved = contacts.savedNumbers() ?: throw TrainingContactsUnavailable()
            checkTrainingAccess(contactRevision)
            val through = provider.latestSmsId()
            val total = provider.backup.countBackupRows(through, includeAllTypes = true)
            val incoming = HashSet<String>()
            val sent = HashSet<String>()
            fun progress(phase: Int, scanned: Int) =
                onProgress(backupPercent(phase.toLong() * total + scanned, 3L * total))

            onProgress(0)
            val initial = scanTrainingRows(through, total, contactRevision) { rows, scanned ->
                for (row in rows) {
                    if (row.type != TextBasedSmsColumns.MESSAGE_TYPE_INBOX && row.type != TextBasedSmsColumns.MESSAGE_TYPE_SENT) continue
                    val mobile = trainingMobileNumber(row.address) ?: continue
                    if (row.type == TextBasedSmsColumns.MESSAGE_TYPE_INBOX) incoming.add(mobile) else sent.add(mobile)
                }
                progress(0, scanned)
            }
            sent.retainAll(incoming)
            incoming.clear()

            val encryption = SmsBackupEncryption.create(password)
            val file = File.createTempFile("sms-training-", ".encrypted", cacheDir)
            staging = file
            var nonIncoming = 0
            var savedContacts = 0
            var twoWayMessages = 0
            var retained = 0
            var archived = 0
            file.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.appendLine(encryption.header)
                val exported = scanTrainingRows(through, total, contactRevision) { rows, scanned ->
                    val eligible = rows.filter { row ->
                        when {
                            row.type != TextBasedSmsColumns.MESSAGE_TYPE_INBOX -> { nonIncoming++; false }
                            saved.containsContact(row.address) -> { savedContacts++; false }
                            trainingMobileNumber(row.address)?.let(sent::contains) == true -> { twoWayMessages++; false }
                            else -> true
                        }
                    }
                    if (eligible.isNotEmpty()) {
                        val ids = eligible.map(TrainingBackupRow::id)
                        val (messages, archivedIds) = classificationLock.withLock {
                            provider.backup.trainingBackupMessages(ids) to metadata.archivedIds(ids).toHashSet()
                        }
                        check(messages.size == eligible.size)
                        for ((index, entry) in messages.withIndex()) {
                            currentCoroutineContext().ensureActive()
                            val (id, message) = entry
                            check(eligible[index] == TrainingBackupRow(id, message.date, message.address, message.type))
                            val isArchived = id in archivedIds
                            val record = message.copy(spam = isArchived).encode()
                            check(retained < MAX_ROWS && record.length <= MAX_LINE_LENGTH)
                            writer.appendLine(encryption.encrypt(record))
                            retained++
                            if (isArchived) archived++
                        }
                    }
                    progress(1, scanned)
                }
                check(initial.contentEquals(exported) && nonIncoming + savedContacts + twoWayMessages + retained == total)
                writer.appendLine(encryption.encrypt(JSONObject().put("end", retained).toString()))
            }
            val verified = scanTrainingRows(through, total, contactRevision) { _, scanned -> progress(2, scanned) }
            check(initial.contentEquals(verified))
            if (contacts.savedNumbers() != saved) throw TrainingContactsUnavailable()
            checkTrainingAccess(contactRevision)
            val bytes = file.length()
            val copied = checkNotNull(resolver.openOutputStream(uri, "wt")).buffered().use { output ->
                file.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
                    while (true) {
                        checkTrainingAccess(contactRevision)
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        written += count
                    }
                    written
                }
            }
            check(copied == bytes)
            checkTrainingAccess(contactRevision)
            complete = true
            onProgress(100)
            return SmsBackupResult(
                importing = false, messages = retained,
                training = TrainingBackupSummary(total, nonIncoming, savedContacts, twoWayMessages, sent.size, archived, copied),
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Diagnostics.record(DiagnosticKind.APP_ERROR, DiagnosticComponent.BACKUP, error)
            return SmsBackupResult(
                importing = false, messages = 0, failed = true, trainingContactsUnavailable = error is TrainingContactsUnavailable,
            )
        } finally {
            staging?.delete()
            if (!complete) {
                withContext(NonCancellable) {
                    val deleted = runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
                    if (!deleted) runCatching { resolver.openOutputStream(uri, "wt")?.close() }
                }
            }
        }
    }

    private suspend fun scanTrainingRows(
        through: Long, total: Int, contactRevision: Long, consume: suspend (List<TrainingBackupRow>, Int) -> Unit,
    ): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val fields = ByteBuffer.allocate(2 * Long.SIZE_BYTES + 2 * Int.SIZE_BYTES)
        var after = 0L
        var scanned = 0
        while (after < through) {
            checkTrainingAccess(contactRevision)
            val rows = provider.backup.trainingBackupRows(after, through, PAGE_SIZE)
            if (rows.isEmpty()) break
            for (row in rows) {
                val address = row.address.toByteArray(Charsets.UTF_8)
                fields.clear()
                fields.putLong(row.id).putLong(row.date).putInt(row.type).putInt(address.size)
                digest.update(fields.array())
                digest.update(address)
            }
            scanned += rows.size
            consume(rows, scanned)
            after = rows.last().id
        }
        check(scanned == total)
        checkTrainingAccess(contactRevision)
        return digest.digest()
    }

    private suspend fun checkTrainingAccess(contactRevision: Long) {
        currentCoroutineContext().ensureActive()
        check(access.canReadSms())
        if (!access.canReadContacts() || contactRevision != contacts.revision.value) throw TrainingContactsUnavailable()
    }

    private class TrainingContactsUnavailable : Exception()

    suspend fun requiresPassword(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        checkNotNull(resolver.openInputStream(uri)).bufferedReader(Charsets.UTF_8).use { reader ->
            val header = checkNotNull(BackupLineReader(reader).readLine(limit = 128))
            require(header == BACKUP_HEADER || SmsBackupEncryption.recognizes(header))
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
                val lines = BackupLineReader(reader)
                val header = checkNotNull(lines.readLine(limit = 128))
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
                    val stored = checkNotNull(lines.readLine(lineLimit))
                    val json = encryption?.decrypt(stored) ?: stored
                    require(json.length <= MAX_LINE_LENGTH)
                    val record = JSONObject(json)
                    if (record.has("end")) {
                        require(record.getInt("end") == added + duplicates + pending.size && !lines.hasMore())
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
            val seen = provider.backup.existingBackupMessages(candidates)
            val senderRules = HashMap<String, Boolean>()
            for (message in messages) {
                currentCoroutineContext().ensureActive()
                if (!seen.add(message.identity)) {
                    onRestored(false)
                    continue
                }
                val blockedSender = spamSenderKey(message.address)?.takeIf { sender ->
                    message.type == TextBasedSmsColumns.MESSAGE_TYPE_INBOX &&
                        senderRules.getOrPut(sender) { metadata.hasSpamSender(sender) }
                }
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    access.requireSmsWrite()
                    val id = provider.backup.insertBackedUpSms(message)
                    if (metadata.hasRouting(id)) metadata.clearReusedMessageRouting(id)
                    if (message.spam || blockedSender != null) {
                        val origin = if (message.spam) ArchivedMessage.MANUAL else ArchivedMessage.SENDER_RULE
                        metadata.archive(ArchivedMessage(id, System.currentTimeMillis(), message.date, origin))
                    }
                    if (blockedSender != null) {
                        learning.senderLearning.queueSample(blockedSender, id, message.date)
                        learning.schedule()
                    }
                    onRestored(true)
                }
            }
        }
    }
}

private fun backupPercent(processed: Long, total: Long): Int =
    if (total > 0) (100.0 * processed / total).toInt().coerceIn(0, 99) else 0

private class BackupLineReader(private val reader: Reader) {
    private val buffer = CharArray(8 * 1024)
    private var start = 0
    private var end = 0

    fun hasMore(): Boolean {
        while (start == end) {
            end = reader.read(buffer)
            start = 0
        }
        return end >= 0
    }

    fun readLine(limit: Int): String? {
        var line: StringBuilder? = null
        while (hasMore()) {
            var newline = start
            while (newline < end && buffer[newline] != '\n') newline++
            val count = newline - start
            require(count <= limit - (line?.length ?: 0))
            if (newline < end) {
                val value = line?.appendRange(buffer, start, newline)?.toString() ?: String(buffer, start, count)
                start = newline + 1
                return value.removeSuffix("\r")
            }
            val partial = line ?: StringBuilder(count).also { line = it }
            partial.appendRange(buffer, start, newline)
            start = newline
        }
        return line?.toString()?.removeSuffix("\r")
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
