package org.persiansms.app.sms

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

internal data class SmsContact(val name: String, val photo: Bitmap?)

internal class SmsContacts(private val context: Context) {
    suspend fun find(address: String): SmsContact? = withContext(Dispatchers.IO) {
        if (address.isBlank()) return@withContext null
        try {
            val resolver = context.contentResolver
            val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
            val projection = arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_THUMBNAIL_URI)
            val entry = resolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) to cursor.getString(1) else null
            } ?: return@withContext null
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
}
