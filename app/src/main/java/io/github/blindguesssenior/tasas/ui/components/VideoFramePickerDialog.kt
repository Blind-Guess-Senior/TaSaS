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
import kotlinx.coroutines.delay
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
    onDismiss: () -> Unit,
    onConfirm: (Long?) -> Unit
) {
    var durationMs by remember(filePath) { mutableLongStateOf(0L) }
    var positionMs by remember(filePath, initialTimestampMs) {
        mutableLongStateOf(initialTimestampMs ?: 0L)
    }
    var isPrepared by remember(filePath) { mutableStateOf(false) }
    var isPlaying by remember(filePath) { mutableStateOf(false) }
    var hasRenderedFrame by remember(filePath) { mutableStateOf(false) }
    var playerFailed by remember(filePath) { mutableStateOf(false) }
    var fallbackBitmap by remember(filePath) { mutableStateOf<Bitmap?>(null) }
    var fallbackDone by remember(filePath) { mutableStateOf(false) }
    var videoWidth by remember(filePath) { mutableIntStateOf(0) }
    var videoHeight by remember(filePath) { mutableIntStateOf(0) }

    val mediaPlayerRef = remember(filePath) { mutableStateOf<MediaPlayer?>(null) }
    val surfaceRef = remember(filePath) { mutableStateOf<Surface?>(null) }
    val textureViewRef = remember(filePath) { mutableStateOf<TextureView?>(null) }
    val awaitingFirstFlush = remember(filePath) { mutableStateOf(false) }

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

    // Fallback to VideoFrameLoader only when MediaPlayer fails
    LaunchedEffect(playerFailed, filePath, positionMs) {
        if (!playerFailed) return@LaunchedEffect
        if (durationMs == 0L) {
            durationMs = VideoFrameLoader.getDurationMs(filePath)
        }
        delay(80)
        fallbackDone = false
        val bmp = VideoFrameLoader.loadFrame(
            filePath = filePath,
            timestampMs = positionMs,
            maxWidth = 640,
            maxHeight = 360,
            useCache = false
        )
        if (bmp != null) fallbackBitmap = bmp
        fallbackDone = true
    }

    DisposableEffect(filePath) {
        onDispose {
            runCatching {
                mediaPlayerRef.value?.let { mp ->
                    if (mp.isPlaying) mp.stop()
                    mp.release()
                }
            }
            mediaPlayerRef.value = null
            runCatching { surfaceRef.value?.release() }
            surfaceRef.value = null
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
                                            val file = File(filePath)
                                            if (!file.exists() || !file.isFile) {
                                                playerFailed = true
                                                return
                                            }
                                            runCatching {
                                                val surface = Surface(surfaceTexture)
                                                surfaceRef.value = surface
                                                val mp = MediaPlayer()
                                                mediaPlayerRef.value = mp
                                                mp.setSurface(surface)
                                                mp.setVolume(0f, 0f)
                                                mp.isLooping = false
                                                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                                                    mp.setDataSource(pfd.fileDescriptor)
                                                }
                                                mp.setOnVideoSizeChangedListener { _, vw, vh ->
                                                    videoWidth = vw
                                                    videoHeight = vh
                                                    tv.post { applyAspectFitTransform(tv, vw, vh) }
                                                }
                                                mp.setOnPreparedListener { prepared ->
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
                                                    // Kick muted playback briefly until the first frame flushes to Surface
                                                    awaitingFirstFlush.value = true
                                                    runCatching { prepared.start() }
                                                }
                                                mp.setOnCompletionListener {
                                                    isPlaying = false
                                                }
                                                mp.setOnErrorListener { _, _, _ ->
                                                    playerFailed = true
                                                    true
                                                }
                                                mp.prepareAsync()
                                            }.onFailure {
                                                playerFailed = true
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
                            CircularProgressIndicator()
                        }
                    } else {
                        val bmp = fallbackBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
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
                    value = positionMs.toFloat(),
                    onValueChange = {
                        if (isPlaying) {
                            runCatching { mediaPlayerRef.value?.pause() }
                            isPlaying = false
                        }
                        seekPlayerTo(it.toLong())
                    },
                    valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    OutlinedButton(onClick = { seekPlayerTo(positionMs - 5_000L) }) {
                        Text("-5s")
                    }
                    OutlinedButton(onClick = { seekPlayerTo(positionMs - 1_000L) }) {
                        Text("-1s")
                    }
                    OutlinedButton(onClick = { seekPlayerTo(positionMs + 1_000L) }) {
                        Text("+1s")
                    }
                    OutlinedButton(onClick = { seekPlayerTo(positionMs + 5_000L) }) {
                        Text("+5s")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val snapshot = textureViewRef.value?.bitmap ?: fallbackBitmap
                    if (snapshot != null) {
                        VideoFrameLoader.putCached(filePath, positionMs, snapshot)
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
