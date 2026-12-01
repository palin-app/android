package org.persiansms.app.sms

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.BaseColumns
import android.provider.Telephony.Sms
import android.provider.Telephony.TextBasedSmsColumns as Columns
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.sms.ArchivedPosition

internal enum class SmsDelivery { Received, Draft, Sending, Sent, DeliveryPending, Delivered, Failed, DeliveryFailed }

internal data class SmsMessageRow(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val read: Boolean,
    val delivery: SmsDelivery,
)

internal data class SmsConversation(
    val latest: SmsMessageRow,
    val unread: Int,
    val searchQuery: String,
    val pinned: Boolean = false,
    val filters: InboxFilters = InboxFilters(),
)
internal data class SmsReplyContext(val address: String, val incomingBody: String?, val incomingSubscriptionId: Int?)
internal data class SmsKey(val date: Long, val id: Long)
internal val SmsMessageRow.key: SmsKey get() = SmsKey(date, id)
internal data class UnreadSms(val id: Long, val threadId: Long)
internal data class IncomingSms(
    val key: String,
    val address: String,
    val body: String,
    val sentAt: Long,
    val receivedAt: Long,
    val subscriptionId: Int,
)

internal class SmsProvider(context: Context) {
    private val resolver = context.contentResolver
    @Volatile private var supportsSortLimit = true

    fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(Sms.CONTENT_URI, true, observer)
        trySend(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    suspend fun messageWindow(
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        threadIds: Collection<Long> = emptyList(),
        excludedThreads: Collection<Long> = emptyList(),
        subscriptionId: Int? = null,
    ): List<SmsMessageRow> {
        val filters = ArrayList<String>()
        val args = ArrayList<String>()
        if (threadIds.isNotEmpty()) {
            filters += "${Columns.THREAD_ID} IN (${threadIds.joinToString(",") { "?" }})"
            args += threadIds.map(Long::toString)
        }
        if (excludedThreads.isNotEmpty()) {
            filters += "${Columns.THREAD_ID} NOT IN (${excludedThreads.joinToString(",") { "?" }})"
            args += excludedThreads.map(Long::toString)
        }
        if (subscriptionId != null) {
            filters += "${Columns.SUBSCRIPTION_ID}=?"
            args += subscriptionId.toString()
        }
        if (boundary != null) {
            val direction = if (newer) ">" else "<"
            val comparison = if (inclusive) "$direction=" else direction
            filters += "(${Columns.DATE}$direction=? AND (${Columns.DATE}$direction? OR ${BaseColumns._ID}$comparison?))"
            args += listOf(boundary.date.toString(), boundary.date.toString(), boundary.id.toString())
        }
        val order = if (newer) "ASC" else "DESC"
        return queryWindow(
            projection, filters.joinToString(" AND ").ifEmpty { null }, args,
            "${Columns.DATE} $order, ${BaseColumns._ID} $order", limit,
            ordered = { rows ->
                var previous = boundary
                rows.withIndex().all { (index, row) ->
                    val before = previous
                    previous = row.key
                    if (before == null) {
                        true
                    } else {
                        val comparison = if (row.date == before.date) row.id.compareTo(before.id) else row.date.compareTo(before.date)
                        when {
                            comparison == 0 -> index == 0 && inclusive
                            newer -> comparison > 0
                            else -> comparison < 0
                        }
                    }
                }
            },
        ) { it.toMessage() }
    }

    suspend fun unreadWindow(
        threads: List<Long>,
        subscriptionId: Int?,
        afterId: Long,
        limit: Int,
        throughId: Long = Long.MAX_VALUE,
        includeOutgoing: Boolean = false,
    ): List<UnreadSms> {
        if (threads.isEmpty()) return emptyList()
        val sim = if (subscriptionId == null) "" else " AND ${Columns.SUBSCRIPTION_ID}=?"
        val inbox = if (includeOutgoing) "" else " AND ${Columns.TYPE}=${Columns.MESSAGE_TYPE_INBOX}"
        val where = "${Columns.READ}=0 AND ${BaseColumns._ID}>? AND ${BaseColumns._ID}<=? AND " +
            "${Columns.THREAD_ID} IN (${threads.joinToString(",") { "?" }})$inbox$sim"
        val args = listOf(afterId.toString(), throughId.toString()) +
            threads.map(Long::toString) + listOfNotNull(subscriptionId?.toString())
        return queryWindow(
            arrayOf(BaseColumns._ID, Columns.THREAD_ID), where, args, "${BaseColumns._ID} ASC", limit,
            ordered = { rows ->
                var previous = afterId
                rows.all { row -> (row.id > previous).also { previous = row.id } }
            },
        ) { UnreadSms(it.getLong(0), it.getLong(1)) }
    }

    private suspend fun <T> queryWindow(
        columns: Array<String>,
        selection: String?,
        arguments: List<String>,
        order: String,
        limit: Int,
        uri: Uri = Sms.CONTENT_URI,
        ordered: (List<T>) -> Boolean = { true },
        read: (Cursor) -> T,
    ): List<T> = suspendCancellableCoroutine { continuation ->
        val cancellation = CancellationSignal()
        continuation.invokeOnCancellation { cancellation.cancel() }
        continuation.resumeWith(runCatching {
            continuation.context.ensureActive()
            val args = arguments.toTypedArray()
            fun takeRows(cursor: Cursor): List<T> = cursor.use {
                buildList {
                    while (size < limit && it.moveToNext()) {
                        continuation.context.ensureActive()
                        add(read(it))
                    }
                }
            }
            val bounded = if (supportsSortLimit) {
                try {
                    resolver.query(uri, columns, selection, args, "$order LIMIT $limit", cancellation).also {
                        if (it == null) supportsSortLimit = false
                    }
                } catch (_: IllegalArgumentException) {
                    supportsSortLimit = false
                    null
                } catch (_: UnsupportedOperationException) {
                    supportsSortLimit = false
                    null
                } catch (_: SQLiteException) {
                    supportsSortLimit = false
                    null
                }
            } else null
            if (bounded != null) {
                val rows = takeRows(bounded)
                if (ordered(rows)) return@runCatching rows
                supportsSortLimit = false
            }
            val cursor = if (Build.VERSION.SDK_INT >= 26) {
                val options = Bundle().apply {
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                    putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                    putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, order)
                    putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
                }
                try {
                    resolver.query(uri, columns, options, cancellation)
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: UnsupportedOperationException) {
                    null
                }
            } else {
                null
            }
            if (cursor != null) {
                val rows = takeRows(cursor)
                if (ordered(rows)) return@runCatching rows
            }
            val rows = takeRows(checkNotNull(resolver.query(uri, columns, selection, args, order, cancellation)))
            check(ordered(rows))
            rows
        })
    }

    suspend fun singleThreadSim(threadId: Long): Int? {
        val context = currentCoroutineContext()
        val projection = arrayOf(Columns.SUBSCRIPTION_ID)
        val where = "${Columns.THREAD_ID}=? AND ${Columns.SUBSCRIPTION_ID}>=0 AND ${Columns.TYPE} IN (?,?,?)"
        val args = arrayOf(
            threadId.toString(),
            Columns.MESSAGE_TYPE_INBOX.toString(),
            Columns.MESSAGE_TYPE_SENT.toString(),
            Columns.MESSAGE_TYPE_OUTBOX.toString(),
        )
        return checkNotNull(resolver.query(Sms.CONTENT_URI, projection, where, args, null)).use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val subscription = cursor.getInt(0)
            while (cursor.moveToNext()) {
                context.ensureActive()
                if (cursor.getInt(0) != subscription) return@use null
            }
            subscription
        }
    }

    suspend fun threadAddress(threadId: Long): String? = queryWindow(
        arrayOf(Columns.ADDRESS), "${Columns.THREAD_ID}=?", listOf(threadId.toString()),
        "${Columns.DATE} DESC, ${BaseColumns._ID} DESC", 1,
    ) { it.getString(0) }.firstOrNull()

    suspend fun threadReplyContext(threadId: Long): SmsReplyContext? {
        val context = queryWindow(
            arrayOf(Columns.ADDRESS, Columns.TYPE, Columns.BODY, Columns.SUBSCRIPTION_ID),
            "${Columns.THREAD_ID}=? AND (${Columns.TYPE}=? OR (${Columns.TYPE}=? AND ${Columns.STATUS}=?))",
            listOf(
                threadId.toString(),
                Columns.MESSAGE_TYPE_INBOX.toString(),
                Columns.MESSAGE_TYPE_SENT.toString(),
                Columns.STATUS_COMPLETE.toString(),
            ),
            "${Columns.DATE} DESC, ${BaseColumns._ID} DESC", 1,
        ) { cursor ->
            val incoming = cursor.getInt(1) == Columns.MESSAGE_TYPE_INBOX
            SmsReplyContext(
                address = cursor.getString(0).orEmpty(),
                incomingBody = if (incoming) cursor.getString(2).orEmpty() else null,
                incomingSubscriptionId = if (incoming) cursor.subscriptionId(3) else null,
            )
        }.firstOrNull() ?: return null
        if (context.incomingBody != null) return context
        val incomingSubscriptionId = queryWindow(
            arrayOf(Columns.SUBSCRIPTION_ID), "${Columns.THREAD_ID}=?", listOf(threadId.toString()),
            "${Columns.DATE} DESC, ${BaseColumns._ID} DESC", 1, uri = Sms.Inbox.CONTENT_URI,
        ) { it.subscriptionId(0) }.firstOrNull()
        return context.copy(incomingSubscriptionId = incomingSubscriptionId)
    }

    private fun Cursor.subscriptionId(index: Int): Int? = if (isNull(index)) null else getInt(index).takeIf { it >= 0 }

    fun markRead(threadId: Long, ids: Set<Long>) {
        for (chunk in ids.chunked(100)) {
            val args = listOf(threadId.toString()) + chunk.map(Long::toString)
            val where = "${Columns.THREAD_ID}=? AND ${Columns.READ}=0 AND ${inClause(BaseColumns._ID, chunk.size)}"
            resolver.update(Sms.CONTENT_URI, readValues(true), where, args.toTypedArray())
        }
    }

    fun markThreadsRead(ids: Set<Long>) {
        for (chunk in ids.chunked(100)) {
            val where = "${Columns.READ}=0 AND ${inClause(Columns.THREAD_ID, chunk.size)}"
            resolver.update(Sms.CONTENT_URI, readValues(true), where, chunk.map(Long::toString).toTypedArray())
        }
    }

    fun markUnread(threadId: Long, messageId: Long) {
        val where = "${Columns.THREAD_ID}=? AND ${BaseColumns._ID}=? AND ${Columns.READ}=1"
        resolver.update(Sms.CONTENT_URI, readValues(false), where, arrayOf(threadId.toString(), messageId.toString()))
    }

    fun deleteMessages(threadId: Long, ids: Set<Long>) {
        for (chunk in ids.chunked(100)) {
            val arguments = listOf(threadId.toString()) + chunk.map(Long::toString)
            resolver.delete(
                Sms.CONTENT_URI,
                "${Columns.THREAD_ID}=? AND ${inClause(BaseColumns._ID, chunk.size)}",
                arguments.toTypedArray(),
            )
        }
    }

    fun deleteThreads(ids: Set<Long>) {
        for (chunk in ids.chunked(100)) {
            resolver.delete(Sms.CONTENT_URI, inClause(Columns.THREAD_ID, chunk.size), chunk.map(Long::toString).toTypedArray())
        }
    }

    suspend fun latestSmsId(): Long = queryWindow(
        arrayOf(BaseColumns._ID), null, emptyList(), "${BaseColumns._ID} DESC", 1,
    ) { it.getLong(0) }.firstOrNull() ?: 0

    suspend fun threadPositions(threads: List<Long>, after: Long, through: Long, limit: Int): List<ArchivedPosition> =
        queryWindow(
            arrayOf(BaseColumns._ID, Columns.DATE),
            "${BaseColumns._ID}>? AND ${BaseColumns._ID}<=? AND ${inClause(Columns.THREAD_ID, threads.size)}",
            listOf(after.toString(), through.toString()) + threads.map(Long::toString),
            "${BaseColumns._ID} ASC",
            limit,
        ) { ArchivedPosition(it.getLong(0), it.getLong(1)) }

    private fun readValues(read: Boolean) = ContentValues().apply {
        put(Columns.READ, if (read) 1 else 0)
        put(Columns.SEEN, 1)
    }

    private fun inClause(column: String, size: Int) = "$column IN (${List(size) { "?" }.joinToString(",")})"

    fun messageSubscription(id: Long): Int? =
        resolver.query(ContentUris.withAppendedId(Sms.CONTENT_URI, id), arrayOf(Columns.SUBSCRIPTION_ID), null, null, null)
            ?.use { if (it.moveToFirst()) it.subscriptionId(0) else null }

    fun get(id: Long): SmsMessageRow? =
        resolver.query(ContentUris.withAppendedId(Sms.CONTENT_URI, id), projection, null, null, null)
            ?.use { if (it.moveToFirst()) it.toMessage() else null }

    fun incomingCount(): Int = incomingIds(null, null, ascending = true).use { it.count }

    fun latestIncomingId(): Long = incomingIds(null, null, ascending = false).use {
        if (it.moveToFirst()) it.getLong(0) else 0
    }

    suspend fun scanIncomingIds(after: Long, through: Long, batchSize: Int, consume: suspend (List<Long>) -> Unit) {
        incomingIds(
            "${BaseColumns._ID} > ? AND ${BaseColumns._ID} <= ?",
            arrayOf(after.toString(), through.toString()),
            ascending = true,
        ).use { cursor ->
            do {
                currentCoroutineContext().ensureActive()
                val batch = buildList {
                    while (size < batchSize && cursor.moveToNext()) add(cursor.getLong(0))
                }
                consume(batch)
            } while (batch.size == batchSize && batch.last() < through)
        }
    }

    suspend fun incomingMessages(ids: List<Long>): Map<Long, SmsMessageRow> = messagesByIds(ids, Sms.Inbox.CONTENT_URI)

    suspend fun messagesByIds(ids: List<Long>): Map<Long, SmsMessageRow> = messagesByIds(ids, Sms.CONTENT_URI)

    private suspend fun messagesByIds(ids: List<Long>, uri: Uri): Map<Long, SmsMessageRow> =
        rowsByIds(ids, projection, uri) { it.toMessage() }.associateBy(SmsMessageRow::id)

    suspend fun datesByIds(ids: List<Long>, incomingOnly: Boolean = false): Map<Long, Long> =
        rowsByIds(ids, arrayOf(BaseColumns._ID, Columns.DATE), if (incomingOnly) Sms.Inbox.CONTENT_URI else Sms.CONTENT_URI) {
            it.getLong(0) to it.getLong(1)
        }.toMap()

    private suspend fun <T> rowsByIds(ids: List<Long>, columns: Array<String>, uri: Uri, read: (Cursor) -> T): List<T> {
        if (ids.isEmpty()) return emptyList()
        return queryWindow(
            columns, "${BaseColumns._ID} IN (${ids.joinToString(",") { "?" }})",
            ids.map(Long::toString), "${BaseColumns._ID} ASC", ids.size, uri, read = read,
        )
    }

    fun presentIncomingIds(ids: List<Long>): List<Long> {
        if (ids.isEmpty()) return emptyList()
        val placeholders = ids.joinToString(",") { "?" }
        return incomingIds(
            "${BaseColumns._ID} IN ($placeholders)", ids.map(Long::toString).toTypedArray(), ascending = true,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getLong(0))
            }
        }
    }

    private fun incomingIds(selection: String?, arguments: Array<String>?, ascending: Boolean): Cursor =
        checkNotNull(
            resolver.query(
                Sms.Inbox.CONTENT_URI, arrayOf(BaseColumns._ID), selection, arguments,
                if (ascending) "${BaseColumns._ID} ASC" else "${BaseColumns._ID} DESC",
            ),
        )

    fun recoverIncoming(message: IncomingSms): Long? {
        val sameSubscription = if (message.subscriptionId >= 0) " AND ${Columns.SUBSCRIPTION_ID}=?" else ""
        val where = "${Columns.TYPE}=? AND ${Columns.ADDRESS}=? AND ${Columns.DATE}=? AND " +
            "${Columns.DATE_SENT}=? AND ${Columns.BODY}=?$sameSubscription"
        val args = mutableListOf(
            Columns.MESSAGE_TYPE_INBOX.toString(), message.address, message.receivedAt.toString(),
            message.sentAt.toString(), message.body,
        )
        if (message.subscriptionId >= 0) args += message.subscriptionId.toString()
        return resolver.query(Sms.CONTENT_URI, arrayOf(BaseColumns._ID), where, args.toTypedArray(), null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else null }
    }

    fun insertIncoming(message: IncomingSms): Long {
        val values = baseValues(message.address, message.body, message.receivedAt, message.subscriptionId).apply {
            put(Columns.DATE_SENT, message.sentAt)
            put(Columns.READ, 0)
            put(Columns.SEEN, 0)
        }
        return ContentUris.parseId(checkNotNull(resolver.insert(Sms.Inbox.CONTENT_URI, values)))
    }

    fun insertOutgoing(address: String, body: String, subscriptionId: Int): Long {
        val values = baseValues(address, body, System.currentTimeMillis(), subscriptionId).apply {
            put(Columns.READ, 1)
            put(Columns.SEEN, 1)
            put(Columns.STATUS, Columns.STATUS_PENDING)
        }
        return ContentUris.parseId(checkNotNull(resolver.insert(Sms.Outbox.CONTENT_URI, values)))
    }

    fun updateOutgoing(id: Long, type: Int, status: Int, sentAt: Long = 0L) {
        val values = ContentValues().apply {
            put(Columns.TYPE, type)
            put(Columns.STATUS, status)
            if (sentAt > 0L) put(Columns.DATE_SENT, sentAt)
        }
        resolver.update(ContentUris.withAppendedId(Sms.CONTENT_URI, id), values, null, null)
    }

    private fun baseValues(address: String, body: String, date: Long, subscriptionId: Int) =
        ContentValues().apply {
            put(Columns.ADDRESS, address)
            put(Columns.BODY, body)
            put(Columns.DATE, date)
            if (subscriptionId >= 0) put(Columns.SUBSCRIPTION_ID, subscriptionId)
        }


    private fun Cursor.toMessage(): SmsMessageRow {
        val status = if (isNull(7)) Columns.STATUS_NONE else getInt(7)
        val delivery = when (getInt(6)) {
            Columns.MESSAGE_TYPE_INBOX -> SmsDelivery.Received
            Columns.MESSAGE_TYPE_DRAFT -> SmsDelivery.Draft
            Columns.MESSAGE_TYPE_FAILED -> SmsDelivery.Failed
            Columns.MESSAGE_TYPE_SENT -> when (status) {
                Columns.STATUS_COMPLETE -> SmsDelivery.Delivered
                Columns.STATUS_PENDING -> SmsDelivery.DeliveryPending
                Columns.STATUS_FAILED -> SmsDelivery.DeliveryFailed
                else -> SmsDelivery.Sent
            }
            else -> SmsDelivery.Sending
        }
        return SmsMessageRow(
            id = getLong(0),
            threadId = getLong(1),
            address = getString(2).orEmpty(),
            body = getString(3).orEmpty(),
            date = getLong(4),
            read = getInt(5) != 0,
            delivery = delivery,
        )
    }

    private companion object {
        val projection = arrayOf(
            BaseColumns._ID, Columns.THREAD_ID, Columns.ADDRESS, Columns.BODY,
            Columns.DATE, Columns.READ, Columns.TYPE, Columns.STATUS,
        )
    }
}
