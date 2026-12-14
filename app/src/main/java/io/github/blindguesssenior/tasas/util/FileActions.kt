package io.github.blindguesssenior.tasas.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File
import java.util.Locale

object MimeUtils {
    const val MIME_DIRECTORY = "inode/directory"

    fun detectMimeType(file: File): String {
        val ext = file.extension.lowercase(Locale.ROOT)
        if (ext.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (ext) {
                "md", "markdown" -> "text/markdown"
                "mkv" -> "video/x-matroska"
                "webp" -> "image/webp"
                "flac" -> "audio/flac"
                "epub" -> "application/epub+zip"
                else -> "application/octet-stream"
            }
    }

    fun isImage(mimeType: String): Boolean = mimeType.startsWith("image/")
    fun isVideo(mimeType: String): Boolean = mimeType.startsWith("video/")
    fun isAudio(mimeType: String): Boolean = mimeType.startsWith("audio/")
    fun isPdf(mimeType: String): Boolean = mimeType == "application/pdf"
    fun isDirectory(mimeType: String): Boolean = mimeType == MIME_DIRECTORY

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatTimestamp(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}

object FileActions {
    fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

    fun createAllFilesAccessIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            "package:${context.packageName}".toUri()
        )
    }

    fun openWithDefaultApp(
        context: Context,
        filePath: String,
        mimeType: String,
        alwaysAsk: Boolean = false
    ): Boolean {
        val file = File(filePath)
        if (!file.exists()) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (alwaysAsk) {
                context.startActivity(Intent.createChooser(intent, file.name))
            } else {
                context.startActivity(intent)
            }
            true
        }.getOrDefault(false)
    }

    fun openFolderExternally(context: Context, folderPath: String, alwaysAsk: Boolean = false): Boolean {
        val folder = File(folderPath)
        if (!folder.isDirectory) return false

        fun open(uri: Uri, mimeType: String): Boolean {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val launchIntent = if (alwaysAsk) {
                if (intent.resolveActivity(context.packageManager) == null) return false
                Intent.createChooser(intent, folder.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } else {
                intent
            }
            return runCatching { context.startActivity(launchIntent) }.isSuccess
        }

        val documentMimeType = DocumentsContract.Document.MIME_TYPE_DIR
        val relativePath = runCatching {
            val externalRoot = Environment.getExternalStorageDirectory().canonicalFile.toPath()
            val folderLocation = folder.canonicalFile.toPath()
            folderLocation.takeIf { it.startsWith(externalRoot) }?.let { externalRoot.relativize(it).toString() }
        }.getOrNull()
        if (relativePath != null) {
            val documentUri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents", "primary:$relativePath"
            )
            if (open(documentUri, documentMimeType)) return true
        }

        val providerUri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", folder)
        }.getOrNull() ?: return false
        return open(providerUri, "resource/folder") || open(providerUri, documentMimeType)
    }

    fun shareFile(context: Context, filePath: String, mimeType: String): Boolean {
        val file = File(filePath)
        if (!file.exists()) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, file.name))
            true
        }.getOrDefault(false)
    }
}
