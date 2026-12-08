package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reliable video frame & duration loader backed by ParcelFileDescriptor + MediaMetadataRetriever.
 *
 * Uses a multi-tier fallback (OPTION_CLOSEST -> OPTION_CLOSEST_SYNC -> default frame) and
 * ensures returned bitmaps are software-backed ARGB_8888 so Compose Image never renders black.
 */
object VideoFrameLoader {
    private val cache = object : LruCache<String, Bitmap>(32 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun getCached(filePath: String, timestampMs: Long?, maxWidth: Int = 360): Bitmap? {
        return cache.get(cacheKey(filePath, timestampMs, maxWidth))
    }

    suspend fun getDurationMs(filePath: String): Long = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists() || !file.isFile) return@withContext 0L
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(pfd.fileDescriptor)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                } finally {
                    retriever.release()
                }
            }
        }.getOrDefault(0L)
    }

    suspend fun loadFrame(
        filePath: String,
        timestampMs: Long?,
        maxWidth: Int = 360,
        maxHeight: Int = 360,
        useCache: Boolean = true
    ): Bitmap? = withContext(Dispatchers.IO) {
        val key = cacheKey(filePath, timestampMs, maxWidth)
        if (useCache) {
            cache.get(key)?.let { return@withContext it }
        }

        val file = File(filePath)
        if (!file.exists() || !file.isFile) return@withContext null

        val rawBitmap = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(pfd.fileDescriptor)
                    val targetMs = if (timestampMs != null) {
                        timestampMs.coerceAtLeast(0L)
                    } else {
                        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                        when {
                            duration >= 2_000L -> 1_000L
                            duration > 0L -> duration / 4L
                            else -> 0L
                        }
                    }
                    val timeUs = targetMs * 1000L

                    // Tier 1: exact scaled frame
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        maxWidth,
                        maxHeight
                    )
                        // Tier 2: exact unscaled frame
                        ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        // Tier 3: nearest sync scaled frame
                        ?: retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            maxWidth,
                            maxHeight
                        )
                        // Tier 4: nearest sync unscaled frame
                        ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        // Tier 5: default representative frame
                        ?: retriever.getFrameAtTime(-1L)
                } finally {
                    retriever.release()
                }
            }
        }.getOrNull() ?: return@withContext null

        val safeBitmap = ensureSoftwareBitmap(rawBitmap, maxWidth, maxHeight)
        if (useCache) {
            cache.put(key, safeBitmap)
        }
        safeBitmap
    }

    private fun ensureSoftwareBitmap(src: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
        var bmp = if (src.config == Bitmap.Config.HARDWARE) {
            src.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            src
        }

        if (bmp.width > maxWidth * 2 || bmp.height > maxHeight * 2) {
            val scale = minOf(
                maxWidth.toFloat() / bmp.width.coerceAtLeast(1),
                maxHeight.toFloat() / bmp.height.coerceAtLeast(1)
            ).coerceAtMost(1f)
            val w = (bmp.width * scale).toInt().coerceAtLeast(1)
            val h = (bmp.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
            if (scaled !== bmp && bmp !== src) {
                bmp.recycle()
            }
            bmp = scaled
        }
        return bmp
    }

    private fun cacheKey(filePath: String, timestampMs: Long?, maxWidth: Int): String {
        return "$filePath@${timestampMs ?: -1L}@$maxWidth"
    }
}
