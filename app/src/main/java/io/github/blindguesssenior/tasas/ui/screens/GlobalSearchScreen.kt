package io.github.blindguesssenior.tasas.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.GlobalSearchHit
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.ui.components.FileThumbnail
import io.github.blindguesssenior.tasas.ui.viewmodel.GlobalSearchState
import io.github.blindguesssenior.tasas.util.FileActions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchScreen(
    searchState: GlobalSearchState,
    allGlobalTags: List<TagItem>,
    hits: List<GlobalSearchHit>,
    onNavigateBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onToggleTag: (Long) -> Unit,
    onToggleMode: () -> Unit,
    onJumpToWorkspace: (Long) -> Unit
) {
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("跨工作区全局搜索") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = searchState.query,
                onValueChange = onQueryChange,
                placeholder = { Text("搜索所有工作区的文件名或工作区名…") },
                singleLine = true,
                trailingIcon = {
                    if (searchState.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "清空")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (searchState.selectedTagIds.size >= 2) {
                    FilterChip(
                        selected = true,
                        onClick = onToggleMode,
                        label = {
                            Text(if (searchState.filterMode == FilterMode.AND) "模式: AND" else "模式: OR")
                        }
                    )
                }
                allGlobalTags.forEach { tag ->
                    val selected = tag.id in searchState.selectedTagIds
                    FilterChip(
                        selected = selected,
                        onClick = { onToggleTag(tag.id) },
                        label = { Text("${tag.name} (${tag.fileCount})") },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Color(tag.colorArgb))
                            )
                        }
                    )
                }
            }

            HorizontalDivider()

            if (hits.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "未找到匹配的文件",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(hits, key = { "${it.workspaceId}_${it.file.id}" }) { hit ->
                        ListItem(
                            leadingContent = {
                                FileThumbnail(
                                    filePath = hit.file.filePath,
                                    mimeType = hit.file.mimeType,
                                    isMissing = hit.file.isMissing,
                                    modifier = Modifier.size(48.dp)
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = hit.file.displayName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = hit.workspaceName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                    if (hit.file.tags.isNotEmpty()) {
                                        TagPillsRow(tags = hit.file.tags)
                                    }
                                }
                            },
                            trailingContent = {
                                TextButton(onClick = {
                                    onJumpToWorkspace(hit.workspaceId)
                                    onNavigateBack()
                                }) {
                                    Text("进入区")
                                }
                            },
                            modifier = Modifier.clickable {
                                if (!hit.file.isMissing) {
                                    FileActions.openWithDefaultApp(
                                        context,
                                        hit.file.filePath,
                                        hit.file.mimeType
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
