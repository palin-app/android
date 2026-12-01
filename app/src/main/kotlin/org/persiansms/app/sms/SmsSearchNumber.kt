package org.persiansms.app.sms

import org.persiansms.app.text.PersianSearch

internal fun smsSearchNumber(value: String): String? {
    val number = buildString {
        for (character in PersianSearch.normalize(value)) {
            when {
                character in '0'..'9' -> append(character)
                character == '+' && isEmpty() -> append(character)
                character in " -().–—−" -> Unit
                else -> return null
            }
        }
    }
    if (number.none { it in '0'..'9' }) return null
    return when {
        number.startsWith("+98") && number.length > 3 -> "0" + number.substring(3)
        number.startsWith("0098") && number.length > 4 -> "0" + number.substring(4)
        number.startsWith("98") && number.length == 12 -> "0" + number.substring(2)
        else -> number
    }
}
