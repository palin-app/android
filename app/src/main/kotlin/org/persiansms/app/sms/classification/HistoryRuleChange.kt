package org.persiansms.app.sms.classification

internal class HistoryRuleChange private constructor(
    val previousVersion: Int,
    private val version: Int,
    private val requiredSourceTerms: List<String>,
) {
    fun mayAffect(body: String): Boolean {
        if (requiredSourceTerms.all { it in body }) return true
        if (requiredSourceTerms.any { term -> term.any { it !in body } } && body.none(::canFoldToArabic)) return false
        val normalized = ClassificationText.normalizeLine(body)
        return requiredSourceTerms.all { it in normalized }
    }

    private fun canFoldToArabic(character: Char): Boolean =
        character in '\ufb50'..'\ufdff' || character in '\ufe70'..'\ufeff' || character == '\ud83b'

    companion object {
        private val scopedChanges = listOf(HistoryRuleChange(36, 37, listOf(ServiceMarketing.SERVICE_LINE_TERM, "خدم")))

        fun from(previousVersion: Int): HistoryRuleChange? = scopedChanges.firstOrNull {
            it.previousVersion == previousVersion && it.version == OfflineMessageClassifier.VERSION
        }
    }
}
