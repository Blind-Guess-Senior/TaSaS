package io.github.blindguesssenior.tasas.ui.screens

import android.os.Environment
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
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.ui.components.FileThumbnail
import io.github.blindguesssenior.tasas.util.MimeUtils
import java.io.File

enum class PickerMode {
    IMPORT_FILES,
    RELINK_SINGLE_FILE,
    PICK_DIRECTORY_FOR_RECOVERY
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePickerScreen(
    mode: PickerMode,
    onNavigateBack: () -> Unit,
    onFilesPicked: (List<File>) -> Unit,
    onDirectoryPicked: (File) -> Unit = {}
) {
    val rootStorage = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember { mutableStateOf(rootStorage) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    val entries = remember(currentDir) {
        val children = currentDir.listFiles().orEmpty()
            .filter { !it.name.startsWith(".") }
        val dirs = children.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        val files = children.filter { it.isFile }.sortedBy { it.name.lowercase() }
        dirs + files
    }

    val currentDirFiles = remember(entries) { entries.filter { it.isFile } }

    val quickDirs = remember(rootStorage) {
        listOf("Internal", "Download", "Documents", "Pictures", "DCIM", "Movies")
            .map { name ->
                val dir = if (name == "Internal") rootStorage else File(rootStorage, name)
                name to dir
            }
            .filter { it.second.exists() && it.second.isDirectory }
    }

    val title = when (mode) {
        PickerMode.IMPORT_FILES -> "选择文件导入 (${selectedPaths.size})"
        PickerMode.RELINK_SINGLE_FILE -> "选择新文件重新关联"
        PickerMode.PICK_DIRECTORY_FOR_RECOVERY -> "选择扫描找回目录"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (currentDir.absolutePath != rootStorage.absolutePath && currentDir.parentFile != null) {
                        IconButton(onClick = { currentDir = currentDir.parentFile!! }) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "上级目录")
                        }
                    }
                    if (mode == PickerMode.IMPORT_FILES && currentDirFiles.isNotEmpty()) {
                        IconButton(onClick = {
                            val dirFilePaths = currentDirFiles.map { it.absolutePath }.toSet()
                            val allSelected = dirFilePaths.all { it in selectedPaths }
                            selectedPaths = if (allSelected) {
                                selectedPaths - dirFilePaths
                            } else {
                                selectedPaths + dirFilePaths
                            }
                        }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "全选当前目录文件")
                        }
                    }
                }
            )
        },
        bottomBar = {
            when (mode) {
                PickerMode.IMPORT_FILES -> {
                    if (selectedPaths.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(
                                onClick = {
                                    onFilesPicked(selectedPaths.map { File(it) })
                                    onNavigateBack()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("导入 ${selectedPaths.size} 个文件")
                            }
                        }
                    }
                }

                PickerMode.PICK_DIRECTORY_FOR_RECOVERY -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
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
                            Text("扫描此目录找回缺失文件")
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

            Text(
                text = currentDir.absolutePath.removePrefix(rootStorage.absolutePath).ifEmpty { "/" },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            HorizontalDivider()

            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(entries, key = { it.absolutePath }) { entry ->
                    if (entry.isDirectory) {
                        ListItem(
                            headlineContent = {
                                Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = "Folder",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                            },
                            modifier = Modifier.clickable { currentDir = entry }
                        )
                    } else if (mode != PickerMode.PICK_DIRECTORY_FOR_RECOVERY) {
                        val isChecked = entry.absolutePath in selectedPaths
                        val mime = remember(entry.absolutePath) { MimeUtils.detectMimeType(entry) }
                        ListItem(
                            headlineContent = {
                                Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Text(
                                    text = MimeUtils.formatFileSize(entry.length()),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            leadingContent = {
                                FileThumbnail(
                                    filePath = entry.absolutePath,
                                    mimeType = mime,
                                    isMissing = false,
                                    modifier = Modifier.size(44.dp)
                                )
                            },
                            trailingContent = if (mode == PickerMode.IMPORT_FILES) {
                                {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            selectedPaths = if (checked) {
                                                selectedPaths + entry.absolutePath
                                            } else {
                                                selectedPaths - entry.absolutePath
                                            }
                                        }
                                    )
                                }
                            } else {
                                null
                            },
                            modifier = Modifier.clickable {
                                when (mode) {
                                    PickerMode.IMPORT_FILES -> {
                                        selectedPaths = if (isChecked) {
                                            selectedPaths - entry.absolutePath
                                        } else {
                                            selectedPaths + entry.absolutePath
                                        }
                                    }

                                    PickerMode.RELINK_SINGLE_FILE -> {
                                        onFilesPicked(listOf(entry))
                                        onNavigateBack()
                                    }

                                    PickerMode.PICK_DIRECTORY_FOR_RECOVERY -> Unit
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
