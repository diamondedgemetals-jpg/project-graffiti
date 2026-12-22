package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream

/**
 * Memory + local disk store for AI-generated custom character sticker bitmaps.
 * Memory LRU is always checked first so headless/unit tests without disk persistence
 * can still render [com.example.model.CanvasItemType.CUSTOM_CHARACTER] items cleanly.
 */
object CharacterBitmapStore {
    private const val MAX_MEMORY_BYTES = 16 * 1024 * 1024
    private const val SUBDIR_NAME = "custom_characters"

    private val memoryCache = object : LruCache<String, Bitmap>(MAX_MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.allocationByteCount.coerceAtLeast(1)
        }
    }

    private fun sanitizeId(id: String): String {
        return id.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "character" }
    }

    fun put(context: Context?, id: String, bitmap: Bitmap) {
        val safeId = sanitizeId(id)
        synchronized(memoryCache) {
            memoryCache.put(safeId, bitmap)
        }
        if (context != null) {
            try {
                val dir = File(context.filesDir, SUBDIR_NAME).apply { mkdirs() }
                val outFile = File(dir, "$safeId.png")
                FileOutputStream(outFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            } catch (_: Exception) {
                // Keep in-memory bitmap available even if disk write fails
            }
        }
    }

    fun get(context: Context?, id: String): Bitmap? {
        val safeId = sanitizeId(id)
        synchronized(memoryCache) {
            val cached = memoryCache.get(safeId)
            if (cached != null && !cached.isRecycled) {
                return cached
            }
        }
        if (context != null) {
            try {
                val file = File(File(context.filesDir, SUBDIR_NAME), "$safeId.png")
                if (file.exists()) {
                    val opts = BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val decoded = BitmapFactory.decodeFile(file.absolutePath, opts)
                    if (decoded != null && !decoded.isRecycled) {
                        synchronized(memoryCache) {
                            memoryCache.put(safeId, decoded)
                        }
                        return decoded
                    }
                }
            } catch (_: Exception) {
                // Ignore corrupt/missing disk entries
            }
        }
        return null
    }

    fun clearMemory() {
        synchronized(memoryCache) {
            memoryCache.evictAll()
        }
    }
}
