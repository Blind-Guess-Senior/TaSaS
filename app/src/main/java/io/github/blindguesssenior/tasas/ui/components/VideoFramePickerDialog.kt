package io.github.blindguesssenior.tasas.ui.components

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.util.MimeUtils
import io.github.blindguesssenior.tasas.util.VideoFrameLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Video frame picker backed by [MediaPlayer] + [TextureView] for hardware-accelerated
 * Surface decoding (works on HDR/10-bit/HEVC/AV1 videos where MediaMetadataRetriever fails),
 * with automatic fallback to [VideoFrameLoader] if MediaPlayer cannot open the stream.
 */
@Composable
fun VideoFramePickerDialog(
    filePath: String,
    tagName: String,
    initialTimestampMs: Long?,
    lastModified: Long = 0L,
    onDismiss: () -> Unit,
    onConfirm: (Long?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var durationMs by remember(filePath) { mutableLongStateOf(0L) }
    var positionMs by remember(filePath, initialTimestampMs) {
        mutableLongStateOf(initialTimestampMs ?: 0L)
    }
    var isPreparing by remember(filePath) { mutableStateOf(false) }
    var isPrepared by remember(filePath) { mutableStateOf(false) }
    var isPlaying by remember(filePath) { mutableStateOf(false) }
    var hasRenderedFrame by remember(filePath) { mutableStateOf(false) }
    var playerFailed by remember(filePath) { mutableStateOf(false) }
    var initialPreview by remember(filePath, initialTimestampMs, lastModified) {
        mutableStateOf(initialTimestampMs?.let { VideoFrameLoader.getCached(filePath, it, lastModified = lastModified) })
    }
    var fallbackBitmap by remember(filePath) { mutableStateOf<Bitmap?>(null) }
    var fallbackDone by remember(filePath) { mutableStateOf(false) }
    var fallbackInitialized by remember(filePath) { mutableStateOf(false) }
    var isDraggingSlider by remember(filePath) { mutableStateOf(false) }
    var videoWidth by remember(filePath) { mutableIntStateOf(0) }
    var videoHeight by remember(filePath) { mutableIntStateOf(0) }

    val mediaPlayerRef = remember(filePath) { mutableStateOf<MediaPlayer?>(null) }
    val surfaceRef = remember(filePath) { mutableStateOf<Surface?>(null) }
    val textureViewRef = remember(filePath) { mutableStateOf<TextureView?>(null) }
    val awaitingFirstFlush = remember(filePath) { mutableStateOf(false) }
    val disposedRef = remember(filePath) { mutableStateOf(false) }

    fun releasePlayerAndSurface() {
        isPreparing = false
        runCatching {
            mediaPlayerRef.value?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.setSurface(null)
                mp.release()
            }
        }
        mediaPlayerRef.value = null
        runCatching { surfaceRef.value?.release() }
        surfaceRef.value = null
    }

    fun applyAspectFitTransform(tv: TextureView, vw: Int, vh: Int) {
        val viewW = tv.width.toFloat()
        val viewH = tv.height.toFloat()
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

    /**
     * Captures the TextureView frame and crops out any letterbox bars introduced by
     * [applyAspectFitTransform] so cached thumbnails don't have black borders baked in.
     */
    fun captureCroppedFrame(): Bitmap? {
        if (playerFailed || !hasRenderedFrame) return fallbackBitmap
        val tv = textureViewRef.value ?: return fallbackBitmap
        val raw = tv.bitmap ?: return fallbackBitmap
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

    fun seekPlayerTo(targetMs: Long) {
        val clamped = if (durationMs > 0L) targetMs.coerceIn(0L, durationMs) else targetMs.coerceAtLeast(0L)
        positionMs = clamped
        val mp = mediaPlayerRef.value
        if (mp != null && isPrepared && !playerFailed) {
            runCatching {
                mp.seekTo(clamped, MediaPlayer.SEEK_CLOSEST)
            }
        }
    }

    // Keep slider in sync while playing
    LaunchedEffect(isPlaying, isPrepared) {
        while (isPlaying && isPrepared) {
            val mp = mediaPlayerRef.value ?: break
            val cur = runCatching { mp.currentPosition.toLong() }.getOrNull() ?: break
            positionMs = cur.coerceIn(0L, durationMs.coerceAtLeast(1L))
            if (durationMs > 0L && cur >= durationMs - 80L) {
                runCatching { mp.pause() }
                isPlaying = false
            }
            delay(80)
        }
    }

    // Stage 1 watchdog: allow generous prepareAsync time for multi-GB MP4s (e.g. moov at EOF)
    LaunchedEffect(filePath, isPreparing, isPrepared, playerFailed) {
        if (isPreparing && !isPrepared && !playerFailed) {
            delay(5_000L)
            if (!isPrepared && !playerFailed) {
                isPlaying = false
                releasePlayerAndSurface()
                playerFailed = true
            }
        }
    }

    // Stage 2 watchdog: after onPrepared, guard against audio-only / stalled first-frame render
    LaunchedEffect(filePath, isPrepared, playerFailed, hasRenderedFrame) {
        if (isPrepared && !playerFailed && !hasRenderedFrame) {
            delay(1_500L)
            if (!playerFailed && !hasRenderedFrame) {
                isPlaying = false
                releasePlayerAndSurface()
                playerFailed = true
            }
        }
    }

    // One-shot initialization when entering VideoFrameLoader fallback mode
    LaunchedEffect(filePath, initialTimestampMs, lastModified, hasRenderedFrame, playerFailed) {
        if (initialTimestampMs != null && initialPreview == null && !hasRenderedFrame && !playerFailed) {
            initialPreview = VideoFrameLoader.loadFrame(
                filePath = filePath,
                timestampMs = initialTimestampMs,
                lastModified = lastModified,
                useCache = true
            )
        }
    }

    LaunchedEffect(playerFailed, filePath) {
        if (!playerFailed) return@LaunchedEffect
        if (durationMs <= 0L) {
            val dur = VideoFrameLoader.getDurationMs(filePath)
            durationMs = dur
            if (initialTimestampMs == null && positionMs == 0L && dur > 0L) {
                positionMs = if (dur >= 2_000L) 1_000L else dur / 4L
            }
        }
        fallbackInitialized = true
    }

    // Fallback to VideoFrameLoader (including software MediaCodec) when MediaPlayer fails
    LaunchedEffect(playerFailed, fallbackInitialized, filePath, positionMs, isDraggingSlider) {
        if (!playerFailed || !fallbackInitialized) return@LaunchedEffect
        if (fallbackBitmap != null) {
            delay(if (isDraggingSlider) 60L else 40L)
        }
        fallbackDone = false
        val bmp = VideoFrameLoader.loadFrame(
            filePath = filePath,
            timestampMs = positionMs,
            maxWidth = 640,
            maxHeight = 360,
            lastModified = lastModified,
            useCache = !isDraggingSlider,
            fastSync = isDraggingSlider
        )
        if (bmp != null) fallbackBitmap = bmp
        fallbackDone = true
    }

    DisposableEffect(filePath) {
        disposedRef.value = false
        onDispose {
            disposedRef.value = true
            releasePlayerAndSurface()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.video_frame_picker_title, tagName)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (!playerFailed) {
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).also { tv ->
                                    textureViewRef.value = tv
                                    tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(
                                            surfaceTexture: SurfaceTexture,
                                            width: Int,
                                            height: Int
                                        ) {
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
                                                            ParcelFileDescriptor.open(
                                                                file,
                                                                ParcelFileDescriptor.MODE_READ_ONLY
                                                            ).use { pfd ->
                                                                mp.setDataSource(pfd.fileDescriptor)
                                                            }
                                                            mp
                                                        }.onFailure {
                                                            runCatching { mp.release() }
                                                        }.getOrNull()
                                                    }
                                                }
                                                if (disposedRef.value || !tv.isAvailable) {
                                                    runCatching { preparedPlayer?.release() }
                                                    return@launch
                                                }
                                                if (preparedPlayer == null) {
                                                    releasePlayerAndSurface()
                                                    playerFailed = true
                                                    return@launch
                                                }
                                                runCatching {
                                                    val surface = Surface(surfaceTexture)
                                                    surfaceRef.value = surface
                                                    mediaPlayerRef.value = preparedPlayer
                                                    preparedPlayer.setSurface(surface)
                                                    preparedPlayer.setOnVideoSizeChangedListener { _, vw, vh ->
                                                        videoWidth = vw
                                                        videoHeight = vh
                                                        tv.post { applyAspectFitTransform(tv, vw, vh) }
                                                    }
                                                    preparedPlayer.setOnPreparedListener { prepared ->
                                                        isPreparing = false
                                                        if (prepared.videoWidth <= 0 || prepared.videoHeight <= 0) {
                                                            isPlaying = false
                                                            releasePlayerAndSurface()
                                                            playerFailed = true
                                                            return@setOnPreparedListener
                                                        }
                                                        val dur = prepared.duration.toLong().coerceAtLeast(0L)
                                                        durationMs = dur
                                                        isPrepared = true
                                                        val target = when {
                                                            initialTimestampMs != null -> initialTimestampMs.coerceIn(0L, dur)
                                                            dur >= 2_000L -> 1_000L
                                                            dur > 0L -> dur / 4L
                                                            else -> 0L
                                                        }
                                                        positionMs = target
                                                        prepared.seekTo(target, MediaPlayer.SEEK_CLOSEST)
                                                        awaitingFirstFlush.value = true
                                                        runCatching { prepared.start() }
                                                    }
                                                    preparedPlayer.setOnCompletionListener {
                                                        isPlaying = false
                                                    }
                                                    preparedPlayer.setOnInfoListener { _, what, _ ->
                                                        if (what == MediaPlayer.MEDIA_INFO_VIDEO_NOT_PLAYING) {
                                                            isPlaying = false
                                                            releasePlayerAndSurface()
                                                            playerFailed = true
                                                            true
                                                        } else {
                                                            false
                                                        }
                                                    }
                                                    preparedPlayer.setOnErrorListener { _, _, _ ->
                                                        isPlaying = false
                                                        releasePlayerAndSurface()
                                                        playerFailed = true
                                                        true
                                                    }
                                                    isPreparing = true
                                                    preparedPlayer.prepareAsync()
                                                }.onFailure {
                                                    isPlaying = false
                                                    releasePlayerAndSurface()
                                                    playerFailed = true
                                                }
                                            }
                                        }

                                        override fun onSurfaceTextureSizeChanged(
                                            surface: SurfaceTexture,
                                            width: Int,
                                            height: Int
                                        ) {
                                            applyAspectFitTransform(tv, videoWidth, videoHeight)
                                        }

                                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                            runCatching {
                                                mediaPlayerRef.value?.setSurface(null)
                                                surfaceRef.value?.release()
                                                surfaceRef.value = null
                                            }
                                            return true
                                        }

                                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                                            hasRenderedFrame = true
                                            if (awaitingFirstFlush.value && !isPlaying) {
                                                awaitingFirstFlush.value = false
                                                val mp = mediaPlayerRef.value
                                                if (mp != null) {
                                                    runCatching {
                                                        if (mp.isPlaying) mp.pause()
                                                        mp.seekTo(positionMs, MediaPlayer.SEEK_CLOSEST)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        if (!hasRenderedFrame) {
                            val preview = initialPreview
                            if (preview != null) {
                                Image(
                                    bitmap = preview.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                CircularProgressIndicator()
                            }
                        }
                    } else {
                        val bmp = fallbackBitmap ?: initialPreview
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (!fallbackDone) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        } else if (!fallbackDone) {
                            CircularProgressIndicator()
                        } else {
                            Text(
                                text = stringResource(R.string.video_frame_unsupported),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = MimeUtils.formatTimestamp(positionMs),
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (!playerFailed && isPrepared) {
                        IconButton(
                            onClick = {
                                val mp = mediaPlayerRef.value ?: return@IconButton
                                awaitingFirstFlush.value = false
                                if (isPlaying) {
                                    runCatching { mp.pause() }
                                    isPlaying = false
                                } else {
                                    runCatching {
                                        if (durationMs > 0L && positionMs >= durationMs - 200L) {
                                            mp.seekTo(0L, MediaPlayer.SEEK_CLOSEST)
                                        }
                                        mp.start()
                                    }
                                    isPlaying = true
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null
                            )
                        }
                    }
                    Text(
                        text = MimeUtils.formatTimestamp(durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Slider(
                    value = positionMs.toFloat().coerceIn(0f, durationMs.coerceAtLeast(1L).toFloat()),
                    onValueChange = {
                        isDraggingSlider = true
                        if (isPlaying) {
                            runCatching { mediaPlayerRef.value?.pause() }
                            isPlaying = false
                        }
                        seekPlayerTo(it.toLong())
                    },
                    onValueChangeFinished = {
                        isDraggingSlider = false
                    },
                    valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    OutlinedButton(onClick = {
                        isDraggingSlider = false
                        seekPlayerTo(positionMs - 5_000L)
                    }) {
                        Text("-5s")
                    }
                    OutlinedButton(onClick = {
                        isDraggingSlider = false
                        seekPlayerTo(positionMs - 1_000L)
                    }) {
                        Text("-1s")
                    }
                    OutlinedButton(onClick = {
                        isDraggingSlider = false
                        seekPlayerTo(positionMs + 1_000L)
                    }) {
                        Text("+1s")
                    }
                    OutlinedButton(onClick = {
                        isDraggingSlider = false
                        seekPlayerTo(positionMs + 5_000L)
                    }) {
                        Text("+5s")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val snapshot = captureCroppedFrame()
                    if (snapshot != null) {
                        VideoFrameLoader.putCached(
                            filePath = filePath,
                            timestampMs = positionMs,
                            source = snapshot,
                            lastModified = lastModified
                        )
                    }
                    onConfirm(positionMs)
                }
            ) {
                Text(stringResource(R.string.video_frame_bind))
            }
        },
        dismissButton = {
            Row {
                if (initialTimestampMs != null) {
                    TextButton(onClick = { onConfirm(null) }) {
                        Text(
                            stringResource(R.string.video_frame_clear),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    )
}
