package org.persiansms.app.sms

import android.content.Intent
import android.net.Uri

internal data class SmsComposeRequest(val address: String, val body: String, val attachmentUnsupported: Boolean) {
    fun writeTo(target: Intent): Intent =
        target.setAction(Intent.ACTION_SENDTO)
            .setData(Uri.fromParts("smsto", address, null))
            .putExtra(SMS_BODY, body)
            .putExtra(UNSUPPORTED_ATTACHMENT, attachmentUnsupported)

    companion object {
        private const val SMS_BODY = "sms_body"
        private const val UNSUPPORTED_ATTACHMENT = "org.persiansms.app.unsupported_attachment"
        private const val MAX_ADDRESS_LENGTH = 256
        private val schemes = setOf("sms", "smsto", "mms", "mmsto")

        fun from(intent: Intent, action: String = Intent.ACTION_SENDTO): SmsComposeRequest? {
            val uri = intent.data ?: return null
            if (intent.action != action || uri.scheme !in schemes || uri.fragment != null) return null
            val address = Uri.decode(uri.encodedSchemeSpecificPart.orEmpty().substringBefore('?'))
            if (address.length > MAX_ADDRESS_LENGTH || (address.isNotBlank() && smsDestination(address) == null)) return null
            return try {
                val body = intent.getCharSequenceExtra(SMS_BODY) ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
                if (body != null && body.length > MAX_OUTGOING_SMS_LENGTH) return null
                SmsComposeRequest(
                    address, body?.toString().orEmpty(),
                    intent.hasExtra(Intent.EXTRA_STREAM) || intent.getBooleanExtra(UNSUPPORTED_ATTACHMENT, false),
                )
            } catch (_: android.os.BadParcelableException) {
                null
            }
        }
    }
}
