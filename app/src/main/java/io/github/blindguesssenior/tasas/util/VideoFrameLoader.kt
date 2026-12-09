package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Video frame & duration loader backed by ParcelFileDescriptor + MediaMetadataRetriever
 * with explicit ARGB_8888 BitmapParams, near-black intro avoidance for default thumbnails,
 * and a direct MediaExtractor + MediaCodec software fallback when MediaCodecList XML limits
 * or hardware decoder glitches reject a stream (e.g., 4K HEVC on mid-range SoCs).
 */
object VideoFrameLoader {
    private val cache = ThumbnailDecodeCache(maxSizeKiB = 32 * 1024)

    fun clearCache() = cache.clear()

    fun getCached(
        filePath: String,
        timestampMs: Long?,
        maxWidth: Int = 360,
        maxHeight: Int = 360,
        lastModified: Long = 0L
    ): Bitmap? {
        return cache.get(cacheKey(File(filePath), timestampMs, maxWidth, maxHeight, lastModified))
    }

    fun putCached(
        filePath: String,
        timestampMs: Long?,
        source: Bitmap,
        maxWidth: Int = 360,
        maxHeight: Int = 360,
        lastModified: Long = 0L
    ) {
        val safe = ensureSoftwareBitmap(source, maxWidth, maxHeight, recycleOriginal = false)
        cache.put(cacheKey(File(filePath), timestampMs, maxWidth, maxHeight, lastModified), safe)
    }

    suspend fun getDurationMs(filePath: String): Long = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists() || !file.isFile) return@withContext 0L
        val retrieverDuration = runCatching {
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
        if (retrieverDuration > 0L) {
            retrieverDuration
        } else {
            SoftwareVideoFrameDecoder.extractDurationMs(file)
        }
    }

    suspend fun loadFrame(
        filePath: String,
        timestampMs: Long?,
        maxWidth: Int = 360,
        maxHeight: Int = 360,
        lastModified: Long = 0L,
        useCache: Boolean = true,
        fastSync: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!useCache) {
            return@withContext decodeVideoFrame(file, timestampMs, maxWidth, maxHeight, fastSync)
        }
        val key = cacheKey(file, timestampMs, maxWidth, maxHeight, lastModified)
        cache.getOrDecode(key, useCache = true) {
            decodeVideoFrame(file, timestampMs, maxWidth, maxHeight, fastSync)
        }
    }

    private suspend fun decodeVideoFrame(
        file: File,
        timestampMs: Long?,
        maxWidth: Int,
        maxHeight: Int,
        fastSync: Boolean
    ): Bitmap? {
        if (!file.isFile) return null
        return if (timestampMs == null) {
            decodeDefaultThumbnail(file, maxWidth, maxHeight)
        } else {
            decodeExplicitFrame(file, timestampMs.coerceAtLeast(0L), maxWidth, maxHeight, fastSync)
        }
    }

    private suspend fun decodeDefaultThumbnail(
        file: File,
        maxWidth: Int,
        maxHeight: Int
    ): Bitmap? {
        var candidates: List<Long> = emptyList()
        var firstNonNull: Bitmap? = null

        val mmrResult: Bitmap? = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(pfd.fileDescriptor)
                    retriever.embeddedPicture?.let { bytes ->
                        val cover = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (cover != null && !isNearBlackBitmap(cover)) {
                            return@use cover
                        }
                        cover?.recycle()
                    }

                    val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                    candidates = defaultRepresentativeTimestampsMs(durationMs)
                    val argbParams = MediaMetadataRetriever.BitmapParams().apply {
                        preferredConfig = Bitmap.Config.ARGB_8888
                    }

                    for (index in candidates.indices) {
                        val timeUs = candidates[index] * 1000L
                        val bmp = retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            maxWidth,
                            maxHeight,
                            argbParams
                        ) ?: retriever.getFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            argbParams
                        ) ?: if (index == 0) retriever.getFrameAtTime(-1L) else null

                        if (bmp == null) break
                        if (firstNonNull == null) {
                            firstNonNull = bmp
                        }
                        if (!isNearBlackBitmap(bmp)) {
                            if (firstNonNull !== bmp) firstNonNull?.recycle()
                            firstNonNull = null
                            return@use bmp
                        }
                        if (firstNonNull !== bmp) bmp.recycle()
                    }
                    null
                } finally {
                    retriever.release()
                }
            }
        }.getOrNull()

        if (mmrResult != null) {
            firstNonNull?.recycle()
            return ensureSoftwareBitmap(mmrResult, maxWidth, maxHeight, recycleOriginal = true)
        }

        val darkFallback = firstNonNull
        if (darkFallback != null) {
            if (isPureBlackBitmap(darkFallback)) {
                val rescued = SoftwareVideoFrameDecoder.decodeFrame(
                    file = file,
                    candidateTimestampsMs = candidates,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    fastSync = true,
                    rejectNearBlack = true
                )
                if (rescued != null && !isPureBlackBitmap(rescued)) {
                    darkFallback.recycle()
                    return ensureSoftwareBitmap(rescued, maxWidth, maxHeight, recycleOriginal = true)
                }
                rescued?.recycle()
            }
            return ensureSoftwareBitmap(darkFallback, maxWidth, maxHeight, recycleOriginal = true)
        }

        val swBitmap = SoftwareVideoFrameDecoder.decodeFrame(
            file = file,
            candidateTimestampsMs = candidates,
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            fastSync = true,
            rejectNearBlack = true
        ) ?: return null
        return ensureSoftwareBitmap(swBitmap, maxWidth, maxHeight, recycleOriginal = true)
    }

    private suspend fun decodeExplicitFrame(
        file: File,
        targetMs: Long,
        maxWidth: Int,
        maxHeight: Int,
        fastSync: Boolean
    ): Bitmap? {
        val timeUs = targetMs * 1000L
        val mmrBitmap = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(pfd.fileDescriptor)
                    val argbParams = MediaMetadataRetriever.BitmapParams().apply {
                        preferredConfig = Bitmap.Config.ARGB_8888
                    }
                    if (fastSync) {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            maxWidth,
                            maxHeight,
                            argbParams
                        ) ?: retriever.getFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            argbParams
                        )
                    } else {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            maxWidth,
                            maxHeight,
                            argbParams
                        ) ?: retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            maxWidth,
                            maxHeight,
                            argbParams
                        ) ?: retriever.getFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                        )
                    }
                } finally {
                    retriever.release()
                }
            }
        }.getOrNull()

        if (mmrBitmap != null) {
            if (isPureBlackBitmap(mmrBitmap)) {
                val rescued = SoftwareVideoFrameDecoder.decodeFrame(
                    file = file,
                    candidateTimestampsMs = listOf(targetMs),
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    fastSync = fastSync,
                    rejectNearBlack = false
                )
                if (rescued != null && !isPureBlackBitmap(rescued)) {
                    mmrBitmap.recycle()
                    return ensureSoftwareBitmap(rescued, maxWidth, maxHeight, recycleOriginal = true)
                }
                rescued?.recycle()
            }
            return ensureSoftwareBitmap(mmrBitmap, maxWidth, maxHeight, recycleOriginal = true)
        }

        val swBitmap = SoftwareVideoFrameDecoder.decodeFrame(
            file = file,
            candidateTimestampsMs = listOf(targetMs),
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            fastSync = fastSync,
            rejectNearBlack = false
        ) ?: return null
        return ensureSoftwareBitmap(swBitmap, maxWidth, maxHeight, recycleOriginal = true)
    }

    private fun ensureSoftwareBitmap(
        src: Bitmap,
        maxWidth: Int,
        maxHeight: Int,
        recycleOriginal: Boolean
    ): Bitmap {
        var bmp = if (src.config == Bitmap.Config.HARDWARE) {
            val copied = src.copy(Bitmap.Config.ARGB_8888, false)
            if (recycleOriginal) src.recycle()
            copied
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
            if (scaled !== bmp && (bmp !== src || recycleOriginal)) {
                bmp.recycle()
            }
            bmp = scaled
        }
        return bmp
    }

    private fun cacheKey(
        file: File,
        timestampMs: Long?,
        maxWidth: Int,
        maxHeight: Int,
        lastModified: Long
    ): String {
        return "${file.path}@${thumbnailLastModified(file, lastModified)}@${timestampMs ?: -1L}@${maxWidth}x$maxHeight"
    }
}
