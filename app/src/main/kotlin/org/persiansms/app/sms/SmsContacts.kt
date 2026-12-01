package org.persiansms.app.sms

import android.database.ContentObserver

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.IOException

internal data class SmsContact(val name: String, val photo: Bitmap?, val lookupUri: Uri?)
internal data class SmsRecipient(val name: String, val number: String)

internal class SmsContacts(private val context: Context) {
    private val details = LruCache<String, ContactDetails>(192)
    private val avatars = object : LruCache<String, SmsContact>(1024) {
        override fun sizeOf(key: String, value: SmsContact): Int =
            maxOf(16, (value.photo?.allocationByteCount ?: 0) / 1024)
    }
    @Volatile private var generation = 0L

    @Synchronized
    fun invalidate() {
        generation++
        details.evictAll()
        avatars.evictAll()
    }

    fun changes() = callbackFlow {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        try {
            resolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, observer)
        } catch (_: SecurityException) {
            close()
            return@callbackFlow
        }
        trySend(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    suspend fun savedNumbers(): Set<String>? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER), null, null, null)?.use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) {
                        ensureActive()
                        cursor.getString(0)?.let(::savedContactNumber)?.let(::add)
                    }
                }
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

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
        lookup(address).name
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    suspend fun hasNameMatch(matches: (String) -> Boolean): Boolean? {
        val caller = currentCoroutineContext()
        return try {
            context.contentResolver.query(
                Contacts.CONTENT_URI,
                arrayOf(Contacts.DISPLAY_NAME_PRIMARY),
                "${Contacts.HAS_PHONE_NUMBER} != 0",
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    caller.ensureActive()
                    if (cursor.getString(0)?.let(matches) == true) return@use true
                }
                false
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    suspend fun find(address: String): SmsContact? = withContext(Dispatchers.IO) {
        try {
            val version = generation
            avatars[address]?.let { return@withContext it }
            val resolver = context.contentResolver
            val entry = lookup(address)
            if (entry.name == null && entry.photoUri == null && entry.lookupUri == null) return@withContext null
            val photo = entry.photoUri?.let { value ->
                try {
                    resolver.openInputStream(Uri.parse(value))?.use { BitmapFactory.decodeStream(it)?.toCircularAvatar() }
                } catch (_: IOException) {
                    null
                }
            }
            val contact = SmsContact(entry.name.orEmpty(), photo, entry.lookupUri)
            synchronized(this@SmsContacts) {
                if (version == generation) avatars.put(address, contact)
            }
            contact.takeIf { version == generation }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun Bitmap.toCircularAvatar(): Bitmap {
        val size = minOf(width, height)
        val radius = size / 2f
        val shader = BitmapShader(this, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply {
            setTranslate((size - width) / 2f, (size - height) / 2f)
        })
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        val avatar = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        avatar.density = density
        Canvas(avatar).drawCircle(radius, radius, radius, paint)
        return avatar
    }

    private fun lookup(address: String): ContactDetails {
        if (address.isBlank()) return ContactDetails()
        val version = generation
        details[address]?.let { return it }
        val normalized = smsSearchNumber(address)
        val contact = queryContact(address)
            ?: normalized?.takeIf { it != address }?.let(::queryContact)
            ?: ContactDetails()
        synchronized(this) {
            if (version == generation) details.put(address, contact)
        }
        return if (version == generation) contact else ContactDetails()
    }

    private fun queryContact(number: String): ContactDetails? {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val projection = arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_THUMBNAIL_URI, PhoneLookup._ID, PhoneLookup.LOOKUP_KEY)
        return context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val lookupUri = cursor.getString(3)?.let { Contacts.getLookupUri(cursor.getLong(2), it) }
            ContactDetails(cursor.getString(0), cursor.getString(1), lookupUri)
        }
    }

    private data class ContactDetails(val name: String? = null, val photoUri: String? = null, val lookupUri: Uri? = null)
}

internal fun Set<String>.containsContact(address: String): Boolean =
    savedContactNumber(address)?.let(::contains) == true

private fun savedContactNumber(address: String): String? =
    smsSearchNumber(address)?.let { number ->
        if (number.length == 10 && number.startsWith('9')) "0$number" else number
    }
