package org.persiansms.app.sms.provider

import android.content.ContentResolver
import android.database.Cursor
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.provider.Telephony.Sms
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.Diagnostics

internal class SmsWindowReader(private val resolver: ContentResolver) {
    @Volatile private var supportsSortLimit = true

    suspend fun <T> queryWindow(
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
        }.onFailure { error ->
            if (error !is CancellationException && error !is OperationCanceledException) {
                Diagnostics.record(DiagnosticKind.SMS_READ_FAILED, DiagnosticComponent.TELEPHONY, error)
            }
        })
    }
}
