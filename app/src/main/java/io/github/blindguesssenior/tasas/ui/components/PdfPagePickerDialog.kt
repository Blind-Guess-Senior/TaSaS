package io.github.blindguesssenior.tasas.ui.components

import android.graphics.Bitmap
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun PdfPagePickerDialog(
    filePath: String,
    tagName: String,
    initialPageIndex: Int?,
    lastModified: Long = 0L,
    onDismiss: () -> Unit,
    onConfirm: (Int?) -> Unit
) {
    var pageCount by remember(filePath) { mutableIntStateOf(-1) }
    var selectedPage by remember(filePath, initialPageIndex) {
        mutableIntStateOf((initialPageIndex ?: 0).coerceAtLeast(0))
    }
    var previewBitmap by remember(filePath) { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember(filePath) { mutableStateOf(true) }

    LaunchedEffect(filePath) {
        val count = PdfThumbnailCache.getPageCount(filePath)
        pageCount = count
        if (count > 0) {
            selectedPage = selectedPage.coerceIn(0, count - 1)
        } else {
            isRendering = false
        }
    }

    LaunchedEffect(filePath, pageCount, selectedPage) {
        if (pageCount <= 0) return@LaunchedEffect
        isRendering = true
        delay(50)
        val bmp = PdfThumbnailCache.renderPage(
            filePath = filePath,
            pageIndex = selectedPage,
            lastModified = lastModified,
            maxWidthPx = 720,
            maxHeightPx = 960,
            useCache = false
        )
        previewBitmap = bmp
        isRendering = false
    }

    fun jumpTo(target: Int) {
        if (pageCount <= 0) return
        selectedPage = target.coerceIn(0, pageCount - 1)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pdf_page_picker_title, tagName)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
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
                    } else if (isRendering || pageCount < 0) {
                        CircularProgressIndicator()
                    } else {
                        Text(
                            text = stringResource(R.string.pdf_page_unsupported),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (pageCount > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pdf_page_label, selectedPage + 1),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = "${selectedPage + 1} / $pageCount",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (pageCount > 1) {
                        Slider(
                            value = selectedPage.toFloat(),
                            onValueChange = { jumpTo(it.roundToInt()) },
                            valueRange = 0f..(pageCount - 1).toFloat(),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            if (pageCount > 10) {
                                OutlinedButton(
                                    onClick = { jumpTo(selectedPage - 10) },
                                    enabled = selectedPage > 0
                                ) {
                                    Text("-10")
                                }
                            }
                            OutlinedButton(
                                onClick = { jumpTo(selectedPage - 1) },
                                enabled = selectedPage > 0
                            ) {
                                Text("-1")
                            }
                            OutlinedButton(
                                onClick = { jumpTo(selectedPage + 1) },
                                enabled = selectedPage < pageCount - 1
                            ) {
                                Text("+1")
                            }
                            if (pageCount > 10) {
                                OutlinedButton(
                                    onClick = { jumpTo(selectedPage + 10) },
                                    enabled = selectedPage < pageCount - 1
                                ) {
                                    Text("+10")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = pageCount > 0,
                onClick = { onConfirm(selectedPage) }
            ) {
                Text(stringResource(R.string.pdf_page_bind))
            }
        },
        dismissButton = {
            Row {
                if (initialPageIndex != null) {
                    TextButton(onClick = { onConfirm(null) }) {
                        Text(
                            stringResource(R.string.pdf_page_clear),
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
