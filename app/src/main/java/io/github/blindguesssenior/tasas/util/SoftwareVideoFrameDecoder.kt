package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

internal data class LumaStats(val mean: Int, val max: Int)

internal class YuvPlaneBuffer(
    val buffer: ByteBuffer,
    val rowStride: Int,
    val pixelStride: Int
)

internal fun sampleBitmapLuma(bitmap: Bitmap, gridSteps: Int = 16): LumaStats? {
    if (bitmap.width <= 0 || bitmap.height <= 0) return null
    val needsCopy = bitmap.config == Bitmap.Config.HARDWARE
    val readable = if (needsCopy) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else {
        bitmap
    }
    return try {
        val w = readable.width
        val h = readable.height
        val stepX = (w / gridSteps.coerceAtLeast(1)).coerceAtLeast(1)
        val stepY = (h / gridSteps.coerceAtLeast(1)).coerceAtLeast(1)
        var sum = 0L
        var max = 0
        var count = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val c = readable.getPixel(x, y)
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val luma = (r * 299 + g * 587 + b * 114) / 1000
                sum += luma
                if (luma > max) max = luma
                count++
                x += stepX
            }
            y += stepY
        }
        LumaStats(mean = (sum / count.coerceAtLeast(1)).toInt(), max = max)
    } finally {
        if (needsCopy && readable !== bitmap) {
            readable.recycle()
        }
    }
}

internal fun isPureBlackBitmap(bitmap: Bitmap): Boolean {
    val stats = sampleBitmapLuma(bitmap) ?: return false
    return stats.max <= 2
}

internal fun isNearBlackBitmap(bitmap: Bitmap): Boolean {
    val stats = sampleBitmapLuma(bitmap) ?: return false
    return stats.mean < 8 && stats.max < 32
}

internal fun defaultRepresentativeTimestampsMs(durationMs: Long): List<Long> {
    if (durationMs <= 0L) return listOf(1_000L, 0L)
    if (durationMs < 2_000L) {
        return listOf(durationMs / 3L, durationMs / 2L, 0L).distinct()
    }
    return listOf(
        (durationMs * 15L) / 100L,
        durationMs / 2L,
        (durationMs * 35L) / 100L,
        1_000L
    ).map { it.coerceIn(0L, durationMs) }.distinct()
}

internal fun shouldDecodeExactFromPrevSync(
    width: Int,
    height: Int,
    prevSyncUs: Long,
    targetUs: Long,
    fastSync: Boolean
): Boolean {
    if (fastSync || prevSyncUs < 0L || targetUs < prevSyncUs) return false
    val maxGapUs = if (width.toLong() * height.toLong() <= 1920L * 1088L) {
        2_000_000L
    } else {
        450_000L
    }
    return (targetUs - prevSyncUs) <= maxGapUs
}

internal fun convertYuvPlanesToBitmap(
    yPlane: YuvPlaneBuffer,
    uPlane: YuvPlaneBuffer,
    vPlane: YuvPlaneBuffer,
    isP010: Boolean,
    cropLeft: Int,
    cropTop: Int,
    cropWidth: Int,
    cropHeight: Int,
    maxWidth: Int,
    maxHeight: Int,
    rotationDegrees: Int = 0,
    colorStandard: Int = 0,
    colorRange: Int = 0
): Bitmap {
    val safeCropW = cropWidth.coerceAtLeast(1)
    val safeCropH = cropHeight.coerceAtLeast(1)
    val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
    val swapBounds = normalizedRotation == 90 || normalizedRotation == 270
    val boundW = (if (swapBounds) maxHeight else maxWidth).coerceAtLeast(1)
    val boundH = (if (swapBounds) maxWidth else maxHeight).coerceAtLeast(1)

    val scale = minOf(1f, boundW.toFloat() / safeCropW, boundH.toFloat() / safeCropH)
    val dstW = (safeCropW * scale).toInt().coerceAtLeast(1)
    val dstH = (safeCropH * scale).toInt().coerceAtLeast(1)

    val pixels = IntArray(dstW * dstH)
    val yBuf = yPlane.buffer
    val uBuf = uPlane.buffer
    val vBuf = vPlane.buffer
    val yLimit = yBuf.limit()
    val uLimit = uBuf.limit()
    val vLimit = vBuf.limit()
    val yRowStride = yPlane.rowStride
    val yPixelStride = yPlane.pixelStride
    val uRowStride = uPlane.rowStride
    val uPixelStride = uPlane.pixelStride
    val vRowStride = vPlane.rowStride
    val vPixelStride = vPlane.pixelStride
    val byteOffset = if (isP010) 1 else 0

    val fullRange = colorRange == MediaFormat.COLOR_RANGE_FULL
    val useBt709 = colorStandard == MediaFormat.COLOR_STANDARD_BT709 ||
        (colorStandard <= 0 && (safeCropW >= 1280 || safeCropH >= 720))

    var outIdx = 0
    for (dy in 0 until dstH) {
        val sy = cropTop + (dy * safeCropH) / dstH
        val cy = sy shr 1
        val yRowBase = sy * yRowStride + byteOffset
        val uRowBase = cy * uRowStride + byteOffset
        val vRowBase = cy * vRowStride + byteOffset

        for (dx in 0 until dstW) {
            val sx = cropLeft + (dx * safeCropW) / dstW
            val cx = sx shr 1

            val yPos = yRowBase + sx * yPixelStride
            val uPos = uRowBase + cx * uPixelStride
            val vPos = vRowBase + cx * vPixelStride

            val yVal = if (yPos in 0 until yLimit) yBuf.get(yPos).toInt() and 0xFF else 0
            val uVal = (if (uPos in 0 until uLimit) uBuf.get(uPos).toInt() and 0xFF else 128) - 128
            val vVal = (if (vPos in 0 until vLimit) vBuf.get(vPos).toInt() and 0xFF else 128) - 128

            val r: Int
            val g: Int
            val b: Int
            if (fullRange) {
                val c = yVal shl 8
                if (useBt709) {
                    r = (c + 403 * vVal + 128) shr 8
                    g = (c - 48 * uVal - 120 * vVal + 128) shr 8
                    b = (c + 475 * uVal + 128) shr 8
                } else {
                    r = (c + 359 * vVal + 128) shr 8
                    g = (c - 88 * uVal - 183 * vVal + 128) shr 8
                    b = (c + 454 * uVal + 128) shr 8
                }
            } else {
                val c = (yVal - 16).coerceAtLeast(0) * 298
                if (useBt709) {
                    r = (c + 459 * vVal + 128) shr 8
                    g = (c - 55 * uVal - 136 * vVal + 128) shr 8
                    b = (c + 541 * uVal + 128) shr 8
                } else {
                    r = (c + 409 * vVal + 128) shr 8
                    g = (c - 100 * uVal - 208 * vVal + 128) shr 8
                    b = (c + 516 * uVal + 128) shr 8
                }
            }

            pixels[outIdx++] = (0xFF shl 24) or
                (r.coerceIn(0, 255) shl 16) or
                (g.coerceIn(0, 255) shl 8) or
                b.coerceIn(0, 255)
        }
    }

    val unrotated = Bitmap.createBitmap(pixels, dstW, dstH, Bitmap.Config.ARGB_8888)
    if (normalizedRotation == 0) return unrotated

    val matrix = Matrix().apply { postRotate(normalizedRotation.toFloat()) }
    return runCatching {
        val rotated = Bitmap.createBitmap(unrotated, 0, 0, unrotated.width, unrotated.height, matrix, true)
        if (rotated !== unrotated) unrotated.recycle()
        rotated
    }.getOrDefault(unrotated)
}

/**
 * Direct MediaExtractor + MediaCodec frame decoder used as a fallback when
 * MediaMetadataRetriever/MediaPlayer fail due to vendor hardware limits or
 * MediaCodecList XML capability filters (e.g., 4K HEVC/VP9/AV1 on mid-range SoCs).
 */
internal object SoftwareVideoFrameDecoder {
    private const val IMAGE_FORMAT_YCBCR_P010 = 0x36
    private const val EXACT_DECODE_BUDGET_MS = 1_400L
    private const val FIRST_FRAME_TIMEOUT_MS = 4_000L
    private const val TOTAL_DECODE_BUDGET_MS = 6_000L
    private val codecPermits = Semaphore(2)

    fun extractDurationMs(file: File): Long {
        if (!file.isFile) return 0L
        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(pfd.fileDescriptor)
                    var videoDurationUs = 0L
                    var maxDurationUs = 0L
                    for (i in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(i)
                        val dur = format.safeLong(MediaFormat.KEY_DURATION)
                        if (dur > maxDurationUs) maxDurationUs = dur
                        val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/") && dur > 0L) {
                            videoDurationUs = dur
                            break
                        }
                    }
                    ((if (videoDurationUs > 0L) videoDurationUs else maxDurationUs) / 1000L)
                        .coerceAtLeast(0L)
                } finally {
                    extractor.release()
                }
            }
        }.getOrDefault(0L)
    }

    suspend fun decodeFrame(
        file: File,
        candidateTimestampsMs: List<Long>,
        maxWidth: Int,
        maxHeight: Int,
        fastSync: Boolean,
        rejectNearBlack: Boolean,
        preferSoftware: Boolean
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        codecPermits.withPermit {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    val extractor = MediaExtractor()
                    try {
                        extractor.setDataSource(pfd.fileDescriptor)
                        val trackIndex = findVideoTrackIndex(extractor) ?: return@withPermit null
                        val trackFormat = extractor.getTrackFormat(trackIndex)
                        val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return@withPermit null
                        val width = trackFormat.safeInt(MediaFormat.KEY_WIDTH)
                        val height = trackFormat.safeInt(MediaFormat.KEY_HEIGHT)
                        if (width <= 0 || height <= 0) return@withPermit null

                        val rotation = trackFormat.safeInt(MediaFormat.KEY_ROTATION)
                        val durationUs = trackFormat.safeLong(MediaFormat.KEY_DURATION)
                        val colorStandard = trackFormat.safeInt(MediaFormat.KEY_COLOR_STANDARD)
                        val colorRange = trackFormat.safeInt(MediaFormat.KEY_COLOR_RANGE)

                        extractor.selectTrack(trackIndex)
                        val targetsMs = if (candidateTimestampsMs.isNotEmpty()) {
                            candidateTimestampsMs
                        } else {
                            defaultRepresentativeTimestampsMs(durationUs / 1000L)
                        }

                        val candidates = selectCandidateDecoders(mime, trackFormat, preferSoftware)
                        val deadline = SystemClock.elapsedRealtime() + TOTAL_DECODE_BUDGET_MS
                        for (codecName in candidates) {
                            if (SystemClock.elapsedRealtime() >= deadline) break
                            val decoded = decodeWithCodec(
                                codecName = codecName,
                                extractor = extractor,
                                trackFormat = trackFormat,
                                mime = mime,
                                width = width,
                                height = height,
                                rotation = rotation,
                                durationUs = durationUs,
                                colorStandard = colorStandard,
                                colorRange = colorRange,
                                targetsMs = targetsMs,
                                maxWidth = maxWidth,
                                maxHeight = maxHeight,
                                fastSync = fastSync,
                                rejectNearBlack = rejectNearBlack
                            )
                            if (decoded != null) return@withPermit decoded
                        }
                        null
                    } finally {
                        extractor.release()
                    }
                }
            }.getOrNull()
        }
    }

    private fun findVideoTrackIndex(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("video/")) return i
        }
        return null
    }

    private fun selectCandidateDecoders(
        mime: String,
        trackFormat: MediaFormat,
        preferSoftware: Boolean
    ): List<String> {
        val infos = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
        val software = mutableListOf<String>()
        val supportedHw = mutableListOf<String>()
        val otherHw = mutableListOf<String>()

        for (info in infos) {
            if (info.isEncoder || info.isAlias) continue
            val name = info.name
            if (name.contains("secure", ignoreCase = true)) continue
            if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) continue

            if (info.isSoftwareOnly) {
                software.add(name)
            } else {
                val supported = runCatching {
                    info.getCapabilitiesForType(mime).isFormatSupported(trackFormat)
                }.getOrDefault(false)
                if (supported) supportedHw.add(name) else otherHw.add(name)
            }
        }

        software.sortWith(compareBy<String>(
            { !(mime.equals("video/av01", ignoreCase = true) && it.contains("dav1d", ignoreCase = true)) },
            { !it.startsWith("c2.android.", ignoreCase = true) },
            { it }
        ))
        return if (preferSoftware) {
            software + supportedHw + otherHw
        } else {
            supportedHw + software + otherHw
        }
    }

    private sealed interface FrameDecodeResult {
        data class Decoded(val bitmap: Bitmap) : FrameDecodeResult
        data object NoFrame : FrameDecodeResult
        data object CodecUnsupported : FrameDecodeResult
    }

    private fun decodeWithCodec(
        codecName: String,
        extractor: MediaExtractor,
        trackFormat: MediaFormat,
        mime: String,
        width: Int,
        height: Int,
        rotation: Int,
        durationUs: Long,
        colorStandard: Int,
        colorRange: Int,
        targetsMs: List<Long>,
        maxWidth: Int,
        maxHeight: Int,
        fastSync: Boolean,
        rejectNearBlack: Boolean
    ): Bitmap? {
        var codec: MediaCodec? = null
        return try {
            codec = MediaCodec.createByCodecName(codecName)
            if (!configureDecoder(codec, trackFormat, mime, width, height)) {
                return null
            }
            codec.start()

            var firstDecoded: Bitmap? = null
            for (index in targetsMs.indices) {
                if (index > 0) {
                    codec.flush()
                }
                val rawTargetUs = targetsMs[index].coerceAtLeast(0L) * 1000L
                val effectiveTargetUs = if (durationUs > 50_000L) {
                    rawTargetUs.coerceIn(0L, durationUs - 50_000L)
                } else {
                    rawTargetUs
                }

                val bmp = when (
                    val outcome = decodeSingleTarget(
                        codec = codec,
                        extractor = extractor,
                        width = width,
                        height = height,
                        rotation = rotation,
                        durationUs = durationUs,
                        colorStandard = colorStandard,
                        colorRange = colorRange,
                        targetUs = effectiveTargetUs,
                        maxWidth = maxWidth,
                        maxHeight = maxHeight,
                        fastSync = fastSync
                    )
                ) {
                    is FrameDecodeResult.Decoded -> outcome.bitmap
                    FrameDecodeResult.CodecUnsupported -> break
                    FrameDecodeResult.NoFrame -> {
                        if (firstDecoded == null && index == 0) break else continue
                    }
                }

                if (firstDecoded == null) {
                    firstDecoded = bmp
                }
                if (!rejectNearBlack || !isNearBlackBitmap(bmp)) {
                    if (firstDecoded !== bmp) firstDecoded.recycle()
                    return bmp
                }
                if (firstDecoded !== bmp) bmp.recycle()
            }
            firstDecoded
        } catch (_: Throwable) {
            null
        } finally {
            if (codec != null) {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
        }
    }

    private fun configureDecoder(
        codec: MediaCodec,
        trackFormat: MediaFormat,
        mime: String,
        width: Int,
        height: Int
    ): Boolean {
        val cleaned = MediaFormat(trackFormat).apply {
            removeKey(MediaFormat.KEY_FRAME_RATE)
            removeKey(MediaFormat.KEY_BIT_RATE)
            removeKey("max-bitrate")
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
        }
        val firstOk = runCatching {
            codec.configure(cleaned, null, null, 0)
            true
        }.getOrDefault(false)
        if (firstOk) return true

        runCatching { codec.reset() }
        val minimal = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            for (csdKey in arrayOf("csd-0", "csd-1", "csd-2")) {
                if (trackFormat.containsKey(csdKey)) {
                    trackFormat.getByteBuffer(csdKey)?.let { buf ->
                        val dup = buf.duplicate()
                        dup.rewind()
                        setByteBuffer(csdKey, dup)
                    }
                }
            }
            val maxInput = trackFormat.safeInt(MediaFormat.KEY_MAX_INPUT_SIZE)
            if (maxInput > 0) setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxInput)
        }
        return runCatching {
            codec.configure(minimal, null, null, 0)
            true
        }.getOrDefault(false)
    }

    private fun decodeSingleTarget(
        codec: MediaCodec,
        extractor: MediaExtractor,
        width: Int,
        height: Int,
        rotation: Int,
        durationUs: Long,
        colorStandard: Int,
        colorRange: Int,
        targetUs: Long,
        maxWidth: Int,
        maxHeight: Int,
        fastSync: Boolean
    ): FrameDecodeResult {
        val exact = if (fastSync) {
            false
        } else {
            extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val prevSyncUs = extractor.sampleTime
            shouldDecodeExactFromPrevSync(width, height, prevSyncUs, targetUs, fastSync = false)
        }
        if (!exact) {
            extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        }

        val outcome = pumpDecoderForFrame(
            codec = codec,
            extractor = extractor,
            rotation = rotation,
            durationUs = durationUs,
            colorStandard = colorStandard,
            colorRange = colorRange,
            targetUs = targetUs,
            stopAtFirstFrame = !exact,
            maxWidth = maxWidth,
            maxHeight = maxHeight
        )
        if (outcome !is FrameDecodeResult.NoFrame || !exact) return outcome

        // If exact seek hit EOF without emitting a frame, fall back to nearest sync keyframe.
        codec.flush()
        extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        return pumpDecoderForFrame(
            codec = codec,
            extractor = extractor,
            rotation = rotation,
            durationUs = durationUs,
            colorStandard = colorStandard,
            colorRange = colorRange,
            targetUs = targetUs,
            stopAtFirstFrame = true,
            maxWidth = maxWidth,
            maxHeight = maxHeight
        )
    }

    private fun pumpDecoderForFrame(
        codec: MediaCodec,
        extractor: MediaExtractor,
        rotation: Int,
        durationUs: Long,
        colorStandard: Int,
        colorRange: Int,
        targetUs: Long,
        stopAtFirstFrame: Boolean,
        maxWidth: Int,
        maxHeight: Int
    ): FrameDecodeResult {
        val bufferInfo = MediaCodec.BufferInfo()
        val startMs = SystemClock.elapsedRealtime()
        val hardDeadlineMs = startMs + FIRST_FRAME_TIMEOUT_MS
        var inputSawEos = false

        while (SystemClock.elapsedRealtime() < hardDeadlineMs) {
            var queuedInput = false
            if (!inputSawEos) {
                val inputIndex = codec.dequeueInputBuffer(0L)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex)
                    if (inputBuffer != null) {
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputSawEos = true
                        } else {
                            val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                            val flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                                MediaCodec.BUFFER_FLAG_KEY_FRAME
                            } else {
                                0
                            }
                            codec.queueInputBuffer(inputIndex, 0, sampleSize, ptsUs, flags)
                            extractor.advance()
                        }
                        queuedInput = true
                    }
                }
            }

            // Avoid sleeping 10ms per priming frame while input buffers are still available.
            val outputTimeoutUs = if (queuedInput) 0L else 5_000L
            val outputIndex = codec.dequeueOutputBuffer(bufferInfo, outputTimeoutUs)
            if (outputIndex >= 0) {
                val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                val hasPayload = bufferInfo.size > 0
                val elapsed = SystemClock.elapsedRealtime() - startMs
                val reachedTarget = stopAtFirstFrame ||
                    bufferInfo.presentationTimeUs >= targetUs - 8_000L ||
                    isEos ||
                    (inputSawEos && durationUs > 0L && bufferInfo.presentationTimeUs >= durationUs - 120_000L) ||
                    elapsed >= EXACT_DECODE_BUDGET_MS

                var result: Bitmap? = null
                var unsupportedOutput = false
                if (hasPayload && reachedTarget) {
                    result = codec.getOutputImage(outputIndex)?.use { image ->
                        imageToScaledBitmap(
                            image = image,
                            maxWidth = maxWidth,
                            maxHeight = maxHeight,
                            rotationDegrees = rotation,
                            colorStandard = colorStandard,
                            colorRange = colorRange
                        )
                    }
                    if (result == null) unsupportedOutput = true
                }
                codec.releaseOutputBuffer(outputIndex, false)
                if (result != null) return FrameDecodeResult.Decoded(result)
                if (unsupportedOutput) return FrameDecodeResult.CodecUnsupported
                if (isEos) return FrameDecodeResult.NoFrame
            }
        }
        return FrameDecodeResult.NoFrame
    }

    private fun imageToScaledBitmap(
        image: Image,
        maxWidth: Int,
        maxHeight: Int,
        rotationDegrees: Int,
        colorStandard: Int,
        colorRange: Int
    ): Bitmap? {
        val isP010 = when (image.format) {
            ImageFormat.YUV_420_888 -> false
            IMAGE_FORMAT_YCBCR_P010 -> true
            else -> return null
        }
        val planes = image.planes
        if (planes.size < 3) return null

        val crop = image.cropRect
        val cropLeft = crop.left.coerceIn(0, (image.width - 1).coerceAtLeast(0))
        val cropTop = crop.top.coerceIn(0, (image.height - 1).coerceAtLeast(0))
        val cropWidth = crop.width().coerceIn(1, (image.width - cropLeft).coerceAtLeast(1))
        val cropHeight = crop.height().coerceIn(1, (image.height - cropTop).coerceAtLeast(1))

        return convertYuvPlanesToBitmap(
            yPlane = YuvPlaneBuffer(planes[0].buffer, planes[0].rowStride, planes[0].pixelStride),
            uPlane = YuvPlaneBuffer(planes[1].buffer, planes[1].rowStride, planes[1].pixelStride),
            vPlane = YuvPlaneBuffer(planes[2].buffer, planes[2].rowStride, planes[2].pixelStride),
            isP010 = isP010,
            cropLeft = cropLeft,
            cropTop = cropTop,
            cropWidth = cropWidth,
            cropHeight = cropHeight,
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            rotationDegrees = rotationDegrees,
            colorStandard = colorStandard,
            colorRange = colorRange
        )
    }

    private fun MediaFormat.safeInt(key: String): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(0) else 0

    private fun MediaFormat.safeLong(key: String): Long =
        if (containsKey(key)) runCatching { getLong(key) }.getOrDefault(0L) else 0L
}
