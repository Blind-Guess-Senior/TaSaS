package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

internal data class DecodedVideoFrame(
    val bitmap: Bitmap,
    val actualPtsMs: Long,
    val exact: Boolean
)

internal fun MediaFormat.safeInt(key: String): Int =
    if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(0) else 0

internal fun MediaFormat.safeLong(key: String): Long =
    if (containsKey(key)) runCatching { getLong(key) }.getOrDefault(0L) else 0L

/**
 * Direct MediaExtractor + MediaCodec frame decoder with cached MediaCodecList,
 * INFO_OUTPUT_FORMAT_CHANGED tracking, SAR & HDR10/HLG tone mapping, and cooperative cancellation.
 * Interactive scrubbing uses [WarmSoftwareDecoder] for persistent codec reuse.
 */
internal object SoftwareVideoFrameDecoder {
    private const val IMAGE_FORMAT_YCBCR_P010 = 0x36
    private const val PASSIVE_EXACT_BUDGET_MS = 1_400L
    internal const val INTERACTIVE_EXACT_BUDGET_MS = 4_500L
    private const val FIRST_FRAME_TIMEOUT_MS = 4_000L
    private const val TOTAL_DECODE_BUDGET_MS = 6_000L
    internal const val TARGET_PTS_TOLERANCE_US = 16_000L
    private const val EXACT_HIT_TOLERANCE_US = 45_000L
    internal const val INTERACTIVE_MAX_GOP_US = 12_000_000L
    internal const val WARM_FORWARD_WINDOW_US = 2_500_000L

    private val codecPermits = Semaphore(2)
    private val cachedCodecInfos by lazy { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos }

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
        preferSoftware: Boolean,
        maxExactGapUsOverride: Long? = null,
        shouldAbort: () -> Boolean = { false }
    ): Bitmap? {
        return decodeFrameDetailed(
            file = file,
            candidateTimestampsMs = candidateTimestampsMs,
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            fastSync = fastSync,
            rejectNearBlack = rejectNearBlack,
            preferSoftware = preferSoftware,
            maxExactGapUsOverride = maxExactGapUsOverride,
            shouldAbort = shouldAbort
        )?.bitmap
    }

    suspend fun decodeFrameDetailed(
        file: File,
        candidateTimestampsMs: List<Long>,
        maxWidth: Int,
        maxHeight: Int,
        fastSync: Boolean,
        rejectNearBlack: Boolean,
        preferSoftware: Boolean,
        maxExactGapUsOverride: Long? = null,
        shouldAbort: () -> Boolean = { false }
    ): DecodedVideoFrame? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        val ctx = currentCoroutineContext()
        codecPermits.withPermit {
            try {
                ctx.ensureActive()
                if (shouldAbort()) return@withPermit null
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

                        val meta = FormatMetadata.from(trackFormat)
                        extractor.selectTrack(trackIndex)
                        val targetsMs = if (candidateTimestampsMs.isNotEmpty()) {
                            candidateTimestampsMs
                        } else {
                            defaultRepresentativeTimestampsMs(meta.durationUs / 1000L)
                        }

                        val candidates = selectCandidateDecoders(mime, trackFormat, preferSoftware)
                        val deadline = SystemClock.elapsedRealtime() + TOTAL_DECODE_BUDGET_MS
                        for (codecName in candidates) {
                            ctx.ensureActive()
                            if (shouldAbort() || SystemClock.elapsedRealtime() >= deadline) break
                            val decoded = decodeTargetsWithCodec(
                                ctx = ctx,
                                codecName = codecName,
                                extractor = extractor,
                                trackFormat = trackFormat,
                                mime = mime,
                                width = width,
                                height = height,
                                initialMeta = meta,
                                targetsMs = targetsMs,
                                maxWidth = maxWidth,
                                maxHeight = maxHeight,
                                fastSync = fastSync,
                                rejectNearBlack = rejectNearBlack,
                                maxExactGapUsOverride = maxExactGapUsOverride,
                                shouldAbort = shouldAbort
                            )
                            if (decoded != null) return@withPermit decoded
                        }
                        null
                    } finally {
                        extractor.release()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }

    internal data class FormatMetadata(
        val rotation: Int = 0,
        val durationUs: Long = 0L,
        val colorStandard: Int = 0,
        val colorRange: Int = 0,
        val colorTransfer: Int = 0,
        val sarWidth: Int = 1,
        val sarHeight: Int = 1
    ) {
        fun merge(fmt: MediaFormat): FormatMetadata = copy(
            colorStandard = fmt.safeInt(MediaFormat.KEY_COLOR_STANDARD).takeIf { it > 0 } ?: colorStandard,
            colorRange = fmt.safeInt(MediaFormat.KEY_COLOR_RANGE).takeIf { it > 0 } ?: colorRange,
            colorTransfer = fmt.safeInt(MediaFormat.KEY_COLOR_TRANSFER).takeIf { it > 0 } ?: colorTransfer,
            sarWidth = fmt.safeInt("sar-width").takeIf { it > 0 } ?: sarWidth,
            sarHeight = fmt.safeInt("sar-height").takeIf { it > 0 } ?: sarHeight
        )

        companion object {
            fun from(fmt: MediaFormat): FormatMetadata = FormatMetadata(
                rotation = fmt.safeInt(MediaFormat.KEY_ROTATION),
                durationUs = fmt.safeLong(MediaFormat.KEY_DURATION),
                colorStandard = fmt.safeInt(MediaFormat.KEY_COLOR_STANDARD),
                colorRange = fmt.safeInt(MediaFormat.KEY_COLOR_RANGE),
                colorTransfer = fmt.safeInt(MediaFormat.KEY_COLOR_TRANSFER),
                sarWidth = fmt.safeInt("sar-width").takeIf { it > 0 } ?: 1,
                sarHeight = fmt.safeInt("sar-height").takeIf { it > 0 } ?: 1
            )
        }
    }

    internal sealed interface FrameDecodeResult {
        data class Decoded(val frame: DecodedVideoFrame) : FrameDecodeResult
        data object NoFrame : FrameDecodeResult
        data object CodecUnsupported : FrameDecodeResult
    }

    internal fun findVideoTrackIndex(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("video/")) return i
        }
        return null
    }

    internal fun selectCandidateDecoders(
        mime: String,
        trackFormat: MediaFormat,
        preferSoftware: Boolean
    ): List<String> {
        val software = mutableListOf<String>()
        val supportedHw = mutableListOf<String>()
        val otherHw = mutableListOf<String>()

        for (info in cachedCodecInfos) {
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
        return if (preferSoftware) software + supportedHw + otherHw else supportedHw + software + otherHw
    }

    private fun decodeTargetsWithCodec(
        ctx: CoroutineContext,
        codecName: String,
        extractor: MediaExtractor,
        trackFormat: MediaFormat,
        mime: String,
        width: Int,
        height: Int,
        initialMeta: FormatMetadata,
        targetsMs: List<Long>,
        maxWidth: Int,
        maxHeight: Int,
        fastSync: Boolean,
        rejectNearBlack: Boolean,
        maxExactGapUsOverride: Long?,
        shouldAbort: () -> Boolean
    ): DecodedVideoFrame? {
        var codec: MediaCodec? = null
        var meta = initialMeta
        var outputFormat: MediaFormat? = null
        var firstDecoded: DecodedVideoFrame? = null
        return try {
            codec = MediaCodec.createByCodecName(codecName)
            if (!configureDecoder(codec, trackFormat, mime, width, height)) return null
            codec.start()

            for (index in targetsMs.indices) {
                ctx.ensureActive()
                if (shouldAbort()) {
                    firstDecoded?.bitmap?.recycle()
                    firstDecoded = null
                    return null
                }
                if (index > 0 && !runCatching { codec.flush(); true }.getOrDefault(false)) break

                val rawTargetUs = targetsMs[index].coerceAtLeast(0L) * 1000L
                val targetUs = if (meta.durationUs > 50_000L) {
                    rawTargetUs.coerceIn(0L, meta.durationUs - 50_000L)
                } else {
                    rawTargetUs
                }
                val exact = if (fastSync) {
                    false
                } else {
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    shouldDecodeExactFromPrevSync(width, height, extractor.sampleTime, targetUs, false, maxExactGapUsOverride)
                }
                if (!exact) extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

                var outcome = pumpDecoderForFrame(
                    ctx = ctx,
                    codec = codec,
                    extractor = extractor,
                    meta = meta,
                    outputFormatRef = { outputFormat },
                    onOutputFormatChanged = { fmt ->
                        outputFormat = fmt
                        meta = meta.merge(fmt)
                    },
                    targetUs = targetUs,
                    stopAtFirstFrame = !exact,
                    exactBudgetMs = if (maxExactGapUsOverride != null) INTERACTIVE_EXACT_BUDGET_MS else PASSIVE_EXACT_BUDGET_MS,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    shouldAbort = shouldAbort
                )
                if (outcome is FrameDecodeResult.NoFrame && exact && !shouldAbort()) {
                    if (runCatching { codec.flush(); true }.getOrDefault(false)) {
                        extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        outcome = pumpDecoderForFrame(
                            ctx = ctx,
                            codec = codec,
                            extractor = extractor,
                            meta = meta,
                            outputFormatRef = { outputFormat },
                            onOutputFormatChanged = { fmt ->
                                outputFormat = fmt
                                meta = meta.merge(fmt)
                            },
                            targetUs = targetUs,
                            stopAtFirstFrame = true,
                            exactBudgetMs = PASSIVE_EXACT_BUDGET_MS,
                            maxWidth = maxWidth,
                            maxHeight = maxHeight,
                            shouldAbort = shouldAbort
                        )
                    }
                }

                if (shouldAbort()) {
                    if (outcome is FrameDecodeResult.Decoded) outcome.frame.bitmap.recycle()
                    firstDecoded?.bitmap?.recycle()
                    firstDecoded = null
                    return null
                }

                val decoded = when (outcome) {
                    is FrameDecodeResult.Decoded -> outcome.frame
                    FrameDecodeResult.CodecUnsupported -> break
                    FrameDecodeResult.NoFrame -> if (firstDecoded == null && index == 0) break else continue
                }

                if (firstDecoded == null) firstDecoded = decoded
                if (!rejectNearBlack || !isNearBlackBitmap(decoded.bitmap)) {
                    if (firstDecoded.bitmap !== decoded.bitmap) firstDecoded.bitmap.recycle()
                    return decoded
                }
                if (firstDecoded.bitmap !== decoded.bitmap) decoded.bitmap.recycle()
            }
            firstDecoded
        } catch (e: CancellationException) {
            firstDecoded?.bitmap?.recycle()
            throw e
        } catch (_: Throwable) {
            firstDecoded?.bitmap?.recycle()
            null
        } finally {
            if (codec != null) {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
        }
    }

    internal fun configureDecoder(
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
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
        }
        if (runCatching { codec.configure(cleaned, null, null, 0); true }.getOrDefault(false)) return true

        runCatching { codec.reset() }
        val minimal = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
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
        return runCatching { codec.configure(minimal, null, null, 0); true }.getOrDefault(false)
    }

    internal fun pumpDecoderForFrame(
        ctx: CoroutineContext,
        codec: MediaCodec,
        extractor: MediaExtractor,
        meta: FormatMetadata,
        outputFormatRef: () -> MediaFormat?,
        onOutputFormatChanged: (MediaFormat) -> Unit,
        targetUs: Long,
        stopAtFirstFrame: Boolean,
        exactBudgetMs: Long,
        maxWidth: Int,
        maxHeight: Int,
        shouldAbort: () -> Boolean
    ): FrameDecodeResult {
        val bufferInfo = MediaCodec.BufferInfo()
        val startMs = SystemClock.elapsedRealtime()
        val hardDeadlineMs = startMs + maxOf(FIRST_FRAME_TIMEOUT_MS, exactBudgetMs + 1_000L)
        var inputSawEos = false
        var lastEosFrame: DecodedVideoFrame? = null
        var activeMeta = meta

        while (SystemClock.elapsedRealtime() < hardDeadlineMs) {
            ctx.ensureActive()
            if (shouldAbort()) {
                lastEosFrame?.bitmap?.recycle()
                return FrameDecodeResult.NoFrame
            }
            var queuedInput = false
            if (!inputSawEos) {
                val inputIndex = codec.dequeueInputBuffer(0L)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex)
                    if (inputBuffer != null) {
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputSawEos = true
                        } else {
                            val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                            val flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                                MediaCodec.BUFFER_FLAG_KEY_FRAME
                            } else 0
                            codec.queueInputBuffer(inputIndex, 0, sampleSize, ptsUs, flags)
                            extractor.advance()
                        }
                        queuedInput = true
                    }
                }
            }

            val outputTimeoutUs = if (queuedInput) 0L else 5_000L
            val outputIndex = codec.dequeueOutputBuffer(bufferInfo, outputTimeoutUs)
            when {
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val fmt = codec.outputFormat
                    onOutputFormatChanged(fmt)
                    activeMeta = activeMeta.merge(fmt)
                }
                outputIndex >= 0 -> {
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val hasPayload = bufferInfo.size > 0
                    val elapsed = SystemClock.elapsedRealtime() - startMs
                    val reachedTarget = stopAtFirstFrame ||
                        bufferInfo.presentationTimeUs >= targetUs - TARGET_PTS_TOLERANCE_US ||
                        isEos ||
                        (inputSawEos && activeMeta.durationUs > 0L && bufferInfo.presentationTimeUs >= activeMeta.durationUs - 120_000L) ||
                        elapsed >= exactBudgetMs

                    if (hasPayload && reachedTarget) {
                        val bmp = codec.getOutputImage(outputIndex)?.use { img ->
                            imageToScaledBitmap(img, outputFormatRef(), activeMeta, maxWidth, maxHeight)
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (bmp == null) {
                            lastEosFrame?.bitmap?.recycle()
                            return FrameDecodeResult.CodecUnsupported
                        }
                        val hitExact = !stopAtFirstFrame && abs(bufferInfo.presentationTimeUs - targetUs) <= EXACT_HIT_TOLERANCE_US
                        lastEosFrame?.bitmap?.recycle()
                        return FrameDecodeResult.Decoded(
                            DecodedVideoFrame(bmp, (bufferInfo.presentationTimeUs / 1000L).coerceAtLeast(0L), hitExact)
                        )
                    } else if (hasPayload) {
                        if (inputSawEos) {
                            val bmp = codec.getOutputImage(outputIndex)?.use { img ->
                                imageToScaledBitmap(img, outputFormatRef(), activeMeta, maxWidth, maxHeight)
                            }
                            if (bmp != null) {
                                lastEosFrame?.bitmap?.recycle()
                                lastEosFrame = DecodedVideoFrame(bmp, (bufferInfo.presentationTimeUs / 1000L).coerceAtLeast(0L), false)
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                    } else {
                        codec.releaseOutputBuffer(outputIndex, false)
                    }

                    if (isEos) {
                        return lastEosFrame?.let { FrameDecodeResult.Decoded(it) } ?: FrameDecodeResult.NoFrame
                    }
                }
            }
        }
        return lastEosFrame?.let { FrameDecodeResult.Decoded(it) } ?: FrameDecodeResult.NoFrame
    }

    private fun imageToScaledBitmap(
        image: Image,
        outputFormat: MediaFormat?,
        meta: FormatMetadata,
        maxWidth: Int,
        maxHeight: Int
    ): Bitmap? {
        val isP010 = when (image.format) {
            ImageFormat.YUV_420_888 -> false
            IMAGE_FORMAT_YCBCR_P010 -> true
            else -> return null
        }
        val planes = image.planes
        if (planes.size < 3) return null

        val rawLeft: Int
        val rawTop: Int
        val rawWidth: Int
        val rawHeight: Int
        if (outputFormat != null &&
            outputFormat.containsKey("crop-left") &&
            outputFormat.containsKey("crop-top") &&
            outputFormat.containsKey("crop-right") &&
            outputFormat.containsKey("crop-bottom")
        ) {
            rawLeft = outputFormat.safeInt("crop-left")
            rawTop = outputFormat.safeInt("crop-top")
            rawWidth = outputFormat.safeInt("crop-right") - rawLeft + 1
            rawHeight = outputFormat.safeInt("crop-bottom") - rawTop + 1
        } else {
            val crop = image.cropRect
            rawLeft = crop.left
            rawTop = crop.top
            rawWidth = crop.width()
            rawHeight = crop.height()
        }

        val cropLeft = rawLeft.coerceIn(0, (image.width - 1).coerceAtLeast(0))
        val cropTop = rawTop.coerceIn(0, (image.height - 1).coerceAtLeast(0))
        val cropWidth = rawWidth.coerceIn(1, (image.width - cropLeft).coerceAtLeast(1))
        val cropHeight = rawHeight.coerceIn(1, (image.height - cropTop).coerceAtLeast(1))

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
            rotationDegrees = meta.rotation,
            colorStandard = meta.colorStandard,
            colorRange = meta.colorRange,
            colorTransfer = meta.colorTransfer,
            sarWidth = meta.sarWidth,
            sarHeight = meta.sarHeight
        )
    }
}
