package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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

    if (bmp.width > maxWidth || bmp.height > maxHeight) {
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

internal fun computeCoverSampleSize(srcW: Int, srcH: Int, maxW: Int, maxH: Int): Int {
    val safeW = maxW.coerceAtLeast(1)
    val safeH = maxH.coerceAtLeast(1)
    var inSampleSize = 1
    while (srcW / (inSampleSize * 2) >= safeW &&
        srcH / (inSampleSize * 2) >= safeH
    ) {
        inSampleSize *= 2
    }
    return inSampleSize
}

internal fun decodeSampledCover(bytes: ByteArray, maxWidth: Int, maxHeight: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val opts = BitmapFactory.Options().apply {
        inSampleSize = computeCoverSampleSize(bounds.outWidth, bounds.outHeight, maxWidth, maxHeight)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

/**
 * Passive video thumbnail loader backed by ParcelFileDescriptor + MediaMetadataRetriever
 * with explicit ARGB_8888 BitmapParams, near-black intro avoidance for default thumbnails,
 * cooperative interactive session gating to avoid decoder contention with the frame picker,
 * and a hardened MediaExtractor + MediaCodec fallback.
 */
object VideoFrameLoader {
    private val interactiveSessions = MutableStateFlow(0)

    fun enterInteractive() = interactiveSessions.update { it + 1 }

    fun exitInteractive() = interactiveSessions.update { (it - 1).coerceAtLeast(0) }

    private fun isInteractive(): Boolean = interactiveSessions.value > 0

    private val cache = ThumbnailDecodeCache(
        maxSizeKiB = 32 * 1024,
        decodeConcurrency = 2,
        awaitTurn = { interactiveSessions.first { it == 0 } }
    )

    fun clearCache() = cache.clear()

    /**
     * Memory-only lookup safe for Compose composition. Returns null if [lastModified] <= 0
     * to avoid synchronous filesystem stat() calls on the Main thread.
     */
    fun getCached(
        filePath: String,
        timestampMs: Long?,
        maxWidth: Int = 360,
        maxHeight: Int = 360,
        lastModified: Long = 0L
    ): Bitmap? {
        if (lastModified <= 0L) return null
        return cache.get(cacheKey(File(filePath), timestampMs, maxWidth, maxHeight, lastModified))
    }

    suspend fun loadCachedOnly(
        filePath: String,
        timestampMs: Long?,
        maxWidth: Int = 360,
        maxHeight: Int = 360,
        lastModified: Long = 0L
    ): Bitmap? = withContext(Dispatchers.IO) {
        cache.getCachedOnly(cacheKey(File(filePath), timestampMs, maxWidth, maxHeight, lastModified))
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
            while (true) {
                currentCoroutineContext().ensureActive()
                interactiveSessions.first { it == 0 }
                val bmp = decodeVideoFrame(file, timestampMs, maxWidth, maxHeight)
                if (bmp != null) return@getOrDecode bmp
                if (!isInteractive()) return@getOrDecode null
            }
            @Suppress("UNREACHABLE_CODE")
            null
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
                        val cover = decodeSampledCover(bytes, maxWidth, maxHeight)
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
                        if (isInteractive()) break
                        val timeUs = candidates[index] * 1000L
                        val bmp = extractRetrieverFrame(
                            retriever = retriever,
                            timeUs = timeUs,
                            option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            maxWidth = maxWidth,
                            maxHeight = maxHeight,
                            argbParams = argbParams,
                            allowDefaultFrameFallback = index == 0
                        ) ?: continue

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

        if (isInteractive()) {
            firstNonNull?.recycle()
            return null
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
                    preferSoftware = true,
                    shouldAbort = ::isInteractive
                )
                if (rescued != null && !isPureBlackBitmap(rescued)) {
                    darkFallback.recycle()
                    return ensureSoftwareBitmap(rescued, maxWidth, maxHeight, recycleOriginal = true)
                }
                rescued?.recycle()
                if (isInteractive()) {
                    darkFallback.recycle()
                    return null
                }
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
            preferSoftware = false,
            shouldAbort = ::isInteractive
        ) ?: return null
        return ensureSoftwareBitmap(swBitmap, maxWidth, maxHeight, recycleOriginal = true)
    }

    private suspend fun decodeExplicitFrame(
        file: File,
        targetMs: Long,
        maxWidth: Int,
        maxHeight: Int
    ): Bitmap? {
        if (isInteractive()) return null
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
                if (isInteractive()) {
                    mmrBitmap.recycle()
                    return null
                }
                val rescued = SoftwareVideoFrameDecoder.decodeFrame(
                    file = file,
                    candidateTimestampsMs = listOf(targetMs),
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    fastSync = false,
                    rejectNearBlack = false,
                    preferSoftware = true,
                    shouldAbort = ::isInteractive
                )
                if (rescued != null && !isPureBlackBitmap(rescued)) {
                    mmrBitmap.recycle()
                    return ensureSoftwareBitmap(rescued, maxWidth, maxHeight, recycleOriginal = true)
                }
                rescued?.recycle()
                if (isInteractive()) {
                    mmrBitmap.recycle()
                    return null
                }
            }
            return ensureSoftwareBitmap(mmrBitmap, maxWidth, maxHeight, recycleOriginal = true)
        }

        if (isInteractive()) return null
        val swBitmap = SoftwareVideoFrameDecoder.decodeFrame(
            file = file,
            candidateTimestampsMs = listOf(targetMs),
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            fastSync = false,
            rejectNearBlack = false,
            preferSoftware = false,
            shouldAbort = ::isInteractive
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
