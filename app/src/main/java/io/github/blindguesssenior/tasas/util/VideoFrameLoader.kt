package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File

internal fun argbBitmapParams(): MediaMetadataRetriever.BitmapParams =
    MediaMetadataRetriever.BitmapParams().apply {
        preferredConfig = Bitmap.Config.ARGB_8888
    }

internal fun extractRetrieverFrame(
    retriever: MediaMetadataRetriever,
    timeUs: Long,
    option: Int,
    maxWidth: Int,
    maxHeight: Int,
    argbParams: MediaMetadataRetriever.BitmapParams,
    allowDefaultFrameFallback: Boolean
): Bitmap? {
    runCatching {
        retriever.getScaledFrameAtTime(timeUs, option, maxWidth, maxHeight, argbParams)
    }.getOrNull()?.let { return it }
    runCatching {
        retriever.getFrameAtTime(timeUs, option, argbParams)
    }.getOrNull()?.let { return it }
    runCatching {
        retriever.getFrameAtTime(timeUs, option)
    }.getOrNull()?.let { return it }
    return if (allowDefaultFrameFallback) {
        runCatching { retriever.getFrameAtTime(-1L) }.getOrNull()
    } else {
        null
    }
}

internal fun ensureSoftwareBitmap(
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

/**
 * Passive video thumbnail loader backed by ParcelFileDescriptor + MediaMetadataRetriever
 * with explicit ARGB_8888 BitmapParams, near-black intro avoidance for default thumbnails,
 * interactive session gating to avoid decoder contention with the frame picker, and a direct
 * MediaExtractor + MediaCodec fallback when MediaCodecList XML limits or hardware glitches
 * reject a stream (e.g., 4K HEVC on mid-range SoCs).
 */
object VideoFrameLoader {
    private val interactiveSessions = MutableStateFlow(0)

    fun enterInteractive() = interactiveSessions.update { it + 1 }

    fun exitInteractive() = interactiveSessions.update { (it - 1).coerceAtLeast(0) }

    private val cache = ThumbnailDecodeCache(
        maxSizeKiB = 32 * 1024,
        decodeConcurrency = 2,
        awaitTurn = { interactiveSessions.first { it == 0 } }
    )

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

    suspend fun loadCachedOnly(
        filePath: String,
        timestampMs: Long?,
        maxWidth: Int = 360,
        maxHeight: Int = 360,
        lastModified: Long = 0L
    ): Bitmap? {
        return cache.getCachedOnly(cacheKey(File(filePath), timestampMs, maxWidth, maxHeight, lastModified))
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

    suspend fun loadFrame(
        filePath: String,
        timestampMs: Long?,
        maxWidth: Int = 360,
        maxHeight: Int = 360,
        lastModified: Long = 0L
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(filePath)
        val key = cacheKey(file, timestampMs, maxWidth, maxHeight, lastModified)
        cache.getOrDecode(key, useCache = true) {
            decodeVideoFrame(file, timestampMs, maxWidth, maxHeight)
        }
    }

    private suspend fun decodeVideoFrame(
        file: File,
        timestampMs: Long?,
        maxWidth: Int,
        maxHeight: Int
    ): Bitmap? {
        if (!file.isFile) return null
        return if (timestampMs == null) {
            decodeDefaultThumbnail(file, maxWidth, maxHeight)
        } else {
            decodeExplicitFrame(file, timestampMs.coerceAtLeast(0L), maxWidth, maxHeight)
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
                    runCatching { retriever.embeddedPicture }.getOrNull()?.let { bytes ->
                        val cover = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (cover != null && !isNearBlackBitmap(cover)) {
                            return@use cover
                        }
                        cover?.recycle()
                    }

                    val durationMs = runCatching {
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull()
                    }.getOrNull() ?: 0L
                    candidates = defaultRepresentativeTimestampsMs(durationMs)
                    val argbParams = argbBitmapParams()

                    for (index in candidates.indices) {
                        val timeUs = candidates[index] * 1000L
                        val bmp = extractRetrieverFrame(
                            retriever = retriever,
                            timeUs = timeUs,
                            option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            maxWidth = maxWidth,
                            maxHeight = maxHeight,
                            argbParams = argbParams,
                            allowDefaultFrameFallback = index == 0
                        )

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
                    rejectNearBlack = true,
                    preferSoftware = true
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
            rejectNearBlack = true,
            preferSoftware = false
        ) ?: return null
        return ensureSoftwareBitmap(swBitmap, maxWidth, maxHeight, recycleOriginal = true)
    }

    private suspend fun decodeExplicitFrame(
        file: File,
        targetMs: Long,
        maxWidth: Int,
        maxHeight: Int
    ): Bitmap? {
        val timeUs = targetMs * 1000L
        val mmrBitmap = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(pfd.fileDescriptor)
                    val argbParams = argbBitmapParams()
                    runCatching {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            maxWidth,
                            maxHeight,
                            argbParams
                        )
                    }.getOrNull() ?: extractRetrieverFrame(
                        retriever = retriever,
                        timeUs = timeUs,
                        option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        maxWidth = maxWidth,
                        maxHeight = maxHeight,
                        argbParams = argbParams,
                        allowDefaultFrameFallback = false
                    )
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
                    fastSync = false,
                    rejectNearBlack = false,
                    preferSoftware = true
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
            fastSync = false,
            rejectNearBlack = false,
            preferSoftware = false
        ) ?: return null
        return ensureSoftwareBitmap(swBitmap, maxWidth, maxHeight, recycleOriginal = true)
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
