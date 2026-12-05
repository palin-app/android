package org.persiansms.app.sms

import org.persiansms.app.diagnostics.performance.Perf
import org.persiansms.app.diagnostics.performance.perfAsync
import org.persiansms.app.diagnostics.performance.perfDispatch
import org.persiansms.app.diagnostics.performance.perfOperation

import android.Manifest
import android.content.ContentResolver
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
import android.os.OperationCanceledException
import android.provider.ContactsContract
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.io.InputStream

internal data class SmsContact(val name: String, val photo: Bitmap?, val lookupUri: Uri?)
internal data class SmsContactResult(val contact: SmsContact?, val complete: Boolean = true)

internal class SmsContacts(private val context: Context) {
    private val avatarReads = Dispatchers.IO.limitedParallelism(2)
    private val lookupLocks = Array(32) { Mutex() }
    @Volatile private var lookupIdColumn = PhoneLookup.CONTACT_ID
    private val avatarLocks = Array(16) { Any() }
    private val details = LruCache<String, Lookup>(1024)
    @Volatile private var permission: Boolean? = null
    private val avatars = object : LruCache<AvatarKey, SmsContactResult>(4 * 1024 * 1024) {
        override fun sizeOf(key: AvatarKey, value: SmsContactResult): Int =
            256 + (value.contact?.photo?.allocationByteCount ?: 0)
    }
    private val mutableRevision = MutableStateFlow(0L)
    val revision = mutableRevision.asStateFlow()

    @Synchronized
    private fun invalidate() {
        details.evictAll()
        avatars.evictAll()
        mutableRevision.value++
    }

    @Synchronized
    fun updatePermission() {
        val granted = canReadContacts()
        if (permission == granted) return
        val changed = permission != null
        permission = granted
        if (changed) invalidate()
    }

    fun observeChanges() = callbackFlow<Unit> {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                invalidate()
            }
        }
        try {
            resolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, observer)
        } catch (_: SecurityException) {
            close()
            return@callbackFlow
        }
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.buffer(Channel.CONFLATED)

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

    suspend fun pickedNumber(uri: Uri): String? = withContext(Dispatchers.IO) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@withContext null
        try {
            context.contentResolver.query(uri, arrayOf(Phone.NUMBER), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(Phone.NUMBER)
                if (column < 0 || !cursor.moveToFirst()) return@use null
                cursor.getString(column)?.takeIf { it.length <= MAX_ADDRESS_LENGTH && smsDestination(it) != null }
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    suspend fun nameForSearch(address: String): String? {
        val version = revision.value
        val key = lookupKey(address) ?: return null
        val cached = cachedLookup(key, version)
        recordCacheHit(cached != Lookup.NotCached)
        val result = if (cached == Lookup.NotCached) lookup(key, version) else cached
        return (result as? Lookup.Found)?.details?.name
            ?.takeIf { version == revision.value && canReadContacts() }
    }

    suspend fun matchingNumbers(matches: (String) -> Boolean): Set<String>? {
        val caller = currentCoroutineContext()
        return try {
            withProviderCancellation { signal ->
                context.contentResolver.query(
                    Phone.CONTENT_URI,
                    arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.NORMALIZED_NUMBER),
                    null,
                    null,
                    null,
                    signal,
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
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: OperationCanceledException) {
            null
        }
    }

    fun lookupKey(address: String): String? {
        val value = address.trim()
        if (value.length > MAX_ADDRESS_LENGTH || value.any(Char::isISOControl) || value.none(Char::isDigit)) return null
        val number = smsDestination(value) ?: return value
        return when {
            number.length == 13 && number.startsWith("+98") -> "0" + number.substring(3)
            number.length == 14 && number.startsWith("0098") -> "0" + number.substring(4)
            number.length == 12 && number.startsWith("98") -> "0" + number.substring(2)
            number.length == 10 && number.startsWith('9') -> "0" + number
            else -> number
        }
    }

    fun cached(key: String, pixels: Int, version: Long): SmsContactResult? {
        if (version != revision.value || permission == false) return null
        val entry = cachedLookup(key, version)
        recordCacheHit(entry != Lookup.NotCached)
        val result = when (entry) {
            Lookup.NotCached -> null
            Lookup.NotFound -> absent
            is Lookup.Found -> avatars[entry.details.avatarKey(key, pixels)] ?: entry.details.identity
        }
        return result.takeIf { version == revision.value && permission != false }
    }

    suspend fun find(address: String): SmsContact? {
        if (!canReadContacts()) return null
        val version = revision.value
        val key = lookupKey(address) ?: return null
        val pixels = (44 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        cached(key, pixels, version)?.takeIf(SmsContactResult::complete)?.let { return it.contact }
        return loadUncached(key, pixels, version)
    }

    suspend fun loadUncached(key: String, pixels: Int, version: Long): SmsContact? {
        return perfAsync("contacts.load", { if (it == null) 0 else 1 }) {
            perfDispatch("contacts.dispatch_wait", avatarReads) { loadContact(key, pixels, version) }
        }.takeIf { version == revision.value && canReadContacts() }
    }

    private fun canReadContacts(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private suspend fun loadContact(key: String, pixels: Int, version: Long): SmsContact? {
        val entry = (lookup(key, version) as? Lookup.Found)?.details ?: return null
        val avatarKey = entry.avatarKey(key, pixels)
        return synchronized(avatarLocks[avatarKey.hashCode() and (avatarLocks.size - 1)]) {
            if (version != revision.value) return null
            avatars[avatarKey]?.let { return it.contact }
            val resolver = context.contentResolver
            var failed = false
            fun readPhoto(read: () -> Bitmap?): Bitmap? = try {
                read()
            } catch (_: IOException) {
                failed = true
                null
            } catch (_: IllegalArgumentException) {
                failed = true
                null
            } catch (_: UnsupportedOperationException) {
                failed = true
                null
            } catch (_: SecurityException) {
                failed = true
                null
            }
            val photo = readPhoto { loadPhoto(entry.thumbnailUri, pixels) }
                ?: readPhoto { loadPhoto(entry.photoUri?.takeIf { it != entry.thumbnailUri }, pixels) }
                ?: entry.lookupUri?.let { uri ->
                    readPhoto {
                        perfOperation("avatar.decode") { decodeAvatar(pixels) { Contacts.openContactPhotoInputStream(resolver, uri, true) } }
                    }
                }
            val result = if (photo == null) entry.identity.copy(complete = true) else
                SmsContactResult(SmsContact(entry.name.orEmpty(), photo, entry.lookupUri))
            if (!canReadContacts()) return null
            synchronized(this) {
                if (version != revision.value) return null
                if (photo != null || !failed) avatars.put(avatarKey, result)
            }
            result.contact
        }
    }

    private fun loadPhoto(value: String?, pixels: Int): Bitmap? {
        val uri = value?.let(Uri::parse)?.takeIf { it.scheme == "content" && it.authority == ContactsContract.AUTHORITY }
            ?: return null
        return perfOperation("avatar.decode", { if (it == null) 0 else 1 }) {
            decodeAvatar(pixels) { context.contentResolver.openInputStream(uri) }
        }
    }

    private fun decodeAvatar(pixels: Int, open: () -> InputStream?): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val shortest = minOf(bounds.outWidth, bounds.outHeight)
        return if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            null
        } else {
            var sample = 1
            while (shortest / sample / 2 >= pixels) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            open()?.use {
                BitmapFactory.decodeStream(it, null, options)?.let { source ->
                    try {
                        source.toCircularAvatar(pixels)
                    } finally {
                        source.recycle()
                    }
                }
            }
        }
    }

    private fun Bitmap.toCircularAvatar(pixels: Int): Bitmap {
        val source = minOf(width, height)
        val size = minOf(source, pixels)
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

    private fun recordCacheHit(hit: Boolean) {
        if (Perf.isEnabled()) Perf.event("contacts.cache", status = if (hit) "hit" else "miss")
    }

    private fun cachedLookup(key: String, version: Long): Lookup {
        val entry = if (version == revision.value && permission != false) details[key] else null
        return if (version == revision.value) entry ?: Lookup.NotCached else Lookup.NotCached
    }

    private suspend fun lookup(key: String, version: Long): Lookup {
        if (key.isBlank() || version != revision.value || !canReadContacts()) return Lookup.NotCached
        val cached = cachedLookup(key, version)
        if (cached != Lookup.NotCached) return cached
        return lookupLocks[key.hashCode() and (lookupLocks.size - 1)].withLock {
            if (version != revision.value) return Lookup.NotCached
            details[key]?.let { return it }
            val contact = try {
                queryContact(key)?.let { Lookup.Found(it) } ?: Lookup.NotFound
            } catch (_: IOException) {
                return Lookup.NotCached
            } catch (_: SecurityException) {
                return Lookup.NotCached
            } catch (_: IllegalArgumentException) {
                return Lookup.NotCached
            } catch (_: UnsupportedOperationException) {
                return Lookup.NotCached
            } catch (_: android.database.SQLException) {
                return Lookup.NotCached
            } catch (_: OperationCanceledException) {
                return Lookup.NotCached
            }
            synchronized(this) {
                if (version != revision.value || !canReadContacts()) return Lookup.NotCached
                details.put(key, contact)
            }
            contact
        }
    }

    private suspend fun queryContact(number: String): ContactDetails? =
        perfAsync("contacts.query", { if (it == null) 0 else 1 }) { readContact(number) }

    private suspend fun readContact(number: String): ContactDetails? {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val resolver = context.contentResolver
        val caller = currentCoroutineContext()
        return withProviderCancellation { signal ->
            val column = lookupIdColumn
            val results = try {
                resolver.query(uri, contactColumns(column), null, null, null, signal)
            } catch (error: IllegalArgumentException) {
                if (column == PhoneLookup._ID) throw error
                Perf.counter("contacts.lookup_fallback")
                resolver.query(uri, contactColumns(PhoneLookup._ID), null, null, null, signal)
                    ?.also { lookupIdColumn = PhoneLookup._ID }
            }
            if (results == null) throw IOException("Contacts provider unavailable")
            results.use { cursor ->
                var first: ContactDetails? = null
                while (cursor.moveToNext()) {
                    caller.ensureActive()
                    val entry = cursor.contactDetails()
                    if (entry.thumbnailUri != null || entry.photoUri != null) return@use entry
                    if (first == null) first = entry
                }
                first
            }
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
    ) {
        fun avatarKey(fallback: String, pixels: Int) = AvatarKey(lookupUri?.toString() ?: fallback, pixels)
        val identity = SmsContactResult(SmsContact(name.orEmpty(), null, lookupUri), complete = false)
    }

    private sealed interface Lookup {
        data class Found(val details: ContactDetails) : Lookup
        data object NotFound : Lookup
        data object NotCached : Lookup
    }

    private data class AvatarKey(val identity: String, val pixels: Int)

    private companion object {
        val absent = SmsContactResult(null)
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
