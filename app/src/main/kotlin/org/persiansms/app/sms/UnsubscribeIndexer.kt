package org.persiansms.app.sms

import kotlinx.coroutines.flow.first
import org.persiansms.app.data.sms.UnsubscribeCandidate
import org.persiansms.app.data.sms.UnsubscribeScanInstruction
import org.persiansms.app.data.sms.UnsubscribeScanRow
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.classifyOrNull
import java.security.MessageDigest

internal data class IndexedUnsubscribeMessage(
    val row: UnsubscribeScanRow,
    val instructions: List<UnsubscribeScanInstruction>,
    val confirmation: Boolean,
)

internal fun indexUnsubscribeMessage(item: UnsubscribeProviderRow, fingerprint: String, salt: String, digest: MessageDigest): IndexedUnsubscribeMessage {
    val message = item.message
    val sim = message.sim ?: -1
    val recipient = if (item.outgoing) {
        unsubscribeAddress(message.address)?.let(::unsubscribeRecipient).orEmpty()
    } else {
        unsubscribeSenderKey(message.address).orEmpty()
    }
    if (item.outgoing) {
        val row = UnsubscribeScanRow(message.id, fingerprint, sim, recipient, maxOf(message.date, item.sentAt), true,
            promotional = false, standalonePromotion = false, other = false, matching = false, rawSenderHash = null)
        return IndexedUnsubscribeMessage(row, emptyList(), false)
    }
    val analysis = analyzeUnsubscribe(message.body, message.address)
    val decision = if (!analysis.confirmation && recipient.isNotEmpty()) {
        OfflineMessageClassifier.classifyOrNull(message.body, message.address)
    } else null
    val promotion = decision?.archive == true
    val matching = analysis.instructions.any { it.command == "11" }
    val row = UnsubscribeScanRow(
        message.id, fingerprint, sim, recipient, message.date, false,
        promotional = promotion || decision?.classification == Classification.MIXED_SERVICE_PROMOTION,
        standalonePromotion = promotion,
        other = !analysis.confirmation && !promotion && recipient.isNotEmpty(),
        matching = matching,
        rawSenderHash = message.address.takeIf { matching && it.isNotBlank() }?.let { digestHash(digest, salt, it) },
    )
    return IndexedUnsubscribeMessage(
        row,
        analysis.instructions.map { unsubscribeCandidate(message, sim, recipient, it) }.distinctBy(UnsubscribeCandidate::recipient)
            .map(::UnsubscribeScanInstruction),
        analysis.confirmation && unsubscribeAddress(message.address) != null,
    )
}

internal fun unsubscribeFingerprint(item: UnsubscribeProviderRow, salt: String, digest: MessageDigest): String {
    val row = item.message
    val sentAt = if (item.outgoing) item.sentAt else 0L
    return digestHash(digest, salt, "${row.sim}|${row.date}|$sentAt|${item.outgoing}|${row.address.length}|${row.address}${row.body}")
}

private fun digestHash(digest: MessageDigest, salt: String, value: String): String {
    digest.update(salt.toByteArray())
    return android.util.Base64.encodeToString(digest.digest(value.toByteArray()), android.util.Base64.NO_WRAP)
}

internal fun unsubscribeCandidate(row: ScanSms, sim: Int, source: String, result: UnsubscribeInstruction): UnsubscribeCandidate {
    val kind = when (result.eligibility) {
        UnsubscribeEligibility.Bulk -> "bulk"
        UnsubscribeEligibility.Individual -> "individual"
        UnsubscribeEligibility.Review -> when (result.issue) {
            UnsubscribeIssue.UrlSuffix, UnsubscribeIssue.Conflicting -> "ambiguous"
            UnsubscribeIssue.NoReply -> "no_reply"
            UnsubscribeIssue.Alternative -> "alternative"
            else -> "invalid"
        }
    }
    val destination = result.destination?.let(::unsubscribeRecipient)
    val key = when (kind) {
        "bulk" -> checkNotNull(destination)
        "individual" -> "individual|${checkNotNull(destination)}|$source"
        else -> "review|$source|${row.id}|$kind"
    }
    return UnsubscribeCandidate(
        sim, key, result.destination.takeIf { result.eligibility != UnsubscribeEligibility.Review } ?: row.address, 1,
        destination.takeIf { result.eligibility != UnsubscribeEligibility.Review },
        source, row.address, row.id, row.date, result.span.first, result.span.last + 1, kind,
    )
}
