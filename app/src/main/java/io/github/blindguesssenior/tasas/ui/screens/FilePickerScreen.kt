package io.github.blindguesssenior.tasas.ui.screens

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SubdirectoryArrowLeft
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import io.github.blindguesssenior.tasas.ui.components.FileThumbnail
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class PickerMode {
    IMPORT_FILES,
    RELINK_SINGLE_FILE,
    RELINK_SINGLE_DIRECTORY,
    PICK_DIRECTORY_FOR_RECOVERY,
    PICK_DIRECTORY_FOR_WATCH
}

private data class PickerEntry(
    val file: File,
    val absolutePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val mimeType: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePickerScreen(
    mode: PickerMode,
    onNavigateBack: () -> Unit,
    onFilesPicked: (List<File>, Boolean) -> Unit = { _, _ -> },
    onDirectoryPicked: (File) -> Unit = {}
) {
    val rootStorage = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember { mutableStateOf(rootStorage) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedDirPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    val showFiles = mode == PickerMode.IMPORT_FILES || mode == PickerMode.RELINK_SINGLE_FILE
    var entries by remember { mutableStateOf<List<PickerEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var quickDirs by remember { mutableStateOf<List<Pair<String, File>>>(emptyList()) }

    val canGoUp = currentDir.absolutePath != rootStorage.absolutePath && currentDir.parentFile != null

    BackHandler(enabled = canGoUp) {
        currentDir.parentFile?.let { currentDir = it }
    }

    val internalLabel = stringResource(R.string.picker_internal_storage)
    val breadcrumbs = remember(currentDir, rootStorage, internalLabel) {
        val segments = mutableListOf<Pair<String, File>>()
        val rootPath = rootStorage.absolutePath
        val rel = currentDir.absolutePath.removePrefix(rootPath).trimStart(File.separatorChar)
        segments.add(internalLabel to rootStorage)
        if (rel.isNotEmpty()) {
            var acc = rootStorage
            rel.split(File.separatorChar).filter { it.isNotEmpty() }.forEach { part ->
                acc = File(acc, part)
                segments.add(part to acc)
            }
        }
        segments
    }

    LaunchedEffect(rootStorage) {
        quickDirs = withContext(Dispatchers.IO) {
            listOf(
                "Download" to File(rootStorage, "Download"),
                "Documents" to File(rootStorage, "Documents"),
                "Pictures" to File(rootStorage, "Pictures"),
                "DCIM" to File(rootStorage, "DCIM"),
                "Movies" to File(rootStorage, "Movies")
            ).filter { it.second.exists() && it.second.isDirectory }
        }
    }

    fun toggleSelection(entry: PickerEntry, checked: Boolean) {
        val path = entry.absolutePath
        selectedPaths = if (checked) selectedPaths + path else selectedPaths - path
        if (entry.isDirectory) {
            selectedDirPaths = if (checked) selectedDirPaths + path else selectedDirPaths - path
        }
    }

    fun importSelection(importFoldersAsUnits: Boolean) {
        onFilesPicked(selectedPaths.map(::File), importFoldersAsUnits)
        onNavigateBack()
    }

    LaunchedEffect(currentDir) {
        isLoading = true
        entries = withContext(Dispatchers.IO) {
            val children = currentDir.listFiles().orEmpty()
                .filter { !it.name.startsWith(".") }
            val dirs = children.filter { it.isDirectory }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
                .map { dir ->
                    PickerEntry(
                        file = dir,
                        absolutePath = dir.absolutePath,
                        name = dir.name,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModified = dir.lastModified(),
                        mimeType = ""
                    )
                }
            val files = if (!showFiles) emptyList() else children.filter { it.isFile }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
                .map { file ->
                    PickerEntry(
                        file = file,
                        absolutePath = file.absolutePath,
                        name = file.name,
                        isDirectory = false,
                        sizeBytes = file.length(),
                        lastModified = file.lastModified(),
                        mimeType = MimeUtils.detectMimeType(file)
                    )
                }
            dirs + files
        }
        isLoading = false
    }

    val title = stringResource(
        when (mode) {
            PickerMode.IMPORT_FILES -> R.string.picker_title_import
            PickerMode.RELINK_SINGLE_FILE, PickerMode.RELINK_SINGLE_DIRECTORY -> R.string.picker_title_relink
            PickerMode.PICK_DIRECTORY_FOR_RECOVERY -> R.string.picker_title_recovery
            PickerMode.PICK_DIRECTORY_FOR_WATCH -> R.string.picker_title_watch
        }
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_close)
                        )
                    }
                },
                actions = {
                    if (mode == PickerMode.IMPORT_FILES && !isLoading && entries.isNotEmpty()) {
                        IconButton(onClick = {
                            val allPaths = entries.map { it.absolutePath }.toSet()
                            val allSelected = allPaths.all { it in selectedPaths }
                            val dirPaths = entries.filter { it.isDirectory }.map { it.absolutePath }.toSet()
                            selectedPaths = if (allSelected) selectedPaths - allPaths else selectedPaths + allPaths
                            selectedDirPaths = if (allSelected) selectedDirPaths - dirPaths else selectedDirPaths + dirPaths
                        }) {
                            Icon(
                                Icons.Default.SelectAll,
                                contentDescription = stringResource(R.string.action_select_all)
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            when (mode) {
                PickerMode.IMPORT_FILES -> {
                    if (selectedPaths.isNotEmpty()) {
                        Surface(tonalElevation = 3.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (selectedDirPaths.isNotEmpty()) {
                                    OutlinedButton(onClick = { importSelection(false) }, modifier = Modifier.weight(1f)) {
                                        Text(stringResource(R.string.picker_import_folder_files, selectedPaths.size))
                                    }
                                    Button(onClick = { importSelection(true) }, modifier = Modifier.weight(1f)) {
                                        Text(stringResource(R.string.picker_import_as_folders, selectedPaths.size))
                                    }
                                } else {
                                    Button(onClick = { importSelection(false) }, modifier = Modifier.fillMaxWidth()) {
                                        Icon(Icons.Default.Check, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.picker_import_count, selectedPaths.size))
                                    }
                                }
                            }
                        }
                    }
                }

                PickerMode.RELINK_SINGLE_DIRECTORY,
                PickerMode.PICK_DIRECTORY_FOR_RECOVERY,
                PickerMode.PICK_DIRECTORY_FOR_WATCH -> {
                    Surface(tonalElevation = 3.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Button(
                                onClick = {
                                    onDirectoryPicked(currentDir)
                                    onNavigateBack()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(
                                        when (mode) {
                                            PickerMode.RELINK_SINGLE_DIRECTORY -> R.string.picker_relink_dir
                                            PickerMode.PICK_DIRECTORY_FOR_WATCH -> R.string.picker_watch_dir
                                            else -> R.string.picker_scan_dir
                                        }
                                    )
                                )
                            }
                        }
                    }
                }

                PickerMode.RELINK_SINGLE_FILE -> Unit
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (currentDir.absolutePath == rootStorage.absolutePath && quickDirs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickDirs.forEach { (label, dir) ->
                        AssistChip(
                            onClick = { currentDir = dir },
                            label = { Text(label) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                breadcrumbs.forEachIndexed { index, (label, dir) ->
                    if (index > 0) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    TextButton(
                        onClick = { currentDir = dir },
                        enabled = index != breadcrumbs.lastIndex
                    ) {
                        Text(
                            text = label,
                            color = if (index == breadcrumbs.lastIndex) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                }
            }
            HorizontalDivider()

            LazyColumn(modifier = Modifier.fillMaxSize()) {
                if (canGoUp) {
                    item(key = "__parent__") {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.picker_parent_dir)) },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Default.SubdirectoryArrowLeft,
                                    contentDescription = stringResource(R.string.picker_parent_dir),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                            },
                            modifier = Modifier.clickable {
                                currentDir.parentFile?.let { currentDir = it }
                            }
                        )
                    }
                }

                items(entries, key = { it.absolutePath }) { entry ->
                    if (entry.isDirectory) {
                        val isChecked = entry.absolutePath in selectedPaths
                        ListItem(
                            headlineContent = {
                                Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                            },
                            trailingContent = if (mode == PickerMode.IMPORT_FILES) {
                                {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { toggleSelection(entry, it) }
                                    )
                                }
                            } else {
                                null
                            },
                            modifier = Modifier.clickable { currentDir = entry.file }
                        )
                    } else if (showFiles) {
                        val isChecked = entry.absolutePath in selectedPaths
                        ListItem(
                            headlineContent = {
                                Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Text(
                                    text = MimeUtils.formatFileSize(entry.sizeBytes),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            leadingContent = {
                                FileThumbnail(
                                    filePath = entry.absolutePath,
                                    mimeType = entry.mimeType,
                                    isMissing = false,
                                    lastModified = entry.lastModified,
                                    modifier = Modifier.size(44.dp)
                                )
                            },
                            trailingContent = if (mode == PickerMode.IMPORT_FILES) {
                                {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { toggleSelection(entry, it) }
                                    )
                                }
                            } else {
                                null
                            },
                            modifier = Modifier.clickable {
                                when (mode) {
                                    PickerMode.IMPORT_FILES -> {
                                        toggleSelection(entry, !isChecked)
                                    }

                                    PickerMode.RELINK_SINGLE_FILE -> {
                                        onFilesPicked(listOf(entry.file), false)
                                        onNavigateBack()
                                    }

                                    PickerMode.RELINK_SINGLE_DIRECTORY,
                                    PickerMode.PICK_DIRECTORY_FOR_RECOVERY,
                                    PickerMode.PICK_DIRECTORY_FOR_WATCH -> Unit
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
