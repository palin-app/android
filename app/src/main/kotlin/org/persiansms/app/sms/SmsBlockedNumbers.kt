package org.persiansms.app.sms

import android.content.ContentValues
import android.content.Context
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class SmsBlockedNumbers(private val context: Context) {
    suspend fun status(number: String): Boolean? = withContext(Dispatchers.IO) {
        if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
            BlockedNumberContract.isBlocked(context, number)
        } else null
    }

    suspend fun setBlocked(number: String, blocked: Boolean): Boolean = withContext(Dispatchers.IO) {
        check(BlockedNumberContract.canCurrentUserBlockNumbers(context))
        if (BlockedNumberContract.isBlocked(context, number) != blocked) {
            if (blocked) {
                val values = ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) }
                checkNotNull(context.contentResolver.insert(BlockedNumbers.CONTENT_URI, values))
            } else {
                BlockedNumberContract.unblock(context, number)
            }
        }
        BlockedNumberContract.isBlocked(context, number)
    }
}
