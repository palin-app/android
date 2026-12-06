package org.persiansms.app.sms

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.database.sqlite.SQLiteException
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.Diagnostics
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.provider.BaseColumns
import android.provider.Telephony.Sms
import android.util.LruCache
import android.provider.Telephony.TextBasedSmsColumns as Columns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.persiansms.app.data.sms.ArchivedPosition

internal data class UnsubscribeProviderRow(val message: ScanSms, val outgoing: Boolean, val sentAt: Long)

internal class SmsProvider(context: Context) {
    private val resolver = context.contentResolver
    @Volatile private var supportsSortLimit = true

    private val knownThreads = LruCache<Long, Long>(MAX_SMS_CHANGE_IDS)

    fun changes(onMutation: () -> Unit = {}): Flow<SmsChange> = callbackFlow {
        val signal = Channel<Unit>(Channel.CONFLATED)
        val lock = Any()
        var pending: SmsChange? = null

        fun record(uri: Uri?, type: SmsChangeType) {
            val message = smsMessageId(uri)
            val thread = smsThreadId(uri)
            val change = SmsChange(
                SmsChangeOrigin.Provider, type,
                messageIds = message?.let(::setOf).orEmpty(),
                threadIds = when {
                    thread != null -> setOf(thread)
                    message != null -> emptySet()
                    else -> null
                },
            )
            synchronized(lock) {
                if (pending == null) signal.trySend(Unit)
                pending = pending?.merge(change) ?: change
            }
        }

        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = onChange(selfChange, null)

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                onMutation()
                record(uri, SmsChangeType.Unknown)
            }

            override fun onChange(selfChange: Boolean, uri: Uri?, flags: Int) {
                onMutation()
                record(uri, smsChangeType(flags))
            }

            override fun onChange(selfChange: Boolean, uris: Collection<Uri>, flags: Int) {
                onMutation()
                val type = smsChangeType(flags)
                if (uris.isEmpty()) record(null, type) else uris.forEach { record(it, type) }
            }
        }
        try {
            resolver.registerContentObserver(Sms.CONTENT_URI, true, observer)
        } catch (_: SecurityException) {
            close()
            return@callbackFlow
        }
        send(SmsChange(SmsChangeOrigin.Provider, SmsChangeType.Initial))
        launch {
            for (event in signal) {
                delay(60)
                val change = synchronized(lock) { pending.also { pending = null } }
                if (change != null) send(resolveThreads(change))
            }
        }
        awaitClose {
            resolver.unregisterContentObserver(observer)
            signal.close()
        }
    }.buffer(0)

    fun rememberThreads(rows: Collection<SmsMessageRow>) {
        for (row in rows) if (row.threadId > 0) knownThreads.put(row.id, row.threadId)
    }

    private suspend fun resolveThreads(change: SmsChange): SmsChange {
        val threads = change.threadIds ?: return change.also { knownThreads.evictAll() }
        if (change.messageIds.isEmpty()) return change
        if (change.type == SmsChangeType.Deleted) {
            change.messageIds.forEach { knownThreads.remove(it) }
            return change.copy(threadIds = null)
        }
        val previous = change.messageIds.associateWith { knownThreads[it] }
        val now = try {
            rowsByIds(change.messageIds.toList(), threadProjection, Sms.CONTENT_URI) {
                it.getLong(0) to it.getLong(1)
            }.toMap()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            return change.copy(threadIds = null)
        }
        now.forEach { (id, thread) -> if (thread > 0) knownThreads.put(id, thread) }
        val complete = change.messageIds.all { id ->
            (now[id] ?: 0L) > 0 && (change.type == SmsChangeType.Inserted || previous[id] != null)
        }
        return change.copy(
            threadIds = if (complete) threads + now.values + previous.values.filterNotNull() else null,
        )
    }

    fun unsubscribeChanges(): Flow<Set<Long>?> = callbackFlow {
        val signal = Channel<Unit>(Channel.CONFLATED)
        val ids = mutableSetOf<Long>()
        var unscoped = true
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = onChange(selfChange, null)

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                val id = smsMessageId(uri)
                synchronized(ids) {
                    if (id == null || ids.size >= 256) unscoped = true
                    if (!unscoped && id != null) ids += id else ids.clear()
                }
                signal.trySend(Unit)
            }
        }
        val drain = launch {
            for (event in signal) {
                delay(750)
                val change = synchronized(ids) {
                    val result = if (unscoped) null else ids.toSet()
                    unscoped = false
                    ids.clear()
                    result
                }
                if (change == null || change.isNotEmpty()) send(change)
            }
        }
        resolver.registerContentObserver(Sms.CONTENT_URI, true, observer)
        signal.trySend(Unit)
        awaitClose {
            resolver.unregisterContentObserver(observer)
            signal.close()
            drain.cancel()
        }
    }.buffer(0)

    suspend fun messageWindow(
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        threadIds: Collection<Long> = emptyList(),
        excludedThreads: Collection<Long> = emptyList(),
        subscriptionId: Int? = null,
        incomingDates: LongRange? = null,
    ): List<SmsMessageRow> {
        val (selection, args) = messageSelection(boundary, newer, inclusive, threadIds, excludedThreads, subscriptionId)
        val dateSelection = incomingDates?.let {
            listOfNotNull(selection, "${Columns.DATE} >= ? AND ${Columns.DATE} <= ?").joinToString(" AND ")
        }
        return queryWindow(
            projection, dateSelection ?: selection,
            if (incomingDates == null) args else args + listOf(incomingDates.first.toString(), incomingDates.last.toString()),
            messageOrder(newer), limit, if (incomingDates == null) Sms.CONTENT_URI else Sms.Inbox.CONTENT_URI,
            ordered = { rows ->
                var previous = boundary
                rows.withIndex().all { (index, row) ->
                    val before = previous
                    previous = row.key
                    before == null || follows(row.date, row.id, before.date, before.id, newer, inclusive && index == 0)
                }
            },
        ) { it.toMessage() }
    }

    suspend fun visitMessageWindows(
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        size: Int,
        threadIds: Collection<Long>,
        excludedThreads: Collection<Long>,
        subscriptionId: Int?,
        visibility: PagingVisibility,
        closeParentOnPause: (() -> Unit)? = null,
        acceptsThread: (Long) -> Boolean,
        matches: suspend (address: String, body: String) -> Boolean,
        visit: suspend (matches: List<SmsMessageRow>, windowFull: Boolean, closeOnPause: () -> Unit) -> Boolean,
    ) {
        val caller = currentCoroutineContext()
        var position = boundary
        var include = inclusive
        while (true) {
            visibility.await(closeParentOnPause)
            val (selection, args) = messageSelection(position, newer, include, threadIds, excludedThreads, subscriptionId)
            val finished = withProviderCancellation { signal ->
                checkNotNull(
                    resolver.query(Sms.CONTENT_URI, projection, selection, args.toTypedArray(), messageOrder(newer), signal),
                ).use { cursor ->
                    val closeOnPause = {
                        if (!cursor.isClosed) cursor.close()
                        closeParentOnPause?.invoke()
                        Unit
                    }
                    var previousDate = position?.date ?: 0L
                    var previousId = position?.id ?: 0L
                    var hasPrevious = position != null
                    while (!cursor.isClosed) {
                        caller.ensureActive()
                        var scanned = 0
                        val batch = ArrayList<SmsMessageRow>()
                        while (scanned < size && cursor.moveToNext()) {
                            caller.ensureActive()
                            val id = cursor.getLong(0)
                            val date = cursor.getLong(4)
                            check(!hasPrevious || follows(date, id, previousDate, previousId, newer, include))
                            previousDate = date
                            previousId = id
                            hasPrevious = true
                            include = false
                            scanned++
                            val threadId = cursor.getLong(1)
                            if (!acceptsThread(threadId)) continue
                            val address = cursor.getString(2).orEmpty()
                            val body = cursor.getString(3).orEmpty()
                            if (matches(address, body)) batch += cursor.toMessage(address, body)
                        }
                        visibility.await(closeOnPause)
                        val windowFull = scanned == size
                        if ((batch.isNotEmpty() && !visit(batch, windowFull, closeOnPause)) || !windowFull) return@use true
                    }
                    if (hasPrevious) position = SmsKey(previousDate, previousId)
                    false
                }
            }
            if (finished) return
        }
    }

    private fun messageSelection(
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        threadIds: Collection<Long>,
        excludedThreads: Collection<Long>,
        subscriptionId: Int?,
    ): Pair<String?, List<String>> {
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
        return filters.joinToString(" AND ").ifEmpty { null } to args
    }

    private fun messageOrder(newer: Boolean): String {
        val order = if (newer) "ASC" else "DESC"
        return "${Columns.DATE} $order, ${BaseColumns._ID} $order"
    }

    private fun follows(date: Long, id: Long, previousDate: Long, previousId: Long, newer: Boolean, inclusive: Boolean): Boolean {
        val comparison = if (date == previousDate) id.compareTo(previousId) else date.compareTo(previousDate)
        return when {
            comparison == 0 -> inclusive
            newer -> comparison > 0
            else -> comparison < 0
        }
    }

    suspend fun unreadWindow(
        threads: List<Long>?,
        subscriptionId: Int?,
        afterId: Long,
        limit: Int,
        throughId: Long = Long.MAX_VALUE,
        includeOutgoing: Boolean = false,
        includeDate: Boolean = false,
        includeUnassigned: Boolean = false,
    ): List<UnreadSms> {
        if (threads?.isEmpty() == true) return emptyList()
        val sim = if (subscriptionId == null) "" else " AND ${Columns.SUBSCRIPTION_ID}=?"
        val inbox = if (includeOutgoing) "" else " AND ${Columns.TYPE}=${Columns.MESSAGE_TYPE_INBOX}"
        val scope = when {
            threads != null -> " AND ${inClause(Columns.THREAD_ID, threads.size)}"
            includeUnassigned -> ""
            else -> " AND ${Columns.THREAD_ID}>0"
        }
        val where = "${Columns.READ}=0 AND ${BaseColumns._ID}>? AND ${BaseColumns._ID}<=?$scope$inbox$sim"
        val args = listOf(afterId.toString(), throughId.toString()) +
            threads.orEmpty().map(Long::toString) + listOfNotNull(subscriptionId?.toString())
        return queryWindow(
            if (includeDate) arrayOf(BaseColumns._ID, Columns.THREAD_ID, Columns.DATE)
            else arrayOf(BaseColumns._ID, Columns.THREAD_ID), where, args, "${BaseColumns._ID} ASC", limit,
            ordered = { rows ->
                var previous = afterId
                rows.all { row -> (row.id > previous).also { previous = row.id } }
            },
        ) {
            UnreadSms(
                it.getLong(0), if (it.isNull(1)) null else it.getLong(1),
                if (includeDate && !it.isNull(2)) it.getLong(2) else null, dateProjected = includeDate,
            )
        }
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
    ): List<T> = readWindow(columns, selection, arguments, order, limit, uri, ordered, read)

    private suspend fun <T> readWindow(
        columns: Array<String>, selection: String?, arguments: List<String>, order: String,
        limit: Int, uri: Uri, ordered: (List<T>) -> Boolean, read: (Cursor) -> T,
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
        }.onFailure { error ->
            if (error !is CancellationException && error !is OperationCanceledException) {
                Diagnostics.record(DiagnosticKind.SMS_READ_FAILED, DiagnosticComponent.TELEPHONY, error)
            }
        })
    }

    suspend fun singleThreadSim(threadId: Long, spamIds: suspend (List<Long>) -> List<Long>): Int? {
        val context = currentCoroutineContext()
        val projection = arrayOf(BaseColumns._ID, Columns.SUBSCRIPTION_ID)
        val where = "${Columns.THREAD_ID}=? AND ${Columns.SUBSCRIPTION_ID}>=0 AND ${Columns.TYPE} IN (?,?,?)"
        val args = arrayOf(
            threadId.toString(),
            Columns.MESSAGE_TYPE_INBOX.toString(),
            Columns.MESSAGE_TYPE_SENT.toString(),
            Columns.MESSAGE_TYPE_OUTBOX.toString(),
        )
        return checkNotNull(resolver.query(Sms.CONTENT_URI, projection, where, args, null)).use { cursor ->
            var subscription: Int? = null
            while (true) {
                context.ensureActive()
                val rows = buildList {
                    while (size < 100 && cursor.moveToNext()) add(cursor.getLong(0) to cursor.getInt(1))
                }
                if (rows.isEmpty()) break
                val spam = spamIds(rows.map { it.first }).toHashSet()
                for ((id, sim) in rows) {
                    if (id in spam) continue
                    if (subscription != null && subscription != sim) return@use null
                    subscription = sim
                }
            }
            subscription
        }
    }

    suspend fun threadAddress(threadId: Long): String? = queryWindow(
        arrayOf(Columns.ADDRESS), "${Columns.THREAD_ID}=?", listOf(threadId.toString()),
        "${Columns.DATE} DESC, ${BaseColumns._ID} DESC", 1,
    ) { it.getString(0) }.firstOrNull()

    suspend fun threadReplyContext(threadId: Long, spamIds: suspend (List<Long>) -> List<Long>): SmsReplyContext? {
        suspend fun latest(types: String, withBody: Boolean): SmsReplyContext? {
            var batchSize = 12
            var before: SmsKey? = null
            while (true) {
                val boundary = before
                val seek = if (boundary == null) "" else
                    " AND (${Columns.DATE}<? OR (${Columns.DATE}=? AND ${BaseColumns._ID}<?))"
                val args = listOf(threadId.toString()) + if (boundary == null) emptyList() else
                    listOf(boundary.date.toString(), boundary.date.toString(), boundary.id.toString())
                val rows = queryWindow(
                    if (withBody) replyProjectionWithBody else replyProjection,
                    "${Columns.THREAD_ID}=? AND $types$seek", args,
                    "${Columns.DATE} DESC, ${BaseColumns._ID} DESC", batchSize,
                ) { cursor ->
                    val incoming = cursor.getInt(3) == Columns.MESSAGE_TYPE_INBOX
                    SmsKey(cursor.getLong(1), cursor.getLong(0)) to SmsReplyContext(
                        address = cursor.getString(2).orEmpty(),
                        incomingBody = if (incoming && withBody) cursor.getString(5).orEmpty() else null,
                        incomingSubscriptionId = if (incoming) cursor.subscriptionId(4) else null,
                    )
                }
                if (rows.isEmpty()) return null
                val spam = spamIds(rows.map { it.first.id }).toHashSet()
                rows.firstOrNull { it.first.id !in spam }?.let { return it.second }
                if (rows.size < batchSize) return null
                before = rows.last().first
                batchSize = 96
            }
        }
        val inbox = "${Columns.TYPE}=${Columns.MESSAGE_TYPE_INBOX}"
        val delivered = "${Columns.TYPE}=${Columns.MESSAGE_TYPE_SENT} AND ${Columns.STATUS}=${Columns.STATUS_COMPLETE}"
        val context = latest("($inbox OR ($delivered))", withBody = true)
            ?: return latest("1=1", withBody = false)?.let { SmsReplyContext(it.address, null, null) }
        return if (context.incomingBody != null) context else
            context.copy(incomingSubscriptionId = latest(inbox, withBody = false)?.incomingSubscriptionId)
    }

    private fun Cursor.subscriptionId(index: Int): Int? = if (isNull(index)) null else getInt(index).takeIf { it >= 0 }

    suspend fun readStates(threadId: Long, keys: Collection<SmsKey>): Map<SmsKey, Boolean> {
        if (keys.isEmpty()) return emptyMap()
        val ids = keys.map(SmsKey::id).distinct()
        val where = "${Columns.THREAD_ID}=? AND ${inClause(BaseColumns._ID, ids.size)}"
        return queryWindow(
            arrayOf(BaseColumns._ID, Columns.DATE, Columns.READ), where, listOf(threadId.toString()) + ids.map(Long::toString),
            "${BaseColumns._ID} ASC", ids.size,
        ) { SmsKey(it.getLong(1), it.getLong(0)) to (it.getInt(2) != 0) }.toMap()
    }

    fun markReadIdentities(rows: List<UnreadSms>): Int {
        if (rows.isEmpty()) return 0
        val (where, args) = unreadIdentityQuery(rows)
        val uri = if (rows.size == 1) ContentUris.withAppendedId(Sms.CONTENT_URI, rows[0].id) else Sms.CONTENT_URI
        return updateReadStatus(uri, true, where, args.toTypedArray())
    }

    suspend fun hasUnreadIdentities(rows: List<UnreadSms>): Boolean {
        if (rows.isEmpty()) return false
        val (where, args) = unreadIdentityQuery(rows)
        return queryWindow(arrayOf(BaseColumns._ID), where, args, "${BaseColumns._ID} ASC", 1) { it.getLong(0) }.isNotEmpty()
    }

    private fun unreadIdentityQuery(rows: List<UnreadSms>): Pair<String, List<String>> {
        val args = ArrayList<String>(rows.size * 3)
        val identity = rows.joinToString(" OR ") { row ->
            check(row.dateProjected)
            args += row.id.toString()
            val thread = if (row.threadId == null) " IS NULL" else {
                args += row.threadId.toString()
                "=?"
            }
            val date = if (row.date == null) " IS NULL" else {
                args += row.date.toString()
                "=?"
            }
            "(${BaseColumns._ID}=? AND ${Columns.THREAD_ID}$thread AND ${Columns.DATE}$date)"
        }
        return "${Columns.READ}=0 AND ($identity)" to args
    }

    fun markRead(threadId: Long, ids: Collection<Long>): Int = markReadBatch(threadId, ids)

    fun markRead(ids: List<Long>): Int = markReadBatch(null, ids)

    private fun markReadBatch(threadId: Long?, ids: Collection<Long>): Int {
        var changed = 0
        for (chunk in ids.chunked(100)) {
            val thread = if (threadId == null) "" else "${Columns.THREAD_ID}=? AND "
            val where = "$thread${Columns.READ}=0 AND ${inClause(BaseColumns._ID, chunk.size)}"
            val args = listOfNotNull(threadId?.toString()) + chunk.map(Long::toString)
            val uri = if (chunk.size == 1) ContentUris.withAppendedId(Sms.CONTENT_URI, chunk.first()) else Sms.CONTENT_URI
            changed += updateReadStatus(uri, true, where, args.toTypedArray())
        }
        return changed
    }

    fun markUnread(threadId: Long, messageId: Long, date: Long? = null): Int {
        val where = "${Columns.THREAD_ID}=? AND ${BaseColumns._ID}=? AND ${Columns.READ}=1"
        val uri = ContentUris.withAppendedId(Sms.CONTENT_URI, messageId)
        val args = arrayOf(threadId.toString(), messageId.toString())
        return if (date == null) updateReadStatus(uri, false, where, args)
        else updateReadStatus(uri, false, "$where AND ${Columns.DATE}=?", args + date.toString())
    }

    private fun updateReadStatus(uri: Uri, read: Boolean, where: String, args: Array<String>): Int {
        val values = readValues(read)
        return try {
            resolver.update(uri, values, where, args)
        } catch (error: IllegalArgumentException) {
            if (uri == Sms.CONTENT_URI) throw error
            resolver.update(Sms.CONTENT_URI, values, where, args)
        } catch (error: UnsupportedOperationException) {
            if (uri == Sms.CONTENT_URI) throw error
            resolver.update(Sms.CONTENT_URI, values, where, args)
        }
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

    fun deleteMessages(ids: List<Long>) {
        for (chunk in ids.chunked(100)) {
            resolver.delete(Sms.CONTENT_URI, inClause(BaseColumns._ID, chunk.size), chunk.map(Long::toString).toTypedArray())
        }
    }

    suspend fun latestSmsId(): Long = queryWindow(
        arrayOf(BaseColumns._ID), null, emptyList(), "${BaseColumns._ID} DESC", 1,
    ) { it.getLong(0) }.firstOrNull() ?: 0

    suspend fun senderPositions(after: Long, through: Long, limit: Int): List<Pair<ArchivedPosition, String>> =
        queryWindow(
            arrayOf(BaseColumns._ID, Columns.DATE, Columns.ADDRESS),
            "${BaseColumns._ID} > ? AND ${BaseColumns._ID} <= ?",
            listOf(after.toString(), through.toString()), "${BaseColumns._ID} ASC", limit,
            ordered = { rows -> rows.zipWithNext().all { (left, right) -> left.first.smsId < right.first.smsId } &&
                rows.all { it.first.smsId in (after + 1)..through } },
        ) { ArchivedPosition(it.getLong(0), it.getLong(1)) to it.getString(2).orEmpty() }

    suspend fun countBackupRows(through: Long, includeAllTypes: Boolean = false): Int = suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        continuation.resumeWith(runCatching {
            continuation.context.ensureActive()
            checkNotNull(resolver.query(
                Sms.CONTENT_URI, arrayOf(BaseColumns._ID), if (includeAllTypes) backupBounds else backupSelection,
                arrayOf("0", through.toString()),
                null, signal,
            )).use { it.count }
        })
    }

    suspend fun backupRows(after: Long, through: Long, limit: Int): List<Pair<Long, SmsBackupMessage>> =
        queryWindow(
            backupProjection,
            backupSelection,
            listOf(after.toString(), through.toString()), "${BaseColumns._ID} ASC", limit,
            ordered = { rows -> rows.zipWithNext().all { (left, right) -> left.first < right.first } &&
                rows.all { it.first in (after + 1)..through } },
            read = ::readBackupRow,
        )

    suspend fun trainingBackupRows(after: Long, through: Long, limit: Int): List<TrainingBackupRow> =
        queryWindow(
            trainingBackupProjection, backupBounds, listOf(after.toString(), through.toString()),
            "${BaseColumns._ID} ASC", limit,
            ordered = { rows -> rows.zipWithNext().all { (left, right) -> left.id < right.id } &&
                rows.all { it.id in (after + 1)..through } },
        ) { TrainingBackupRow(it.getLong(0), it.getLong(1), it.getString(2).orEmpty(), it.getInt(3)) }

    suspend fun trainingBackupMessages(ids: List<Long>): List<Pair<Long, SmsBackupMessage>> = queryWindow(
        backupProjection, "${inClause(BaseColumns._ID, ids.size)} AND ${Columns.TYPE} = ${Columns.MESSAGE_TYPE_INBOX}",
        ids.map(Long::toString), "${BaseColumns._ID} ASC", ids.size, read = ::readBackupRow,
    )

    private fun readBackupRow(cursor: Cursor): Pair<Long, SmsBackupMessage> =
        cursor.getLong(0) to SmsBackupMessage(
            cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty(), cursor.getLong(3),
            cursor.getLong(4), cursor.getInt(5), cursor.getInt(6) != 0,
            if (cursor.isNull(7)) Columns.STATUS_NONE else cursor.getInt(7),
        )

    suspend fun existingBackupMessages(keys: Set<SmsBackupIdentity>): HashSet<SmsBackupIdentity> =
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            continuation.resumeWith(runCatching {
                continuation.context.ensureActive()
                val dates = keys.map(SmsBackupIdentity::date).distinct()
                val matches = HashSet<SmsBackupIdentity>()
                val selection = "${inClause(Columns.DATE, dates.size)} AND ${Columns.TYPE} IN (1, 2, 5)"
                checkNotNull(resolver.query(
                    Sms.CONTENT_URI, backupIdentityProjection, selection,
                    dates.map(Long::toString).toTypedArray(), null, signal,
                )).use { cursor ->
                    while (matches.size < keys.size && cursor.moveToNext()) {
                        continuation.context.ensureActive()
                        val key = SmsBackupIdentity(
                            cursor.getString(0).orEmpty(), cursor.getString(1).orEmpty(), cursor.getLong(2), cursor.getInt(3),
                        )
                        if (key in keys) matches.add(key)
                    }
                }
                matches
            })
        }

    fun insertBackedUpSms(message: SmsBackupMessage): Long {
        val values = baseValues(message.address, message.body, message.date, subscriptionId = -1).apply {
            put(Columns.TYPE, message.type)
            put(Columns.DATE_SENT, message.sentAt)
            put(Columns.READ, if (message.read) 1 else 0)
            put(Columns.SEEN, 1)
            put(Columns.STATUS, message.status)
        }
        return ContentUris.parseId(checkNotNull(resolver.insert(Sms.CONTENT_URI, values)))
    }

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

    fun latestIncomingId(): Long = incomingIds(null, null, ascending = false).use {
        if (it.moveToFirst()) it.getLong(0) else 0
    }

    fun hasIncomingAfter(after: Long, through: Long): Boolean =
        incomingIds(
            "${BaseColumns._ID}>? AND ${BaseColumns._ID}<=?",
            arrayOf(after.toString(), through.toString()),
            ascending = true,
        ).use { it.moveToFirst() }

    suspend fun incomingIdPage(after: Long, through: Long, limit: Int): List<Long> = queryWindow(
        arrayOf(BaseColumns._ID), "${BaseColumns._ID} > ? AND ${BaseColumns._ID} <= ?",
        listOf(after.toString(), through.toString()), "${BaseColumns._ID} ASC", limit, Sms.Inbox.CONTENT_URI,
        read = { it.getLong(0) },
    )

    suspend fun incomingPositions(start: Long, end: Long, after: Long, through: Long, limit: Int): List<ArchivedPosition> =
        queryWindow(
            arrayOf(BaseColumns._ID, Columns.DATE),
            "${BaseColumns._ID} > ? AND ${BaseColumns._ID} <= ? AND ${Columns.DATE} >= ? AND ${Columns.DATE} < ?",
            listOf(after.toString(), through.toString(), start.toString(), end.toString()),
            "${BaseColumns._ID} ASC",
            limit,
            Sms.Inbox.CONTENT_URI,
            ordered = { rows ->
                var previous = after
                rows.all { row -> (row.smsId > previous && row.smsId <= through).also { previous = row.smsId } }
            },
        ) { ArchivedPosition(it.getLong(0), it.getLong(1)) }

    suspend fun incomingScanPage(
        after: Long,
        through: Long,
        limit: Int,
        includeSim: Boolean = false,
        previous: List<ScanSms> = emptyList(),
    ): List<ScanSms> =
        queryWindow(
            if (includeSim) scanProjectionWithSim else scanProjection,
            "${BaseColumns._ID} > ? AND ${BaseColumns._ID} <= ?",
            listOf(after.toString(), through.toString()), "${BaseColumns._ID} ASC", limit, Sms.Inbox.CONTENT_URI,
            ordered = { rows ->
                var previous = after
                rows.all { row ->
                    val ordered = row.id > previous && row.id <= through
                    previous = row.id
                    ordered
                }
            },
        ) { it.toScanSms(includeSim, previous.getOrNull(it.position)) }

    suspend fun incomingScanMessages(ids: List<Long>): Map<Long, ScanSms> =
        rowsByIds(ids, scanProjectionWithSim, Sms.Inbox.CONTENT_URI) { it.toScanSms(includeSim = true) }.associateBy(ScanSms::id)

    suspend fun unsubscribeScanPage(after: Long, through: Long, limit: Int): List<UnsubscribeProviderRow> =
        queryWindow(
            unsubscribeProjection,
            "${BaseColumns._ID} > ? AND ${BaseColumns._ID} <= ? AND $unsubscribeRows",
            listOf(after.toString(), through.toString()), "${BaseColumns._ID} ASC", limit,
            ordered = { rows ->
                var previous = after
                rows.all { row ->
                    val id = row.message.id
                    val valid = id > previous && id <= through
                    previous = id
                    valid
                }
            },
        ) { it.toUnsubscribeProviderRow() }

    suspend fun unsubscribeScanRows(ids: List<Long>): List<UnsubscribeProviderRow> {
        if (ids.isEmpty()) return emptyList()
        return queryWindow(
            unsubscribeProjection, inClause(BaseColumns._ID, ids.size) + " AND " + unsubscribeRows,
            ids.map(Long::toString), "${BaseColumns._ID} ASC", ids.size,
        ) { it.toUnsubscribeProviderRow() }
    }

    private fun Cursor.toUnsubscribeProviderRow() =
        UnsubscribeProviderRow(toScanSms(includeSim = true), getInt(5) == Columns.MESSAGE_TYPE_SENT, getLong(6))

    suspend fun sentUnsubscribePage(after: SmsKey, limit: Int): List<ScanSms> {
        val date = "MAX(${Columns.DATE}, COALESCE(${Columns.DATE_SENT}, 0))"
        return queryWindow(
            arrayOf(BaseColumns._ID, Columns.ADDRESS, Columns.BODY, "$date AS unsubscribe_date", Columns.SUBSCRIPTION_ID),
            "${Columns.TYPE} = ${Columns.MESSAGE_TYPE_SENT} AND TRIM(${Columns.BODY}) = '11' " +
                "AND ($date > CAST(? AS INTEGER) OR ($date = CAST(? AS INTEGER) AND ${BaseColumns._ID} > ?))",
            listOf(after.date.toString(), after.date.toString(), after.id.toString()),
            "unsubscribe_date ASC, ${BaseColumns._ID} ASC", limit,
        ) { it.toScanSms(includeSim = true) }
    }

    suspend fun incomingUnsubscribePage(sim: Int, after: SmsKey, limit: Int): List<ScanSms> = queryWindow(
        scanProjectionWithSim,
        "${Columns.SUBSCRIPTION_ID} = ? AND (${Columns.DATE} > ? OR (${Columns.DATE} = ? AND ${BaseColumns._ID} > ?))",
        listOf(sim.toString(), after.date.toString(), after.date.toString(), after.id.toString()),
        "${Columns.DATE} ASC, ${BaseColumns._ID} ASC", limit, Sms.Inbox.CONTENT_URI,
    ) { it.toScanSms(includeSim = true) }

    private fun Cursor.toScanSms(includeSim: Boolean, previous: ScanSms? = null): ScanSms {
        val id = getLong(0)
        val address = getString(1).orEmpty()
        val body = getString(2).orEmpty()
        val date = getLong(3)
        val sim = if (includeSim) subscriptionId(4) else null
        if (previous != null && id == previous.id && date == previous.date &&
            sim == previous.sim && address == previous.address && body == previous.body
        ) return previous
        return ScanSms(id, address, body, date, sim)
    }

    suspend fun incomingMessages(ids: List<Long>): Map<Long, SmsMessageRow> = messagesByIds(ids, Sms.Inbox.CONTENT_URI)

    suspend fun messagesByIds(ids: List<Long>, subscriptionId: Int? = null): Map<Long, SmsMessageRow> =
        messagesByIds(ids, Sms.CONTENT_URI, subscriptionId)

    private suspend fun messagesByIds(ids: List<Long>, uri: Uri, subscriptionId: Int? = null): Map<Long, SmsMessageRow> =
        rowsByIds(ids, projection, uri, subscriptionId) { it.toMessage() }.associateBy(SmsMessageRow::id)

    suspend fun datesByIds(ids: List<Long>, incomingOnly: Boolean = false): Map<Long, Long> =
        rowsByIds(ids, arrayOf(BaseColumns._ID, Columns.DATE), if (incomingOnly) Sms.Inbox.CONTENT_URI else Sms.CONTENT_URI) {
            it.getLong(0) to it.getLong(1)
        }.toMap()

    private suspend fun <T> rowsByIds(
        ids: List<Long>,
        columns: Array<String>,
        uri: Uri,
        subscriptionId: Int? = null,
        read: (Cursor) -> T,
    ): List<T> {
        if (ids.isEmpty()) return emptyList()
        val sim = if (subscriptionId == null) "" else " AND ${Columns.SUBSCRIPTION_ID}=?"
        return queryWindow(
            columns, inClause(BaseColumns._ID, ids.size) + sim,
            ids.map(Long::toString) + listOfNotNull(subscriptionId?.toString()), "${BaseColumns._ID} ASC", ids.size, uri, read = read,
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

    fun recoverIncoming(message: IncomingSms): SmsMessageRow? {
        val sameSubscription = if (message.subscriptionId >= 0) " AND ${Columns.SUBSCRIPTION_ID}=?" else ""
        val where = "${Columns.TYPE}=? AND ${Columns.ADDRESS}=? AND ${Columns.DATE}=? AND " +
            "${Columns.DATE_SENT}=? AND ${Columns.BODY}=?$sameSubscription"
        val args = mutableListOf(
            Columns.MESSAGE_TYPE_INBOX.toString(), message.address, message.receivedAt.toString(),
            message.sentAt.toString(), message.body,
        )
        if (message.subscriptionId >= 0) args += message.subscriptionId.toString()
        return checkNotNull(resolver.query(Sms.CONTENT_URI, projection, where, args.toTypedArray(), null))
            .use { if (it.moveToFirst()) it.toMessage() else null }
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

    fun updateOutgoing(id: Long, type: Int, status: Int, sentAt: Long = 0L, expectedDate: Long? = null): Int {
        val values = ContentValues().apply {
            put(Columns.TYPE, type)
            put(Columns.STATUS, status)
            if (sentAt > 0L) put(Columns.DATE_SENT, sentAt)
        }
        val types = arrayOf(Columns.MESSAGE_TYPE_INBOX.toString(), Columns.MESSAGE_TYPE_DRAFT.toString())
        val selection = "${Columns.TYPE} NOT IN (?, ?)"
        val uri = ContentUris.withAppendedId(Sms.CONTENT_URI, id)
        return if (expectedDate == null) resolver.update(uri, values, selection, types)
        else resolver.update(uri, values, "$selection AND ${Columns.DATE} = ?", types + expectedDate.toString())
    }

    private fun baseValues(address: String, body: String, date: Long, subscriptionId: Int) =
        ContentValues().apply {
            put(Columns.ADDRESS, address)
            put(Columns.BODY, body)
            put(Columns.DATE, date)
            if (subscriptionId >= 0) put(Columns.SUBSCRIPTION_ID, subscriptionId)
        }


    private fun Cursor.toMessage(address: String = getString(2).orEmpty(), body: String = getString(3).orEmpty()): SmsMessageRow {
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
            address = address,
            body = body,
            date = getLong(4),
            read = getInt(5) != 0,
            delivery = delivery,
        )
    }

    private fun smsMessageId(uri: Uri?): Long? {
        val path = uri?.takeIf { it.authority == "sms" }?.pathSegments.orEmpty()
        if (path.size != 1 && (path.size != 2 || path.first() !in unsubscribeFolders)) return null
        return path.last().toLongOrNull()?.takeIf { it > 0 }
    }

    private fun smsThreadId(uri: Uri?): Long? {
        val path = uri?.takeIf { it.authority == "sms" }?.pathSegments.orEmpty()
        return if (path.size == 2 && path.first() == "conversations") {
            path.last().toLongOrNull()?.takeIf { it > 0 }
        } else null
    }

    private fun smsChangeType(flags: Int): SmsChangeType {
        val mutation = flags and (ContentResolver.NOTIFY_INSERT or ContentResolver.NOTIFY_UPDATE or ContentResolver.NOTIFY_DELETE)
        return when (mutation) {
            ContentResolver.NOTIFY_INSERT -> SmsChangeType.Inserted
            ContentResolver.NOTIFY_UPDATE -> SmsChangeType.Updated
            ContentResolver.NOTIFY_DELETE -> SmsChangeType.Deleted
            else -> SmsChangeType.Unknown
        }
    }

    private companion object {
        const val backupBounds = "${BaseColumns._ID} > ? AND ${BaseColumns._ID} <= ?"
        const val backupSelection = "$backupBounds AND ${Columns.TYPE} IN (1, 2, 5)"
        val trainingBackupProjection = arrayOf(BaseColumns._ID, Columns.DATE, Columns.ADDRESS, Columns.TYPE)
        val backupIdentityProjection = arrayOf(Columns.ADDRESS, Columns.BODY, Columns.DATE, Columns.TYPE)
        val backupProjection = arrayOf(
            BaseColumns._ID, Columns.ADDRESS, Columns.BODY, Columns.DATE, Columns.DATE_SENT,
            Columns.TYPE, Columns.READ, Columns.STATUS,
        )
        val scanProjection = arrayOf(BaseColumns._ID, Columns.ADDRESS, Columns.BODY, Columns.DATE)
        val replyProjection = arrayOf(BaseColumns._ID, Columns.DATE, Columns.ADDRESS, Columns.TYPE, Columns.SUBSCRIPTION_ID)
        val replyProjectionWithBody = replyProjection + Columns.BODY
        val scanProjectionWithSim = scanProjection + Columns.SUBSCRIPTION_ID
        val unsubscribeProjection = scanProjectionWithSim + arrayOf(Columns.TYPE, Columns.DATE_SENT)
        val threadProjection = arrayOf(BaseColumns._ID, Columns.THREAD_ID)
        val unsubscribeFolders = setOf("inbox", "sent", "draft", "outbox", "failed", "queued")
        const val unsubscribeRows = "(${Columns.TYPE} = ${Columns.MESSAGE_TYPE_INBOX} OR " +
            "(${Columns.TYPE} = ${Columns.MESSAGE_TYPE_SENT} AND TRIM(${Columns.BODY}) = '11'))"
        val projection = arrayOf(
            BaseColumns._ID, Columns.THREAD_ID, Columns.ADDRESS, Columns.BODY,
            Columns.DATE, Columns.READ, Columns.TYPE, Columns.STATUS,
        )
    }
}

internal suspend inline fun <T> withProviderCancellation(block: (CancellationSignal) -> T): T {
    val context = currentCoroutineContext()
    context.ensureActive()
    val signal = CancellationSignal()
    val guard = Job(context[Job])
    guard.invokeOnCompletion { cause -> if (cause is CancellationException) signal.cancel() }
    try {
        return block(signal)
    } catch (error: OperationCanceledException) {
        context.ensureActive()
        throw error
    } finally {
        guard.complete()
    }
}
