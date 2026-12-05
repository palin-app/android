package org.persiansms.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal class ConversationWallpapers private constructor(private val context: Context) {
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val edits = Mutex()
    private val drafts by lazy { File(context.cacheDir, "conversation-wallpapers") }
    private val saved by lazy { File(context.noBackupFilesDir, "conversation-wallpapers") }
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    suspend fun import(uri: Uri): String = withContext(worker) {
        require(uri.scheme == "content")
        val source = File.createTempFile("source-", ".tmp", drafts.ensureDirectory())
        val key = UUID.randomUUID().toString().replace("-", "")
        val target = drafts.wallpaper(key)
        try {
            checkNotNull(context.contentResolver.openInputStream(uri)).buffered().use { input ->
                source.outputStream().buffered().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= 32L * 1024 * 1024)
                        output.write(buffer, 0, read)
                    }
                }
            }
            val bitmap = if (Build.VERSION.SDK_INT >= 28) decodeModern(source) else decodeLegacy(source)
            try {
                currentCoroutineContext().ensureActive()
                target.outputStream().buffered().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 84, it)) }
            } finally {
                bitmap.recycle()
            }
            key
        } catch (error: Exception) {
            target.delete()
            throw error
        } finally {
            source.delete()
        }
    }

    suspend fun image(key: String, blur: Int, preview: Boolean): Bitmap? = withContext(worker) {
        val file = saved.wallpaper(key).takeIf(File::isFile)
            ?: drafts.wallpaper(key).takeIf { preview && it.isFile } ?: return@withContext null
        val original = cache[key] ?: BitmapFactory.decodeFile(file.path)?.also { cache.put(key, it) }
            ?: return@withContext null
        if (blur == 0) return@withContext original
        val variant = "$key:$blur"
        cache[variant] ?: blurWallpaper(original, blur).also { cache.put(variant, it) }
    }

    suspend fun discardDraft(key: String?) = withContext(worker) {
        if (key != null && drafts.wallpaper(key).delete() && !saved.wallpaper(key).exists()) evict(key)
    }

    suspend fun save(threadId: Long, style: ConversationStyle?, settings: SettingsRepository) =
        saveStyle(style, settings, previous = { settings.loadThreadPreferences(threadId).visual?.photo }) {
            settings.updateThreadPreferences(threadId) { it.copy(visual = style) }
        }

    suspend fun saveGlobal(style: ConversationStyle, settings: SettingsRepository): AppSettings =
        saveStyle(style, settings, previous = { settings.load().conversationStyle.photo }) {
            settings.setConversationStyle(style)
        }

    private suspend fun <T> saveStyle(
        style: ConversationStyle?,
        settings: SettingsRepository,
        previous: suspend () -> String?,
        commit: suspend () -> T,
    ): T = withContext(worker) {
        edits.withLock {
            val oldKey = previous()
            val newKey = style?.photo
            if (newKey != null && !saved.wallpaper(newKey).isFile) {
                val draft = drafts.wallpaper(newKey)
                check(draft.isFile)
                val pending = File.createTempFile("wallpaper-", ".tmp", saved.ensureDirectory())
                try {
                    draft.copyTo(pending, overwrite = true)
                    check(pending.renameTo(saved.wallpaper(newKey)))
                } finally {
                    pending.delete()
                }
            }
            val result = commit()
            newKey?.let { drafts.wallpaper(it).delete() }
            if (oldKey != null && oldKey != newKey) removeUnused(setOf(oldKey), settings)
            result
        }
    }

    suspend fun forgetThreads(ids: Set<Long>, settings: SettingsRepository) = withContext(worker) {
        edits.withLock {
            val unused = settings.savedWallpapers(ids)
            settings.forgetThreads(ids)
            removeUnused(unused, settings)
        }
    }

    suspend fun prune(settings: SettingsRepository) = withContext(worker) {
        edits.withLock {
            if (!saved.isDirectory && !drafts.isDirectory) return@withLock
            val referenced = settings.savedWallpapers()
            saved.listFiles().orEmpty().forEach { file ->
                val key = file.nameWithoutExtension
                if (file.extension == "jpg" && wallpaperKey.matches(key) && key !in referenced) deleteSaved(key)
                if (file.extension == "tmp" && file.name.startsWith("wallpaper-")) file.delete()
            }
            val expired = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
            drafts.listFiles().orEmpty().filter { it.lastModified() < expired }.forEach { it.delete() }
        }
    }

    private suspend fun removeUnused(keys: Set<String>, settings: SettingsRepository) {
        if (keys.isEmpty()) return
        val referenced = try {
            settings.savedWallpapers()
        } catch (_: IOException) {
            return
        }
        (keys - referenced).forEach(::deleteSaved)
    }

    private fun deleteSaved(key: String) {
        saved.wallpaper(key).delete()
        evict(key)
    }

    private fun evict(key: String) {
        cache.remove(key)
        for (blur in 1..6) cache.remove("$key:$blur")
    }

    private fun File.wallpaper(key: String): File {
        require(wallpaperKey.matches(key))
        return File(this, "$key.jpg")
    }

    private fun File.ensureDirectory(): File = apply { check(isDirectory || mkdirs()) }

    @RequiresApi(28)
    private fun decodeModern(source: File): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
        val (width, height) = targetSize(info.size.width, info.size.height, 1440)
        decoder.setTargetSize(width, height)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
    }

    private fun decodeLegacy(source: File): Bitmap {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, options)
        val (width, height) = targetSize(options.outWidth, options.outHeight, 1440)
        options.inJustDecodeBounds = false
        var sample = 1
        while (options.outWidth / (sample * 2) >= width && options.outHeight / (sample * 2) >= height) sample *= 2
        options.inSampleSize = sample
        val original = checkNotNull(BitmapFactory.decodeFile(source.path, options))
        val scaled = Bitmap.createScaledBitmap(original, width, height, true)
        if (scaled !== original) original.recycle()
        val orientation = runCatching { ExifInterface(source.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        val matrix = Matrix().apply {
            when (orientation) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
        }
        if (matrix.isIdentity) return scaled
        return Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true).also {
            if (it !== scaled) scaled.recycle()
        }
    }

    companion object {
        @Volatile private var instance: ConversationWallpapers? = null

        fun get(context: Context): ConversationWallpapers = instance ?: synchronized(this) {
            instance ?: ConversationWallpapers(context.applicationContext).also { instance = it }
        }
    }
}

private fun targetSize(width: Int, height: Int, limit: Int): Pair<Int, Int> {
    require(width > 0 && height > 0 && width.toLong() * height <= 150_000_000L)
    val ratio = (limit.toFloat() / maxOf(width, height)).coerceAtMost(1f)
    return (width * ratio).roundToInt().coerceAtLeast(1) to (height * ratio).roundToInt().coerceAtLeast(1)
}

private fun blurWallpaper(source: Bitmap, level: Int): Bitmap {
    val (width, height) = targetSize(source.width, source.height, if (level <= 2) 400 else 288)
    val scaled = Bitmap.createScaledBitmap(source, width, height, true)
    val pixels = IntArray(width * height)
    val pass = IntArray(pixels.size)
    scaled.getPixels(pixels, 0, width, 0, 0, width, height)
    if (scaled !== source) scaled.recycle()
    val radius = 2 + level * 3
    for (row in 0 until height) blurLine(pixels, pass, row * width, 1, width, radius)
    for (column in 0 until width) blurLine(pass, pixels, column, width, height, radius)
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

private fun blurLine(source: IntArray, target: IntArray, offset: Int, stride: Int, length: Int, radius: Int) {
    fun pixel(index: Int) = source[offset + index.coerceIn(0, length - 1) * stride]
    var red = 0
    var green = 0
    var blue = 0
    for (index in -radius..radius) {
        val color = pixel(index)
        red += color ushr 16 and 255
        green += color ushr 8 and 255
        blue += color and 255
    }
    val diameter = radius * 2 + 1
    for (index in 0 until length) {
        target[offset + index * stride] = 0xff000000.toInt() or
            ((red / diameter) shl 16) or ((green / diameter) shl 8) or (blue / diameter)
        val leaving = pixel(index - radius)
        val entering = pixel(index + radius + 1)
        red += (entering ushr 16 and 255) - (leaving ushr 16 and 255)
        green += (entering ushr 8 and 255) - (leaving ushr 8 and 255)
        blue += (entering and 255) - (leaving and 255)
    }
}
