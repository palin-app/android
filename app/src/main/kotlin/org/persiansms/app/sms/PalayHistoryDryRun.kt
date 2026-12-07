package org.persiansms.app.sms

import android.os.Debug
import android.os.SystemClock
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.persiansms.app.data.sms.AdaptiveCandidate
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.sms.classification.PalayRoutingClassifier
import org.persiansms.app.sms.classification.PalayModel
import org.persiansms.app.sms.classification.classificationOrNull
import java.io.File
import java.io.RandomAccessFile

internal class PalayHistoryDryRun(
    directory: File,
    private val classifier: PalayRoutingClassifier,
    private val provider: SmsProvider,
    private val database: SmsMetadataDatabase,
    private val access: SmsAccessManager,
    private val contacts: SmsContacts,
    private val adaptive: AdaptiveSpamRepository,
    private val scheduler: HistoryScanScheduler,
    private val routingLock: Mutex,
) {
    private val folder by lazy {
        val legacy = File(directory, "lite-v2-history")
        val current = File(directory, "palay-history")
        if (legacy.isDirectory && !current.exists()) legacy else current
    }
    private val review get() = File(folder, "proposed-routing.json")
    private val journal by lazy { AtomicFile(File(folder, "checkpoint.json")) }
    private val changes get() = File(folder, "routing.ndjson")
    private val scanLock = Mutex()
    private val apply get() = File(folder, "history-application-approved")

    fun completed(): Boolean = review.isFile

    fun canApply(): Boolean = classifier.version != PalayRoutingClassifier.ROUTING_REVISION || apply.isFile

    fun approveApplication() {
        check(completed())
        apply.createNewFile()
    }

    suspend fun run(
        onProgress: (processed: Int, elapsed: Long) -> Unit = { _, _ -> },
    ): JSONObject = withContext(Dispatchers.IO) {
        scanLock.withLock {
            check(classifier.version == PalayRoutingClassifier.ROUTING_REVISION)
            if (completed()) return@withLock JSONObject(review.readText()).getJSONObject("summary")
            check(folder.isDirectory || folder.mkdirs())
            if (!access.canReadSms()) throw SecurityException()
            val state = if (journal.baseFile.exists() || File(journal.baseFile.path + ".bak").exists()) {
                JSONObject(journal.readFully().toString(Charsets.UTF_8))
            } else {
                val ceiling = provider.latestSmsId()
                JSONObject().put("model_sha256", PalayModel.SOURCE_SHA256)
                    .put("threshold", PalayModel.THRESHOLD).put("classifier_version", classifier.version)
                    .put("upper_id", ceiling).put("last_id", 0).put("committed_bytes", 0)
                    .put("total_sms_at_start", provider.backup.countBackupRows(ceiling, includeAllTypes = true))
                    .put("pss_start_kib", Debug.getPss()).also { save(journal, it.toString()) }
            }
            check(state.getString("model_sha256") == PalayModel.SOURCE_SHA256)
            state.put("model_id", PalayModel.ID).put("model_version", PalayModel.RELEASE_VERSION)
            var lastSample = SystemClock.elapsedRealtime()
            val started = lastSample
            val elapsedBefore = state.optLong("elapsed_ms")
            val salt = adaptive.scanSalt()
            var contactRevision = Long.MIN_VALUE
            var saved: Set<String>? = null
            RandomAccessFile(changes, "rw").use { log ->
                val committed = state.getLong("committed_bytes")
                check(log.length() >= committed)
                log.setLength(committed)
                log.seek(committed)
                while (true) {
                    scheduler.yieldToIncoming()
                    scheduler.refreshPowerPolicy()
                    if (!access.canReadSms()) throw SecurityException()
                    val after = state.getLong("last_id")
                    val ceiling = state.getLong("upper_id")
                    val rows = provider.incomingScanPage(after, ceiling, scheduler.pageSize)
                    if (rows.isEmpty()) {
                        verifyHistoryTail(provider.hasIncomingAfter(after, ceiling))
                        state.put("elapsed_ms", elapsedBefore + SystemClock.elapsedRealtime() - started)
                        state.put("pss_end_kib", Debug.getPss())
                        state.put("pss_peak_sampled_kib", maxOf(state.optLong("pss_peak_sampled_kib"), state.getLong("pss_end_kib")))
                        state.put("dry_run", true).put("complete", true)
                        state.put("not_incoming_at_start", state.getInt("total_sms_at_start") - state.optInt("scanned_incoming"))
                        writeReport(state)
                        break
                    }
                    val revision = contacts.revision.value
                    if (revision != contactRevision || saved == null) {
                        saved = contacts.savedNumbers()
                        contactRevision = revision
                    }
                    val candidates = withContext(Dispatchers.Default) {
                        rows.map { row ->
                            currentCoroutineContext().ensureActive()
                            val result = classificationOrNull { classifier.inspect(row.body, row.address) }
                            val decision = result?.analysis?.decision
                            val template = if (salt != null && decision?.archive == true && !decision.keywordFiltered) {
                                result.analysis.template(salt)?.let {
                                    AdaptiveCandidate(row.id, it.key, contextKey = it.contextKey, intentKey = it.intentKey, exactKey = it.exactKey)
                                }
                            } else null
                            Triple(row, result, template)
                        }
                    }
                    val ids = rows.map(ScanSms::id)
                    val (archives, overrides, adaptiveKeeps) = routingLock.withLock {
                        Triple(
                            database.adaptiveSpam().archives(ids).associateBy(ArchivedMessage::smsId),
                            database.metadata().autoArchiveExcludedIds(ids).toSet(),
                            adaptive.protects(candidates.mapNotNull { it.third }),
                        )
                    }
                    val routedContacts = saved?.takeIf { contacts.revision.value == revision && access.canReadContacts() }
                    val keywordIds = candidates.mapNotNull { (row, result) ->
                        row.id.takeIf { result?.analysis?.decision?.keywordFiltered == true }
                    }
                    val withoutReply = provider.incomingIdsWithoutSentReply(keywordIds)
                    for ((row, result) in candidates) {
                        val decision = result?.analysis?.decision
                        val archive = archives[row.id]?.takeIf { it.smsDate == null || it.smsDate == row.date }
                        val autoArchive = archive?.origin == ArchivedMessage.BUILT_IN || archive?.origin == ArchivedMessage.LEARNED
                        val protectedByContact = routedContacts?.containsContact(row.address) == true &&
                            decision?.archiveFromSavedContact != true
                        val manual = row.id in overrides || (archive != null && !autoArchive)
                        val protect = decision?.protection?.isNotEmpty() == true || protectedByContact || row.id in adaptiveKeeps
                        val archiveCandidate = decision?.archive == true && !protect && !manual && routedContacts != null &&
                            (!decision.keywordFiltered || row.id in withoutReply)
                        if (archive != null) state.increment("previously_archived")
                        if (protect) state.increment("protected")
                        if (manual) state.increment("manual_preserved")
                        if (result == null) state.increment("execution_errors")
                        if (result?.probability != null) state.increment("model_scored")
                        if (decision?.keywordFiltered == true) state.increment("configured_keyword_matches")
                        if (decision?.archive == true && routedContacts == null) state.increment("contact_access_unavailable")
                        val change = when {
                            archive == null && archiveCandidate -> "archive"
                            autoArchive && decision != null && !manual && !archiveCandidate &&
                                (routedContacts != null || decision.protection.isNotEmpty()) -> "restore"
                            else -> null
                        }
                        if (change != null) {
                            state.increment(if (change == "archive") "proposed_archive" else "proposed_restore")
                            val record = JSONObject().put("sms_id", row.id).put("provider_date_ms", row.date)
                                .put("action", change).put("previous_origin", archive?.origin ?: JSONObject.NULL)
                                .put("probability", result?.probability ?: JSONObject.NULL)
                                .put("guard", result?.guardAction?.name ?: JSONObject.NULL)
                                .put("saved_contact_protected", protectedByContact)
                                .put("adaptive_feedback_protected", row.id in adaptiveKeeps)
                                .put("classification", decision?.classification?.name)
                                .put("protection", decision?.protection?.joinToString(","))
                            log.write((record.toString() + "\n").toByteArray(Charsets.UTF_8))
                        }
                    }
                    state.increment("scanned_incoming", rows.size)
                    state.put("last_id", rows.last().id).put("committed_bytes", log.filePointer)
                        .put("elapsed_ms", elapsedBefore + SystemClock.elapsedRealtime() - started)
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastSample >= 2_000) {
                        state.put("pss_peak_sampled_kib", maxOf(state.optLong("pss_peak_sampled_kib"), Debug.getPss()))
                        lastSample = now
                    }
                    log.fd.sync()
                    save(journal, state.toString())
                    onProgress(state.optInt("scanned_incoming"), state.optLong("elapsed_ms"))
                    yield()
                }
            }
            state
        }
    }

    private fun JSONObject.increment(name: String, by: Int = 1) {
        put(name, optInt(name) + by)
    }

    private fun save(file: AtomicFile, text: String) {
        val output = file.startWrite()
        try {
            output.write(text.toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    private fun writeReport(summary: JSONObject) {
        val file = AtomicFile(review)
        val output = file.startWrite()
        try {
            val writer = output.bufferedWriter()
            writer.write("{\"summary\":")
            writer.write(summary.toString())
            writer.write(",\"proposed_changes\":[")
            changes.useLines { lines ->
                for ((index, line) in lines.withIndex()) {
                    if (index != 0) writer.write(",")
                    writer.write("\n")
                    writer.write(line)
                }
            }
            writer.write("\n]}\n")
            writer.flush()
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }
}
