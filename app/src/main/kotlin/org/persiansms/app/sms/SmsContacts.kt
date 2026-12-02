package org.persiansms.app.sms

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

internal data class SmsContact(val name: String, val photo: Bitmap?, val lookupUri: Uri?)
internal data class SmsRecipient(
    val name: String,
    val number: String,
    val lookupUri: Uri?,
    val thumbnailUri: String?,
    val photoUri: String?,
)

internal class SmsContacts(private val context: Context) {
    private val details = LruCache<String, ContactDetails>(192)
    private val missingContact = ContactDetails()
    private val avatars = object : LruCache<String, SmsContact>(4096) {
        override fun sizeOf(key: String, value: SmsContact): Int =
            maxOf(16, (value.photo?.allocationByteCount ?: 0) / 1024)
    }
    private val mutableRevision = MutableStateFlow(0L)
    val revision = mutableRevision.asStateFlow()

    @Synchronized
    fun invalidate() {
        details.evictAll()
        avatars.evictAll()
        mutableRevision.value++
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
        val columns = contactColumns(Phone.CONTACT_ID) + Phone.NUMBER
        try {
            context.contentResolver.query(
                Phone.CONTENT_URI, columns, null, null, Phone.SORT_KEY_PRIMARY,
            )?.use { cursor ->
                buildMap {
                    while (cursor.moveToNext()) {
                        ensureActive()
                        val number = cursor.getString(5).orEmpty()
                        if (number.isNotBlank()) {
                            val contact = cursor.contactDetails()
                            val name = contact.name.orEmpty()
                            val key = (contact.lookupUri?.toString() ?: name) to number
                            putIfAbsent(key, SmsRecipient(name, number, contact.lookupUri, contact.thumbnailUri, contact.photoUri))
                        }
                    }
                }.values.toList()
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

    suspend fun matchingNumbers(matches: (String) -> Boolean): Set<String>? {
        val caller = currentCoroutineContext()
        return try {
            context.contentResolver.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.NORMALIZED_NUMBER),
                null,
                null,
                null,
            )?.use { cursor ->
                val numbers = HashSet<String>()
                while (cursor.moveToNext()) {
                    caller.ensureActive()
                    if (cursor.getString(0)?.let(matches) != true) continue
                    cursor.getString(1)?.let(::contactNameSearchKey)?.let(numbers::add)
                    cursor.getString(2)?.let(::contactNameSearchKey)?.let(numbers::add)
                    if (numbers.size > MAX_SEARCH_NUMBERS) return@use null
                }
                numbers
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    suspend fun find(address: String, recipient: SmsRecipient? = null): SmsContact? = withContext(Dispatchers.IO) {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return@withContext null
        }
        try {
            val version = revision.value
            val entry = recipient?.takeIf { it.lookupUri != null || it.thumbnailUri != null || it.photoUri != null }
                ?.let { ContactDetails(it.name, it.lookupUri, it.thumbnailUri, it.photoUri) } ?: lookup(address)
            if (entry === missingContact) return@withContext null
            val key = entry.lookupUri?.toString() ?: address
            avatars[key]?.let { return@withContext it.takeIf { version == revision.value } }
            val resolver = context.contentResolver
            val photo = loadPhoto(entry.thumbnailUri) ?: loadPhoto(entry.photoUri?.takeIf { it != entry.thumbnailUri })
                ?: entry.lookupUri?.let { uri ->
                    decodeAvatar { Contacts.openContactPhotoInputStream(resolver, uri, true) }
                }
            val contact = SmsContact(entry.name.orEmpty(), photo, entry.lookupUri)
            synchronized(this@SmsContacts) {
                if (version == revision.value) avatars.put(key, contact)
            }
            contact.takeIf { version == revision.value }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun loadPhoto(value: String?): Bitmap? {
        val uri = value?.let(Uri::parse)?.takeIf { it.scheme == "content" && it.authority == ContactsContract.AUTHORITY }
            ?: return null
        return decodeAvatar { context.contentResolver.openInputStream(uri) }
    }

    private fun decodeAvatar(open: () -> InputStream?): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            null
        } else {
            var sample = 1
            while (largest / sample / 2 >= AVATAR_SIZE) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            open()?.use { BitmapFactory.decodeStream(it, null, options)?.toCircularAvatar() }
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    }

    private fun Bitmap.toCircularAvatar(): Bitmap {
        val source = minOf(width, height)
        val size = minOf(source, AVATAR_SIZE)
        val radius = size / 2f
        val scale = size.toFloat() / source
        val shader = BitmapShader(this, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply {
            setScale(scale, scale)
            postTranslate((size - width * scale) / 2f, (size - height * scale) / 2f)
        })
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        val avatar = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        avatar.density = density
        Canvas(avatar).drawCircle(radius, radius, radius, paint)
        return avatar
    }

    private fun lookup(address: String): ContactDetails {
        if (address.isBlank()) return missingContact
        val version = revision.value
        details[address]?.let { return it }
        val normalized = smsSearchNumber(address)
        val contact = queryContact(address)
            ?: normalized?.takeIf { it != address }?.let(::queryContact)
            ?: missingContact
        synchronized(this) {
            if (version == revision.value) details.put(address, contact)
        }
        return if (version == revision.value) contact else missingContact
    }

    private fun queryContact(number: String): ContactDetails? {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val resolver = context.contentResolver
        val results = try {
            resolver.query(uri, contactColumns(PhoneLookup.CONTACT_ID), null, null, null)
        } catch (_: IllegalArgumentException) {
            resolver.query(uri, contactColumns(PhoneLookup._ID), null, null, null)
        }
        return results?.use { cursor ->
            var first: ContactDetails? = null
            while (cursor.moveToNext()) {
                val entry = cursor.contactDetails()
                if (entry.thumbnailUri != null || entry.photoUri != null) return@use entry
                if (first == null) first = entry
            }
            first
        }
    }

    private fun contactColumns(id: String) = arrayOf(
        Contacts.DISPLAY_NAME_PRIMARY, id, Contacts.LOOKUP_KEY, Contacts.PHOTO_THUMBNAIL_URI, Contacts.PHOTO_URI,
    )

    private fun Cursor.contactDetails(): ContactDetails {
        val id = getLong(1)
        val uri = when {
            id <= 0 -> null
            else -> getString(2)?.let { Contacts.getLookupUri(id, it) } ?: ContentUris.withAppendedId(Contacts.CONTENT_URI, id)
        }
        return ContactDetails(getString(0), uri, getString(3), getString(4))
    }

    private data class ContactDetails(
        val name: String? = null,
        val lookupUri: Uri? = null,
        val thumbnailUri: String? = null,
        val photoUri: String? = null,
    )

    private companion object {
        const val AVATAR_SIZE = 160
        const val MAX_SEARCH_NUMBERS = 4096
    }
}

internal fun Set<String>.containsContact(address: String): Boolean =
    savedContactNumber(address)?.let(::contains) == true

internal fun contactNameSearchKey(address: String): String? =
    smsSearchNumber(address)?.trimStart('+')?.takeLast(7)

private fun savedContactNumber(address: String): String? =
    smsSearchNumber(address)?.let { number ->
        if (number.length == 10 && number.startsWith('9')) "0$number" else number
    }
