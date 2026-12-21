package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Stateful fallback scrubbing session used when ExoPlayer cannot open, seek, or decode a video
 * stream. Reuses a single [MediaMetadataRetriever] and a warm [SoftwareVideoFrameDecoder.WarmSoftwareDecoder]
 * across requests, only demoting permanently to software when MMR fails persistently or returns
 * pure black where software rescues a real lit frame.
 */
internal class VideoFrameSession(private val file: File) {
    data class FrameResult(val bitmap: Bitmap, val exact: Boolean)

    private val mutex = Mutex()
    private var retriever: MediaMetadataRetriever? = null
    private var retrieverOpened = false
    private var consecutiveMmrFailures = 0
    private var preferSoftware = false
    private var warmDecoder: WarmSoftwareDecoder? = null
    private var closed = false

    suspend fun durationMs(): Long = mutex.withLock {
        if (closed) return@withLock 0L
        withContext(Dispatchers.IO) {
            val fromRetriever = runCatching {
                openRetriever()?.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()
            }.getOrNull() ?: 0L
            if (fromRetriever > 0L) fromRetriever else SoftwareVideoFrameDecoder.extractDurationMs(file)
        }
    }

    suspend fun frameAt(
        timestampMs: Long,
        exact: Boolean,
        maxWidth: Int,
        maxHeight: Int
    ): FrameResult? = mutex.withLock {
        if (closed || !file.isFile) return@withLock null
        try {
            withContext(Dispatchers.IO) {
                val ms = timestampMs.coerceAtLeast(0L)
                val timeUs = ms * 1000L

                if (!preferSoftware) {
                    val mmr = openRetriever()
                    if (mmr != null) {
                        val argbParams = argbBitmapParams()
                        var gotExact = false
                        val mmrBitmap = if (exact) {
                            val closest = runCatching {
                                mmr.getScaledFrameAtTime(
                                    timeUs,
                                    MediaMetadataRetriever.OPTION_CLOSEST,
                                    maxWidth,
                                    maxHeight,
                                    argbParams
                                )
                            }.getOrNull()
                            if (closest != null) {
                                gotExact = true
                                closest
                            } else {
                                extractRetrieverFrame(
                                    retriever = mmr,
                                    timeUs = timeUs,
                                    option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                    maxWidth = maxWidth,
                                    maxHeight = maxHeight,
                                    argbParams = argbParams,
                                    allowDefaultFrameFallback = false
                                )
                            }
                        } else {
                            extractRetrieverFrame(
                                retriever = mmr,
                                timeUs = timeUs,
                                option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                maxWidth = maxWidth,
                                maxHeight = maxHeight,
                                argbParams = argbParams,
                                allowDefaultFrameFallback = false
                            )
                        }

                        if (mmrBitmap != null) {
                            consecutiveMmrFailures = 0
                            if (exact && isPureBlackBitmap(mmrBitmap)) {
                                val rescued = getOrCreateWarmDecoder().decodeAt(ms, exact = true, maxWidth = maxWidth, maxHeight = maxHeight)
                                if (rescued != null && !isPureBlackBitmap(rescued.bitmap)) {
                                    preferSoftware = true
                                    mmrBitmap.recycle()
                                    return@withContext FrameResult(
                                        bitmap = ensureSoftwareBitmap(rescued.bitmap, maxWidth, maxHeight, recycleOriginal = true),
                                        exact = rescued.exact
                                    )
                                }
                                rescued?.bitmap?.recycle()
                            }
                            return@withContext FrameResult(
                                bitmap = ensureSoftwareBitmap(mmrBitmap, maxWidth, maxHeight, recycleOriginal = true),
                                exact = gotExact
                            )
                        }
                        consecutiveMmrFailures++
                        if (consecutiveMmrFailures >= 2) {
                            preferSoftware = true
                        }
                    } else {
                        preferSoftware = true
                    }
                }

                val decoded = getOrCreateWarmDecoder().decodeAt(
                    timestampMs = ms,
                    exact = exact,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight
                ) ?: return@withContext null
                FrameResult(
                    bitmap = ensureSoftwareBitmap(decoded.bitmap, maxWidth, maxHeight, recycleOriginal = true),
                    exact = decoded.exact
                )
            }
        } catch (e: CancellationException) {
            throw e
        }
    }

    suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            closed = true
            runCatching { warmDecoder?.close() }
            warmDecoder = null
            runCatching { retriever?.release() }
            retriever = null
        }
    }

    private fun getOrCreateWarmDecoder(): WarmSoftwareDecoder =
        warmDecoder ?: WarmSoftwareDecoder(file).also { warmDecoder = it }

    private fun openRetriever(): MediaMetadataRetriever? {
        if (retrieverOpened) return retriever
        retrieverOpened = true
        if (!file.isFile) return null
        retriever = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                MediaMetadataRetriever().also { r ->
                    try {
                        r.setDataSource(pfd.fileDescriptor)
                    } catch (e: Exception) {
                        r.release()
                        throw e
                    }
                }
            }
        }.getOrNull()
        return retriever
    }
}
