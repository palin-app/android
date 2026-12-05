package org.persiansms.app.sms

private val arabicRun = Regex("""\p{sc=Arabic}[\p{sc=Arabic}\p{M}\u200C\u200D]*""")

internal data class SmsBodyFormat(
    val arabicRuns: List<IntRange>,
    val numericLines: List<IntRange>,
    val links: List<SmsWebLink>,
)

internal fun SmsMessageRow.prepareBody(withLinks: Boolean, query: String = threadQuery): SmsMessageRow =
    copy(bodyFormat = prepareSmsBody(body, withLinks), threadQuery = query)

internal fun prepareSmsBody(body: String, withLinks: Boolean): SmsBodyFormat {
    val arabic = arabicRun.findAll(body).map { it.range }.toList()
    val numeric = buildList {
        var start = 0
        var hasDigit = false
        var hasLetter = false
        for (index in body.indices) {
            val character = body[index]
            if (character == '\n') {
                if (hasDigit && !hasLetter) add(start..index)
                start = index + 1
                hasDigit = false
                hasLetter = false
            } else if (!hasLetter) {
                hasLetter = character.isLetter()
                if (!hasDigit && !hasLetter) hasDigit = character.isDigit()
            }
        }
        if (hasDigit && !hasLetter) add(start until body.length)
    }
    return SmsBodyFormat(arabic, numeric, if (withLinks) smsWebLinks(body) else emptyList())
}
