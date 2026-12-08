package org.persiansms.app.sms

import android.content.Context
import android.provider.BlockedNumberContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class SmsBlockedNumbers(private val context: Context) {
    suspend fun status(number: String): Boolean? = withContext(Dispatchers.IO) {
        if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
            BlockedNumberContract.isBlocked(context, number)
        } else null
    }

    suspend fun unblock(number: String) = withContext(Dispatchers.IO) {
        check(BlockedNumberContract.canCurrentUserBlockNumbers(context))
        if (BlockedNumberContract.isBlocked(context, number)) {
            BlockedNumberContract.unblock(context, number)
        }
        check(!BlockedNumberContract.isBlocked(context, number))
    }
}
