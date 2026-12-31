package io.github.blindguesssenior.tasas.util

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/**
 * Persistent MediaExtractor + MediaCodec session reused across interactive fallback seeks
 * and forward steps. Blacklists decoders that fail at runtime or emit unsupported formats
 * so subsequent attempts automatically advance to remaining candidates.
 */
internal class WarmSoftwareDecoder(private val file: File) {
    private var pfd: ParcelFileDescriptor? = null
    private var extractor: MediaExtractor? = null
    private var codec: MediaCodec? = null
    private var activeCodecName: String? = null
    private var trackFormat: MediaFormat? = null
    private var outputFormat: MediaFormat? = null
    private var meta = SoftwareVideoFrameDecoder.FormatMetadata()
    private var codedWidth = 0
    private var codedHeight = 0
    private var lastDecodedUs = Long.MIN_VALUE
    private val failedCodecs = HashSet<String>()
    private var openFailed = false
    private var closed = false

    suspend fun decodeAt(
        timestampMs: Long,
        exact: Boolean,
        maxWidth: Int,
        maxHeight: Int
    ): DecodedVideoFrame? {
        if (closed || !file.isFile) return null
        val ctx = currentCoroutineContext()
        return try {
            ctx.ensureActive()
            if (!ensureOpened()) return null
            val ext = extractor ?: return null
            val rawTargetUs = timestampMs.coerceAtLeast(0L) * 1000L
            val targetUs = if (meta.durationUs > 50_000L) {
                rawTargetUs.coerceIn(0L, meta.durationUs - 50_000L)
            } else {
                rawTargetUs
            }

            while (!closed) {
                ctx.ensureActive()
                val mc = codec ?: if (reopenNextCodec()) codec ?: return null else return null
                val outcome = tryDecodeWithCurrentCodec(ctx, ext, mc, targetUs, exact, maxWidth, maxHeight)
                when (outcome) {
                    is AttemptOutcome.Success -> return outcome.frame
                    AttemptOutcome.TryNextCodec -> {
                        activeCodecName?.let { failedCodecs.add(it) }
                        if (!reopenNextCodec()) return null
                    }
                    AttemptOutcome.Failed -> return null
                }
            }
            null
        } catch (e: CancellationException) {
            lastDecodedUs = Long.MIN_VALUE
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    fun close() {
        closed = true
        releaseCodec()
        runCatching { extractor?.release() }
        extractor = null
        runCatching { pfd?.close() }
        pfd = null
    }

    private sealed interface AttemptOutcome {
        data class Success(val frame: DecodedVideoFrame) : AttemptOutcome
        data object TryNextCodec : AttemptOutcome
        data object Failed : AttemptOutcome
    }

    private fun tryDecodeWithCurrentCodec(
        ctx: kotlin.coroutines.CoroutineContext,
        ext: MediaExtractor,
        mc: MediaCodec,
        targetUs: Long,
        exact: Boolean,
        maxWidth: Int,
        maxHeight: Int
    ): AttemptOutcome {
        // Only continue warm forward when target is strictly beyond the last decoded frame + tolerance.
        val currentSampleUs = ext.sampleTime
        val canWarmForward = exact &&
            lastDecodedUs >= 0L &&
            currentSampleUs >= 0L &&
            targetUs > lastDecodedUs + SoftwareVideoFrameDecoder.TARGET_PTS_TOLERANCE_US &&
            (targetUs - lastDecodedUs) <= SoftwareVideoFrameDecoder.WARM_FORWARD_WINDOW_US &&
            currentSampleUs <= targetUs + 500_000L

        if (canWarmForward) {
            val forward = runCatching {
                SoftwareVideoFrameDecoder.pumpDecoderForFrame(
                    ctx = ctx,
                    codec = mc,
                    extractor = ext,
                    meta = meta,
                    outputFormatRef = { outputFormat },
                    onOutputFormatChanged = { fmt ->
                        outputFormat = fmt
                        meta = meta.merge(fmt)
                    },
                    targetUs = targetUs,
                    stopAtFirstFrame = false,
                    exactBudgetMs = SoftwareVideoFrameDecoder.INTERACTIVE_EXACT_BUDGET_MS,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    shouldAbort = { closed }
                )
            }.onFailure { if (it is CancellationException) throw it }
            when (val res = forward.getOrNull()) {
                is SoftwareVideoFrameDecoder.FrameDecodeResult.Decoded -> {
                    lastDecodedUs = res.frame.actualPtsMs * 1000L
                    return AttemptOutcome.Success(res.frame)
                }
                SoftwareVideoFrameDecoder.FrameDecodeResult.CodecUnsupported -> return AttemptOutcome.TryNextCodec
                else -> if (forward.isFailure) return AttemptOutcome.TryNextCodec
            }
        }

        val useExact = if (exact) {
            ext.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            shouldDecodeExactFromPrevSync(
                width = codedWidth,
                height = codedHeight,
                prevSyncUs = ext.sampleTime,
                targetUs = targetUs,
                fastSync = false,
                maxGapUsOverride = SoftwareVideoFrameDecoder.INTERACTIVE_MAX_GOP_US
            )
        } else {
            false
        }
        if (!useExact) {
            ext.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        }

        val activeCodec = flushOrReopen(mc) ?: return AttemptOutcome.Failed
        val primary = runCatching {
            SoftwareVideoFrameDecoder.pumpDecoderForFrame(
                ctx = ctx,
                codec = activeCodec,
                extractor = ext,
                meta = meta,
                outputFormatRef = { outputFormat },
                onOutputFormatChanged = { fmt ->
                    outputFormat = fmt
                    meta = meta.merge(fmt)
                },
                targetUs = targetUs,
                stopAtFirstFrame = !useExact,
                exactBudgetMs = SoftwareVideoFrameDecoder.INTERACTIVE_EXACT_BUDGET_MS,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                shouldAbort = { closed }
            )
        }.onFailure { if (it is CancellationException) throw it }

        if (primary.isFailure) return AttemptOutcome.TryNextCodec
        when (val res = primary.getOrNull()) {
            is SoftwareVideoFrameDecoder.FrameDecodeResult.Decoded -> {
                lastDecodedUs = res.frame.actualPtsMs * 1000L
                return AttemptOutcome.Success(res.frame)
            }
            SoftwareVideoFrameDecoder.FrameDecodeResult.CodecUnsupported -> return AttemptOutcome.TryNextCodec
            SoftwareVideoFrameDecoder.FrameDecodeResult.NoFrame, null -> Unit
        }

        if (useExact && !closed) {
            ext.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val retryCodec = flushOrReopen(activeCodec) ?: return AttemptOutcome.Failed
            val retry = runCatching {
                SoftwareVideoFrameDecoder.pumpDecoderForFrame(
                    ctx = ctx,
                    codec = retryCodec,
                    extractor = ext,
                    meta = meta,
                    outputFormatRef = { outputFormat },
                    onOutputFormatChanged = { fmt ->
                        outputFormat = fmt
                        meta = meta.merge(fmt)
                    },
                    targetUs = targetUs,
                    stopAtFirstFrame = true,
                    exactBudgetMs = SoftwareVideoFrameDecoder.INTERACTIVE_EXACT_BUDGET_MS,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    shouldAbort = { closed }
                )
            }.onFailure { if (it is CancellationException) throw it }
            if (retry.isFailure) return AttemptOutcome.TryNextCodec
            when (val res = retry.getOrNull()) {
                is SoftwareVideoFrameDecoder.FrameDecodeResult.Decoded -> {
                    lastDecodedUs = res.frame.actualPtsMs * 1000L
                    return AttemptOutcome.Success(res.frame.copy(exact = false))
                }
                SoftwareVideoFrameDecoder.FrameDecodeResult.CodecUnsupported -> return AttemptOutcome.TryNextCodec
                SoftwareVideoFrameDecoder.FrameDecodeResult.NoFrame, null -> Unit
            }
        }
        return AttemptOutcome.Failed
    }

    private fun ensureOpened(): Boolean {
        if (codec != null && extractor != null) return true
        if (openFailed || closed || !file.isFile) return false
        return runCatching {
            val openedPfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val ext = MediaExtractor()
            try {
                ext.setDataSource(openedPfd.fileDescriptor)
                val idx = SoftwareVideoFrameDecoder.findVideoTrackIndex(ext) ?: error("No video track")
                ext.selectTrack(idx)
                val fmt = ext.getTrackFormat(idx)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: error("No mime")
                val w = fmt.safeInt(MediaFormat.KEY_WIDTH)
                val h = fmt.safeInt(MediaFormat.KEY_HEIGHT)
                if (w <= 0 || h <= 0) error("Invalid dimensions")
                codedWidth = w
                codedHeight = h
                trackFormat = fmt
                meta = SoftwareVideoFrameDecoder.FormatMetadata.from(fmt)
                pfd = openedPfd
                extractor = ext
                if (!openBestCodec(mime, fmt, w, h)) {
                    error("No usable decoder")
                }
                true
            } catch (e: Throwable) {
                runCatching { ext.release() }
                runCatching { openedPfd.close() }
                extractor = null
                pfd = null
                openFailed = true
                throw e
            }
        }.getOrDefault(false)
    }

    private fun flushOrReopen(current: MediaCodec): MediaCodec? {
        if (runCatching { current.flush(); true }.getOrDefault(false)) return current
        activeCodecName?.let { failedCodecs.add(it) }
        return if (reopenNextCodec()) codec else null
    }

    private fun reopenNextCodec(): Boolean {
        val fmt = trackFormat ?: return false
        val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return false
        releaseCodec()
        lastDecodedUs = Long.MIN_VALUE
        return openBestCodec(mime, fmt, codedWidth, codedHeight)
    }

    private fun openBestCodec(mime: String, fmt: MediaFormat, width: Int, height: Int): Boolean {
        val candidates = SoftwareVideoFrameDecoder.selectCandidateDecoders(mime, fmt, preferSoftware = true)
        for (name in candidates) {
            if (name in failedCodecs) continue
            val mc = runCatching { MediaCodec.createByCodecName(name) }.getOrNull() ?: continue
            if (SoftwareVideoFrameDecoder.configureDecoder(mc, fmt, mime, width, height) &&
                runCatching { mc.start(); true }.getOrDefault(false)
            ) {
                codec = mc
                activeCodecName = name
                return true
            }
            failedCodecs.add(name)
            runCatching { mc.release() }
        }
        return false
    }

    private fun releaseCodec() {
        codec?.let { mc ->
            runCatching { mc.stop() }
            runCatching { mc.release() }
        }
        codec = null
        activeCodecName = null
        outputFormat = null
    }
}
