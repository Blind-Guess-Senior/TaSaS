package io.github.blindguesssenior.tasas.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.SortOrder
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import io.github.blindguesssenior.tasas.ui.components.AddToWorkspaceDialog
import io.github.blindguesssenior.tasas.ui.components.BatchTagSheet
import io.github.blindguesssenior.tasas.ui.components.FileThumbnail
import io.github.blindguesssenior.tasas.ui.components.SingleFileTagSheet
import io.github.blindguesssenior.tasas.ui.components.TagManagerSheet
import io.github.blindguesssenior.tasas.ui.components.WorkspaceSheet
import io.github.blindguesssenior.tasas.ui.viewmodel.LibraryUiState
import io.github.blindguesssenior.tasas.util.FileActions
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onOpenImportPicker: () -> Unit,
    onOpenRelinkPicker: (Long) -> Unit,
    onOpenRecoveryScanPicker: () -> Unit,
    onOpenGlobalSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectWorkspace: (Long) -> Unit,
    onCreateWorkspace: (String) -> Unit,
    onRenameWorkspace: (Long, String) -> Unit,
    onDeleteWorkspace: (Long) -> Unit,
    onToggleFilterTag: (Long) -> Unit,
    onToggleFilterMode: () -> Unit,
    onToggleUntaggedOnly: () -> Unit,
    onUpdateQuery: (String) -> Unit,
    onClearFilters: () -> Unit,
    onToggleFileSelection: (Long) -> Unit,
    onSelectAllVisible: () -> Unit,
    onClearSelection: () -> Unit,
    onSetViewMode: (ViewMode) -> Unit,
    onSetSortOrder: (SortOrder) -> Unit,
    onRemoveFiles: (Collection<Long>) -> Unit,
    onAddFilesToWorkspace: (Long, Collection<Long>) -> Unit,
    onCreateOrAttachTag: (String, Int?, (Long) -> Unit) -> Unit,
    onUpdateTag: (Long, String, Int) -> Unit,
    onRemoveTagFromWorkspace: (Long) -> Unit,
    onSetFileTags: (Long, List<Long>) -> Unit,
    onBatchAddTag: (Collection<Long>, Long) -> Unit,
    onBatchRemoveTag: (Collection<Long>, Long) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    var showWorkspaceSheet by remember { mutableStateOf(false) }
    var showTagManagerSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showSelectionMenu by remember { mutableStateOf(false) }
    var taggingFile by remember { mutableStateOf<FileItem?>(null) }
    var showBatchTagSheet by remember { mutableStateOf(false) }
    var addToWorkspaceFileIds by remember { mutableStateOf<Collection<Long>?>(null) }

    val inSelectionMode = state.selectedFileIds.isNotEmpty()
    val tapAction = state.preferences.fileTapAction
    val alwaysAskOpen = state.preferences.alwaysAskOpenWith

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !inSelectionMode,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(304.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Label,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "TaSaS",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 30.sp,
                            letterSpacing = 1.5.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))

                    NavigationDrawerItem(
                        label = { Text("标签管理", style = MaterialTheme.typography.bodyLarge) },
                        badge = {
                            if (state.workspaceTags.isNotEmpty()) {
                                Text(
                                    text = "${state.workspaceTags.size}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        },
                        icon = {
                            Icon(
                                Icons.AutoMirrored.Filled.Label,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            showTagManagerSheet = true
                        },
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .height(50.dp)
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                    Text(
                        text = "工作区",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
                    )

                    state.workspaces.forEach { ws ->
                        NavigationDrawerItem(
                            label = {
                                Text(
                                    ws.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            badge = {
                                Text(
                                    text = "${ws.fileCount}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            icon = {
                                Icon(
                                    Icons.Default.Folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            selected = ws.id == state.activeWorkspace?.id,
                            onClick = {
                                onSelectWorkspace(ws.id)
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier
                                .padding(NavigationDrawerItemDefaults.ItemPadding)
                                .height(48.dp)
                        )
                    }

                    NavigationDrawerItem(
                        label = { Text("管理工作区", style = MaterialTheme.typography.bodyLarge) },
                        icon = {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            showWorkspaceSheet = true
                        },
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .height(48.dp)
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                    NavigationDrawerItem(
                        label = { Text("设置", style = MaterialTheme.typography.bodyLarge) },
                        icon = {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenSettings()
                        },
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .height(50.dp)
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                if (inSelectionMode) {
                    TopAppBar(
                        title = { Text("已选 ${state.selectedFileIds.size} 项") },
                        navigationIcon = {
                            IconButton(onClick = onClearSelection) {
                                Icon(Icons.Default.Close, contentDescription = "取消多选")
                            }
                        },
                        actions = {
                            TextButton(onClick = { showBatchTagSheet = true }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Label,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("打标签")
                            }
                            Box {
                                IconButton(onClick = { showSelectionMenu = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                                }
                                DropdownMenu(
                                    expanded = showSelectionMenu,
                                    onDismissRequest = { showSelectionMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("全选当前列表") },
                                        onClick = {
                                            showSelectionMenu = false
                                            onSelectAllVisible()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("添加到其他工作区") },
                                        onClick = {
                                            showSelectionMenu = false
                                            addToWorkspaceFileIds = state.selectedFileIds.toList()
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("移出当前工作区", color = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            showSelectionMenu = false
                                            onRemoveFiles(state.selectedFileIds.toList())
                                        }
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    )
                } else {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Default.Menu, contentDescription = "打开侧边栏")
                            }
                        },
                        title = {
                            Text(
                                text = state.activeWorkspace?.name ?: "TaSaS",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            IconButton(onClick = onOpenGlobalSearch) {
                                Icon(Icons.Default.Search, contentDescription = "搜索")
                            }
                            IconButton(onClick = {
                                val next = if (state.preferences.viewMode == ViewMode.LIST) {
                                    ViewMode.GRID
                                } else {
                                    ViewMode.LIST
                                }
                                onSetViewMode(next)
                            }) {
                                Icon(
                                    imageVector = if (state.preferences.viewMode == ViewMode.LIST) {
                                        Icons.Default.GridView
                                    } else {
                                        Icons.AutoMirrored.Filled.ViewList
                                    },
                                    contentDescription = "切换视图"
                                )
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "排序")
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false }
                                ) {
                                    SortOrder.entries.forEach { order ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    when (order) {
                                                        SortOrder.NAME_ASC -> "按名称 A→Z"
                                                        SortOrder.ADDED_DESC -> "按添加时间（新→旧）"
                                                        SortOrder.MODIFIED_DESC -> "按修改时间（新→旧）"
                                                        SortOrder.SIZE_DESC -> "按大小（大→小）"
                                                    }
                                                )
                                            },
                                            onClick = {
                                                onSetSortOrder(order)
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
            },
            floatingActionButton = {
                if (!inSelectionMode) {
                    FloatingActionButton(onClick = onOpenImportPicker) {
                        Icon(Icons.Default.Add, contentDescription = "导入文件")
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
                                    text = "检测到 ${state.missingFileCount} 个文件缺失（已移动或删除）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            TextButton(onClick = onOpenRecoveryScanPicker) {
                                Text("扫描找回")
                            }
                        }
                    }
                }

                // Strictly shows ONLY current workspace tags (zero cross-workspace pollution)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = state.filter.untaggedOnly,
                        onClick = onToggleUntaggedOnly,
                        label = { Text("无标签") }
                    )

                    state.workspaceTags.forEach { tag ->
                        val selected = tag.id in state.filter.selectedTagIds
                        FilterChip(
                            selected = selected,
                            onClick = { onToggleFilterTag(tag.id) },
                            label = { Text("${tag.name} (${tag.fileCount})") },
                            leadingIcon = if (tag.colorArgb != 0) {
                                {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(Color(tag.colorArgb))
                                    )
                                }
                            } else {
                                null
                            }
                        )
                    }
                }

                // Separate second row for AND/OR so tag chips never shift horizontally
                if (state.filter.selectedTagIds.size >= 2) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "匹配逻辑",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilterChip(
                                selected = state.filter.filterMode == FilterMode.AND,
                                onClick = {
                                    if (state.filter.filterMode != FilterMode.AND) onToggleFilterMode()
                                },
                                label = { Text("AND") }
                            )
                            FilterChip(
                                selected = state.filter.filterMode == FilterMode.OR,
                                onClick = {
                                    if (state.filter.filterMode != FilterMode.OR) onToggleFilterMode()
                                },
                                label = { Text("OR") }
                            )
                        }
                        TextButton(onClick = onClearFilters) {
                            Text("清除")
                        }
                    }
                }

                HorizontalDivider()

                if (state.files.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (state.totalWorkspaceFileCount == 0) {
                                    "当前工作区还没有文件\n点击右下角 + 导入文件或文件夹"
                                } else {
                                    "没有符合当前筛选条件的文件"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.totalWorkspaceFileCount > 0) {
                                Spacer(Modifier.height(8.dp))
                                TextButton(onClick = onClearFilters) {
                                    Text("清除筛选")
                                }
                            }
                        }
                    }
                } else if (state.preferences.viewMode == ViewMode.LIST) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        items(state.files, key = { it.id }) { file ->
                            FileListRow(
                                file = file,
                                selected = file.id in state.selectedFileIds,
                                inSelectionMode = inSelectionMode,
                                tapAction = tapAction,
                                onClick = {
                                    when {
                                        inSelectionMode -> onToggleFileSelection(file.id)
                                        tapAction == FileTapAction.EDIT_TAGS -> taggingFile = file
                                        !file.isMissing -> FileActions.openWithDefaultApp(
                                            context, file.filePath, file.mimeType, alwaysAskOpen
                                        )
                                        else -> onOpenRelinkPicker(file.id)
                                    }
                                },
                                onQuickSecondaryAction = {
                                    if (tapAction == FileTapAction.EDIT_TAGS) {
                                        if (!file.isMissing) {
                                            FileActions.openWithDefaultApp(
                                                context, file.filePath, file.mimeType, alwaysAskOpen
                                            )
                                        } else {
                                            onOpenRelinkPicker(file.id)
                                        }
                                    } else {
                                        taggingFile = file
                                    }
                                },
                                onLongClick = { onToggleFileSelection(file.id) },
                                onEditTags = { taggingFile = file },
                                onOpenWith = {
                                    FileActions.openWithDefaultApp(
                                        context, file.filePath, file.mimeType, alwaysAsk = true
                                    )
                                },
                                onAddToOtherWorkspace = { addToWorkspaceFileIds = listOf(file.id) },
                                onShare = { FileActions.shareFile(context, file.filePath, file.mimeType) },
                                onRelink = { onOpenRelinkPicker(file.id) },
                                onRemove = { onRemoveFiles(listOf(file.id)) }
                            )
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
                            FileGridCard(
                                file = file,
                                selected = file.id in state.selectedFileIds,
                                tapAction = tapAction,
                                onClick = {
                                    when {
                                        inSelectionMode -> onToggleFileSelection(file.id)
                                        tapAction == FileTapAction.EDIT_TAGS -> taggingFile = file
                                        !file.isMissing -> FileActions.openWithDefaultApp(
                                            context, file.filePath, file.mimeType, alwaysAskOpen
                                        )
                                        else -> onOpenRelinkPicker(file.id)
                                    }
                                },
                                onQuickSecondaryAction = {
                                    if (tapAction == FileTapAction.EDIT_TAGS) {
                                        if (!file.isMissing) {
                                            FileActions.openWithDefaultApp(
                                                context, file.filePath, file.mimeType, alwaysAskOpen
                                            )
                                        } else {
                                            onOpenRelinkPicker(file.id)
                                        }
                                    } else {
                                        taggingFile = file
                                    }
                                },
                                onLongClick = { onToggleFileSelection(file.id) },
                                onEditTags = { taggingFile = file },
                                onOpenWith = {
                                    FileActions.openWithDefaultApp(
                                        context, file.filePath, file.mimeType, alwaysAsk = true
                                    )
                                },
                                onAddToOtherWorkspace = { addToWorkspaceFileIds = listOf(file.id) },
                                onShare = { FileActions.shareFile(context, file.filePath, file.mimeType) },
                                onRelink = { onOpenRelinkPicker(file.id) },
                                onRemove = { onRemoveFiles(listOf(file.id)) }
                            )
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
            onSelect = onSelectWorkspace,
            onCreate = onCreateWorkspace,
            onRename = onRenameWorkspace,
            onDelete = onDeleteWorkspace
        )
    }

    if (showTagManagerSheet) {
        TagManagerSheet(
            workspaceName = state.activeWorkspace?.name.orEmpty(),
            workspaceTags = state.workspaceTags,
            onDismiss = { showTagManagerSheet = false },
            onCreateTag = { name, color -> onCreateOrAttachTag(name, color) {} },
            onUpdateTag = onUpdateTag,
            onRemoveTagFromWorkspace = onRemoveTagFromWorkspace
        )
    }

    taggingFile?.let { file ->
        SingleFileTagSheet(
            file = file,
            workspaceTags = state.workspaceTags,
            allGlobalTags = state.allGlobalTags,
            onDismiss = { taggingFile = null },
            onCreateOrAttachTag = onCreateOrAttachTag,
            onSaveTags = { tagIds -> onSetFileTags(file.id, tagIds) }
        )
    }

    if (showBatchTagSheet) {
        BatchTagSheet(
            selectedCount = state.selectedFileIds.size,
            workspaceTags = state.workspaceTags,
            onDismiss = { showBatchTagSheet = false },
            onCreateOrAttachTag = onCreateOrAttachTag,
            onBatchAddTag = { tagId -> onBatchAddTag(state.selectedFileIds.toList(), tagId) },
            onBatchRemoveTag = { tagId -> onBatchRemoveTag(state.selectedFileIds.toList(), tagId) }
        )
    }

    addToWorkspaceFileIds?.let { ids ->
        AddToWorkspaceDialog(
            workspaces = state.workspaces,
            activeWorkspaceId = state.activeWorkspace?.id,
            onDismiss = { addToWorkspaceFileIds = null },
            onTargetSelected = { targetWsId -> onAddFilesToWorkspace(targetWsId, ids) }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListRow(
    file: FileItem,
    selected: Boolean,
    inSelectionMode: Boolean,
    tapAction: FileTapAction,
    onClick: () -> Unit,
    onQuickSecondaryAction: () -> Unit,
    onLongClick: () -> Unit,
    onEditTags: () -> Unit,
    onOpenWith: () -> Unit,
    onAddToOtherWorkspace: () -> Unit,
    onShare: () -> Unit,
    onRelink: () -> Unit,
    onRemove: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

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
                    modifier = Modifier.size(52.dp)
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(20.dp)
                    )
                }
            }
        },
        headlineContent = {
            Text(
                text = file.displayName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (file.isMissing) MaterialTheme.colorScheme.error else Color.Unspecified
            )
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = buildString {
                        append(MimeUtils.formatFileSize(file.sizeBytes))
                        if (file.isMissing) append(" · 文件缺失")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (file.isMissing) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                if (file.tags.isNotEmpty()) {
                    TagPillsRow(tags = file.tags)
                }
            }
        },
        trailingContent = if (!inSelectionMode) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onQuickSecondaryAction) {
                        Icon(
                            imageVector = if (tapAction == FileTapAction.EDIT_TAGS) {
                                Icons.AutoMirrored.Filled.OpenInNew
                            } else {
                                Icons.AutoMirrored.Filled.Label
                            },
                            contentDescription = if (tapAction == FileTapAction.EDIT_TAGS) "打开文件" else "设置标签",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                        }
                        FileOverflowMenu(
                            expanded = menuExpanded,
                            isMissing = file.isMissing,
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
        } else {
            null
        },
        modifier = Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick
        )
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridCard(
    file: FileItem,
    selected: Boolean,
    tapAction: FileTapAction,
    onClick: () -> Unit,
    onQuickSecondaryAction: () -> Unit,
    onLongClick: () -> Unit,
    onEditTags: () -> Unit,
    onOpenWith: () -> Unit,
    onAddToOtherWorkspace: () -> Unit,
    onShare: () -> Unit,
    onRelink: () -> Unit,
    onRemove: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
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
                    modifier = Modifier.fillMaxSize()
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Selected",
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
                Text(
                    text = file.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (file.isMissing) MaterialTheme.colorScheme.error else Color.Unspecified,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onQuickSecondaryAction,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = if (tapAction == FileTapAction.EDIT_TAGS) {
                            Icons.AutoMirrored.Filled.OpenInNew
                        } else {
                            Icons.AutoMirrored.Filled.Label
                        },
                        contentDescription = if (tapAction == FileTapAction.EDIT_TAGS) "打开" else "打标签",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "更多",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    FileOverflowMenu(
                        expanded = menuExpanded,
                        isMissing = file.isMissing,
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
            if (file.tags.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                TagPillsRow(tags = file.tags)
            }
        }
    }
}

@Composable
fun TagPillsRow(tags: List<TagItem>) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tags.forEach { tag ->
            val hasColor = tag.colorArgb != 0
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (hasColor) {
                            Color(tag.colorArgb).copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        }
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (hasColor) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Color(tag.colorArgb))
                    )
                }
                Text(
                    text = tag.name,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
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
            text = { Text("设置标签") },
            onClick = {
                onDismiss()
                onEditTags()
            }
        )
        if (!isMissing) {
            DropdownMenuItem(
                text = { Text("选择打开方式") },
                onClick = {
                    onDismiss()
                    onOpenWith()
                }
            )
            DropdownMenuItem(
                text = { Text("分享") },
                onClick = {
                    onDismiss()
                    onShare()
                }
            )
        } else {
            DropdownMenuItem(
                text = { Text("手动重新关联路径") },
                onClick = {
                    onDismiss()
                    onRelink()
                }
            )
        }
        DropdownMenuItem(
            text = { Text("添加到其他工作区") },
            onClick = {
                onDismiss()
                onAddToOtherWorkspace()
            }
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("移出当前工作区", color = MaterialTheme.colorScheme.error) },
            onClick = {
                onDismiss()
                onRemove()
            }
        )
    }
}
