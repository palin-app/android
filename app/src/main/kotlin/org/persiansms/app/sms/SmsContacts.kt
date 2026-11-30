package org.persiansms.app.sms

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

internal data class SmsContact(val name: String, val photo: Bitmap?)
internal data class SmsRecipient(val name: String, val number: String)

internal class SmsContacts(private val context: Context) {
    suspend fun recipients(): List<SmsRecipient>? = withContext(Dispatchers.IO) {
        val columns = arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER)
        try {
            context.contentResolver.query(
                Phone.CONTENT_URI, columns, null, null, Phone.SORT_KEY_PRIMARY,
            )?.use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) {
                        ensureActive()
                        val number = cursor.getString(1).orEmpty()
                        if (number.isNotBlank()) add(SmsRecipient(cursor.getString(0).orEmpty(), number))
                    }
                }.toList()
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun pickedNumber(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.query(uri, arrayOf(Phone.NUMBER), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf(String::isNotBlank) else null
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun nameForSearch(address: String): String? = try {
        lookup(address)?.first
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    suspend fun find(address: String): SmsContact? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val entry = lookup(address) ?: return@withContext null
            val photo = entry.second?.let { value ->
                try {
                    resolver.openInputStream(Uri.parse(value))?.use { BitmapFactory.decodeStream(it) }
                } catch (_: IOException) {
                    null
                }
            }
            SmsContact(entry.first.orEmpty(), photo)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun lookup(address: String): Pair<String?, String?>? {
        if (address.isBlank()) return null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
        val projection = arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_THUMBNAIL_URI)
        return context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) to cursor.getString(1) else null
        }
    }
}
