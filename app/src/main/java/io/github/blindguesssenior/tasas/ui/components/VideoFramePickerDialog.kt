package io.github.blindguesssenior.tasas.ui.components

import android.graphics.Bitmap
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.util.MimeUtils
import io.github.blindguesssenior.tasas.util.VideoFrameLoader
import io.github.blindguesssenior.tasas.util.VideoFrameSession
import io.github.blindguesssenior.tasas.util.defaultRepresentativeTimestampsMs
import io.github.blindguesssenior.tasas.util.isNearBlackBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.io.File

private data class FallbackRequest(
    val positionMs: Long,
    val exact: Boolean
)

/**
 * Video frame picker backed by [VideoFramePlayerController] (local Media3 ExoPlayer +
 * DAR-sized SurfaceView + async PixelCopy), with automatic fallback to a warm-reused
 * [VideoFrameSession] when ExoPlayer cannot open, seek, or decode the stream.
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
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var savedPositionMs by rememberSaveable(filePath, initialTimestampMs) {
        mutableLongStateOf(initialTimestampMs ?: 0L)
    }
    var savedMuted by rememberSaveable(filePath) {
        mutableStateOf(true)
    }
    var savedCheckedBlackIntro by rememberSaveable(filePath, initialTimestampMs) {
        mutableStateOf(initialTimestampMs != null)
    }

    val controller = remember(filePath, initialTimestampMs) {
        VideoFramePlayerController(
            context = context.applicationContext,
            filePath = filePath,
            initialTimestampMs = initialTimestampMs,
            initialPositionMs = savedPositionMs,
            initialMuted = savedMuted,
            initialCheckedBlackIntro = savedCheckedBlackIntro,
            scope = scope
        )
    }
    val currentController by rememberUpdatedState(controller)

    var surfaceViewRef by remember(filePath) { mutableStateOf<SurfaceView?>(null) }
    var isConfirming by remember(filePath) { mutableStateOf(false) }

    var initialPreview by remember(filePath, initialTimestampMs, lastModified) {
        mutableStateOf(
            initialTimestampMs?.let {
                VideoFrameLoader.getCached(filePath, it, lastModified = lastModified)
            }
        )
    }
    var showRefiningSpinner by remember(filePath) { mutableStateOf(false) }

    var fallbackPositionMs by rememberSaveable(filePath, initialTimestampMs) {
        mutableLongStateOf(initialTimestampMs ?: 0L)
    }
    var fallbackDurationMs by remember(filePath) { mutableLongStateOf(0L) }
    var fallbackBitmap by remember(filePath) { mutableStateOf<Bitmap?>(null) }
    var fallbackShownExactTs by remember(filePath) { mutableStateOf<Long?>(null) }
    var fallbackBusy by remember(filePath) { mutableStateOf(false) }
    var fallbackAttempted by rememberSaveable(filePath, initialTimestampMs) { mutableStateOf(false) }
    var fallbackActive by remember(filePath) { mutableStateOf(true) }
    val fallbackRequests = remember(filePath) { MutableStateFlow<FallbackRequest?>(null) }

    LaunchedEffect(controller.positionMs, controller.failed) {
        if (!controller.failed) {
            savedPositionMs = controller.positionMs
        }
    }
    LaunchedEffect(controller.isMuted) {
        savedMuted = controller.isMuted
    }
    LaunchedEffect(controller.checkedBlackIntro) {
        savedCheckedBlackIntro = controller.checkedBlackIntro
    }

    DisposableEffect(Unit) {
        VideoFrameLoader.enterInteractive()
        onDispose {
            VideoFrameLoader.exitInteractive()
        }
    }

    DisposableEffect(controller) {
        onDispose {
            controller.release()
        }
    }

    LaunchedEffect(controller, surfaceViewRef) {
        val sv = surfaceViewRef ?: return@LaunchedEffect
        if (sv.holder.surface.isValid) {
            controller.attachSurfaceView(sv)
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> controller.onPause()
                Lifecycle.Event.ON_STOP -> {
                    controller.onStop()
                    fallbackActive = false
                }
                Lifecycle.Event.ON_START -> {
                    controller.onStart(surfaceViewRef)
                    fallbackActive = true
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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

    LaunchedEffect(controller.failed, fallbackActive) {
        if (!controller.failed || !fallbackActive) return@LaunchedEffect
        val session = VideoFrameSession(File(filePath))
        try {
            var pos = if (fallbackAttempted) fallbackPositionMs else controller.positionMs
            val dur = controller.durationMs.takeIf { it > 0L } ?: session.durationMs()
            fallbackDurationMs = dur
            if (initialTimestampMs == null && !fallbackAttempted && pos == 0L && dur > 0L) {
                val candidates = listOf(if (dur >= 2_000L) 1_000L else dur / 4L) +
                    defaultRepresentativeTimestampsMs(dur)
                for (cand in candidates.distinct()) {
                    val probe = session.frameAt(cand, exact = false, maxWidth = 320, maxHeight = 180)
                    pos = cand
                    if (probe != null && !isNearBlackBitmap(probe.bitmap)) {
                        probe.bitmap.recycle()
                        break
                    }
                    probe?.bitmap?.recycle()
                }
            }
            fallbackPositionMs = pos
            fallbackRequests.value = FallbackRequest(pos, exact = true)
            fallbackRequests.filterNotNull().collectLatest { req ->
                fallbackBusy = true
                val result = session.frameAt(req.positionMs, req.exact, maxWidth = 640, maxHeight = 640)
                if (result != null) {
                    fallbackBitmap = result.bitmap
                    fallbackShownExactTs = if (req.exact && result.exact) req.positionMs else null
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
        onDismissRequest = { if (!isConfirming) onDismiss() },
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
                        val dar = controller.displayAspectRatio.coerceIn(0.2f, 5f)
                        val containerAspect = 16f / 9f
                        val surfaceModifier = if (dar >= containerAspect) {
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(dar)
                        } else {
                            Modifier
                                .fillMaxHeight()
                                .aspectRatio(dar)
                        }
                        Box(modifier = surfaceModifier) {
                            AndroidView(
                                factory = { ctx ->
                                    SurfaceView(ctx).also { sv ->
                                        surfaceViewRef = sv
                                        sv.holder.addCallback(object : SurfaceHolder.Callback {
                                            override fun surfaceCreated(holder: SurfaceHolder) {
                                                currentController.attachSurfaceView(sv)
                                            }

                                            override fun surfaceChanged(
                                                holder: SurfaceHolder,
                                                format: Int,
                                                width: Int,
                                                height: Int
                                            ) = Unit

                                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                                currentController.detachSurfaceView(sv)
                                            }
                                        })
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { controller.togglePlay() }) {
                                Icon(
                                    imageVector = if (controller.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = stringResource(
                                        if (controller.isPlaying) R.string.video_frame_pause else R.string.video_frame_play
                                    )
                                )
                            }
                            IconButton(onClick = { controller.toggleMute() }) {
                                Icon(
                                    imageVector = if (controller.isMuted) {
                                        Icons.AutoMirrored.Filled.VolumeOff
                                    } else {
                                        Icons.AutoMirrored.Filled.VolumeUp
                                    },
                                    contentDescription = stringResource(
                                        if (controller.isMuted) R.string.video_frame_unmute else R.string.video_frame_mute
                                    )
                                )
                            }
                        }
                    }
                    Text(
                        text = if (duration > 0L) MimeUtils.formatTimestamp(duration) else "--:--",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Slider(
                    value = position.toFloat().coerceIn(0f, duration.coerceAtLeast(1L).toFloat()),
                    enabled = duration > 0L,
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
                enabled = !isConfirming,
                onClick = {
                    if (isConfirming) return@TextButton
                    isConfirming = true
                    scope.launch {
                        try {
                            val ts: Long
                            val snapshot: Bitmap?
                            if (!controller.failed) {
                                controller.pauseIfPlaying()
                                ts = controller.positionMs
                                snapshot = controller.captureTrustedFrame(maxWidth = 360, maxHeight = 360)
                            } else {
                                ts = fallbackPositionMs
                                snapshot = if (fallbackShownExactTs == ts) fallbackBitmap else null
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
                        } finally {
                            isConfirming = false
                        }
                    }
                }
            ) {
                Text(stringResource(R.string.video_frame_bind))
            }
        },
        dismissButton = {
            Row {
                if (initialTimestampMs != null) {
                    TextButton(enabled = !isConfirming, onClick = { onConfirm(null) }) {
                        Text(
                            stringResource(R.string.video_frame_clear),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(enabled = !isConfirming, onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    )
}
