package io.github.blindguesssenior.tasas.ui.components

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal enum class PlayerSeekMode { SYNC, EXACT }

internal data class PlayerSeekCommand(
    val targetMs: Long,
    val mode: PlayerSeekMode
)

/**
 * Coalesces rapid seek requests so high-resolution/long-GOP videos never build up a
 * backlog of overlapping [MediaPlayer.SEEK_CLOSEST] calls while scrubbing.
 */
internal class PlayerSeekCoordinator(
    private val staleInFlightMs: Long = 1_500L
) {
    var inFlight: Boolean = false
        private set
    var lastCompleted: PlayerSeekCommand? = null
        private set
    private var inFlightCommand: PlayerSeekCommand? = null
    private var inFlightStartedAtMs: Long = 0L
    private var pending: PlayerSeekCommand? = null

    fun hasPending(): Boolean = pending != null

    fun isIdle(): Boolean = !inFlight && pending == null

    fun isExactActive(): Boolean =
        (inFlight && inFlightCommand?.mode == PlayerSeekMode.EXACT) ||
            pending?.mode == PlayerSeekMode.EXACT

    fun request(targetMs: Long, mode: PlayerSeekMode, nowMs: Long): PlayerSeekCommand? {
        if (inFlight && nowMs - inFlightStartedAtMs < staleInFlightMs) {
            pending = PlayerSeekCommand(targetMs, mode)
            return null
        }
        return start(PlayerSeekCommand(targetMs, mode), nowMs)
    }

    fun onSeekComplete(nowMs: Long): PlayerSeekCommand? {
        lastCompleted = inFlightCommand
        val next = pending ?: run {
            inFlight = false
            inFlightCommand = null
            return null
        }
        pending = null
        return start(next, nowMs)
    }

    fun flushIfStale(nowMs: Long): PlayerSeekCommand? {
        val next = pending ?: return null
        if (inFlight && nowMs - inFlightStartedAtMs < staleInFlightMs) return null
        pending = null
        return start(next, nowMs)
    }

    fun reset() {
        inFlight = false
        inFlightCommand = null
        lastCompleted = null
        inFlightStartedAtMs = 0L
        pending = null
    }

    private fun start(cmd: PlayerSeekCommand, nowMs: Long): PlayerSeekCommand {
        inFlight = true
        inFlightCommand = cmd
        inFlightStartedAtMs = nowMs
        pending = null
        return cmd
    }
}

/**
 * Main-thread controller for [MediaPlayer] + [TextureView] inside [VideoFramePickerDialog].
 * Relies on NuPlayer's paused seek-preview rendering (minSdk 30) with a one-shot start/pause
 * nudge fallback, coalesces SYNC/EXACT seeks, and validates whether the visible TextureView
 * frame matches [positionMs] before trusting it as a cached thumbnail snapshot.
 */
internal class VideoFramePlayerController(
    private val filePath: String,
    private val initialTimestampMs: Long?,
    private val scope: CoroutineScope
) {
    var durationMs by mutableLongStateOf(0L)
        private set
    var positionMs by mutableLongStateOf(initialTimestampMs ?: 0L)
        private set
    var isPrepared by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var hasRenderedFrame by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var isRefining by mutableStateOf(false)
        private set
    var videoWidth by mutableIntStateOf(0)
        private set
    var videoHeight by mutableIntStateOf(0)
        private set
    var textureView: TextureView? = null

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private val seeks = PlayerSeekCoordinator()
    private var released = false
    private var nudging = false
    private var nudged = false
    private var renderedSinceSeekIdle = false
    private var frameTrustedAfterPause = false
    private var watchdog: Job? = null
    private var poller: Job? = null
    private var staleFlush: Job? = null

    fun attach(texture: SurfaceTexture) {
        if (released || player != null || failed) return
        scope.launch {
            val mp = runCatching { MediaPlayer() }.getOrNull()
            val preparedPlayer = if (mp == null) {
                null
            } else {
                withContext(Dispatchers.IO) {
                    val file = File(filePath)
                    if (!file.exists() || !file.isFile) {
                        runCatching { mp.release() }
                        return@withContext null
                    }
                    runCatching {
                        mp.setVolume(0f, 0f)
                        mp.isLooping = false
                        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                            mp.setDataSource(pfd.fileDescriptor)
                        }
                        mp
                    }.onFailure {
                        runCatching { mp.release() }
                    }.getOrNull()
                }
            }
            if (released) {
                runCatching { preparedPlayer?.release() }
                return@launch
            }
            if (preparedPlayer == null) {
                fail()
                return@launch
            }
            if (failed || player != null) {
                runCatching { preparedPlayer.release() }
                return@launch
            }
            runCatching {
                val createdSurface = Surface(texture)
                surface = createdSurface
                player = preparedPlayer
                preparedPlayer.setSurface(createdSurface)
                preparedPlayer.setOnVideoSizeChangedListener { _, vw, vh ->
                    if (vw > 0 && vh > 0) {
                        videoWidth = vw
                        videoHeight = vh
                        textureView?.post { applyAspectFit() }
                    }
                }
                preparedPlayer.setOnSeekCompleteListener { mpReady ->
                    val next = seeks.onSeekComplete(SystemClock.elapsedRealtime())
                    if (next != null) {
                        execute(mpReady, next)
                    } else {
                        renderedSinceSeekIdle = false
                        staleFlush?.cancel()
                        staleFlush = null
                    }
                    updateRefining()
                }
                preparedPlayer.setOnPreparedListener { prepared ->
                    isPrepared = true
                    val dur = prepared.duration.toLong().coerceAtLeast(0L)
                    durationMs = dur
                    val noVideoTrack = runCatching {
                        prepared.trackInfo.none { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO }
                    }.getOrDefault(false)
                    if (noVideoTrack) {
                        fail()
                        return@setOnPreparedListener
                    }
                    val target = initialTimestampMs?.coerceIn(0L, dur)
                        ?: if (dur >= 2_000L) 1_000L else dur / 4L
                    seekTo(target, PlayerSeekMode.EXACT)
                    armWatchdog(FIRST_FRAME_TIMEOUT_MS) { nudge() }
                }
                preparedPlayer.setOnInfoListener { _, what, _ ->
                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_NOT_PLAYING && !hasRenderedFrame) {
                        fail()
                        true
                    } else {
                        false
                    }
                }
                preparedPlayer.setOnErrorListener { _, _, _ ->
                    fail()
                    true
                }
                preparedPlayer.setOnCompletionListener {
                    isPlaying = false
                    poller?.cancel()
                    poller = null
                }
                preparedPlayer.prepareAsync()
                armWatchdog(PREPARE_TIMEOUT_MS) { fail() }
            }.onFailure {
                fail()
            }
        }
    }

    fun onSurfaceUpdated() {
        if (released || failed) return
        if (!hasRenderedFrame) {
            hasRenderedFrame = true
            watchdog?.cancel()
            watchdog = null
        }
        if (nudging) {
            nudging = false
            val mp = player
            runCatching {
                if (mp?.isPlaying == true) mp.pause()
            }
            if (initialTimestampMs != null) {
                seekTo(positionMs, PlayerSeekMode.EXACT)
            } else {
                runCatching { mp?.currentPosition?.toLong() }.getOrNull()?.let { cur ->
                    positionMs = clampPosition(cur)
                }
            }
        }
        if (seeks.isIdle() && !isPlaying) {
            renderedSinceSeekIdle = true
        }
    }

    fun scrubTo(ms: Long) {
        if (isPlaying) pause()
        seekTo(ms, PlayerSeekMode.SYNC)
    }

    fun endScrub() {
        seekTo(positionMs, PlayerSeekMode.EXACT)
    }

    fun step(deltaMs: Long) {
        if (isPlaying) pause()
        seekTo(positionMs + deltaMs, PlayerSeekMode.EXACT)
    }

    fun togglePlay() {
        if (isPlaying) {
            pause()
            return
        }
        val mp = player ?: return
        if (!isPrepared || failed) return
        seeks.reset()
        staleFlush?.cancel()
        staleFlush = null
        updateRefining()
        if (durationMs > 0L && positionMs >= durationMs - 200L) {
            runCatching { mp.seekTo(0L, MediaPlayer.SEEK_CLOSEST_SYNC) }
        }
        runCatching { mp.start() }
        isPlaying = true
        frameTrustedAfterPause = false
        startPoller()
    }

    fun pause() {
        poller?.cancel()
        poller = null
        val mp = player
        runCatching {
            if (mp?.isPlaying == true) mp.pause()
        }
        isPlaying = false
        runCatching { mp?.currentPosition?.toLong() }.getOrNull()?.let { cur ->
            positionMs = clampPosition(cur)
        }
        frameTrustedAfterPause = true
    }

    fun pauseIfPlaying() {
        if (isPlaying) pause()
    }

    fun captureTrustedFrame(): Bitmap? {
        val trusted = !failed && hasRenderedFrame && !isPlaying && (
            frameTrustedAfterPause || (
                seeks.isIdle() &&
                    seeks.lastCompleted == PlayerSeekCommand(positionMs, PlayerSeekMode.EXACT) &&
                    renderedSinceSeekIdle
                )
            )
        if (!trusted) return null
        val tv = textureView ?: return null
        val raw = tv.bitmap ?: return null
        val vw = videoWidth
        val vh = videoHeight
        if (vw <= 0 || vh <= 0 || raw.width <= 0 || raw.height <= 0) return raw
        val videoAspect = vw.toFloat() / vh.toFloat()
        val viewAspect = raw.width.toFloat() / raw.height.toFloat()
        val cropW: Int
        val cropH: Int
        if (videoAspect > viewAspect) {
            cropW = raw.width
            cropH = (raw.width / videoAspect).toInt().coerceIn(1, raw.height)
        } else {
            cropH = raw.height
            cropW = (raw.height * videoAspect).toInt().coerceIn(1, raw.width)
        }
        val x = ((raw.width - cropW) / 2).coerceAtLeast(0)
        val y = ((raw.height - cropH) / 2).coerceAtLeast(0)
        return if (x > 0 || y > 0) {
            runCatching {
                val cropped = Bitmap.createBitmap(raw, x, y, cropW, cropH)
                if (cropped !== raw) raw.recycle()
                cropped
            }.getOrDefault(raw)
        } else {
            raw
        }
    }

    fun applyAspectFit() {
        val tv = textureView ?: return
        val viewW = tv.width.toFloat()
        val viewH = tv.height.toFloat()
        val vw = videoWidth
        val vh = videoHeight
        if (viewW <= 0f || viewH <= 0f || vw <= 0 || vh <= 0) return
        val videoAspect = vw.toFloat() / vh.toFloat()
        val viewAspect = viewW / viewH
        val scaleX: Float
        val scaleY: Float
        if (videoAspect > viewAspect) {
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        } else {
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        }
        val matrix = Matrix()
        matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
        tv.setTransform(matrix)
    }

    fun onSurfaceDestroyed() {
        runCatching { player?.setSurface(null) }
        runCatching { surface?.release() }
        surface = null
    }

    fun release() {
        released = true
        watchdog?.cancel()
        watchdog = null
        poller?.cancel()
        poller = null
        staleFlush?.cancel()
        staleFlush = null
        releasePlayer()
    }

    private fun seekTo(ms: Long, mode: PlayerSeekMode) {
        val clamped = clampPosition(ms)
        positionMs = clamped
        frameTrustedAfterPause = false
        val mp = player ?: return
        if (!isPrepared || failed) return
        val cmd = seeks.request(clamped, mode, SystemClock.elapsedRealtime())
        if (cmd != null) {
            execute(mp, cmd)
        } else if (mode == PlayerSeekMode.EXACT) {
            scheduleStaleFlush()
        }
        updateRefining()
    }

    private fun execute(mp: MediaPlayer, cmd: PlayerSeekCommand) {
        renderedSinceSeekIdle = false
        val platformMode = when (cmd.mode) {
            PlayerSeekMode.SYNC -> MediaPlayer.SEEK_CLOSEST_SYNC
            PlayerSeekMode.EXACT -> MediaPlayer.SEEK_CLOSEST
        }
        if (runCatching { mp.seekTo(cmd.targetMs, platformMode) }.isFailure) {
            seeks.reset()
        }
    }

    private fun scheduleStaleFlush() {
        staleFlush?.cancel()
        if (!seeks.hasPending()) return
        staleFlush = scope.launch {
            delay(STALE_FLUSH_DELAY_MS)
            val mp = player ?: return@launch
            if (!isPrepared || failed) return@launch
            seeks.flushIfStale(SystemClock.elapsedRealtime())?.let { cmd ->
                execute(mp, cmd)
            }
            updateRefining()
        }
    }

    private fun nudge() {
        if (released || failed || hasRenderedFrame) return
        if (nudged) {
            fail()
            return
        }
        nudged = true
        nudging = true
        seeks.reset()
        staleFlush?.cancel()
        staleFlush = null
        updateRefining()
        val started = runCatching {
            player?.start()
            true
        }.getOrDefault(false)
        if (!started) {
            fail()
            return
        }
        armWatchdog(NUDGE_TIMEOUT_MS) {
            if (!hasRenderedFrame) fail()
        }
    }

    private fun startPoller() {
        poller?.cancel()
        poller = scope.launch {
            while (isPlaying && isPrepared && !failed && !released) {
                val mp = player ?: break
                val cur = runCatching { mp.currentPosition.toLong() }.getOrNull() ?: break
                positionMs = clampPosition(cur)
                if (durationMs > 0L && cur >= durationMs - 80L) {
                    pause()
                    break
                }
                delay(80L)
            }
        }
    }

    private fun armWatchdog(timeoutMs: Long, onTimeout: () -> Unit) {
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(timeoutMs)
            if (!released && !failed) onTimeout()
        }
    }

    private fun fail() {
        if (failed) return
        watchdog?.cancel()
        watchdog = null
        poller?.cancel()
        poller = null
        staleFlush?.cancel()
        staleFlush = null
        releasePlayer()
        isPlaying = false
        failed = true
    }

    private fun releasePlayer() {
        player?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.setSurface(null) }
            runCatching { mp.release() }
        }
        player = null
        runCatching { surface?.release() }
        surface = null
        seeks.reset()
        isRefining = false
    }

    private fun updateRefining() {
        isRefining = seeks.isExactActive()
    }

    private fun clampPosition(ms: Long): Long =
        if (durationMs > 0L) ms.coerceIn(0L, durationMs) else ms.coerceAtLeast(0L)

    private companion object {
        const val PREPARE_TIMEOUT_MS = 8_000L
        const val FIRST_FRAME_TIMEOUT_MS = 3_000L
        const val NUDGE_TIMEOUT_MS = 3_000L
        const val STALE_FLUSH_DELAY_MS = 1_550L
    }
}
