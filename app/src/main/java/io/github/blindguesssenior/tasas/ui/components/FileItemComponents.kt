package io.github.blindguesssenior.tasas.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import io.github.blindguesssenior.tasas.ui.components.FileThumbnail
import io.github.blindguesssenior.tasas.ui.screens.LibraryAction
import io.github.blindguesssenior.tasas.util.FileActions
import io.github.blindguesssenior.tasas.util.MimeUtils

internal fun resolveActiveVideoFrameMs(
    tags: List<TagItem>,
    matchesFilter: (TagItem) -> Boolean
): Long? = tags.firstOrNull { it.timestampMs != null && matchesFilter(it) }?.timestampMs

internal fun resolveActivePdfPageIndex(
    tags: List<TagItem>,
    matchesFilter: (TagItem) -> Boolean
): Int? = tags.firstOrNull { it.pageIndex != null && matchesFilter(it) }?.pageIndex

@Composable
internal fun FileNameText(
    file: FileItem,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current
) {
    Text(
        text = file.displayName,
        modifier = modifier,
        style = style,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        color = if (file.isMissing) MaterialTheme.colorScheme.error else Color.Unspecified
    )
}

@Composable
internal fun FileMetadataText(file: FileItem, workspaceName: String? = null) {
    val missingLabel = if (file.isMissing) stringResource(R.string.file_missing_suffix) else null
    Text(
        text = listOfNotNull(workspaceName, MimeUtils.formatFileSize(file.sizeBytes), missingLabel)
            .joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = if (file.isMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryFileItem(
    file: FileItem,
    viewMode: ViewMode,
    selectedTagIds: Set<Long>,
    groupsById: Map<Long, ColorGroupItem>,
    wallpaperTagColors: Boolean,
    selected: Boolean,
    inSelectionMode: Boolean,
    tapAction: FileTapAction,
    alwaysAskOpen: Boolean,
    onAction: (LibraryAction) -> Unit,
    onEditTags: (Long) -> Unit,
    onAddToOtherWorkspace: (Long) -> Unit,
    onRelink: (Long) -> Unit
) {
    val context = LocalContext.current
    val activeFrameMs = remember(file.tags, selectedTagIds) {
        resolveActiveVideoFrameMs(file.tags) { it.id in selectedTagIds }
    }
    val activePdfPage = remember(file.tags, selectedTagIds) {
        resolveActivePdfPageIndex(file.tags) { it.id in selectedTagIds }
    }
    val editTags = { onEditTags(file.id) }
    val relink = { onRelink(file.id) }
    fun openFile() {
        if (file.isMissing) {
            relink()
        } else {
            FileActions.openWithDefaultApp(context, file.filePath, file.mimeType, alwaysAskOpen)
        }
    }

    val editOnTap = tapAction == FileTapAction.EDIT_TAGS
    val toggleSelection = { onAction(LibraryAction.ToggleFileSelection(file.id)) }
    val clickModifier = Modifier.combinedClickable(
        onClick = {
            when {
                inSelectionMode -> toggleSelection()
                editOnTap -> editTags()
                else -> openFile()
            }
        },
        onLongClick = toggleSelection
    )
    val actions: @Composable (Boolean) -> Unit = { compact ->
        FileItemActions(
            compact = compact,
            editOnTap = editOnTap,
            isMissing = file.isMissing,
            onQuickAction = if (editOnTap) ::openFile else editTags,
            onEditTags = editTags,
            onOpenWith = {
                FileActions.openWithDefaultApp(context, file.filePath, file.mimeType, alwaysAsk = true)
            },
            onAddToOtherWorkspace = { onAddToOtherWorkspace(file.id) },
            onShare = { FileActions.shareFile(context, file.filePath, file.mimeType) },
            onRelink = relink,
            onRemove = { onAction(LibraryAction.RemoveFiles(listOf(file.id))) }
        )
    }

    if (viewMode == ViewMode.LIST) {
        FileListRow(
            file, activeFrameMs, activePdfPage, groupsById, wallpaperTagColors, selected, clickModifier,
            actions = if (inSelectionMode) null else { { actions(false) } }
        )
    } else {
        FileGridCard(file, activeFrameMs, activePdfPage, groupsById, wallpaperTagColors, selected, clickModifier) {
            actions(true)
        }
    }
}

@Composable
private fun FileListRow(
    file: FileItem,
    videoFrameTimestampMs: Long?,
    pdfPageIndex: Int?,
    groupsById: Map<Long, ColorGroupItem>,
    wallpaperTagColors: Boolean,
    selected: Boolean,
    modifier: Modifier,
    actions: (@Composable () -> Unit)?
) {
    ListItem(
        colors = if (selected) {
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            ListItemDefaults.colors()
        },
        leadingContent = {
            Box {
                FileThumbnail(
                    filePath = file.filePath,
                    mimeType = file.mimeType,
                    isMissing = file.isMissing,
                    videoFrameTimestampMs = videoFrameTimestampMs,
                    pdfPageIndex = pdfPageIndex,
                    lastModified = file.lastModified,
                    modifier = Modifier.size(52.dp)
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(20.dp)
                    )
                }
            }
        },
        headlineContent = { FileNameText(file) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FileMetadataText(file)
                if (file.tags.isNotEmpty()) {
                    TagPillsRow(
                        tags = file.tags,
                        groupsById = groupsById,
                        wallpaperTagColors = wallpaperTagColors
                    )
                }
            }
        },
        trailingContent = actions,
        modifier = modifier
    )
}

@Composable
private fun FileGridCard(
    file: FileItem,
    videoFrameTimestampMs: Long?,
    pdfPageIndex: Int?,
    groupsById: Map<Long, ColorGroupItem>,
    wallpaperTagColors: Boolean,
    selected: Boolean,
    modifier: Modifier,
    actions: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        modifier = Modifier.fillMaxWidth().then(modifier)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.2f)
            ) {
                FileThumbnail(
                    filePath = file.filePath,
                    mimeType = file.mimeType,
                    isMissing = file.isMissing,
                    videoFrameTimestampMs = videoFrameTimestampMs,
                    pdfPageIndex = pdfPageIndex,
                    lastModified = file.lastModified,
                    modifier = Modifier.fillMaxSize()
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FileNameText(file, Modifier.weight(1f), MaterialTheme.typography.bodyMedium)
                actions()
            }
            if (file.tags.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                TagPillsRow(
                    tags = file.tags,
                    groupsById = groupsById,
                    wallpaperTagColors = wallpaperTagColors
                )
            }
        }
    }
}


@Composable
private fun FileItemActions(
    compact: Boolean,
    editOnTap: Boolean,
    isMissing: Boolean,
    onQuickAction: () -> Unit,
    onEditTags: () -> Unit,
    onOpenWith: () -> Unit,
    onAddToOtherWorkspace: () -> Unit,
    onShare: () -> Unit,
    onRelink: () -> Unit,
    onRemove: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val buttonModifier = if (compact) Modifier.size(28.dp) else Modifier
    val iconModifier = if (compact) Modifier.size(18.dp) else Modifier

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onQuickAction, modifier = buttonModifier) {
            Icon(
                imageVector = if (editOnTap) Icons.AutoMirrored.Filled.OpenInNew else Icons.AutoMirrored.Filled.Label,
                contentDescription = stringResource(
                    if (editOnTap) R.string.action_open_file else R.string.action_edit_tags
                ),
                tint = MaterialTheme.colorScheme.primary,
                modifier = iconModifier
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }, modifier = buttonModifier) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = stringResource(R.string.action_more),
                    modifier = iconModifier
                )
            }
            FileOverflowMenu(
                expanded = menuExpanded,
                isMissing = isMissing,
                onDismiss = { menuExpanded = false },
                onEditTags = onEditTags,
                onOpenWith = onOpenWith,
                onAddToOtherWorkspace = onAddToOtherWorkspace,
                onShare = onShare,
                onRelink = onRelink,
                onRemove = onRemove
            )
        }
    }
}

@Composable
private fun FileOverflowMenu(
    expanded: Boolean,
    isMissing: Boolean,
    onDismiss: () -> Unit,
    onEditTags: () -> Unit,
    onOpenWith: () -> Unit,
    onAddToOtherWorkspace: () -> Unit,
    onShare: () -> Unit,
    onRelink: () -> Unit,
    onRemove: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_edit_tags)) },
            onClick = {
                onDismiss()
                onEditTags()
            }
        )
        if (!isMissing) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_open_with)) },
                onClick = {
                    onDismiss()
                    onOpenWith()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_share)) },
                onClick = {
                    onDismiss()
                    onShare()
                }
            )
        } else {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_relink_path)) },
                onClick = {
                    onDismiss()
                    onRelink()
                }
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_add_to_other_workspace)) },
            onClick = {
                onDismiss()
                onAddToOtherWorkspace()
            }
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(R.string.action_remove_from_workspace),
                    color = MaterialTheme.colorScheme.error
                )
            },
            onClick = {
                onDismiss()
                onRemove()
            }
        )
    }
}
