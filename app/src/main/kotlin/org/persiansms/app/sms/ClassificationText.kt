package org.persiansms.app.sms

import org.persiansms.app.data.PersianSearch

internal class ClassificationText(private val body: String) {
    private val normalized = body.lineSequence().joinToString("\n") {
        PersianSearch.normalize(ClassificationRules.bidiControls.replace(it, ""))
            .replace('أ', 'ا').replace('إ', 'ا').replace('ٱ', 'ا').replace('ۀ', 'ه')
    }
    private val withoutUrls = ClassificationRules.url.replace(normalized, " ")
    val hasUnsubscribeFooter = ClassificationRules.unsubscribe.containsMatchIn(withoutUrls)
    val lines = ClassificationRules.unsubscribe.replace(withoutUrls, " ")
    val text = lines.replace(ClassificationRules.spaces, " ").trim()
    val hasRetrieverPrefix = normalized.trimStart().startsWith("<#>")
    fun hasRetrieverHash(): Boolean = body.lineSequence().map { it.trim() }.lastOrNull {
        it.isNotEmpty() && !ClassificationRules.unsubscribe.matches(PersianSearch.normalize(it))
    }?.let { hash ->
        ClassificationRules.appHash.matches(hash) && hash.any(Char::isLetter) &&
            (hasRetrieverPrefix || hash.any { it.isDigit() || it == '+' || it == '/' } ||
                (hash.count(Char::isUpperCase) >= 2 && hash.any(Char::isLowerCase)))
    } == true
}
