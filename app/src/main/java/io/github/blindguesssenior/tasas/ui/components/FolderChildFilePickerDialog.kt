package io.github.blindguesssenior.tasas.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale

internal fun resolveFolderDescendant(rootFolder: File, relativePath: String): File? {
    if (relativePath.isEmpty() || File(relativePath).isAbsolute) return null
    return try {
        val root = rootFolder.canonicalFile
        val child = File(root, relativePath).canonicalFile
        val prefix = root.path.trimEnd(File.separatorChar) + File.separator
        child.takeIf { it != root && it.path.startsWith(prefix) }
    } catch (_: IOException) {
        null
    }
}

private data class FolderChildEntry(
    val relativePath: String,
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val mimeType: String
)

@Composable
fun FolderChildFilePickerDialog(
    folderPath: String,
    initialChildPath: String?,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit
) {
    val rootFolder = remember(folderPath) { File(folderPath) }
    var segments by remember(folderPath) { mutableStateOf<List<String>>(emptyList()) }
    val relativeDir = segments.joinToString("/")
    var entries by remember(folderPath, relativeDir) { mutableStateOf<List<FolderChildEntry>?>(null) }
    LaunchedEffect(rootFolder, relativeDir) {
        entries = withContext(Dispatchers.IO) {
            val dir = if (relativeDir.isEmpty()) rootFolder else resolveFolderDescendant(rootFolder, relativeDir)
            dir?.listFiles().orEmpty().mapNotNull { entry ->
                if (entry.name.startsWith('.')) return@mapNotNull null
                val relativePath = if (relativeDir.isEmpty()) entry.name else "$relativeDir/${entry.name}"
                val child = resolveFolderDescendant(rootFolder, relativePath) ?: return@mapNotNull null
                val isDirectory = child.isDirectory
                if (!isDirectory && !child.isFile) return@mapNotNull null
                FolderChildEntry(
                    relativePath, entry.name, child.path, isDirectory,
                    if (isDirectory) 0L else child.length(),
                    if (isDirectory) 0L else child.lastModified(),
                    if (isDirectory) MimeUtils.MIME_DIRECTORY else MimeUtils.detectMimeType(child)
                )
            }.sortedWith(compareBy<FolderChildEntry> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folder_child_section_title)) },
        text = {
            Column {
                val breadcrumbs = listOf(rootFolder.name.ifEmpty { rootFolder.path }) + segments
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    breadcrumbs.forEachIndexed { index, label ->
                        if (index > 0) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        TextButton(onClick = { segments = segments.take(index) }, enabled = index != breadcrumbs.lastIndex) {
                            Text(label, maxLines = 1)
                        }
                    }
                }
                val currentEntries = entries
                if (currentEntries == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    if (segments.isNotEmpty()) {
                        item {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.picker_parent_dir)) },
                                modifier = Modifier.clickable { segments = segments.dropLast(1) }
                            )
                        }
                    }
                    items(currentEntries.orEmpty(), key = { it.relativePath }) { entry ->
                        ListItem(
                            headlineContent = { Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = if (entry.isDirectory) null else {
                                { Text(MimeUtils.formatFileSize(entry.sizeBytes)) }
                            },
                            leadingContent = {
                                if (entry.isDirectory) {
                                    Icon(
                                        Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(40.dp)
                                    )
                                } else {
                                    FileThumbnail(
                                        filePath = entry.path,
                                        mimeType = entry.mimeType,
                                        isMissing = false,
                                        lastModified = entry.lastModified,
                                        modifier = Modifier.size(40.dp)
                                    )
                                }
                            },
                            modifier = Modifier.clickable {
                                if (entry.isDirectory) segments = segments + entry.name
                                else onConfirm(entry.relativePath)
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (initialChildPath != null) {
                TextButton(onClick = { onConfirm(null) }) { Text(stringResource(R.string.folder_child_clear)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
