package org.persiansms.app.sms

import org.persiansms.app.text.PersianSearch
import java.util.Locale

internal fun spamSenderKey(address: String): String? {
    val name = address.trim()
    if (name.isEmpty() || name.length > 128 || name.any(Char::isISOControl)) return null
    val number = smsSearchNumber(name) ?: return name.lowercase(Locale.ROOT)
    return if (number.length == 10 && number.startsWith('9')) "0$number" else number
}

internal fun trainingMobileNumber(address: String): String? =
    spamSenderKey(address)?.takeIf { it.length == 11 && it.startsWith("09") && it.all { digit -> digit in '0'..'9' } }

internal fun isIranianMobileAddress(address: String): Boolean = iranianMobileAddress.matches(
    PersianSearch.normalize(address).filterNot { it in " -().–—−" },
)

private val iranianMobileAddress = Regex("(?:09|\\+989)[0-9]{9}")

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
