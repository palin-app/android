package org.persiansms.app.sms.classification

import android.content.Context
import android.util.Log
import org.persiansms.app.BuildConfig
import java.io.File

internal class LiteRoutingClassifier(context: Context) : MessageClassifier {
    private val app = context.applicationContext
    private val fallback by lazy {
        File(app.noBackupFilesDir, "use-v58").isFile.also {
            if (it) activeVersion = OfflineMessageClassifier.VERSION
        }
    }
    private val model by lazy {
        runCatching {
            LiteV2Model.load(app.assets.open(LiteV2Model.ASSET)).also { loaded ->
                check(loaded.score(RUNTIME_PROBE).isFinite())
                val guard = LiteV2Protection.evaluate(ClassificationText(RUNTIME_PROBE))
                check(guard.action == LiteV2Protection.Action.CAMPAIGN_NEGATED_ACCOUNT && !guard.veto)
            }
        }.onSuccess {
            if (BuildConfig.DEBUG) Log.i("PersianSMS.LiteV2", "Active version $VERSION with Kotlin protection and cutoff ${LiteV2Model.THRESHOLD}")
        }.onFailure {
            if (BuildConfig.DEBUG) Log.w("PersianSMS.LiteV2", "Checkpoint initialization failed: ${it.javaClass.simpleName}")
        }
    }

    override val version: Int get() = activeVersion

    fun warm() {
        if (!fallback) model
    }

    override fun classify(body: String, sender: String): ClassificationDecision = inspect(body, sender).analysis.decision

    override fun analyzeForRouting(body: String, sender: String): MessageAnalysis = inspect(body, sender).analysis

    data class Inspection(
        val analysis: MessageAnalysis,
        val probability: Double?,
        val guardAction: LiteV2Protection.Action?,
    )

    fun inspect(body: String, sender: String): Inspection {
        if (fallback) return Inspection(OfflineMessageClassifier.analyzeForRouting(body, sender), null, null)
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) return Inspection(
            MessageAnalysis(body, KEEP, allowTemplate = false), null, null,
        )
        val probability = model.getOrElse { throw IllegalStateException("Lite V2 asset unavailable") }.score(body)
        check(probability.isFinite())
        val guard = LiteV2Protection.evaluate(ClassificationText(body))
        val decision = when {
            guard.veto -> when (guard.action) {
                LiteV2Protection.Action.PERSONAL_VISIT -> ClassificationDecision(
                    Classification.PERSONAL, setOf(ClassificationReason.PERSONAL_CONVERSATION), setOf(ProtectionSignal.PERSONAL),
                )
                LiteV2Protection.Action.REFERENCED_SERVICE_FEEDBACK -> ClassificationDecision(
                    Classification.SERVICE, setOf(ClassificationReason.SURVEY_INVITATION), setOf(ProtectionSignal.SERVICE),
                )
                else -> guard.original
            }
            guard.original.classification == Classification.POSSIBLE_AUTHENTICATION -> guard.original
            guard.original.protection.isEmpty() && BlockedKeywords.matches(body) -> BlockedKeywords.decision
            probability >= LiteV2Model.THRESHOLD -> {
                val reasons = guard.original.reasons.intersect(setOf(ClassificationReason.EXPLICIT_SOLICITATION))
                ClassificationDecision(Classification.PROMOTION, reasons + ClassificationReason.LITE_V2_SCORE)
            }
            guard.action == LiteV2Protection.Action.UNCHANGED && guard.original.protection.isNotEmpty() -> guard.original
            else -> KEEP
        }
        return Inspection(
            MessageAnalysis(body, decision, guard.text, allowTemplate = decision.archive), probability, guard.action,
        )
    }

    companion object {
        const val VERSION = 59
        @Volatile var activeVersion = VERSION
            private set
        private const val RUNTIME_PROBE =
            "ثبت سفارش با هدیه شروع شد. هنوز اشتراکی با این پیشنهاد تمدید نشده. اگر میخواهی، خرید را ثبت کن."
        private val KEEP = ClassificationDecision(Classification.UNKNOWN, setOf(ClassificationReason.INSUFFICIENT_EVIDENCE))
    }
}
