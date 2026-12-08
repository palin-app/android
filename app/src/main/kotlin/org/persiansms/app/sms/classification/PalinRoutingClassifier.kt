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

    fun canLearn(): Boolean = !fallback && model.isSuccess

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
        body: String, sender: String, personalization: PalinPersonalization? = null, training: Boolean = false,
        legacySalt: String? = null,
    ): Inspection {
        if (fallback) return Inspection(OfflineMessageClassifier.analyzeForRouting(body, sender), null, null)
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) return Inspection(
            MessageAnalysis(body, KEEP, allowTemplate = false), null, null,
        )
        val text = ClassificationText(body)
        val campaign = personalization?.let { classificationOrNull { PalinCampaign.find(text) } }
        val family = campaign?.family ?: 0
        val learned = personalization?.model
        val usesWeights = campaign != null && family in learned?.weights.orEmpty()
        val evaluation = model.getOrElse { throw IllegalStateException("PALIN asset unavailable") }
            .evaluate(body, includeFeatures = training || usesWeights)
        val probability = PalinModel.probability(evaluation.logit)
        check(probability.isFinite())
        val (base, guard) = decisionForScore(text, probability)
        val analysis = MessageAnalysis(body, base, text, allowTemplate = base.archive)
        if (personalization == null) return Inspection(analysis, probability, guard.action)

        val signature = if (training || base.archive) {
            classificationOrNull { personalization.fingerprints.sample(evaluation.normalized) }
        } else null
        val vector = if (training || usesWeights) {
            classificationOrNull { PalinAdaptiveVector.from(evaluation, campaign) }
        } else null
        val delta = learned?.delta(family, vector) ?: 0.0
        val negative = base.archive && signature != null && signature in learned?.negativeSamples.orEmpty()
        val decision = personalize(base, guard, evaluation.logit + delta, delta, campaign, negative)
        return Inspection(
            if (decision == base) analysis else MessageAnalysis(body, decision, text, allowTemplate = false),
            probability, guard.action,
            PalinAssessment(
                base, decision, probability, delta, guard.action, negative, family, signature,
                vector.takeIf { training },
            ),
            legacySalt?.let(analysis::template),
        )
    }

    companion object {
        fun personalize(
            base: ClassificationDecision, guard: PalinProtection.Result, logit: Double, delta: Double,
            campaign: PalinCampaign?, negative: Boolean,
        ): ClassificationDecision {
            if (guard.veto || base.protection.isNotEmpty()) return base
            val above = PalinModel.probability(logit) >= PalinModel.THRESHOLD
            return when {
                base.archive && (negative || delta < 0 && !above) ->
                    KEEP.copy(reasons = setOf(ClassificationReason.PALIN_ADAPTIVE), supportsRestoration = negative)
                !base.archive && delta > 0 && above && campaign != null &&
                    guard.authentication == null && guard.notice == null ->
                    PROMOTION.copy(reasons = setOf(ClassificationReason.PALIN_ADAPTIVE))
                else -> base
            }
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
        val ROUTING_REVISION = if (BuildConfig.PALIN_REVIEW_MODEL) 65 else 64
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
    val baseProbability: Double,
    val delta: Double,
    val guard: PalinProtection.Action,
    val negative: Boolean,
    val family: Int,
    val signature: String?,
    val trainingVector: PalinAdaptiveVector?,
) {
    val candidateKeys: List<String>
        get() = listOfNotNull(
            "campaign:$family".takeIf { family != 0 && base.protection.isEmpty() },
            signature?.let { "sample:$it" },
        )
}
