package io.github.blindguesssenior.tasas.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StrictMode
import android.os.storage.StorageManager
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
                "m2ts", "mts", "ts" -> "video/mp2t"
                "m4v" -> "video/x-m4v"
                "mov" -> "video/quicktime"
                "webm" -> "video/webm"
                "flv" -> "video/x-flv"
                "wmv" -> "video/x-ms-wmv"
                "rmvb" -> "video/x-pn-realvideo"
                "vob" -> "video/mpeg"
                "ogv" -> "video/ogg"
                "3gp" -> "video/3gpp"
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

    data class FolderOpenTarget(
        val packageName: String,
        val component: ComponentName,
        val label: String,
        val intent: Intent
    )

    sealed interface FolderOpenResult {
        data object Opened : FolderOpenResult
        data object NoAppFound : FolderOpenResult
        data class ChooseApp(
            val folderName: String,
            val targets: List<FolderOpenTarget>
        ) : FolderOpenResult
    }

    fun resolveFolderOpenTargets(context: Context, folderPath: String): List<FolderOpenTarget> {
        val folder = File(folderPath)
        if (!folder.isDirectory) return emptyList()

        val canonicalFolder = runCatching { folder.canonicalFile }.getOrDefault(folder.absoluteFile)
        val fileUri = Uri.fromFile(canonicalFolder)
        val volumeLocation = resolveStorageVolumeLocation(context, canonicalFolder)
        val safUri: Uri?
        val primaryMime: String?
        if (volumeLocation != null) {
            val (volumeId, relativePath) = volumeLocation
            val isRoot = relativePath.isEmpty()
            safUri = if (isRoot) {
                DocumentsContract.buildRootUri(EXTERNAL_STORAGE_AUTHORITY, volumeId)
            } else {
                DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, "$volumeId:$relativePath")
            }
            primaryMime = if (isRoot) {
                DocumentsContract.Root.MIME_TYPE_ITEM
            } else {
                DocumentsContract.Document.MIME_TYPE_DIR
            }
        } else {
            safUri = null
            primaryMime = null
        }

        val pm = context.packageManager
        val wildcardComponents = HashSet<ComponentName>()
        for (probeUri in listOfNotNull(safUri, fileUri)) {
            val wildcardProbe = Intent(Intent.ACTION_VIEW).setDataAndType(probeUri, WILDCARD_PROBE_MIME)
            for (info in pm.queryIntentActivities(wildcardProbe, 0)) {
                val activityInfo = info.activityInfo ?: continue
                if (!activityInfo.packageName.isNullOrEmpty() && !activityInfo.name.isNullOrEmpty()) {
                    wildcardComponents.add(ComponentName(activityInfo.packageName, activityInfo.name))
                }
            }
        }

        val pathUriString = canonicalFolder.toURI().toString()
        val probes = buildList {
            if (safUri != null && primaryMime != null) add(safUri to primaryMime)
            add(fileUri to "resource/folder")
            add(fileUri to MimeUtils.MIME_DIRECTORY)
            if (safUri != null) {
                add(safUri to "resource/folder")
                add(safUri to MimeUtils.MIME_DIRECTORY)
            }
        }
        val targetsByPackage = LinkedHashMap<String, FolderOpenTarget>()

        for ((probeUri, probeMime) in probes) {
            val probe = Intent(Intent.ACTION_VIEW).setDataAndType(probeUri, probeMime)
            for (info in pm.queryIntentActivities(probe, 0)) {
                val activityInfo = info.activityInfo ?: continue
                val pkg = activityInfo.packageName
                if (pkg.isNullOrEmpty() || pkg == context.packageName || pkg in targetsByPackage) continue
                val component = ComponentName(pkg, activityInfo.name)
                if (component in wildcardComponents) continue
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setComponent(component)
                    setDataAndType(probeUri, probeMime)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (safUri != null) putExtra(DocumentsContract.EXTRA_INITIAL_URI, safUri)
                    putExtra("org.openintents.extra.ABSOLUTE_PATH", canonicalFolder.path)
                    putExtra("$pkg.extra.PATH_URI", pathUriString)
                }
                val label = runCatching { info.loadLabel(pm).toString() }.getOrNull().orEmpty().ifBlank { pkg }
                targetsByPackage[pkg] = FolderOpenTarget(pkg, component, label, intent)
            }
        }
        return targetsByPackage.values.toList()
    }

    fun openFolderExternally(
        context: Context,
        folderPath: String,
        alwaysAsk: Boolean = false
    ): FolderOpenResult {
        val targets = resolveFolderOpenTargets(context, folderPath)
        if (targets.isEmpty()) return FolderOpenResult.NoAppFound
        if (targets.size == 1) {
            return if (launchFolderOpenTarget(context, targets.first())) {
                FolderOpenResult.Opened
            } else {
                FolderOpenResult.NoAppFound
            }
        }

        if (!alwaysAsk) {
            val savedPkg = context.getSharedPreferences(FOLDER_OPENER_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_DEFAULT_FOLDER_PKG, null)
            val preferred = savedPkg?.let { pkg -> targets.firstOrNull { it.packageName == pkg } }
            if (preferred != null && launchFolderOpenTarget(context, preferred)) {
                return FolderOpenResult.Opened
            }
        }

        val folderName = File(folderPath).name.ifEmpty { folderPath }
        return FolderOpenResult.ChooseApp(folderName, targets)
    }

    fun launchFolderOpenTarget(
        context: Context,
        target: FolderOpenTarget,
        rememberAsDefault: Boolean = false
    ): Boolean {
        val launched = if (target.intent.data?.scheme == "file") {
            val previousPolicy = StrictMode.getVmPolicy()
            try {
                StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
                runCatching { context.startActivity(target.intent) }.isSuccess
            } finally {
                StrictMode.setVmPolicy(previousPolicy)
            }
        } else {
            runCatching { context.startActivity(target.intent) }.isSuccess
        }
        if (launched && rememberAsDefault) {
            context.getSharedPreferences(FOLDER_OPENER_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DEFAULT_FOLDER_PKG, target.packageName)
                .apply()
        }
        return launched
    }

    private fun resolveStorageVolumeLocation(context: Context, canonicalFolder: File): Pair<String, String>? {
        val folderPath = canonicalFolder.toPath()
        val storageManager = context.getSystemService(StorageManager::class.java)
        val volume = runCatching { storageManager?.getStorageVolume(canonicalFolder) }.getOrNull()
        val volumeRoot = volume?.directory?.let { runCatching { it.canonicalFile }.getOrDefault(it) }
        val volumeId = when {
            volume == null -> null
            volume.isPrimary -> "primary"
            else -> volume.uuid
        }
        if (volumeRoot != null && !volumeId.isNullOrEmpty()) {
            val rootPath = volumeRoot.toPath()
            if (folderPath.startsWith(rootPath)) {
                val rel = rootPath.relativize(folderPath).toString().replace(File.separatorChar, '/')
                return volumeId to rel
            }
        }

        val primaryRoot = runCatching { Environment.getExternalStorageDirectory().canonicalFile }.getOrNull()
            ?: return null
        val primaryRootPath = primaryRoot.toPath()
        if (!folderPath.startsWith(primaryRootPath)) return null
        val rel = primaryRootPath.relativize(folderPath).toString().replace(File.separatorChar, '/')
        return "primary" to rel
    }

    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private const val WILDCARD_PROBE_MIME = "tasas/wildcard-probe"
    private const val FOLDER_OPENER_PREFS = "tasas_folder_opener"
    private const val KEY_DEFAULT_FOLDER_PKG = "default_pkg"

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
