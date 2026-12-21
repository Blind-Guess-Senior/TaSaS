package io.github.blindguesssenior.tasas.ui.components

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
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
import io.github.blindguesssenior.tasas.util.VideoFrameSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import java.io.File

private data class FallbackRequest(
    val positionMs: Long,
    val exact: Boolean
)

/**
 * Video frame picker backed by [VideoFramePlayerController] (hardware MediaPlayer + TextureView),
 * with automatic fallback to a stateful [VideoFrameSession] when MediaPlayer cannot open or
 * render the stream.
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
    val controller = remember(filePath) {
        VideoFramePlayerController(filePath, initialTimestampMs, scope)
    }

    var initialPreview by remember(filePath, initialTimestampMs, lastModified) {
        mutableStateOf(
            initialTimestampMs?.let {
                VideoFrameLoader.getCached(filePath, it, lastModified = lastModified)
            }
        )
    }
    var showRefiningSpinner by remember(filePath) { mutableStateOf(false) }

    var fallbackPositionMs by remember(filePath, initialTimestampMs) {
        mutableLongStateOf(initialTimestampMs ?: 0L)
    }
    var fallbackDurationMs by remember(filePath) { mutableLongStateOf(0L) }
    var fallbackBitmap by remember(filePath) { mutableStateOf<Bitmap?>(null) }
    var fallbackShown by remember(filePath) { mutableStateOf<FallbackRequest?>(null) }
    var fallbackBusy by remember(filePath) { mutableStateOf(false) }
    var fallbackAttempted by remember(filePath) { mutableStateOf(false) }
    val fallbackRequests = remember(filePath) { MutableStateFlow<FallbackRequest?>(null) }

    DisposableEffect(filePath) {
        VideoFrameLoader.enterInteractive()
        onDispose {
            controller.release()
            VideoFrameLoader.exitInteractive()
        }
    }

    LaunchedEffect(filePath, initialTimestampMs, lastModified, controller.hasRenderedFrame, controller.failed) {
        if (initialTimestampMs != null && initialPreview == null && !controller.hasRenderedFrame && !controller.failed) {
            initialPreview = VideoFrameLoader.loadCachedOnly(
                filePath = filePath,
                timestampMs = initialTimestampMs,
                lastModified = lastModified
            )
        }
    }

    LaunchedEffect(controller.isRefining) {
        if (!controller.isRefining) {
            showRefiningSpinner = false
        } else {
            delay(150L)
            showRefiningSpinner = true
        }
    }

    LaunchedEffect(controller.failed) {
        if (!controller.failed) return@LaunchedEffect
        val session = VideoFrameSession(File(filePath))
        try {
            var pos = controller.positionMs
            val dur = controller.durationMs.takeIf { it > 0L } ?: session.durationMs()
            fallbackDurationMs = dur
            if (initialTimestampMs == null && pos == 0L && dur > 0L) {
                pos = if (dur >= 2_000L) 1_000L else dur / 4L
            }
            fallbackPositionMs = pos
            fallbackRequests.value = FallbackRequest(pos, exact = true)
            fallbackRequests.filterNotNull().collect { req ->
                fallbackBusy = true
                session.frameAt(req.positionMs, req.exact, maxWidth = 640, maxHeight = 360)?.let { bmp ->
                    fallbackBitmap = bmp
                    fallbackShown = req
                }
                fallbackBusy = false
                fallbackAttempted = true
            }
        } finally {
            session.close()
        }
    }

    val position = if (controller.failed) fallbackPositionMs else controller.positionMs
    val duration = if (controller.failed) fallbackDurationMs else controller.durationMs

    fun stepBy(deltaMs: Long) {
        if (!controller.failed) {
            controller.step(deltaMs)
        } else {
            val raw = fallbackPositionMs + deltaMs
            val clamped = if (fallbackDurationMs > 0L) raw.coerceIn(0L, fallbackDurationMs) else raw.coerceAtLeast(0L)
            fallbackPositionMs = clamped
            fallbackRequests.value = FallbackRequest(clamped, exact = true)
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
                    if (!controller.failed) {
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).also { tv ->
                                    controller.textureView = tv
                                    tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(
                                            surfaceTexture: SurfaceTexture,
                                            width: Int,
                                            height: Int
                                        ) {
                                            controller.attach(surfaceTexture)
                                        }

                                        override fun onSurfaceTextureSizeChanged(
                                            surface: SurfaceTexture,
                                            width: Int,
                                            height: Int
                                        ) {
                                            controller.applyAspectFit()
                                        }

                                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                            controller.onSurfaceDestroyed()
                                            return true
                                        }

                                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                                            controller.onSurfaceUpdated()
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        if (!controller.hasRenderedFrame) {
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
                        } else if (showRefiningSpinner) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .size(18.dp),
                                strokeWidth = 2.dp
                            )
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
                            if (fallbackBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        } else if (!fallbackAttempted) {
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
                        text = MimeUtils.formatTimestamp(position),
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (!controller.failed && controller.isPrepared) {
                        IconButton(onClick = { controller.togglePlay() }) {
                            Icon(
                                imageVector = if (controller.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null
                            )
                        }
                    }
                    Text(
                        text = MimeUtils.formatTimestamp(duration),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Slider(
                    value = position.toFloat().coerceIn(0f, duration.coerceAtLeast(1L).toFloat()),
                    onValueChange = { value ->
                        val target = value.toLong()
                        if (!controller.failed) {
                            controller.scrubTo(target)
                        } else {
                            fallbackPositionMs = target
                            fallbackRequests.value = FallbackRequest(target, exact = false)
                        }
                    },
                    onValueChangeFinished = {
                        if (!controller.failed) {
                            controller.endScrub()
                        } else {
                            fallbackRequests.value = FallbackRequest(fallbackPositionMs, exact = true)
                        }
                    },
                    valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    OutlinedButton(onClick = { stepBy(-5_000L) }) { Text("-5s") }
                    OutlinedButton(onClick = { stepBy(-1_000L) }) { Text("-1s") }
                    OutlinedButton(onClick = { stepBy(1_000L) }) { Text("+1s") }
                    OutlinedButton(onClick = { stepBy(5_000L) }) { Text("+5s") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val ts: Long
                    val snapshot: Bitmap?
                    if (!controller.failed) {
                        controller.pauseIfPlaying()
                        ts = controller.positionMs
                        snapshot = controller.captureTrustedFrame()
                    } else {
                        ts = fallbackPositionMs
                        snapshot = if (fallbackShown == FallbackRequest(ts, exact = true)) {
                            fallbackBitmap
                        } else {
                            null
                        }
                    }
                    if (snapshot != null) {
                        VideoFrameLoader.putCached(
                            filePath = filePath,
                            timestampMs = ts,
                            source = snapshot,
                            lastModified = lastModified
                        )
                    }
                    onConfirm(ts)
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
