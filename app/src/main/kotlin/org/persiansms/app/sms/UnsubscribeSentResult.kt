package org.persiansms.app.sms

import android.app.Activity
import android.telephony.SmsManager
import org.persiansms.app.data.sms.BulkUnsubscribeDao

internal suspend fun BulkUnsubscribeDao.recordUnsubscribeSent(key: String, result: Int) {
    val reason = when (result) {
        Activity.RESULT_OK,
        SmsManager.RESULT_ERROR_NULL_PDU, SmsManager.RESULT_INVALID_ARGUMENTS, SmsManager.RESULT_RIL_INVALID_ARGUMENTS,
        SmsManager.RESULT_INVALID_SMS_FORMAT, SmsManager.RESULT_RIL_INVALID_SMS_FORMAT,
        SmsManager.RESULT_ENCODING_ERROR, SmsManager.RESULT_RIL_ENCODING_ERR -> null

        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED, SmsManager.RESULT_RIL_REQUEST_RATE_LIMITED -> "rate"
        SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED, SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> "premium"

        SmsManager.RESULT_NETWORK_REJECT, SmsManager.RESULT_RIL_NETWORK_REJECT, SmsManager.RESULT_NETWORK_ERROR,
        SmsManager.RESULT_RIL_NETWORK_ERR, SmsManager.RESULT_RIL_NETWORK_NOT_READY, SmsManager.RESULT_RIL_ACCESS_BARRED,
        SmsManager.RESULT_ERROR_NO_SERVICE, SmsManager.RESULT_ERROR_RADIO_OFF, SmsManager.RESULT_RADIO_NOT_AVAILABLE,
        SmsManager.RESULT_RIL_RADIO_NOT_AVAILABLE, SmsManager.RESULT_RIL_NO_NETWORK_FOUND -> "network"

        SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE, SmsManager.RESULT_OPERATION_NOT_ALLOWED,
        SmsManager.RESULT_RIL_OPERATION_NOT_ALLOWED, SmsManager.RESULT_NO_DEFAULT_SMS_APP,
        SmsManager.RESULT_USER_NOT_ALLOWED -> "access"

        else -> "uncertain"
    }
    val state = when {
        result == Activity.RESULT_OK -> "sent"
        reason == "uncertain" -> "uncertain"
        else -> "failed"
    }
    recordSent(key, state, result, reason)
}
