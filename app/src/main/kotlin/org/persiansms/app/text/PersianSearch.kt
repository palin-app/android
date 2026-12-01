package org.persiansms.app.text

import java.text.Normalizer
import java.util.Locale

internal class PersianSearch(query: String) {
    private val needle = normalize(query)
    private val joinedNeedle = normalize(query, joinNonJoiners = true)
    private val asciiWord = needle.isNotEmpty() && needle.all { it in 'a'..'z' || it in '0'..'9' }
    val isEmpty: Boolean get() = needle.isEmpty()

    fun matches(text: String): Boolean {
        if (isEmpty) return true
        if (asciiWord && text.all { it.code < 128 }) return text.contains(needle, ignoreCase = true)
        val normalized = normalize(text)
        return normalized.contains(needle) ||
            (joinedNeedle != needle && normalized.contains(joinedNeedle)) ||
            ('\u200c' in text && normalize(text, joinNonJoiners = true).contains(joinedNeedle))
    }

    companion object {
        fun normalize(text: String, joinNonJoiners: Boolean = false): String = buildString(text.length) {
            val folded = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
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
