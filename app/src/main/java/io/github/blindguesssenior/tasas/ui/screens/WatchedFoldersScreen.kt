package io.github.blindguesssenior.tasas.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.local.entity.WatchedFolderEntity
import io.github.blindguesssenior.tasas.data.repository.WatchedFolderMode
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchedFoldersScreen(
    workspaceName: String,
    folders: List<WatchedFolderEntity>,
    isBusy: Boolean,
    onNavigateBack: () -> Unit,
    onAddFolder: () -> Unit,
    onSyncNow: () -> Unit,
    onSetEnabled: (Long, Boolean) -> Unit,
    onSetRecursive: (Long, Boolean) -> Unit,
    onSetWatchMode: (Long, WatchedFolderMode) -> Unit,
    onDelete: (Long) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.watched_folders_title, workspaceName),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (folders.isNotEmpty()) {
                        IconButton(onClick = onSyncNow, enabled = !isBusy) {
                            Icon(
                                Icons.Default.Sync,
                                contentDescription = stringResource(R.string.watched_folders_sync_now)
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddFolder) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = stringResource(R.string.watched_folders_add)
                )
            }
        }
    ) { innerPadding ->
        if (folders.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.watched_folders_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(folders, key = { it.id }) { folder ->
                    WatchedFolderCard(
                        folder = folder,
                        onSetEnabled = { onSetEnabled(folder.id, it) },
                        onSetRecursive = { onSetRecursive(folder.id, it) },
                        onSetWatchMode = { onSetWatchMode(folder.id, it) },
                        onDelete = { onDelete(folder.id) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatchedFolderCard(
    folder: WatchedFolderEntity,
    onSetEnabled: (Boolean) -> Unit,
    onSetRecursive: (Boolean) -> Unit,
    onSetWatchMode: (WatchedFolderMode) -> Unit,
    onDelete: () -> Unit
) {
    val mode = WatchedFolderMode.fromCode(folder.watchMode)
    val dirName = File(folder.folderPath).name.ifBlank { folder.folderPath }
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = dirName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = folder.folderPath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = folder.enabled,
                    onCheckedChange = onSetEnabled
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WatchedFolderMode.entries.forEach { option ->
                        val label = when (option) {
                            WatchedFolderMode.FILES -> R.string.watched_folders_mode_files
                            WatchedFolderMode.FOLDERS -> R.string.watched_folders_mode_folders
                        }
                        FilterChip(
                            selected = mode == option,
                            onClick = { if (mode != option) onSetWatchMode(option) },
                            label = { Text(stringResource(label)) }
                        )
                    }
                    if (mode == WatchedFolderMode.FILES) {
                        FilterChip(
                            selected = folder.recursive,
                            onClick = { onSetRecursive(!folder.recursive) },
                            label = { Text(stringResource(R.string.watched_folders_recursive)) }
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
