package org.persiansms.app.sms

import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.sms.RetainedSpam

private val previewWhitespace = Regex("""[\s\p{Z}\u0085]+""")

internal fun normalizeSmsPreview(body: String): String = previewWhitespace.replace(body.take(1024), " ").trim()

internal enum class SmsDelivery { Received, Draft, Sending, Sent, DeliveryPending, Delivered, Failed, DeliveryFailed }

internal data class SmsMessageRow(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val read: Boolean,
    val delivery: SmsDelivery,
    val bodyFormat: SmsBodyFormat? = null,
    val threadQuery: String = "",
    val archivedAt: Long? = null,
)

internal data class SmsWebLink(val url: String, val start: Int, val end: Int)

internal fun smsWebLinks(body: String): List<SmsWebLink> = detectLinks(body)

private fun detectLinks(body: String): List<SmsWebLink> {
    val linked = SpannableString(body)
    if (!Linkify.addLinks(linked, Linkify.WEB_URLS)) return emptyList()
    return linked.getSpans(0, linked.length, URLSpan::class.java).map {
        SmsWebLink(it.url, linked.getSpanStart(it), linked.getSpanEnd(it))
    }
}

internal data class SmsConversation(
    val latest: SmsMessageRow,
    val unread: Int,
    val searchQuery: String,
    val pinned: Boolean = false,
    val filters: InboxFilters = InboxFilters(),
    val individual: Boolean = false,
    val folder: String? = null,
    val previewText: String? = null,
) {
    val listId: Long get() = if (individual) latest.id else latest.threadId
}
internal data class SmsReplyContext(val address: String, val incomingBody: String?, val incomingSubscriptionId: Int?)
internal data class SmsKey(val date: Long, val id: Long)
internal val SmsMessageRow.key: SmsKey get() = SmsKey(date, id)
internal val SmsMessageRow.listKey: SmsKey get() = SmsKey(archivedAt ?: date, id)
internal val SmsMessageRow.retainedSpam: Boolean get() = id < 0
internal fun RetainedSpam.messageRow(): SmsMessageRow = SmsMessageRow(
    -id, threadId, address, body, smsDate, true, SmsDelivery.valueOf(delivery), archivedAt = archivedAt,
)
internal data class UnreadSms(
    val id: Long,
    val threadId: Long?,
    val date: Long? = null,
    val dateProjected: Boolean = date != null,
)

internal data class SmsReadResult(
    val changed: Set<SmsKey>,
    val read: Set<SmsKey>,
    val unavailable: Set<SmsKey>,
)
internal data class ScanSms(val id: Long, val address: String, val body: String, val date: Long, val sim: Int? = null)
internal data class IncomingSms(
    val key: String,
    val address: String,
    val body: String,
    val sentAt: Long,
    val receivedAt: Long,
    val subscriptionId: Int,
)
