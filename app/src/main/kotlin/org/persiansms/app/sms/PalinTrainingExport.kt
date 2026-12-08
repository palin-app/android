package org.persiansms.app.sms

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.PalinFeedback
import org.persiansms.app.data.sms.SmsMetadataDao
import java.security.MessageDigest
import java.util.Locale

private data class PalinTrainingSample(
    val text: String,
    val kind: PalinTrainingKind,
    val origin: String,
    val before: String?,
)

private enum class PalinTrainingKind { FALSE_NEGATIVE, HUMAN_LABEL, ADAPTIVE_SPAM }

internal class PalinTrainingExport(
    private val context: Context,
    private val learning: PalinLearningRepository,
    private val access: SmsAccessManager,
    private val metadata: SmsMetadataDao,
    private val provider: SmsProvider,
) {
    private suspend fun collectSamples(): List<PalinTrainingSample> {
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
        return prepared
    }

    suspend fun save(uri: Uri): Int = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val samples = collectSamples()
        val bytes = document(samples)
        currentCoroutineContext().ensureActive()
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
        samples.size
    }

    private suspend fun document(samples: List<PalinTrainingSample>): ByteArray =
        JSONObject().apply {
            put("schema", "palin-human-feedback")
            put("schemaVersion", 1)
            put("textRedacted", false)
            put("summary", JSONObject().apply {
                put("sampleCount", samples.size)
                put("spamCount", samples.size)
                put("hamCount", 0)
                put("excludedByUser", 0)
            })
            put("falseNegatives", samples.toJson(PalinTrainingKind.FALSE_NEGATIVE))
            put("falsePositives", JSONArray())
            put("otherHumanLabels", samples.toJson(PalinTrainingKind.HUMAN_LABEL))
            put("adaptiveSpam", samples.toJson(PalinTrainingKind.ADAPTIVE_SPAM))
        }.toString().toByteArray(Charsets.UTF_8)

    private suspend fun List<PalinTrainingSample>.toJson(kind: PalinTrainingKind) = JSONArray().apply {
        for (sample in this@toJson.filter { it.kind == kind }) {
            currentCoroutineContext().ensureActive()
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
        return PalinTrainingSample(text, kind, exportOrigin, label?.before)
    }

    private companion object {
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
