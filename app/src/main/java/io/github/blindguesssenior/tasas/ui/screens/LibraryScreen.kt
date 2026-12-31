package io.github.blindguesssenior.tasas.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import io.github.blindguesssenior.tasas.ui.components.AddToWorkspaceDialog
import io.github.blindguesssenior.tasas.ui.components.BatchTagSheet
import io.github.blindguesssenior.tasas.ui.components.LibraryDrawer
import io.github.blindguesssenior.tasas.ui.components.LibraryFileItem
import io.github.blindguesssenior.tasas.ui.components.LibraryTagFilterBar
import io.github.blindguesssenior.tasas.ui.components.LibraryTopBar
import io.github.blindguesssenior.tasas.ui.components.SelectedTagsFilterBar
import io.github.blindguesssenior.tasas.ui.components.SingleFileTagSheet
import io.github.blindguesssenior.tasas.ui.components.TagManagerSheet
import io.github.blindguesssenior.tasas.ui.components.WorkspaceSheet
import io.github.blindguesssenior.tasas.ui.viewmodel.LibraryUiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    watchedFolderCount: Int,
    autoTagRuleCount: Int,
    kaoDismissedForSession: Boolean,
    onAction: (LibraryAction) -> Unit,
    onNavigate: (LibraryNavTarget) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val groupsById = remember(state.colorGroups) { state.colorGroups.associateBy { it.id } }
    val wallpaperColors = state.preferences.wallpaperTagColors

    var showWorkspaceSheet by remember { mutableStateOf(false) }
    var showTagManagerSheet by remember { mutableStateOf(false) }
    var taggingFileId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showBatchTagSheet by remember { mutableStateOf(false) }
    var addToWorkspaceFileIds by remember { mutableStateOf<Collection<Long>?>(null) }

    val taggingFile = remember(taggingFileId, state.files) {
        taggingFileId?.let { id -> state.files.firstOrNull { it.id == id } }
    }

    val inSelectionMode = state.selectedFileIds.isNotEmpty()
    val tapAction = state.preferences.fileTapAction
    val alwaysAskOpen = state.preferences.alwaysAskOpenWith

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }
    BackHandler(enabled = !drawerState.isOpen && inSelectionMode) {
        onAction(LibraryAction.ClearSelection)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !inSelectionMode,
        drawerContent = {
            LibraryDrawer(
                workspaces = state.workspaces,
                activeWorkspaceId = state.activeWorkspace?.id,
                tagCount = state.workspaceTags.size,
                watchedFolderCount = watchedFolderCount,
                autoTagRuleCount = autoTagRuleCount,
                onSelectWorkspace = {
                    onAction(LibraryAction.SelectWorkspace(it))
                    scope.launch { drawerState.close() }
                },
                onManageWorkspaces = {
                    scope.launch { drawerState.close() }
                    showWorkspaceSheet = true
                },
                onManageTags = {
                    scope.launch { drawerState.close() }
                    showTagManagerSheet = true
                },
                onNavigate = {
                    scope.launch { drawerState.close() }
                    onNavigate(it)
                }
            )
        }
    ) {
        Scaffold(
            topBar = {
                LibraryTopBar(
                    workspaceName = state.activeWorkspace?.name,
                    viewMode = state.preferences.viewMode,
                    selectedFileIds = state.selectedFileIds,
                    onAction = onAction,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onSearch = { onNavigate(LibraryNavTarget.Search) },
                    onBatchTag = { showBatchTagSheet = true },
                    onAddToWorkspace = { addToWorkspaceFileIds = state.selectedFileIds.toList() }
                )
            },
            floatingActionButton = {
                if (!inSelectionMode) {
                    FloatingActionButton(onClick = { onNavigate(LibraryNavTarget.ImportPicker) }) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.action_import))
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (state.isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (!state.preferences.keepAndroidOpenDismissed && !kaoDismissedForSession) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 8.dp, bottom = 4.dp, end = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.keep_android_open_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = stringResource(R.string.keep_android_open_message),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                IconButton(onClick = { onAction(LibraryAction.DismissKeepAndroidOpenForSession) }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.action_close),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { onAction(LibraryAction.DismissKeepAndroidOpen) }) {
                                    Text(stringResource(R.string.keep_android_open_dont_show))
                                }
                                TextButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    "https://keepandroidopen.org".toUri()
                                                )
                                            )
                                        }
                                    }
                                ) {
                                    Text(stringResource(R.string.keep_android_open_action))
                                }
                            }
                        }
                    }
                }

                if (state.missingFileCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.missing_files_banner, state.missingFileCount),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            TextButton(onClick = { onNavigate(LibraryNavTarget.RecoveryPicker) }) {
                                Text(stringResource(R.string.action_scan_recover))
                            }
                        }
                    }
                }

                LibraryTagFilterBar(
                    tags = state.workspaceTags,
                    filter = state.filter,
                    expanded = state.preferences.tagBarExpanded,
                    groupsById = groupsById,
                    wallpaperTagColors = wallpaperColors,
                    onAction = onAction
                )
                if (state.filter.selectedTagIds.isNotEmpty()) {
                    SelectedTagsFilterBar(
                        selectedCount = state.filter.selectedTagIds.size,
                        mode = state.filter.filterMode,
                        onToggleMode = { onAction(LibraryAction.ToggleFilterMode) },
                        onClear = { onAction(LibraryAction.ClearFilters) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }

                HorizontalDivider()

                val viewMode = state.preferences.viewMode
                val fileItem: @Composable (FileItem) -> Unit = { file ->
                    LibraryFileItem(
                        file = file,
                        viewMode = viewMode,
                        selectedTagIds = state.filter.selectedTagIds,
                        groupsById = groupsById,
                        wallpaperTagColors = wallpaperColors,
                        selected = file.id in state.selectedFileIds,
                        inSelectionMode = inSelectionMode,
                        tapAction = tapAction,
                        alwaysAskOpen = alwaysAskOpen,
                        onAction = onAction,
                        onEditTags = { taggingFileId = it },
                        onAddToOtherWorkspace = { addToWorkspaceFileIds = listOf(it) },
                        onRelink = onNavigate
                    )
                }

                if (state.files.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(
                                    if (state.totalWorkspaceFileCount == 0) {
                                        R.string.library_empty_workspace
                                    } else {
                                        R.string.library_empty_filtered
                                    }
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.totalWorkspaceFileCount > 0) {
                                Spacer(Modifier.height(8.dp))
                                TextButton(onClick = { onAction(LibraryAction.ClearFilters) }) {
                                    Text(stringResource(R.string.action_clear_filters))
                                }
                            }
                        }
                    }
                } else if (viewMode == ViewMode.LIST) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        items(state.files, key = { it.id }) { file ->
                            fileItem(file)
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 156.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = 12.dp,
                            bottom = 88.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(state.files, key = { it.id }) { file ->
                            fileItem(file)
                        }
                    }
                }
            }
        }
    }

    if (showWorkspaceSheet) {
        WorkspaceSheet(
            workspaces = state.workspaces,
            activeWorkspaceId = state.activeWorkspace?.id,
            onDismiss = { showWorkspaceSheet = false },
            onSelect = { onAction(LibraryAction.SelectWorkspace(it)) },
            onCreate = { onAction(LibraryAction.CreateWorkspace(it)) },
            onRename = { id, name -> onAction(LibraryAction.RenameWorkspace(id, name)) },
            onDelete = { onAction(LibraryAction.DeleteWorkspace(it)) }
        )
    }

    if (showTagManagerSheet) {
        TagManagerSheet(
            workspaceName = state.activeWorkspace?.name.orEmpty(),
            workspaceTags = state.workspaceTags,
            colorGroups = state.colorGroups,
            tagSortOrder = state.preferences.tagSortOrder,
            tagGroupByColor = state.preferences.tagGroupByColor,
            collapsedGroupIds = state.preferences.collapsedTagGroupIds,
            wallpaperTagColors = wallpaperColors,
            showColorGroupNames = state.preferences.showColorGroupNames,
            onDismiss = { showTagManagerSheet = false },
            onSetSortOrder = { onAction(LibraryAction.SetTagSortOrder(it)) },
            onSetGroupByColor = { onAction(LibraryAction.SetTagGroupByColor(it)) },
            onSetCollapsedGroupIds = { onAction(LibraryAction.SetCollapsedTagGroupIds(it)) },
            onCreateTag = { name, color, groupId -> onAction(LibraryAction.CreateOrAttachTag(name, color, groupId)) },
            onUpdateTag = { id, name, color, groupId ->
                onAction(LibraryAction.UpdateTag(id, name, color, groupId))
            },
            onRemoveTagFromWorkspace = { onAction(LibraryAction.RemoveTag(it)) },
            onCreateColorGroup = { name, color, onCreated ->
                onAction(LibraryAction.CreateColorGroup(name, color, onCreated))
            },
            onUpdateColorGroup = { id, name, color -> onAction(LibraryAction.UpdateColorGroup(id, name, color)) },
            onDeleteColorGroup = { onAction(LibraryAction.DeleteColorGroup(it)) }
        )
    }

    taggingFile?.let { file ->
        SingleFileTagSheet(
            file = file,
            workspaceTags = state.workspaceTags,
            colorGroups = state.colorGroups,
            wallpaperTagColors = wallpaperColors,
            showColorGroupNames = state.preferences.showColorGroupNames,
            onDismiss = { taggingFileId = null },
            onCreateOrAttachTag = { name, color, groupId, onComplete ->
                onAction(LibraryAction.CreateOrAttachTag(name, color, groupId, onComplete))
            },
            onCommitChanges = { tagIds, timestamps, pageIndices, childPathsOverride ->
                onAction(LibraryAction.SetFileTags(file.id, tagIds, timestamps, pageIndices, childPathsOverride))
            }
        )
    }

    if (showBatchTagSheet) {
        val batchIds = state.selectedFileIds.toList()
        BatchTagSheet(
            selectedCount = batchIds.size,
            workspaceTags = state.workspaceTags,
            colorGroups = state.colorGroups,
            wallpaperTagColors = wallpaperColors,
            showColorGroupNames = state.preferences.showColorGroupNames,
            onDismiss = { showBatchTagSheet = false },
            onCreateOrAttachTag = { name, color, groupId, onComplete ->
                onAction(LibraryAction.CreateOrAttachTag(name, color, groupId, onComplete))
            },
            onCommitBatch = { toAdd, toRemove ->
                onAction(LibraryAction.BatchApplyTagChanges(batchIds, toAdd, toRemove))
            }
        )
    }

    addToWorkspaceFileIds?.let { ids ->
        AddToWorkspaceDialog(
            workspaces = state.workspaces,
            activeWorkspaceId = state.activeWorkspace?.id,
            onDismiss = { addToWorkspaceFileIds = null },
            onTargetSelected = { targetWsId -> onAction(LibraryAction.AddFilesToWorkspace(targetWsId, ids)) }
        )
    }
}
