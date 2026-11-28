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
