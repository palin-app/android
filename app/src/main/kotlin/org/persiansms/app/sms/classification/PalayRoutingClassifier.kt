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
                "PersianSMS.Palay", "PALAY ${PalayModel.RELEASE_VERSION} production routing revision $ROUTING_REVISION active",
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
        val decision = decisionForScore(ClassificationText(body), probability)
        return Inspection(
            MessageAnalysis(body, decision.first, decision.second.text, allowTemplate = decision.first.archive),
            probability, decision.second.action,
        )
    }

    companion object {
        fun decisionForScore(
            message: ClassificationText,
            probability: Double,
        ): Pair<ClassificationDecision, PalayProtection.Result> {
            val above = probability >= PalayModel.THRESHOLD
            val guard = PalayProtection.evaluate(message, aboveThreshold = above)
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
                guard.action == PalayProtection.Action.UNCHANGED && guard.authentication != null -> guard.original
                above -> if (PalayProtection.solicitation(message)) SOLICITATION else PROMOTION
                guard.action == PalayProtection.Action.UNCHANGED && guard.notice != null -> guard.original
                else -> KEEP
            }
            return (if (!above && guard.restorationEvidence) decision.copy(supportsRestoration = true) else decision) to guard
        }
        const val ROUTING_REVISION = 60
        fun representsPalay(revision: Int) = revision in 59..ROUTING_REVISION
        @Volatile var activeVersion = ROUTING_REVISION
            private set
        private const val RUNTIME_PROBE =
            "ثبت سفارش با هدیه شروع شد. هنوز اشتراکی با این پیشنهاد تمدید نشده. اگر میخواهی، خرید را ثبت کن."
        private val KEEP = ClassificationDecision(Classification.UNKNOWN, setOf(ClassificationReason.INSUFFICIENT_EVIDENCE))
        private val PROMOTION = ClassificationDecision(Classification.PROMOTION, setOf(ClassificationReason.PALAY_SCORE))
        private val SOLICITATION = PROMOTION.copy(
            reasons = PROMOTION.reasons + ClassificationReason.EXPLICIT_SOLICITATION,
        )
    }
}
