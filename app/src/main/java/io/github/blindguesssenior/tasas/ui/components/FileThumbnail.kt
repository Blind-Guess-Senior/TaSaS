package io.github.blindguesssenior.tasas.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.blindguesssenior.tasas.util.MimeUtils
import io.github.blindguesssenior.tasas.util.VideoFrameLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal object PdfThumbnailCache {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun clearCache() {
        cache.evictAll()
    }

    fun get(filePath: String, lastModified: Long = 0L): Bitmap? =
        cache.get("$filePath@$lastModified")

    suspend fun renderFirstPage(
        filePath: String,
        lastModified: Long = 0L,
        maxWidthPx: Int = 360,
        maxHeightPx: Int = 480
    ): Bitmap? =
        withContext(Dispatchers.IO) {
            val file = File(filePath)
            val effectiveMod = if (lastModified > 0L) lastModified else file.lastModified()
            val key = "$filePath@$effectiveMod"
            cache.get(key)?.let { return@withContext it }
            if (!file.exists() || !file.isFile) return@withContext null
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (renderer.pageCount <= 0) return@runCatching null
                        renderer.openPage(0).use { page ->
                            val scale = minOf(
                                maxWidthPx.toFloat() / page.width.coerceAtLeast(1),
                                maxHeightPx.toFloat() / page.height.coerceAtLeast(1)
                            )
                            val width = (page.width * scale).toInt().coerceAtLeast(1)
                            val height = (page.height * scale).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(AndroidColor.WHITE)
                            page.render(
                                bitmap,
                                null,
                                null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            )
                            cache.put(key, bitmap)
                            bitmap
                        }
                    }
                }
            }.getOrNull()
        }
}

@Composable
fun FileThumbnail(
    filePath: String,
    mimeType: String,
    isMissing: Boolean,
    modifier: Modifier = Modifier,
    videoFrameTimestampMs: Long? = null,
    lastModified: Long = 0L
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        when {
            isMissing -> {
                Icon(
                    imageVector = Icons.Default.BrokenImage,
                    contentDescription = "Missing file",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(28.dp)
                )
            }

            MimeUtils.isImage(mimeType) -> {
                AsyncImage(
                    model = File(filePath),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            MimeUtils.isVideo(mimeType) -> {
                var videoBitmap by remember(filePath, videoFrameTimestampMs, lastModified) {
                    mutableStateOf(
                        VideoFrameLoader.getCached(
                            filePath = filePath,
                            timestampMs = videoFrameTimestampMs,
                            lastModified = lastModified
                        )
                    )
                }
                LaunchedEffect(filePath, videoFrameTimestampMs, lastModified) {
                    if (videoBitmap == null) {
                        videoBitmap = VideoFrameLoader.loadFrame(
                            filePath = filePath,
                            timestampMs = videoFrameTimestampMs,
                            lastModified = lastModified
                        )
                    }
                }
                val bmp = videoBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = if (bmp != null) 0.18f else 0f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircleOutline,
                        contentDescription = "Video",
                        tint = if (bmp != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(26.dp)
                    )
                }
                if (videoFrameTimestampMs != null) {
                    Text(
                        text = MimeUtils.formatTimestamp(videoFrameTimestampMs),
                        color = Color.White,
                        fontSize = 9.sp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }

            MimeUtils.isPdf(mimeType) -> {
                var pdfBitmap by remember(filePath, lastModified) {
                    mutableStateOf(PdfThumbnailCache.get(filePath, lastModified))
                }
                LaunchedEffect(filePath, lastModified) {
                    if (pdfBitmap == null) {
                        pdfBitmap = PdfThumbnailCache.renderFirstPage(filePath, lastModified)
                    }
                }
                val bmp = pdfBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "PDF preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PictureAsPdf,
                        contentDescription = "PDF",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            MimeUtils.isAudio(mimeType) -> {
                Icon(
                    imageVector = Icons.Default.AudioFile,
                    contentDescription = "Audio",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }

            mimeType.startsWith("text/") -> {
                Icon(
                    imageVector = Icons.Default.Description,
                    contentDescription = "Document",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }

            else -> {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = "File",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}
