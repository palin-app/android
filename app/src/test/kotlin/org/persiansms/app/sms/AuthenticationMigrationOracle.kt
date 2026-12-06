package org.persiansms.app.sms

import org.persiansms.app.sms.classification.AuthenticationDetector
import org.persiansms.app.sms.classification.ClassificationReason
import org.persiansms.app.sms.classification.ClassificationRules
import org.persiansms.app.sms.classification.ClassificationText
import org.persiansms.app.sms.classification.CompactCampaigns
import org.persiansms.app.sms.classification.NativePromotionScorer

internal object AuthenticationMigrationOracle {
    private val ready by lazy {
        NativePromotionScorer.available && initialize(ByteArray(Char.MAX_VALUE.code + 1) { index ->
            val character = index.toChar()
            ((if (character.isWhitespace()) 1 else 0) +
                (if (character.isLetter()) 2 else 0) +
                (if (character.isDigit()) 4 else 0)).toByte()
        })
    }

    fun matches(body: String): Boolean {
        check(ready)
        if (body.length > ClassificationText.MAX_LENGTH || body.isBlank()) return true
        val message = ClassificationText(body, useNative = false)
        val expected = AuthenticationDetector.detect(message)
        val values = checkNotNull(detect(message.lines.toCharArray(), Input(message)))
        val reason = when (values[0]) {
            0 -> null
            1 -> ClassificationReason.STANDALONE_NUMBER
            2 -> ClassificationReason.AUTHENTICATION_CONTEXT
            3 -> ClassificationReason.SMS_RETRIEVER_FORMAT
            4 -> ClassificationReason.AMBIGUOUS_AUTHENTICATION_CODE
            else -> error("Unknown authentication result")
        }
        val code = if (values[1] < 0) null else message.lines.substring(values[1], values[2])
        return expected?.reason == reason && expected?.code == code
    }

    private class Input(private val message: ClassificationText) {
        fun retrieverState(): Int =
            (if (message.hasRetrieverHash) 1 else 0) + (if (message.hasRetrieverPrefix) 2 else 0)

        fun purchaseVoucher(start: Int, end: Int): Int {
            val number = checkNotNull(ClassificationRules.code.find(message.lines, start))
            check(number.range.first == start && number.range.last + 1 == end)
            return if (CompactCampaigns.isPurchaseVoucher(message, number)) 1 else 0
        }
    }

    @JvmStatic
    private external fun initialize(classes: ByteArray): Boolean

    @JvmStatic
    private external fun detect(lines: CharArray, input: Input): IntArray?
}
