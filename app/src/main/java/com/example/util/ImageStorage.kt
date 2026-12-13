package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

object ImageStorage {
    private const val MIN_CACHE_KB = 4 * 1024 // 4 MB
    private const val MAX_CACHE_KB = 16 * 1024 // 16 MB
    private const val MAX_CACHE_ENTRY_KB = 1536 // 1.5 MB max per cached bitmap so one large image never evicts everything

    private val cacheSizeKb: Int = run {
        val maxMemKb = (Runtime.getRuntime().maxMemory() / 1024L).coerceAtLeast(MIN_CACHE_KB.toLong())
        (maxMemKb / 8L).toInt().coerceIn(MIN_CACHE_KB, MAX_CACHE_KB)
    }

    private val memoryCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return if (value.isRecycled) 1 else (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    private val missingPaths = HashSet<String>(64)

    private fun isKnownMissing(path: String): Boolean = synchronized(missingPaths) {
        path in missingPaths
    }

    private fun markMissing(path: String) = synchronized(missingPaths) {
        if (missingPaths.size >= 256) missingPaths.clear()
        missingPaths.add(path)
    }

    private fun clearMissing(path: String) = synchronized(missingPaths) {
        missingPaths.remove(path)
    }

    private fun putInCacheSafely(path: String, bitmap: Bitmap) {
        if (path.isBlank() || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
        val sizeKb = (bitmap.allocationByteCount / 1024).coerceAtLeast(1)
        if (sizeKb <= MAX_CACHE_ENTRY_KB && sizeKb <= memoryCache.maxSize() / 2) {
            memoryCache.put(path, bitmap)
        }
    }

    fun getCachedBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        return memoryCache.get(path)?.takeIf { !it.isRecycled }
    }

    suspend fun loadBitmapAsync(path: String?): Bitmap? = withContext(Dispatchers.IO) {
        loadBitmap(path)
    }

    suspend fun copyUriToInternalStorageAsync(
        context: Context,
        uri: Uri,
        folderName: String
    ): String? = withContext(Dispatchers.IO) {
        copyUriToInternalStorage(context, uri, folderName)
    }

    fun copyUriToInternalStorage(context: Context, uri: Uri, folderName: String): String? {
        return try {
            val dir = File(context.filesDir, folderName)
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, "${UUID.randomUUID()}.jpg")

            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
            val sampleSize = calculateInSampleSize(options, 512, 512)
            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return null

            val bitmap = scaleDownIfNeeded(decoded, 512)
            if (bitmap !== decoded && !decoded.isRecycled) {
                decoded.recycle()
            }

            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            putInCacheSafely(outFile.absolutePath, bitmap)
            clearMissing(outFile.absolutePath)
            outFile.absolutePath
        } catch (_: OutOfMemoryError) {
            memoryCache.evictAll()
            null
        } catch (_: Exception) {
            null
        }
    }

    fun encodeFileToSmallBase64(
        path: String?,
        maxDim: Int = 240,
        maxRawBytes: Int = 90_000
    ): String? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val sampleSize = calculateInSampleSize(bounds, maxDim, maxDim)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeFile(path, decodeOpts) ?: return null
            val bmp = scaleDownIfNeeded(decoded, maxDim)
            if (bmp !== decoded && !decoded.isRecycled) {
                decoded.recycle()
            }
            try {
                val baos = ByteArrayOutputStream()
                var quality = 78
                bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                while (baos.size() > maxRawBytes && quality > 30) {
                    baos.reset()
                    quality -= 15
                    bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                }
                if (baos.size() > maxRawBytes) return null
                Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        } catch (_: OutOfMemoryError) {
            memoryCache.evictAll()
            null
        } catch (_: Exception) {
            null
        }
    }

    fun saveBase64ToInternalStorage(
        context: Context,
        base64: String?,
        folderName: String,
        stableFileName: String
    ): String? {
        if (base64.isNullOrBlank()) return null
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            if (bytes.isEmpty() || bytes.size > 2 * 1024 * 1024) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds, 512, 512)
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
            val bmp = scaleDownIfNeeded(decoded, 512)
            if (bmp !== decoded && !decoded.isRecycled) {
                decoded.recycle()
            }
            val dir = File(context.filesDir, folderName)
            if (!dir.exists()) dir.mkdirs()
            val cleanName = stableFileName.replace(Regex("[^A-Za-z0-9_\\-]"), "_")
            val outFile = File(dir, "$cleanName.jpg")
            FileOutputStream(outFile).use { fos ->
                fos.write(bytes)
            }
            putInCacheSafely(outFile.absolutePath, bmp)
            clearMissing(outFile.absolutePath)
            outFile.absolutePath
        } catch (_: OutOfMemoryError) {
            memoryCache.evictAll()
            null
        } catch (_: Exception) {
            null
        }
    }

    fun loadBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        memoryCache.get(path)?.takeIf { !it.isRecycled }?.let { return it }
        if (isKnownMissing(path)) return null
        val file = File(path)
        if (!file.exists()) {
            markMissing(path)
            return null
        }
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(options, 240, 240)
            }
            val decoded = BitmapFactory.decodeFile(path, decodeOptions) ?: return null
            val scaled = scaleDownIfNeeded(decoded, 360)
            if (scaled !== decoded && !decoded.isRecycled) {
                decoded.recycle()
            }
            putInCacheSafely(path, scaled)
            scaled
        } catch (_: OutOfMemoryError) {
            memoryCache.evictAll()
            null
        } catch (_: Exception) {
            null
        }
    }

    fun deleteFileIfExists(path: String?) {
        if (path.isNullOrBlank()) return
        memoryCache.remove(path)
        markMissing(path)
        runCatching { File(path).delete() }
    }

    fun clearCache() {
        memoryCache.evictAll()
        synchronized(missingPaths) { missingPaths.clear() }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        if (w <= 0 || h <= 0) return bitmap
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        val (height, width) = options.outHeight to options.outWidth
        if (height <= 0 || width <= 0) return 1
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}
