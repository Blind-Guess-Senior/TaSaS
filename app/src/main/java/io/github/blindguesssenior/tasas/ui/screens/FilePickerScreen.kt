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
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

    val canGoUp = currentDir.absolutePath != rootStorage.absolutePath && currentDir.parentFile != null

    // Intercept system back button to go up one directory first
    BackHandler(enabled = canGoUp) {
        currentDir.parentFile?.let { currentDir = it }
    }

    val breadcrumbs = remember(currentDir, rootStorage) {
        val segments = mutableListOf<Pair<String, File>>()
        val rootPath = rootStorage.absolutePath
        val rel = currentDir.absolutePath.removePrefix(rootPath).trimStart(File.separatorChar)
        segments.add("内部存储" to rootStorage)
        if (rel.isNotEmpty()) {
            var acc = rootStorage
            rel.split(File.separatorChar).filter { it.isNotEmpty() }.forEach { part ->
                acc = File(acc, part)
                segments.add(part to acc)
            }
        }
        segments
    }

    val entries = remember(currentDir) {
        val children = currentDir.listFiles().orEmpty()
            .filter { !it.name.startsWith(".") }
        val dirs = children.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        val files = children.filter { it.isFile }.sortedBy { it.name.lowercase() }
        dirs + files
    }

    val selectedCountSummary = remember(selectedPaths) {
        var dirCount = 0
        var fileCount = 0
        selectedPaths.forEach { path ->
            val f = File(path)
            if (f.isDirectory) dirCount++ else fileCount++
        }
        buildList {
            if (fileCount > 0) add("$fileCount 个文件")
            if (dirCount > 0) add("$dirCount 个文件夹")
        }.joinToString("、")
    }

    val quickDirs = remember(rootStorage) {
        listOf(
            "Download" to File(rootStorage, "Download"),
            "Documents" to File(rootStorage, "Documents"),
            "Pictures" to File(rootStorage, "Pictures"),
            "DCIM" to File(rootStorage, "DCIM"),
            "Movies" to File(rootStorage, "Movies")
        ).filter { it.second.exists() && it.second.isDirectory }
    }

    val title = when (mode) {
        PickerMode.IMPORT_FILES -> "导入文件或文件夹"
        PickerMode.RELINK_SINGLE_FILE -> "选择文件重新关联"
        PickerMode.PICK_DIRECTORY_FOR_RECOVERY -> "选择要扫描的目录"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "关闭")
                    }
                },
                actions = {
                    if (mode == PickerMode.IMPORT_FILES && entries.isNotEmpty()) {
                        IconButton(onClick = {
                            val allPaths = entries.map { it.absolutePath }.toSet()
                            val allSelected = allPaths.all { it in selectedPaths }
                            selectedPaths = if (allSelected) {
                                selectedPaths - allPaths
                            } else {
                                selectedPaths + allPaths
                            }
                        }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "全选当前目录")
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                when (mode) {
                    PickerMode.IMPORT_FILES -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (selectedPaths.isEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        onFilesPicked(listOf(currentDir))
                                        onNavigateBack()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("导入当前文件夹内全部文件")
                                }
                            } else {
                                Button(
                                    onClick = {
                                        onFilesPicked(selectedPaths.map { File(it) })
                                        onNavigateBack()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("导入已选（$selectedCountSummary）")
                                }
                            }
                        }
                    }

                    PickerMode.PICK_DIRECTORY_FOR_RECOVERY -> {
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
                                Text("扫描此目录找回缺失文件")
                            }
                        }
                    }

                    PickerMode.RELINK_SINGLE_FILE -> Unit
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Quick directory shortcuts when at root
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

            // Interactive breadcrumb bar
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
                            headlineContent = { Text(".. 返回上一级") },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Default.SubdirectoryArrowLeft,
                                    contentDescription = "返回上一级",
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
                            supportingContent = if (mode == PickerMode.IMPORT_FILES) {
                                { Text("文件夹（勾选可整夹导入）", style = MaterialTheme.typography.bodySmall) }
                            } else {
                                null
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = "文件夹",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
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
