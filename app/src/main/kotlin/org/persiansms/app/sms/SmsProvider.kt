package org.persiansms.app.sms

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.provider.BaseColumns
import android.provider.Telephony.Sms
import android.provider.Telephony.TextBasedSmsColumns as Columns
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.persiansms.app.data.PersianSearch

internal enum class SmsDelivery { Received, Draft, Sending, Sent, Delivered, Failed, DeliveryFailed }

internal data class SmsMessageRow(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val read: Boolean,
    val delivery: SmsDelivery,
)

internal data class SmsConversation(val latest: SmsMessageRow, val unread: Int)
internal data class SmsPage<T>(val items: List<T>, val more: Boolean)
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

    suspend fun conversations(
        search: PersianSearch,
        archived: Set<Long>,
        limit: Int,
        matchesContact: (String) -> Boolean,
        subscriptionId: Int? = null,
        unreadOnly: Boolean = false,
        after: SmsMessageRow? = null,
        loadedThreads: Set<Long> = emptySet(),
    ): SmsPage<SmsConversation> {
        val context = currentCoroutineContext()
        val selection = subscriptionId?.let { "${Columns.SUBSCRIPTION_ID}=?" }
        val arguments = subscriptionId?.let { listOf(it.toString()) }.orEmpty()
        val onlyUnread = if (unreadOnly) countUnread(selection, arguments, archived) else null
        val latest = linkedMapOf<Long, SmsMessageRow>()
        queryRows(selection, arguments, after).use { cursor ->
            while (latest.size <= limit && cursor.moveToNext()) {
                context.ensureActive()
                val id = cursor.getLong(0)
                val thread = cursor.getLong(1)
                if (id !in archived && thread > 0 && thread !in loadedThreads && thread !in latest &&
                    (onlyUnread == null || thread in onlyUnread) &&
                    cursor.matches(search, matchesContact)
                ) {
                    latest[thread] = cursor.toMessage()
                }
            }
        }

        val visible = latest.values.take(limit)
        val unread = onlyUnread ?: buildMap {
            visible.map(SmsMessageRow::threadId).chunked(200).forEach { threads ->
                val placeholders = threads.joinToString(",") { "?" }
                val where = listOfNotNull(selection, "${Columns.THREAD_ID} IN ($placeholders)").joinToString(" AND ")
                putAll(countUnread(where, arguments + threads.map(Long::toString), archived))
            }
        }
        return SmsPage(visible.map { SmsConversation(it, unread.getOrDefault(it.threadId, 0)) }, latest.size > limit)
    }

    private suspend fun countUnread(
        selection: String?,
        arguments: List<String>,
        archived: Set<Long>,
    ): Map<Long, Int> {
        val context = currentCoroutineContext()
        val projection = arrayOf(BaseColumns._ID, Columns.THREAD_ID)
        val where = listOfNotNull("${Columns.READ}=0", "${Columns.TYPE}=?", selection).joinToString(" AND ")
        val args = (listOf(Columns.MESSAGE_TYPE_INBOX.toString()) + arguments).toTypedArray()
        return checkNotNull(resolver.query(Sms.CONTENT_URI, projection, where, args, null)).use { cursor ->
            val unread = mutableMapOf<Long, Int>()
            while (cursor.moveToNext()) {
                context.ensureActive()
                if (cursor.getLong(0) !in archived) {
                    val thread = cursor.getLong(1)
                    unread[thread] = unread.getOrDefault(thread, 0) + 1
                }
            }
            unread
        }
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

    suspend fun messages(
        threadId: Long?,
        archived: Set<Long>,
        limit: Int,
        search: PersianSearch,
        matchesContact: (String) -> Boolean,
        after: SmsMessageRow? = null,
        loadedIds: Set<Long> = emptySet(),
    ): SmsPage<SmsMessageRow> {
        val context = currentCoroutineContext()
        if (threadId == null && archived.isEmpty()) return SmsPage(emptyList(), false)
        val selected = threadId?.let { "${Columns.THREAD_ID}=?" }
        val args = threadId?.let { listOf(it.toString()) }.orEmpty()
        val messages = mutableListOf<SmsMessageRow>()
        queryRows(selected, args, after).use { cursor ->
            while (messages.size <= limit && cursor.moveToNext()) {
                context.ensureActive()
                val id = cursor.getLong(0)
                if (id !in loadedIds && (id in archived) == (threadId == null) &&
                    cursor.matches(search, matchesContact)
                ) {
                    messages += cursor.toMessage()
                }
            }
        }
        return SmsPage(messages.take(limit), messages.size > limit)
    }

    private fun Cursor.matches(search: PersianSearch, matchesContact: (String) -> Boolean): Boolean =
        search.isEmpty || search.matches(getString(3).orEmpty()) ||
            search.matches(getString(2).orEmpty()) || matchesContact(getString(2).orEmpty())

    fun markRead(messages: List<SmsMessageRow>) {
        val ids = messages.filter { !it.read && it.delivery == SmsDelivery.Received }.map(SmsMessageRow::id)
        for (chunk in ids.chunked(200)) {
            val args = chunk.map(Long::toString).toTypedArray()
            val where = "${BaseColumns._ID} IN (${chunk.joinToString(",") { "?" }})"
            val values = ContentValues().apply {
                put(Columns.READ, 1)
                put(Columns.SEEN, 1)
            }
            resolver.update(Sms.CONTENT_URI, values, where, args)
        }
    }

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

    fun incomingMessages(ids: List<Long>): Map<Long, SmsMessageRow> {
        if (ids.isEmpty()) return emptyMap()
        val placeholders = ids.joinToString(",") { "?" }
        return checkNotNull(
            resolver.query(
                Sms.Inbox.CONTENT_URI, projection, "${BaseColumns._ID} IN ($placeholders)",
                ids.map(Long::toString).toTypedArray(), "${BaseColumns._ID} ASC",
            ),
        ).use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val message = cursor.toMessage()
                    put(message.id, message)
                }
            }
        }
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

    private fun queryRows(selection: String?, args: List<String>, after: SmsMessageRow?): Cursor {
        val older = after?.let { "(${Columns.DATE}<? OR (${Columns.DATE}=? AND ${BaseColumns._ID}<?))" }
        val where = listOfNotNull(selection, older).joinToString(" AND ").ifEmpty { null }
        val cursorArgs = after?.let { args + listOf(it.date.toString(), it.date.toString(), it.id.toString()) } ?: args
        return checkNotNull(
            resolver.query(
                Sms.CONTENT_URI, projection, where, cursorArgs.toTypedArray(), "${Columns.DATE} DESC, ${BaseColumns._ID} DESC",
            ),
        )
    }

    private fun Cursor.toMessage(): SmsMessageRow {
        val status = if (isNull(7)) Columns.STATUS_NONE else getInt(7)
        val delivery = when (getInt(6)) {
            Columns.MESSAGE_TYPE_INBOX -> SmsDelivery.Received
            Columns.MESSAGE_TYPE_DRAFT -> SmsDelivery.Draft
            Columns.MESSAGE_TYPE_FAILED -> SmsDelivery.Failed
            Columns.MESSAGE_TYPE_SENT -> when (status) {
                Columns.STATUS_COMPLETE -> SmsDelivery.Delivered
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
