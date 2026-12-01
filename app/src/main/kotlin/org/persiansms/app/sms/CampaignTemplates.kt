package org.persiansms.app.sms

import org.persiansms.app.sms.PromotionPart.ACTION
import org.persiansms.app.sms.PromotionPart.DEADLINE
import org.persiansms.app.sms.PromotionPart.OFFER
import org.persiansms.app.sms.PromotionPart.TERMS

internal object CampaignTemplates {
    private val fingerprints = setOf(
        listOf(OFFER, ACTION),
        listOf(ACTION, OFFER),
        listOf(OFFER, DEADLINE),
        listOf(DEADLINE, OFFER),
        listOf(OFFER, TERMS),
        listOf(TERMS, OFFER),
        listOf(OFFER, DEADLINE, ACTION),
        listOf(DEADLINE, OFFER, ACTION),
        listOf(OFFER, ACTION, DEADLINE),
        listOf(ACTION, OFFER, DEADLINE),
        listOf(OFFER, TERMS, ACTION),
        listOf(TERMS, OFFER, ACTION),
        listOf(OFFER, TERMS, DEADLINE),
    )

    private val serviceNumber = Regex("""(?:[0-9]{3,8}|[0-9]{12,18})""")
    private val senderLabel = Regex("""[\p{L}\p{N}][\p{L}\p{N} ._-]{1,20}""")
    private val senderSeparators = Regex("""[ .()-]""")

    fun matches(parts: List<PromotionPart>): Boolean = parts in fingerprints

    fun broadcastAddress(sender: String): Boolean {
        if (sender.length > 32) return false
        val address = sender.trim()
        val digits = senderSeparators.replace(address, "")
        val local = digits.removePrefix("+").removePrefix("00")
        val mobile = local.length == 12 && local.startsWith("989")
        return (!mobile && serviceNumber.matches(digits)) ||
            (address.any(Char::isLetter) && senderLabel.matches(address))
    }
}
