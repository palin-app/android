package org.persiansms.app.sms.classification

import androidx.annotation.Keep

internal object NativeClassifierText {
    private val ready by lazy {
        initialize(ByteArray(Char.MAX_VALUE.code + 1) { index ->
            val character = index.toChar()
            when {
                character == '\u200c' || character.isWhitespace() -> 1
                character in "\u0640\u200d\u200e\u200f\u061c" -> 2
                character in '\u0600'..'\u08ff' && Character.getType(character) == Character.NON_SPACING_MARK.toInt() -> 2
                else -> 0
            }
        })
    }

    fun normalize(lines: Sequence<String>, prepare: (String) -> String): String {
        check(ready)
        val text = StringBuilder()
        val ends = lines.map {
            text.append(prepare(it))
            text.length
        }.toList().toIntArray()
        val characters = CharArray(text.length)
        text.getChars(0, text.length, characters, 0)
        return checkNotNull(fold(characters, ends)).concatToString()
    }

    @Keep
    @JvmStatic
    private external fun initialize(classes: ByteArray): Boolean

    @Keep
    @JvmStatic
    private external fun fold(text: CharArray, lineEnds: IntArray): CharArray?
}
