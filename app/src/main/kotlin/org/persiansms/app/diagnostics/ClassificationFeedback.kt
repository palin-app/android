package org.persiansms.app.diagnostics

import org.json.JSONArray
import org.json.JSONObject
import org.persiansms.app.BuildConfig
import org.persiansms.app.sms.classification.ClassificationDecision
import org.persiansms.app.sms.classification.PalayRoutingClassifier
import org.persiansms.app.sms.classification.PalayModel
import java.util.Locale

internal data class ClassificationFeedback(
    val decision: ClassificationDecision?,
    val archived: Boolean,
    val expectedSpam: Boolean = !archived,
    val excerpt: String? = null,
) {
    fun toJson() = JSONObject().apply {
        put("appVersion", BuildConfig.VERSION_NAME)
        val revision = PalayRoutingClassifier.activeVersion
        put("classifierVersion", revision)
        if (revision == PalayRoutingClassifier.ROUTING_REVISION) {
            put("modelId", PalayModel.ID)
            put("modelVersion", PalayModel.RELEASE_VERSION)
        }
        put("detectedCategory", decision?.classification?.name ?: "UNAVAILABLE")
        val reasons = decision?.reasons.orEmpty().map { it.name }
        put("triggeredRules", JSONArray(reasons))
        put("decisionReasons", JSONArray(reasons + decision?.protection.orEmpty().map { "PROTECTED_${it.name}" }))
        put("classifierDecision", decision?.let { if (it.archive) "SPAM" else "INBOX" } ?: "UNAVAILABLE")
        put("observedLocation", if (archived) "SPAM" else "INBOX")
        put("expectedClassification", if (expectedSpam) "SPAM" else "INBOX")
        excerpt?.let { put("sanitizedExcerpt", sanitizeDiagnosticExcerpt(it)) }
    }
}

private val diagnosticWords = setOf(
    "تخفیف", "خرید", "فروش", "پیشنهاد", "ویژه", "هدیه", "ثبت", "نام", "ارسال", "رایگان", "بسته", "پرداخت",
    "سفارش", "تحویل", "کد", "ورود", "تأیید", "پیامک", "تبلیغ", "مبلغ", "اعتبار", "لغو", "خدمات", "است",
    "sale", "discount", "offer", "order", "delivery", "payment", "verification", "code", "free", "gift",
    "unsubscribe", "shipping", "buy", "now", "message", "your", "is", "for", "and",
)

internal fun sanitizeDiagnosticExcerpt(value: String): String =
    value.take(800).split(Regex("\\s+")).asSequence().filter(String::isNotEmpty).take(100)
        .map { token -> token.lowercase(Locale.ROOT).takeIf(diagnosticWords::contains) ?: "…" }
        .joinToString(" ")
