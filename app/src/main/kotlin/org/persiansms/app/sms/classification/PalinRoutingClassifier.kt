package org.persiansms.app.sms.classification

import android.content.Context
import android.util.Log
import org.persiansms.app.BuildConfig
import java.io.File

internal class PalinRoutingClassifier(context: Context) : MessageClassifier {
    private val app = context.applicationContext
    private val fallback by lazy {
        File(app.noBackupFilesDir, "use-v58").isFile.also {
            if (it) activeVersion = OfflineMessageClassifier.VERSION
        }
    }
    private val model by lazy {
        runCatching {
            PalinModel.load(app.assets.open(PalinModel.ASSET)).also { loaded ->
                check(loaded.score(RUNTIME_PROBE).isFinite())
                val guard = PalinProtection.evaluate(ClassificationText(RUNTIME_PROBE))
                check(guard.action == PalinProtection.Action.CAMPAIGN_NEGATED_ACCOUNT && !guard.veto)
            }
        }.onSuccess {
            if (BuildConfig.DEBUG) Log.i(
                "PALIN.Palin", "PALIN ${PalinModel.RELEASE_VERSION} production routing revision $ROUTING_REVISION active",
            )
        }.onFailure {
            if (BuildConfig.DEBUG) Log.w("PALIN.Palin", "Checkpoint initialization failed: ${it.javaClass.simpleName}")
        }
    }

    override val version: Int get() = if (fallback) OfflineMessageClassifier.VERSION else ROUTING_REVISION

    fun warm() {
        if (!fallback) model
    }

    override fun classify(body: String, sender: String): ClassificationDecision = inspect(body, sender).analysis.decision

    override fun analyzeForRouting(body: String, sender: String): MessageAnalysis = inspect(body, sender).analysis

    data class Inspection(
        val analysis: MessageAnalysis,
        val probability: Double?,
        val guardAction: PalinProtection.Action?,
        val adaptive: PalinAssessment? = null,
        val legacyTemplate: AdaptiveTemplate? = null,
    )

    fun inspect(
        body: String, sender: String, personalization: PalinPersonalization? = null,
        legacySalt: String? = null,
    ): Inspection {
        if (fallback) return Inspection(OfflineMessageClassifier.analyzeForRouting(body, sender), null, null)
        val eligible = body.length <= ClassificationText.MAX_LENGTH && body.isNotBlank()
        val loaded = if (eligible) model.getOrElse {
            if (personalization == null) throw IllegalStateException("PALIN asset unavailable")
            null
        } else null
        val evaluation = loaded?.let {
            if (personalization == null) it.evaluate(body, includeFeatures = false)
            else classificationOrNull { it.evaluate(body, includeFeatures = false) }
        }
        val probability = evaluation?.let { PalinModel.probability(it.logit) }
        val text = if (eligible) ClassificationText(body) else null
        val scored = if (probability != null && text != null) {
            if (personalization == null) {
                check(probability.isFinite())
                decisionForScore(text, probability)
            } else if (probability.isFinite()) classificationOrNull { decisionForScore(text, probability) } else null
        } else null
        val (base, guard) = scored ?: (KEEP to null)
        val baseProbability = probability.takeIf { scored != null }
        val analysis = MessageAnalysis(body, base, text, allowTemplate = base.archive)
        if (personalization == null) return Inspection(analysis, baseProbability, guard?.action)

        val signature = personalization.fingerprints.sample(body)
        val normalized = if (eligible) evaluation?.normalized ?: PalinText.normalize(body) else ""
        val vector = PalinAdaptiveVector.from(normalized, personalization.fingerprints)
        val match = personalization.model?.match(signature, vector)
        val decision = personalize(base, guard, match)
        return Inspection(
            if (decision == base) analysis else MessageAnalysis(body, decision, text, allowTemplate = false),
            baseProbability, guard?.action,
            PalinAssessment(
                base, decision, baseProbability, guard?.action ?: PalinProtection.Action.UNCHANGED, match, signature,
                vector.anchors,
            ),
            legacySalt?.let(analysis::template),
        )
    }

    companion object {
        fun personalize(
            base: ClassificationDecision, guard: PalinProtection.Result?, match: PalinFeedbackMatch?,
        ): ClassificationDecision {
            if (match == null) return base
            if (!match.spam) return KEEP.copy(reasons = setOf(ClassificationReason.PALIN_ADAPTIVE), supportsRestoration = true)
            if (!match.exact && (guard == null || guard.veto || guard.authentication != null || guard.notice != null ||
                    base.protection.isNotEmpty() || base.supportsRestoration)
            ) return base
            return PROMOTION.copy(reasons = setOf(ClassificationReason.PALIN_ADAPTIVE))
        }

        fun decisionForScore(
            message: ClassificationText,
            probability: Double,
        ): Pair<ClassificationDecision, PalinProtection.Result> {
            val above = probability >= PalinModel.THRESHOLD
            val guard = PalinProtection.evaluate(message, aboveThreshold = above)
            val decision = when {
                guard.veto -> when (guard.action) {
                    PalinProtection.Action.PERSONAL_VISIT -> ClassificationDecision(
                        Classification.PERSONAL, setOf(ClassificationReason.PERSONAL_CONVERSATION), setOf(ProtectionSignal.PERSONAL),
                    )
                    PalinProtection.Action.REFERENCED_SERVICE_FEEDBACK -> ClassificationDecision(
                        Classification.SERVICE, setOf(ClassificationReason.SURVEY_INVITATION), setOf(ProtectionSignal.SERVICE),
                    )
                    else -> guard.original
                }
                guard.action == PalinProtection.Action.UNCHANGED && guard.authentication != null -> guard.original
                above -> if (PalinProtection.solicitation(message)) SOLICITATION else PROMOTION
                guard.action == PalinProtection.Action.UNCHANGED && guard.notice != null -> guard.original
                else -> KEEP
            }
            return (if (!above && guard.restorationEvidence) decision.copy(supportsRestoration = true) else decision) to guard
        }
        val ROUTING_REVISION = if (BuildConfig.PALIN_REVIEW_MODEL) 67 else 66
        fun representsPalin(revision: Int) = revision in 59..ROUTING_REVISION
        @Volatile var activeVersion = ROUTING_REVISION
            private set
        private const val RUNTIME_PROBE =
            "ثبت سفارش با هدیه شروع شد. هنوز اشتراکی با این پیشنهاد تمدید نشده. اگر میخواهی، خرید را ثبت کن."
        private val KEEP = ClassificationDecision(Classification.UNKNOWN, setOf(ClassificationReason.INSUFFICIENT_EVIDENCE))
        private val PROMOTION = ClassificationDecision(Classification.PROMOTION, setOf(ClassificationReason.PALIN_SCORE))
        private val SOLICITATION = PROMOTION.copy(
            reasons = PROMOTION.reasons + ClassificationReason.EXPLICIT_SOLICITATION,
        )
    }
}

internal data class PalinPersonalization(
    val fingerprints: PalinFingerprints,
    val model: PalinAdaptiveModel? = null,
)

internal data class PalinAssessment(
    val base: ClassificationDecision,
    val decision: ClassificationDecision,
    val baseProbability: Double?,
    val guard: PalinProtection.Action,
    val match: PalinFeedbackMatch?,
    val signature: String,
    val anchors: List<Long>,
) {
    val candidateKeys: List<String>
        get() = listOf("exact:$signature") + anchors.map { "phrase:$it" }
}
