package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Stateful fallback scrubbing session used when [android.media.MediaPlayer] cannot open or
 * render a video stream. Reuses a single [MediaMetadataRetriever] across seeks and sticks to
 * [SoftwareVideoFrameDecoder] once the retriever fails or yields pure-black frames.
 */
internal class VideoFrameSession(private val file: File) {
    private val mutex = Mutex()
    private var retriever: MediaMetadataRetriever? = null
    private var retrieverOpened = false
    private var preferSoftware = false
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
    ): Bitmap? = mutex.withLock {
        if (closed || !file.isFile) return@withLock null
        withContext(Dispatchers.IO) {
            val ms = timestampMs.coerceAtLeast(0L)
            val timeUs = ms * 1000L

            if (!preferSoftware) {
                val mmr = openRetriever()
                if (mmr != null) {
                    val argbParams = argbBitmapParams()
                    val mmrBitmap = if (exact) {
                        runCatching {
                            mmr.getScaledFrameAtTime(
                                timeUs,
                                MediaMetadataRetriever.OPTION_CLOSEST,
                                maxWidth,
                                maxHeight,
                                argbParams
                            )
                        }.getOrNull() ?: extractRetrieverFrame(
                            retriever = mmr,
                            timeUs = timeUs,
                            option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            maxWidth = maxWidth,
                            maxHeight = maxHeight,
                            argbParams = argbParams,
                            allowDefaultFrameFallback = false
                        )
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
                        if (exact && isPureBlackBitmap(mmrBitmap)) {
                            val rescued = SoftwareVideoFrameDecoder.decodeFrame(
                                file = file,
                                candidateTimestampsMs = listOf(ms),
                                maxWidth = maxWidth,
                                maxHeight = maxHeight,
                                fastSync = false,
                                rejectNearBlack = false,
                                preferSoftware = true
                            )
                            if (rescued != null && !isPureBlackBitmap(rescued)) {
                                preferSoftware = true
                                mmrBitmap.recycle()
                                return@withContext ensureSoftwareBitmap(
                                    rescued,
                                    maxWidth,
                                    maxHeight,
                                    recycleOriginal = true
                                )
                            }
                            rescued?.recycle()
                        }
                        return@withContext ensureSoftwareBitmap(
                            mmrBitmap,
                            maxWidth,
                            maxHeight,
                            recycleOriginal = true
                        )
                    }
                }
                preferSoftware = true
            }

            val swBitmap = SoftwareVideoFrameDecoder.decodeFrame(
                file = file,
                candidateTimestampsMs = listOf(ms),
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                fastSync = !exact,
                rejectNearBlack = false,
                preferSoftware = true
            ) ?: return@withContext null
            ensureSoftwareBitmap(swBitmap, maxWidth, maxHeight, recycleOriginal = true)
        }
    }

    suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            closed = true
            runCatching { retriever?.release() }
            retriever = null
        }
    }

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
