package io.github.blindguesssenior.tasas.ui.components

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
    var previewBitmap by remember(filePath) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(filePath) { mutableStateOf(true) }

    LaunchedEffect(filePath) {
        durationMs = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(filePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                } finally {
                    retriever.release()
                }
            }.getOrDefault(0L)
        }
        if (durationMs > 0L && positionMs > durationMs) {
            positionMs = durationMs
        }
    }

    LaunchedEffect(filePath, positionMs) {
        delay(80)
        isLoading = true
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(filePath)
                    retriever.getScaledFrameAtTime(
                        positionMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        640,
                        360
                    ) ?: retriever.getFrameAtTime(
                        positionMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    )
                } finally {
                    retriever.release()
                }
            }.getOrNull()
        }
        if (bmp != null) {
            previewBitmap = bmp
        }
        isLoading = false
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
                    val bmp = previewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (isLoading && bmp == null) {
                        CircularProgressIndicator()
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = MimeUtils.formatTimestamp(positionMs),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = MimeUtils.formatTimestamp(durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Slider(
                    value = positionMs.toFloat(),
                    onValueChange = { positionMs = it.toLong() },
                    valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    OutlinedButton(onClick = { positionMs = (positionMs - 5_000L).coerceAtLeast(0L) }) {
                        Text("-5s")
                    }
                    OutlinedButton(onClick = { positionMs = (positionMs - 1_000L).coerceAtLeast(0L) }) {
                        Text("-1s")
                    }
                    OutlinedButton(onClick = { positionMs = (positionMs + 1_000L).coerceAtMost(durationMs) }) {
                        Text("+1s")
                    }
                    OutlinedButton(onClick = { positionMs = (positionMs + 5_000L).coerceAtMost(durationMs) }) {
                        Text("+5s")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(positionMs) }) {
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
