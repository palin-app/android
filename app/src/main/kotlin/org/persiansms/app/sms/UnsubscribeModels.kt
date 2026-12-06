package org.persiansms.app.sms

import kotlinx.coroutines.flow.first
import org.persiansms.app.data.sms.UnsubscribeSelection

internal const val BULK_UNSUBSCRIBE_PREFIX = "unsubscribe-"
internal const val BULK_UNSUBSCRIBE_PAGE = 30

internal enum class UnsubscribeControl { Pause, Resume, Cancel }

internal data class UnsubscribeScanSummary(val scanned: Int, val matching: Int, val rawSenders: Int)

internal data class UnsubscribeMessage(
    val id: Long,
    val date: Long,
    val body: String,
    val instruction: IntRange,
) {
    fun preview(): UnsubscribeMessage {
        var start = (instruction.first - 36).coerceAtLeast(0)
        var end = (start + 200).coerceAtMost(body.length)
        if (body[start].isLowSurrogate()) start--
        if (end < body.length && body[end].isLowSurrogate()) end++
        val prefix = if (start > 0) "…" else ""
        val text = body.substring(start, end).replace('\n', ' ').replace('\r', ' ')
        val suffix = if (end < body.length) "…" else ""
        return copy(
            body = prefix + text + suffix,
            instruction = (instruction.first - start + prefix.length)..(minOf(instruction.last, end - 1) - start + prefix.length),
        )
    }
}

internal data class UnsubscribeMessagePage(val messages: List<UnsubscribeMessage>, val next: SmsKey?)

internal data class UnsubscribeDestination(val sim: Int, val recipient: String)

internal data class UnsubscribeApproval(val selection: UnsubscribeSelection, val sim: SmsSimIdentity) {
    val destination: UnsubscribeDestination get() = UnsubscribeDestination(sim.id, selection.destinationKey)
}
