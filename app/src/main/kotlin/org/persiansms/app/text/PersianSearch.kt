package org.persiansms.app.text

import java.text.Normalizer
import java.util.Locale

internal class PersianSearch(query: String) {
    val normalizedQuery: String
    private val joinedNeedle: String

    init {
        val folded = fold(query)
        normalizedQuery = normalizeFolded(folded, joinNonJoiners = false)
        joinedNeedle = if ('\u200c' in folded) normalizeFolded(folded, joinNonJoiners = true) else normalizedQuery
    }

    private val asciiWord = normalizedQuery.isNotEmpty() && normalizedQuery.all { it in 'a'..'z' || it in '0'..'9' }
    val isEmpty: Boolean get() = normalizedQuery.isEmpty()

    fun matches(text: String): Boolean {
        if (isEmpty) return true
        if (asciiWord && text.all { it.code < 128 }) return text.contains(normalizedQuery, ignoreCase = true)
        val folded = fold(text)
        val normalized = normalizeFolded(folded, joinNonJoiners = false)
        return normalized.contains(normalizedQuery) ||
            (joinedNeedle != normalizedQuery && normalized.contains(joinedNeedle)) ||
            ('\u200c' in text && normalizeFolded(folded, joinNonJoiners = true).contains(joinedNeedle))
    }

    companion object {
        fun normalize(text: String, joinNonJoiners: Boolean = false): String =
            normalizeFolded(fold(text), joinNonJoiners)

        private fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

        private fun normalizeFolded(folded: String, joinNonJoiners: Boolean): String = buildString(folded.length) {
            var spacePending = false
            for (character in folded) {
                when {
                    joinNonJoiners && character == '\u200c' -> Unit
                    character == '\u200c' || character.isWhitespace() -> spacePending = isNotEmpty()
                    character == '\u0640' || character == '\u200d' || character == '\u200e' ||
                        character == '\u200f' || character == '\u061c' -> Unit
                    isArabicMark(character) -> Unit
                    else -> {
                        if (spacePending) append(' ')
                        spacePending = false
                        append(
                            when (character) {
                                'ي', 'ى' -> 'ی'
                                'ك' -> 'ک'
                                in '٠'..'٩' -> '0' + (character - '٠')
                                in '۰'..'۹' -> '0' + (character - '۰')
                                else -> character
                            },
                        )
                    }
                }
            }
        }

        private fun isArabicMark(character: Char): Boolean =
            character in '\u0600'..'\u08ff' &&
                Character.getType(character) == Character.NON_SPACING_MARK.toInt()
    }
}
