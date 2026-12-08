package org.persiansms.app.sms

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.PalinFeedback
import org.persiansms.app.data.sms.SmsMetadataDao
import java.io.File
import java.security.MessageDigest
import java.util.Locale

internal data class PalinTrainingPreview(
    val samples: List<PalinTrainingSample>,
)

internal data class PalinTrainingSample(
    val id: Long,
    val date: Long,
    val text: String,
    val kind: PalinTrainingKind,
    val origin: String,
    val before: String?,
)

internal enum class PalinTrainingKind { FALSE_NEGATIVE, HUMAN_LABEL, ADAPTIVE_SPAM }

internal class PalinTrainingExport(
    private val context: Context,
    private val learning: PalinLearningRepository,
    private val access: SmsAccessManager,
    private val metadata: SmsMetadataDao,
    private val provider: SmsProvider,
) {
    suspend fun preview(): PalinTrainingPreview = withContext(Dispatchers.IO) {
        check(access.canReadSms())
        val prepared = ArrayList<PalinTrainingSample>()
        var before = Long.MAX_VALUE
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = metadata.labeledSpamPage(before, PAGE_SIZE)
            if (page.isEmpty()) break
            val (liveIds, retainedIds) = page.map(ArchivedMessage::smsId).partition { it > 0 }
            val live = provider.incomingMessages(liveIds)
            val retained = metadata.retainedSpam(retainedIds.map { -it }, null)
                .filter { it.delivery == SmsDelivery.Received.name }.associateBy { -it.id }
            val labels = learning.dao.activeFeedback((live.keys + retained.values.map { it.sourceId }).distinct())
                .groupBy(PalinFeedback::smsId)
            val fingerprints = if (labels.isEmpty()) null else learning.ready().personalization.fingerprints
            for (archived in page) {
                val local = retained[archived.smsId]
                val row = live[archived.smsId] ?: local?.messageRow() ?: continue
                if (archived.smsDate != row.date) continue
                val sourceId = local?.sourceId ?: row.id
                val label = labels[sourceId]?.let { entries ->
                    val identity = checkNotNull(fingerprints).message(sourceId, row.date, row.address, row.body)
                    entries.filter { it.smsDate == row.date && it.fingerprint == identity }.maxByOrNull(PalinFeedback::id)
                }
                if (label?.spam == false) continue
                if (label == null && archived.origin !in exportOrigins) continue
                prepared += archived.toSample(row.body, label)
            }
            before = page.last().smsId
        }
        check(access.canReadSms())
        PalinTrainingPreview(prepared)
    }

    suspend fun save(uri: Uri, reviewed: PalinTrainingPreview, selected: Set<Long>) = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val bytes = document(reviewed, selected)
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
    }

    suspend fun share(reviewed: PalinTrainingPreview, selected: Set<Long>): Uri = withContext(Dispatchers.IO) {
        val bytes = document(reviewed, selected)
        val folder = File(context.cacheDir, "palin-training").apply { mkdirs() }
        val stale = System.currentTimeMillis() - DAY_MILLIS
        folder.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.delete() }
        val output = File.createTempFile("palin-training-", ".json", folder)
        try {
            output.writeBytes(bytes)
            FileProvider.getUriForFile(context, "${context.packageName}.diagnostics", output)
        } catch (error: Exception) {
            output.delete()
            throw error
        }
    }

    private suspend fun document(reviewed: PalinTrainingPreview, selected: Set<Long>): ByteArray {
        val current = preview()
        val chosen = reviewed.samples.filter { it.id in selected }
        val currentById = current.samples.associateBy(PalinTrainingSample::id)
        check(chosen.isNotEmpty() && chosen.all { currentById[it.id] == it })
        return JSONObject().apply {
            put("schema", "palin-human-feedback")
            put("schemaVersion", 1)
            put("textRedacted", false)
            put("summary", JSONObject().apply {
                put("sampleCount", chosen.size)
                put("spamCount", chosen.size)
                put("hamCount", 0)
                put("excludedByUser", reviewed.samples.size - chosen.size)
            })
            put("falseNegatives", chosen.toJson(PalinTrainingKind.FALSE_NEGATIVE))
            put("falsePositives", JSONArray())
            put("otherHumanLabels", chosen.toJson(PalinTrainingKind.HUMAN_LABEL))
            put("adaptiveSpam", chosen.toJson(PalinTrainingKind.ADAPTIVE_SPAM))
        }.toString().toByteArray(Charsets.UTF_8)
    }

    private fun List<PalinTrainingSample>.toJson(kind: PalinTrainingKind) = JSONArray().apply {
        for (sample in this@toJson.filter { it.kind == kind }) {
            put(JSONObject().apply {
                put("text", sample.text)
                put("contentSha256", contentDigest(sample.text))
                put("label", "spam")
                put("feedbackOrigin", sample.origin)
                put("errorType", if (kind == PalinTrainingKind.FALSE_NEGATIVE) "false_negative" else JSONObject.NULL)
                val before = sample.before?.let(::JSONObject)
                put("decisionBeforeFeedback", JSONObject().apply {
                    for (field in HISTORICAL_FIELDS) put(field, before?.opt(field) ?: JSONObject.NULL)
                })
            })
        }
    }

    private fun ArchivedMessage.toSample(text: String, label: PalinFeedback?): PalinTrainingSample {
        val historical = label?.before?.let(::JSONObject)
        val manual = label != null || origin == ArchivedMessage.MANUAL
        val kind = when {
            !manual -> PalinTrainingKind.ADAPTIVE_SPAM
            historical?.optString("decisionOrigin") in verifiedEngineOrigins &&
                historical?.optString("finalDecision") == "ham" -> PalinTrainingKind.FALSE_NEGATIVE
            else -> PalinTrainingKind.HUMAN_LABEL
        }
        val exportOrigin = when {
            manual -> "explicit_incoming_message"
            origin == ArchivedMessage.SENDER_RULE -> "sender_rule"
            else -> "adaptive"
        }
        return PalinTrainingSample(smsId, checkNotNull(smsDate), text, kind, exportOrigin, label?.before)
    }

    private companion object {
        const val DAY_MILLIS = 86_400_000L
        const val PAGE_SIZE = 64
        val exportOrigins = setOf(ArchivedMessage.MANUAL, ArchivedMessage.LEARNED, ArchivedMessage.SENDER_RULE, ArchivedMessage.RETAINED)
        val verifiedEngineOrigins = setOf("base", "adaptive", "protection")
        val HISTORICAL_FIELDS = listOf(
            "baseCategory", "baseDecision", "baseProbability", "adaptiveLogitDelta", "finalDecision", "reason",
            "protection", "decisionOrigin", "baseModelVersion", "baseModelHash", "routingVersion",
        )
        fun contentDigest(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
    }
}
