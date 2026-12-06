package org.persiansms.app.sms.provider

import android.content.ContentResolver
import android.content.ContentUris
import android.database.Cursor
import android.os.CancellationSignal
import android.provider.BaseColumns
import android.provider.Telephony.Sms
import android.provider.Telephony.TextBasedSmsColumns as Columns
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import org.persiansms.app.sms.SmsBackupIdentity
import org.persiansms.app.sms.SmsBackupMessage
import org.persiansms.app.sms.TrainingBackupRow
import org.persiansms.app.sms.smsContentValues
import org.persiansms.app.sms.smsInClause

internal class SmsBackupProvider(
    private val resolver: ContentResolver,
    private val windows: SmsWindowReader,
) {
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
        windows.queryWindow(
            backupProjection,
            backupSelection,
            listOf(after.toString(), through.toString()), "${BaseColumns._ID} ASC", limit,
            ordered = { rows -> rows.zipWithNext().all { (left, right) -> left.first < right.first } &&
                rows.all { it.first in (after + 1)..through } },
            read = ::readBackupRow,
        )

    suspend fun trainingBackupRows(after: Long, through: Long, limit: Int): List<TrainingBackupRow> =
        windows.queryWindow(
            trainingBackupProjection, backupBounds, listOf(after.toString(), through.toString()),
            "${BaseColumns._ID} ASC", limit,
            ordered = { rows -> rows.zipWithNext().all { (left, right) -> left.id < right.id } &&
                rows.all { it.id in (after + 1)..through } },
        ) { TrainingBackupRow(it.getLong(0), it.getLong(1), it.getString(2).orEmpty(), it.getInt(3)) }

    suspend fun trainingBackupMessages(ids: List<Long>): List<Pair<Long, SmsBackupMessage>> = windows.queryWindow(
        backupProjection, "${smsInClause(BaseColumns._ID, ids.size)} AND ${Columns.TYPE} = ${Columns.MESSAGE_TYPE_INBOX}",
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
                val selection = "${smsInClause(Columns.DATE, dates.size)} AND ${Columns.TYPE} IN (1, 2, 5)"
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
        val values = smsContentValues(message.address, message.body, message.date, subscriptionId = -1).apply {
            put(Columns.TYPE, message.type)
            put(Columns.DATE_SENT, message.sentAt)
            put(Columns.READ, if (message.read) 1 else 0)
            put(Columns.SEEN, 1)
            put(Columns.STATUS, message.status)
        }
        return ContentUris.parseId(checkNotNull(resolver.insert(Sms.CONTENT_URI, values)))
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
    }
}
