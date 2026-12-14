package io.github.blindguesssenior.tasas.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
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
import androidx.compose.material.icons.filled.Folder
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ThumbnailCachePolicy
import io.github.blindguesssenior.tasas.util.MimeUtils
import io.github.blindguesssenior.tasas.util.ThumbnailDecodeCache
import io.github.blindguesssenior.tasas.util.ThumbnailDiskCache
import io.github.blindguesssenior.tasas.util.VideoFrameLoader
import io.github.blindguesssenior.tasas.util.thumbnailLastModified
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal object PdfThumbnailCache {
    private val cache = ThumbnailDecodeCache(maxSizeKiB = 24 * 1024)

    fun clearCache() = cache.clear()

    fun get(
        filePath: String,
        pageIndex: Int = 0,
        lastModified: Long = 0L,
        maxWidthPx: Int = 360,
        maxHeightPx: Int = 480
    ): Bitmap? = cache.get(cacheKey(File(filePath), pageIndex, lastModified, maxWidthPx, maxHeightPx))

    suspend fun getPageCount(filePath: String): Int = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.isFile) return@withContext 0
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer -> renderer.pageCount }
            }
        }.getOrDefault(0)
    }

    suspend fun renderPage(
        filePath: String,
        pageIndex: Int = 0,
        lastModified: Long = 0L,
        maxWidthPx: Int = 360,
        maxHeightPx: Int = 480,
        useCache: Boolean = true
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(filePath)
        val safePageIndex = pageIndex.coerceAtLeast(0)
        val key = cacheKey(file, safePageIndex, lastModified, maxWidthPx, maxHeightPx)
        cache.getOrDecode(key, useCache) {
            if (!file.isFile) return@getOrDecode null
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return@getOrDecode null
                    val clampedPage = safePageIndex.coerceIn(0, renderer.pageCount - 1)
                    renderer.openPage(clampedPage).use { page ->
                        val scale = minOf(
                            maxWidthPx.toFloat() / page.width.coerceAtLeast(1),
                            maxHeightPx.toFloat() / page.height.coerceAtLeast(1)
                        )
                        val width = (page.width * scale).toInt().coerceAtLeast(1)
                        val height = (page.height * scale).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(AndroidColor.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    }
                }
            }
        }
    }

    private fun cacheKey(file: File, pageIndex: Int, lastModified: Long, width: Int, height: Int): String =
        "${file.path}@${thumbnailLastModified(file, lastModified)}@p$pageIndex@${width}x$height"
}

@Composable
fun FileThumbnail(
    filePath: String,
    mimeType: String,
    isMissing: Boolean,
    modifier: Modifier = Modifier,
    videoFrameTimestampMs: Long? = null,
    pdfPageIndex: Int? = null,
    lastModified: Long = 0L,
    folderChildRelativePath: String? = null,
    disableDiskCache: Boolean = ThumbnailDiskCache.policy == ThumbnailCachePolicy.DISABLED,
    showVideoOverlay: Boolean = true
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
                    contentDescription = stringResource(R.string.file_missing_suffix),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(28.dp)
                )
            }

            MimeUtils.isDirectory(mimeType) -> {
                FolderThumbnail(filePath, folderChildRelativePath, disableDiskCache)
            }

            MimeUtils.isImage(mimeType) -> {
                val context = LocalContext.current
                val request = remember(context, filePath, lastModified, disableDiskCache) {
                    ImageRequest.Builder(context)
                        .data(File(filePath))
                        .memoryCacheKey("$filePath@$lastModified")
                        .diskCachePolicy(if (disableDiskCache) CachePolicy.DISABLED else CachePolicy.ENABLED)
                        .build()
                }
                AsyncImage(
                    model = request,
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
                if (showVideoOverlay || bmp == null) {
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
                }
                if (videoFrameTimestampMs != null && showVideoOverlay) {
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
                val targetPage = (pdfPageIndex ?: 0).coerceAtLeast(0)
                var pdfBitmap by remember(filePath, targetPage, lastModified) {
                    mutableStateOf(PdfThumbnailCache.get(filePath, targetPage, lastModified))
                }
                LaunchedEffect(filePath, targetPage, lastModified) {
                    if (pdfBitmap == null) {
                        pdfBitmap = PdfThumbnailCache.renderPage(filePath, targetPage, lastModified)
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
                if (pdfPageIndex != null) {
                    Text(
                        text = "P.${pdfPageIndex + 1}",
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


private data class FolderPreview(
    val file: File,
    val displayName: String,
    val mimeType: String,
    val lastModified: Long
)

@Composable
private fun FolderThumbnail(folderPath: String, relativePath: String?, disableDiskCache: Boolean) {
    var preview by remember(folderPath, relativePath) { mutableStateOf<FolderPreview?>(null) }
    LaunchedEffect(folderPath, relativePath) {
        if (relativePath != null) {
            preview = withContext(Dispatchers.IO) {
                val child = resolveFolderDescendant(File(folderPath), relativePath)
                    ?.takeIf { it.isFile } ?: return@withContext null
                FolderPreview(child, File(relativePath).name, MimeUtils.detectMimeType(child), child.lastModified())
            }
        }
    }

    val child = preview
    if (child == null) {
        Icon(
            Icons.Default.Folder,
            contentDescription = stringResource(R.string.item_type_folder),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp)
        )
    } else {
        Box(Modifier.fillMaxSize()) {
            FileThumbnail(
                filePath = child.file.path,
                mimeType = child.mimeType,
                isMissing = false,
                lastModified = child.lastModified,
                disableDiskCache = disableDiskCache,
                modifier = Modifier.fillMaxSize()
            )
            val badge = Modifier.padding(3.dp).clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.72f))
            Icon(
                Icons.Default.Folder,
                contentDescription = stringResource(R.string.item_type_folder),
                tint = Color.White,
                modifier = badge.align(Alignment.TopStart).padding(2.dp).size(12.dp)
            )
            Text(
                text = child.displayName,
                color = Color.White,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = badge.align(Alignment.BottomEnd).padding(horizontal = 3.dp)
            )
        }
    }
}
