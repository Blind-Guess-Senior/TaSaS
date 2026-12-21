package io.github.blindguesssenior.tasas.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import io.github.blindguesssenior.tasas.util.defaultRepresentativeTimestampsMs
import io.github.blindguesssenior.tasas.util.fitDisplaySize
import io.github.blindguesssenior.tasas.util.isNearBlackBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Main-thread controller for local-only [ExoPlayer] (Media3) + DAR-sized [SurfaceView]
 * inside [VideoFramePickerDialog].
 * - Strictly offline: uses [FileDataSource.Factory] + [DefaultExtractorsFactory] only.
 * - Muted by default with zero AudioFocus theft; requests transient focus only when unmuted + playing.
 * - Two-stage initial seek (fast SYNC preview -> EXACT refine) and automatic black-intro skipping
 *   when [initialTimestampMs] is null.
 * - Full lifecycle support: releases decoder completely on [onStop] and restores on [onStart].
 * - Async [PixelCopy] snapshot capture sized directly to the video's DAR.
 */
@OptIn(UnstableApi::class)
internal class VideoFramePlayerController(
    private val context: Context,
    private val filePath: String,
    private val initialTimestampMs: Long?,
    initialPositionMs: Long,
    initialMuted: Boolean,
    initialCheckedBlackIntro: Boolean = initialTimestampMs != null,
    private val scope: CoroutineScope
) {
    var durationMs by mutableLongStateOf(0L)
        private set
    var positionMs by mutableLongStateOf(initialPositionMs.coerceAtLeast(0L))
        private set
    var isPrepared by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isMuted by mutableStateOf(initialMuted)
        private set
    var hasRenderedFrame by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var isRefining by mutableStateOf(false)
        private set
    var displayAspectRatio by mutableFloatStateOf(16f / 9f)
        private set
    var checkedBlackIntro by mutableStateOf(initialCheckedBlackIntro)
        private set

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS ||
            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
        ) {
            pause()
        }
    }

    private var player: ExoPlayer? = null
    private var surfaceView: SurfaceView? = null
    private val seeks = PlayerSeekCoordinator()
    private var released = false
    private var stopped = false
    private var initialStagePendingRefine = false
    private var initialSeekIssued = false
    private var blackIntroCandidates: List<Long> = emptyList()
    private var blackIntroIndex = 0
    private var awaitingBlackCheck = false
    private var frameTrustedAfterPause = false
    private var renderedForLastExact = false
    private var inFlightGeneration = 0L
    private var barrierReachedGeneration = 0L
    private var poller: Job? = null
    private var staleFlush: Job? = null
    private var blackCheckJob: Job? = null
    private var prepareWatchdog: Job? = null

    fun attachSurfaceView(sv: SurfaceView) {
        surfaceView = sv
        if (released || failed) return
        if (player == null && !stopped) {
            initPlayer()
        }
        player?.setVideoSurfaceView(sv)
    }

    fun detachSurfaceView(sv: SurfaceView) {
        if (surfaceView === sv) {
            surfaceView = null
        }
        player?.clearVideoSurfaceView(sv)
    }

    fun onStart(sv: SurfaceView? = surfaceView) {
        if (released || failed) return
        surfaceView = sv ?: surfaceView
        if (stopped) {
            stopped = false
            if (player == null) {
                initPlayer()
                surfaceView?.let { player?.setVideoSurfaceView(it) }
            }
        }
    }

    fun onPause() {
        if (isPlaying) pause() else abandonAudioFocus()
    }

    fun onStop() {
        if (released || failed) return
        stopped = true
        pauseIfPlaying()
        cancelBlackIntroProbe()
        prepareWatchdog?.cancel()
        prepareWatchdog = null
        staleFlush?.cancel()
        staleFlush = null
        abandonAudioFocus()
        releasePlayerInstance()
    }

    fun scrubTo(ms: Long) {
        if (isPlaying) pause()
        cancelBlackIntroProbe()
        seekTo(ms, PlayerSeekMode.SYNC)
    }

    fun endScrub() {
        cancelBlackIntroProbe()
        seekTo(positionMs, PlayerSeekMode.EXACT)
    }

    fun step(deltaMs: Long) {
        if (isPlaying) pause()
        cancelBlackIntroProbe()
        seekTo(positionMs + deltaMs, PlayerSeekMode.EXACT)
    }

    fun toggleMute() {
        val nextMuted = !isMuted
        isMuted = nextMuted
        val exo = player
        if (nextMuted) {
            exo?.volume = 0f
            abandonAudioFocus()
        } else {
            if (isPlaying) {
                requestAudioFocus()
            }
            exo?.volume = 1f
        }
    }

    fun togglePlay() {
        if (isPlaying) {
            pause()
            return
        }
        val exo = player ?: return
        if (!isPrepared || failed) return
        cancelBlackIntroProbe()
        seeks.reset()
        staleFlush?.cancel()
        staleFlush = null
        updateRefining()
        if (durationMs > 0L && positionMs >= durationMs - 200L) {
            exo.setSeekParameters(SeekParameters.CLOSEST_SYNC)
            exo.seekTo(0L)
            positionMs = 0L
        }
        if (!isMuted) {
            requestAudioFocus()
            exo.volume = 1f
        } else {
            exo.volume = 0f
        }
        exo.playWhenReady = true
        isPlaying = true
        frameTrustedAfterPause = false
        renderedForLastExact = false
        startPoller()
    }

    fun pause() {
        poller?.cancel()
        poller = null
        val wasPlayingPrepared = isPlaying && isPrepared
        val exo = player
        if (exo != null) {
            exo.playWhenReady = false
            if (wasPlayingPrepared) {
                val cur = exo.currentPosition
                if (cur >= 0L) positionMs = clampPosition(cur)
            }
        }
        abandonAudioFocus()
        isPlaying = false
        if (wasPlayingPrepared) {
            frameTrustedAfterPause = hasRenderedFrame && seeks.isIdle()
        }
    }

    fun pauseIfPlaying() {
        if (isPlaying) pause()
    }

    suspend fun captureTrustedFrame(maxWidth: Int = 360, maxHeight: Int = 360): Bitmap? {
        val trusted = !failed && hasRenderedFrame && !isPlaying && (
            frameTrustedAfterPause || (
                seeks.isIdle() &&
                    renderedForLastExact &&
                    seeks.lastCompleted?.mode == PlayerSeekMode.EXACT &&
                    seeks.lastCompleted?.targetMs == positionMs
                )
            )
        if (!trusted) return null
        val sv = surfaceView ?: return null
        if (!sv.holder.surface.isValid || sv.width <= 0 || sv.height <= 0) return null
        val (dstW, dstH) = fitDisplaySize(displayAspectRatio, maxWidth, maxHeight)
        return pixelCopySurface(sv, dstW, dstH, timeoutMs = 500L)
    }

    fun release() {
        released = true
        cancelBlackIntroProbe()
        prepareWatchdog?.cancel()
        prepareWatchdog = null
        poller?.cancel()
        poller = null
        staleFlush?.cancel()
        staleFlush = null
        abandonAudioFocus()
        releasePlayerInstance()
        surfaceView = null
    }

    private fun initPlayer() {
        val file = File(filePath)
        if (!file.isFile) {
            fail()
            return
        }
        val mediaSourceFactory = ProgressiveMediaSource.Factory(
            FileDataSource.Factory(),
            DefaultExtractorsFactory()
        )
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_000, 3_000, 250, 500)
            .build()
        val exo = runCatching {
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(mediaSourceFactory)
                .setLoadControl(loadControl)
                .setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ false)
                .build()
        }.getOrNull() ?: run {
            fail()
            return
        }

        player = exo
        isPrepared = false
        initialSeekIssued = false
        initialStagePendingRefine = false
        exo.volume = if (isMuted) 0f else 1f
        exo.playWhenReady = false
        exo.setSeekParameters(SeekParameters.CLOSEST_SYNC)

        exo.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val sar = if (videoSize.pixelWidthHeightRatio > 0f && videoSize.pixelWidthHeightRatio.isFinite()) {
                        videoSize.pixelWidthHeightRatio
                    } else 1f
                    displayAspectRatio = ((videoSize.width * sar) / videoSize.height.toFloat()).coerceIn(0.2f, 5f)
                }
            }

            override fun onRenderedFirstFrame() {
                prepareWatchdog?.cancel()
                prepareWatchdog = null
                hasRenderedFrame = true
                if (seeks.isIdle() && seeks.lastCompleted?.mode == PlayerSeekMode.EXACT) {
                    renderedForLastExact = true
                }
                if (initialStagePendingRefine && isPrepared && seeks.isIdle()) {
                    initialStagePendingRefine = false
                    if (!checkedBlackIntro && initialTimestampMs == null) {
                        awaitingBlackCheck = true
                        probeBlackIntroOrRefine()
                    } else {
                        seekTo(positionMs, PlayerSeekMode.EXACT)
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        val rawDur = exo.duration
                        val dur = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else 0L
                        durationMs = dur
                        if (!isPrepared) {
                            val hasSelectedVideo = exo.currentTracks.groups.any {
                                it.type == C.TRACK_TYPE_VIDEO && it.isSelected
                            }
                            if (!hasSelectedVideo) {
                                fail()
                                return
                            }
                            isPrepared = true
                            // Unindexed/unseekable MKV with unknown duration: hand off to warm fallback session
                            // which scans frames far more accurately than blind byte-offset seeks.
                            if (dur == 0L && !exo.isCurrentMediaItemSeekable) {
                                fail()
                                return
                            }
                            if (!initialSeekIssued) {
                                initialSeekIssued = true
                                val target = if (initialTimestampMs != null || checkedBlackIntro) {
                                    clampPosition(positionMs)
                                } else {
                                    blackIntroCandidates = buildInitialCandidates(dur)
                                    blackIntroIndex = 0
                                    blackIntroCandidates.first()
                                }
                                initialStagePendingRefine = true
                                seekTo(target, PlayerSeekMode.SYNC)
                            }
                            return
                        }
                        if (seeks.inFlight && barrierReachedGeneration >= inFlightGeneration) {
                            onSeekSettled(exo, inFlightGeneration)
                        }
                    }

                    Player.STATE_ENDED -> {
                        isPlaying = false
                        poller?.cancel()
                        poller = null
                        abandonAudioFocus()
                    }

                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                fail()
            }
        })

        surfaceView?.let { exo.setVideoSurfaceView(it) }
        exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        exo.prepare()

        prepareWatchdog?.cancel()
        prepareWatchdog = scope.launch {
            delay(PREPARE_TIMEOUT_MS)
            if (!released && !failed && !stopped && (!isPrepared || !hasRenderedFrame)) {
                fail()
            }
        }
    }

    private fun buildInitialCandidates(dur: Long): List<Long> {
        val base = defaultRepresentativeTimestampsMs(dur)
        val first = if (dur >= 2_000L) 1_000L else dur / 4L
        return (listOf(first) + base).distinct()
    }

    private fun probeBlackIntroOrRefine() {
        val sv = surfaceView
        if (released || failed || stopped || sv == null) {
            seekTo(positionMs, PlayerSeekMode.EXACT)
            return
        }
        blackCheckJob?.cancel()
        blackCheckJob = scope.launch {
            // Brief wait so SurfaceView compositor commits the freshly decoded sync frame.
            delay(50L)
            val probe = pixelCopySurface(sv, 64, 36, timeoutMs = 250L)
            val isBlack = probe != null && isNearBlackBitmap(probe)
            probe?.recycle()
            if (released || failed || stopped) return@launch
            if (isBlack && blackIntroIndex + 1 < blackIntroCandidates.size) {
                blackIntroIndex++
                awaitingBlackCheck = true
                seekTo(blackIntroCandidates[blackIntroIndex], PlayerSeekMode.SYNC)
            } else {
                checkedBlackIntro = true
                seekTo(positionMs, PlayerSeekMode.EXACT)
            }
        }
    }

    private fun cancelBlackIntroProbe() {
        awaitingBlackCheck = false
        blackCheckJob?.cancel()
        blackCheckJob = null
    }

    private fun seekTo(ms: Long, mode: PlayerSeekMode) {
        val clamped = clampPosition(ms)
        positionMs = clamped
        frameTrustedAfterPause = false
        renderedForLastExact = false
        val exo = player ?: return
        if (!isPrepared || failed) return
        val cmd = seeks.request(clamped, mode, SystemClock.elapsedRealtime())
        if (cmd != null) {
            execute(exo, cmd)
        } else if (mode == PlayerSeekMode.EXACT) {
            scheduleStaleFlush()
        }
        updateRefining()
    }

    private fun execute(exo: ExoPlayer, cmd: PlayerSeekCommand) {
        val gen = cmd.generation
        inFlightGeneration = gen
        exo.setSeekParameters(
            when (cmd.mode) {
                PlayerSeekMode.SYNC -> SeekParameters.CLOSEST_SYNC
                PlayerSeekMode.EXACT -> SeekParameters.EXACT
            }
        )
        exo.seekTo(cmd.targetMs)
        // FIFO barrier message processed by ExoPlayer's playback thread after seekTo completes,
        // distinguishing stale STATE_READY callbacks and settling same-position seeks that stay READY.
        exo.createMessage { _, _ ->
            if (released || failed || stopped || player !== exo) return@createMessage
            if (gen > barrierReachedGeneration) {
                barrierReachedGeneration = gen
            }
            if (seeks.inFlight && gen == inFlightGeneration && exo.playbackState == Player.STATE_READY) {
                onSeekSettled(exo, gen)
            }
        }.setLooper(Looper.getMainLooper()).send()
    }

    private fun onSeekSettled(exo: ExoPlayer, generation: Long) {
        val finishedMode = seeks.inFlightMode() ?: return
        val next = seeks.onSeekComplete(SystemClock.elapsedRealtime(), generation)
        if (next != null) {
            execute(exo, next)
        } else {
            staleFlush?.cancel()
            staleFlush = null
            if (finishedMode == PlayerSeekMode.EXACT) {
                renderedForLastExact = hasRenderedFrame
                frameTrustedAfterPause = hasRenderedFrame
            } else if (initialStagePendingRefine && hasRenderedFrame) {
                initialStagePendingRefine = false
                if (!checkedBlackIntro && initialTimestampMs == null) {
                    awaitingBlackCheck = true
                    probeBlackIntroOrRefine()
                } else {
                    seekTo(positionMs, PlayerSeekMode.EXACT)
                }
            } else if (awaitingBlackCheck) {
                awaitingBlackCheck = false
                probeBlackIntroOrRefine()
            }
        }
        updateRefining()
    }

    private fun scheduleStaleFlush() {
        staleFlush?.cancel()
        if (!seeks.hasPending()) return
        staleFlush = scope.launch {
            delay(STALE_FLUSH_DELAY_MS)
            val exo = player ?: return@launch
            if (!isPrepared || failed || stopped) return@launch
            seeks.flushIfStale(SystemClock.elapsedRealtime())?.let { cmd ->
                execute(exo, cmd)
            }
            updateRefining()
        }
    }

    private fun startPoller() {
        poller?.cancel()
        poller = scope.launch {
            while (isPlaying && isPrepared && !failed && !released && !stopped) {
                val exo = player ?: break
                val cur = exo.currentPosition
                if (cur >= 0L) positionMs = clampPosition(cur)
                if (durationMs > 0L && cur >= durationMs - 80L) {
                    pause()
                    break
                }
                delay(65L)
            }
        }
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                PlatformAudioAttributes.Builder()
                    .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                    .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
            .also { audioFocusRequest = it }
        am.requestAudioFocus(req)
    }

    private fun abandonAudioFocus() {
        val req = audioFocusRequest ?: return
        audioManager?.abandonAudioFocusRequest(req)
    }

    private fun fail() {
        if (failed) return
        cancelBlackIntroProbe()
        prepareWatchdog?.cancel()
        prepareWatchdog = null
        poller?.cancel()
        poller = null
        staleFlush?.cancel()
        staleFlush = null
        abandonAudioFocus()
        releasePlayerInstance()
        isPlaying = false
        failed = true
    }

    private fun releasePlayerInstance() {
        player?.let { exo ->
            runCatching { exo.clearVideoSurface() }
            runCatching { exo.release() }
        }
        player = null
        isPrepared = false
        hasRenderedFrame = false
        renderedForLastExact = false
        frameTrustedAfterPause = false
        initialSeekIssued = false
        initialStagePendingRefine = false
        barrierReachedGeneration = 0L
        inFlightGeneration = 0L
        seeks.reset()
        isRefining = false
    }

    private fun updateRefining() {
        isRefining = seeks.isExactActive()
    }

    private fun clampPosition(ms: Long): Long =
        if (durationMs > 0L) ms.coerceIn(0L, durationMs) else ms.coerceAtLeast(0L)

    private suspend fun pixelCopySurface(
        sv: SurfaceView,
        width: Int,
        height: Int,
        timeoutMs: Long
    ): Bitmap? {
        if (!sv.holder.surface.isValid) return null
        val bmp = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val result = CompletableDeferred<Int>()
        val abandoned = AtomicBoolean(false)
        val started = runCatching {
            PixelCopy.request(
                sv,
                bmp,
                { code ->
                    if (abandoned.get()) {
                        bmp.recycle()
                    } else {
                        result.complete(code)
                    }
                },
                Handler(Looper.getMainLooper())
            )
            true
        }.getOrDefault(false)
        if (!started) {
            bmp.recycle()
            return null
        }
        val code = try {
            withTimeoutOrNull(timeoutMs) { result.await() }
        } catch (e: CancellationException) {
            abandoned.set(true)
            if (result.isCompleted) bmp.recycle()
            throw e
        }
        return when (code) {
            null -> {
                abandoned.set(true)
                if (result.isCompleted) bmp.recycle()
                null
            }
            PixelCopy.SUCCESS -> bmp
            else -> {
                bmp.recycle()
                null
            }
        }
    }

    private companion object {
        const val PREPARE_TIMEOUT_MS = 8_000L
        const val STALE_FLUSH_DELAY_MS = 1_550L
    }
}
