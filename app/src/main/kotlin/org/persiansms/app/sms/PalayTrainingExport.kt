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
import org.persiansms.app.data.sms.PalayFeedback
import org.persiansms.app.sms.classification.AuthenticationDetector
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.EssentialDetector
import org.persiansms.app.sms.classification.PalayCommercialEvidence
import org.persiansms.app.sms.classification.PalayProtection
import org.persiansms.app.sms.classification.PalayText
import org.persiansms.app.sms.classification.ProtectionSignal
import org.persiansms.app.sms.classification.classificationOrNull
import java.io.File
import java.security.MessageDigest
import java.util.Locale

internal data class PalayTrainingPreview(
    val samples: List<PalayTrainingSample>,
    val privacyExcluded: Int,
)

internal data class PalayTrainingSample(
    val id: Long,
    val spam: Boolean,
    val text: String,
    val kind: PalayTrainingKind,
    val before: String?,
)

internal enum class PalayTrainingKind { FALSE_NEGATIVE, FALSE_POSITIVE, HUMAN_LABEL }

internal class PalayTrainingExport(
    private val context: Context,
    private val learning: PalayLearningRepository,
    private val access: SmsAccessManager,
    private val contacts: SmsContacts,
    private val provider: SmsProvider,
) {
    suspend fun preview(): PalayTrainingPreview = withContext(Dispatchers.IO) {
        check(access.canReadSms())
        val revision = contacts.revision.value
        val saved = checkNotNull(contacts.savedNumbers())
        val prepared = ArrayList<PalayTrainingSample>()
        var excluded = 0
        var before = Long.MAX_VALUE
        while (true) {
            currentCoroutineContext().ensureActive()
            val labels = learning.dao.feedbackPage(before, 64)
            if (labels.isEmpty()) break
            val rows = learning.verifiedRows(labels)
            val oneWay = provider.incomingIdsWithoutSentReply(rows.values.map(SmsMessageRow::id).distinct(), includeUnsubscribeReplies = true)
            for (label in labels) {
                val row = rows[label.id]?.takeIf { it.id in oneWay && !saved.containsContact(it.address) }
                val text = row?.let { classificationOrNull { sanitize(it.body) } }
                if (text == null) excluded++ else prepared.add(label.toSample(text))
            }
            before = labels.last().id
        }
        check(access.canReadContacts() && access.canReadSms() && revision == contacts.revision.value)
        PalayTrainingPreview(prepared, excluded)
    }

    suspend fun save(uri: Uri, reviewed: PalayTrainingPreview, selected: Set<Long>) = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val bytes = document(reviewed, selected)
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
    }

    suspend fun share(reviewed: PalayTrainingPreview, selected: Set<Long>): Uri = withContext(Dispatchers.IO) {
        val bytes = document(reviewed, selected)
        val folder = File(context.cacheDir, "palay-training").apply { mkdirs() }
        val stale = System.currentTimeMillis() - DAY_MILLIS
        folder.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.delete() }
        val output = File.createTempFile("palay-training-", ".json", folder)
        try {
            output.writeBytes(bytes)
            FileProvider.getUriForFile(context, "${context.packageName}.diagnostics", output)
        } catch (error: Exception) {
            output.delete()
            throw error
        }
    }

    private suspend fun document(reviewed: PalayTrainingPreview, selected: Set<Long>): ByteArray {
        val current = preview()
        val chosen = reviewed.samples.filter { it.id in selected }
        val currentById = current.samples.associateBy(PalayTrainingSample::id)
        check(chosen.isNotEmpty() && chosen.all { currentById[it.id] == it })
        val samples = chosen.distinctBy { it.text to it.spam }
        return JSONObject().apply {
            put("schema", "palay-human-feedback")
            put("schemaVersion", 1)
            put("summary", JSONObject().apply {
                put("sampleCount", samples.size)
                put("spamCount", samples.count(PalayTrainingSample::spam))
                put("hamCount", samples.count { !it.spam })
                put("privacyExcluded", current.privacyExcluded)
                put("excludedByUser", reviewed.samples.size - chosen.size)
                put("duplicatesRemoved", chosen.size - samples.size)
            })
            put("falseNegatives", samples.toJson(PalayTrainingKind.FALSE_NEGATIVE))
            put("falsePositives", samples.toJson(PalayTrainingKind.FALSE_POSITIVE))
            put("otherHumanLabels", samples.toJson(PalayTrainingKind.HUMAN_LABEL))
        }.toString().toByteArray(Charsets.UTF_8)
    }

    private fun List<PalayTrainingSample>.toJson(kind: PalayTrainingKind) = JSONArray().apply {
        for (sample in this@toJson.filter { it.kind == kind }) {
            put(JSONObject().apply {
                put("text", sample.text)
                put("contentSha256", contentDigest(sample.text))
                put("label", if (sample.spam) "spam" else "ham")
                put("feedbackOrigin", "explicit_incoming_message")
                put("errorType", when (kind) {
                    PalayTrainingKind.FALSE_NEGATIVE -> "false_negative"
                    PalayTrainingKind.FALSE_POSITIVE -> "false_positive"
                    PalayTrainingKind.HUMAN_LABEL -> JSONObject.NULL
                })
                val before = sample.before?.let(::JSONObject)
                put("decisionBeforeFeedback", JSONObject().apply {
                    for (field in HISTORICAL_FIELDS) put(field, before?.opt(field) ?: JSONObject.NULL)
                })
            })
        }
    }

    private fun PalayFeedback.toSample(text: String): PalayTrainingSample {
        val historical = before?.let(::JSONObject)
        val origin = historical?.optString("decisionOrigin")
        val finalDecision = historical?.optString("finalDecision")
        val kind = when {
            origin !in verifiedEngineOrigins -> PalayTrainingKind.HUMAN_LABEL
            spam && finalDecision == "ham" -> PalayTrainingKind.FALSE_NEGATIVE
            !spam && finalDecision == "spam" -> PalayTrainingKind.FALSE_POSITIVE
            else -> PalayTrainingKind.HUMAN_LABEL
        }
        return PalayTrainingSample(id, spam, text, kind, before)
    }

    private fun sanitize(body: String): String? {
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) return null
        val text = ClassificationText(body)
        val auth = AuthenticationDetector.detect(text)
        if (auth != null && !(auth.generic && auth.code?.let { PalayCommercialEvidence.usesGenericCodeForPurchase(text, it) } == true)) return null
        val notice = EssentialDetector.detect(text)
        if (notice?.signal in sensitive || text.hasBankingReference || EssentialDetector.isRestorableNotice(text)) return null
        if (PalayProtection.evaluate(text).action == PalayProtection.Action.PERSONAL_VISIT) return null
        val normalized = PalayText.normalize(body).lowercase(Locale.ROOT)
        var preserved = 0
        val output = PalayText.words.findAll(normalized).take(250).map { match ->
            val word = match.value
            when {
                word in placeholders -> "[$word]"
                word in allowed -> word.also { preserved++ }
                else -> "[redacted]"
            }
        }.fold(ArrayList<String>()) { words, value ->
            if (value != "[redacted]" || words.lastOrNull() != value) words.add(value)
            words
        }
        return output.joinToString(" ").takeIf { preserved >= 2 }
    }

    private companion object {
        const val DAY_MILLIS = 86_400_000L
        val verifiedEngineOrigins = setOf("base", "adaptive", "protection")
        val HISTORICAL_FIELDS = listOf(
            "baseCategory", "baseDecision", "baseProbability", "adaptiveLogitDelta", "finalDecision", "reason",
            "protection", "decisionOrigin", "baseModelVersion", "baseModelHash", "routingVersion",
        )
        val sensitive = setOf(ProtectionSignal.AUTHENTICATION, ProtectionSignal.FINANCIAL, ProtectionSignal.SECURITY, ProtectionSignal.PERSONAL)
        val placeholders = setOf("url", "email", "iban", "card_number", "phone_number", "private_code",
            "date", "time", "amount", "percent", "private_field", "person_name", "number")
        val allowed = (
            "تخفیف حراج کوپن کد خرید فروش پیشنهاد سفارش ویژه تا پایان اعتبار مهلت انقضا فعال سازی فعالسازی " +
                "ارسال رایگان تحویل بسته جایزه بازگشت وجه پاداش هدیه درصد تومان ریال تومن مبلغ بازپرداخت " +
                "پرداخت قسط اقساط تسهیلات وام درخواست دریافت عضویت ثبت نام ثبتنام جشنواره کمپین رزرو لغو " +
                "مشترک مشتری محصول محصولات خدمات سرویس موجود تمدید اشتراک طرح شرایط محدود آنلاین اینترنتی " +
                "بخرید سفارش دهید بدهید کنید استفاده وارد پیش قبل کمتر کاهش فقط فرصت جدید امکان تایید " +
                "اعلام شد است شده و یا با در به را اگر برای از روی همه هر نخستین یادآوری وضعیت پیام " +
                "شرکت کنید بازار مشاهده قیمت موجودی شروع اطلاع پایان این آن sale order now buy redeem " +
                "purchase clearance gift renewal delivery support subscription reward cashback installment " +
                "signup offer discount code coupon free checkout apply expires shipping limited activation"
            ).split(" ").toSet()

        fun contentDigest(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
    }
}
