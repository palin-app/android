package org.persiansms.app.sms.classification

import android.content.Context
import android.util.Log
import org.persiansms.app.BuildConfig
import java.io.File

internal class PalayRoutingClassifier(context: Context) : MessageClassifier {
    private val app = context.applicationContext
    private val fallback by lazy {
        File(app.noBackupFilesDir, "use-v58").isFile.also {
            if (it) activeVersion = OfflineMessageClassifier.VERSION
        }
    }
    private val model by lazy {
        runCatching {
            PalayModel.load(app.assets.open(PalayModel.ASSET)).also { loaded ->
                check(loaded.score(RUNTIME_PROBE).isFinite())
                val guard = PalayProtection.evaluate(ClassificationText(RUNTIME_PROBE))
                check(guard.action == PalayProtection.Action.CAMPAIGN_NEGATED_ACCOUNT && !guard.veto)
            }
        }.onSuccess {
            if (BuildConfig.DEBUG) Log.i(
                "PersianSMS.Palay", "PALAY ${PalayModel.RELEASE_VERSION} active with Kotlin protection and cutoff ${PalayModel.THRESHOLD}",
            )
        }.onFailure {
            if (BuildConfig.DEBUG) Log.w("PersianSMS.Palay", "Checkpoint initialization failed: ${it.javaClass.simpleName}")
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
        val guardAction: PalayProtection.Action?,
    )

    fun inspect(body: String, sender: String): Inspection {
        if (fallback) return Inspection(OfflineMessageClassifier.analyzeForRouting(body, sender), null, null)
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) return Inspection(
            MessageAnalysis(body, KEEP, allowTemplate = false), null, null,
        )
        val probability = model.getOrElse { throw IllegalStateException("PALAY asset unavailable") }.score(body)
        check(probability.isFinite())
        val guard = PalayProtection.evaluate(ClassificationText(body))
        val decision = when {
            guard.veto -> when (guard.action) {
                PalayProtection.Action.PERSONAL_VISIT -> ClassificationDecision(
                    Classification.PERSONAL, setOf(ClassificationReason.PERSONAL_CONVERSATION), setOf(ProtectionSignal.PERSONAL),
                )
                PalayProtection.Action.REFERENCED_SERVICE_FEEDBACK -> ClassificationDecision(
                    Classification.SERVICE, setOf(ClassificationReason.SURVEY_INVITATION), setOf(ProtectionSignal.SERVICE),
                )
                else -> guard.original
            }
            guard.original.classification == Classification.POSSIBLE_AUTHENTICATION -> guard.original
            guard.original.protection.isEmpty() && BlockedKeywords.matches(body) -> BlockedKeywords.decision
            probability >= PalayModel.THRESHOLD -> {
                val reasons = guard.original.reasons.intersect(setOf(ClassificationReason.EXPLICIT_SOLICITATION))
                ClassificationDecision(Classification.PROMOTION, reasons + ClassificationReason.PALAY_SCORE)
            }
            guard.action == PalayProtection.Action.UNCHANGED && guard.original.protection.isNotEmpty() -> guard.original
            else -> KEEP
        }
        return Inspection(
            MessageAnalysis(body, decision, guard.text, allowTemplate = decision.archive), probability, guard.action,
        )
    }

    companion object {
        const val ROUTING_REVISION = 59
        @Volatile var activeVersion = ROUTING_REVISION
            private set
        private const val RUNTIME_PROBE =
            "ثبت سفارش با هدیه شروع شد. هنوز اشتراکی با این پیشنهاد تمدید نشده. اگر میخواهی، خرید را ثبت کن."
        private val KEEP = ClassificationDecision(Classification.UNKNOWN, setOf(ClassificationReason.INSUFFICIENT_EVIDENCE))
    }
}
