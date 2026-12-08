package io.github.blindguesssenior.tasas.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Warning
import androidx.core.net.toUri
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.SortOrder
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.TagSortOrder
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import io.github.blindguesssenior.tasas.ui.components.AddToWorkspaceDialog
import io.github.blindguesssenior.tasas.ui.components.BatchTagSheet
import io.github.blindguesssenior.tasas.ui.components.FileThumbnail
import io.github.blindguesssenior.tasas.ui.components.SingleFileTagSheet
import io.github.blindguesssenior.tasas.ui.components.TagManagerSheet
import io.github.blindguesssenior.tasas.ui.components.WorkspaceSheet
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver
import io.github.blindguesssenior.tasas.ui.viewmodel.LibraryUiState
import io.github.blindguesssenior.tasas.util.FileActions
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onOpenImportPicker: () -> Unit,
    onOpenRelinkPicker: (Long) -> Unit,
    onOpenRecoveryScanPicker: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWatchedFolders: () -> Unit,
    onOpenAutoTag: () -> Unit,
    watchedFolderCount: Int,
    autoTagRuleCount: Int,
    onSelectWorkspace: (Long) -> Unit,
    onCreateWorkspace: (String) -> Unit,
    onRenameWorkspace: (Long, String) -> Unit,
    onDeleteWorkspace: (Long) -> Unit,
    onToggleFilterTag: (Long) -> Unit,
    onToggleFilterMode: () -> Unit,
    onToggleUntaggedOnly: () -> Unit,
    onClearFilters: () -> Unit,
    onToggleFileSelection: (Long) -> Unit,
    onSelectAllVisible: () -> Unit,
    onClearSelection: () -> Unit,
    onSetViewMode: (ViewMode) -> Unit,
    onSetSortOrder: (SortOrder) -> Unit,
    onRemoveFiles: (Collection<Long>) -> Unit,
    onAddFilesToWorkspace: (Long, Collection<Long>) -> Unit,
    onCreateOrAttachTag: (String, Int?, Long?, (Long) -> Unit) -> Unit,
    onUpdateTag: (Long, String, Int, Long?) -> Unit,
    onRemoveTagFromWorkspace: (Long) -> Unit,
    onSetTagSortOrder: (TagSortOrder) -> Unit,
    onSetTagGroupByColor: (Boolean) -> Unit,
    onSetTagBarExpanded: (Boolean) -> Unit,
    onCreateColorGroup: (String, Int, (Long) -> Unit) -> Unit,
    onUpdateColorGroup: (Long, String, Int) -> Unit,
    onDeleteColorGroup: (Long) -> Unit,
    onSetFileTags: (Long, List<Long>, Map<Long, Long?>) -> Unit,
    onBatchApplyTagChanges: (Collection<Long>, Collection<Long>, Collection<Long>) -> Unit,
    kaoDismissedForSession: Boolean,
    onDismissKeepAndroidOpenForSession: () -> Unit,
    onDismissKeepAndroidOpen: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val colorScheme = MaterialTheme.colorScheme
    val groupsById = remember(state.colorGroups) { state.colorGroups.associateBy { it.id } }
    val wallpaperColors = state.preferences.wallpaperTagColors

    var showWorkspaceSheet by remember { mutableStateOf(false) }
    var showTagManagerSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showSelectionMenu by remember { mutableStateOf(false) }
    var taggingFileId by remember { mutableStateOf<Long?>(null) }
    var showBatchTagSheet by remember { mutableStateOf(false) }
    var addToWorkspaceFileIds by remember { mutableStateOf<Collection<Long>?>(null) }

    val taggingFile = remember(taggingFileId, state.files) {
        taggingFileId?.let { id -> state.files.firstOrNull { it.id == id } }
    }

    val inSelectionMode = state.selectedFileIds.isNotEmpty()
    val tapAction = state.preferences.fileTapAction
    val alwaysAskOpen = state.preferences.alwaysAskOpenWith
    val tagBarExpanded = state.preferences.tagBarExpanded

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }
    BackHandler(enabled = !drawerState.isOpen && inSelectionMode) {
        onClearSelection()
    }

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
                            text = stringResource(R.string.app_name),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 30.sp,
                            letterSpacing = 1.5.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))

                    Text(
                        text = stringResource(R.string.drawer_workspaces),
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
                        label = { Text(stringResource(R.string.drawer_manage_workspaces), style = MaterialTheme.typography.bodyLarge) },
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
                        label = { Text(stringResource(R.string.drawer_manage_tags), style = MaterialTheme.typography.bodyLarge) },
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

                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.settings_watched_folders), style = MaterialTheme.typography.bodyLarge) },
                        badge = {
                            if (watchedFolderCount > 0) {
                                Text(
                                    text = "$watchedFolderCount",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        },
                        icon = {
                            Icon(
                                Icons.Default.FolderCopy,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenWatchedFolders()
                        },
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .height(50.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.settings_auto_tag), style = MaterialTheme.typography.bodyLarge) },
                        badge = {
                            if (autoTagRuleCount > 0) {
                                Text(
                                    text = "$autoTagRuleCount",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        },
                        icon = {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenAutoTag()
                        },
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .height(50.dp)
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.drawer_settings), style = MaterialTheme.typography.bodyLarge) },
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
                        title = { Text(stringResource(R.string.selection_count, state.selectedFileIds.size)) },
                        navigationIcon = {
                            IconButton(onClick = onClearSelection) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.action_cancel_selection)
                                )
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
                                Text(stringResource(R.string.action_tag))
                            }
                            Box {
                                IconButton(onClick = { showSelectionMenu = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more))
                                }
                                DropdownMenu(
                                    expanded = showSelectionMenu,
                                    onDismissRequest = { showSelectionMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_select_all_visible)) },
                                        onClick = {
                                            showSelectionMenu = false
                                            onSelectAllVisible()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_add_to_other_workspace)) },
                                        onClick = {
                                            showSelectionMenu = false
                                            addToWorkspaceFileIds = state.selectedFileIds.toList()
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
                                Icon(
                                    Icons.Default.Menu,
                                    contentDescription = stringResource(R.string.action_open_drawer)
                                )
                            }
                        },
                        title = {
                            Text(
                                text = state.activeWorkspace?.name ?: stringResource(R.string.app_name),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            IconButton(onClick = onOpenSearch) {
                                Icon(Icons.Default.Search, contentDescription = stringResource(R.string.action_search))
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
                                    contentDescription = stringResource(R.string.action_switch_view)
                                )
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.action_sort))
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false }
                                ) {
                                    SortOrder.entries.forEach { order ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    stringResource(
                                                        when (order) {
                                                            SortOrder.NAME_ASC -> R.string.sort_name_asc
                                                            SortOrder.ADDED_DESC -> R.string.sort_added_desc
                                                            SortOrder.MODIFIED_DESC -> R.string.sort_modified_desc
                                                            SortOrder.SIZE_DESC -> R.string.sort_size_desc
                                                        }
                                                    )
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
                                IconButton(onClick = onDismissKeepAndroidOpenForSession) {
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
                                TextButton(onClick = onDismissKeepAndroidOpen) {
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
                            TextButton(onClick = onOpenRecoveryScanPicker) {
                                Text(stringResource(R.string.action_scan_recover))
                            }
                        }
                    }
                }

                if (tagBarExpanded) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            TagBarLayoutToggle(
                                expanded = true,
                                onToggle = { onSetTagBarExpanded(false) }
                            )
                            DashedVerticalDivider()
                        }

                        FilterChip(
                            selected = state.filter.untaggedOnly,
                            onClick = onToggleUntaggedOnly,
                            label = { Text(stringResource(R.string.filter_untagged)) }
                        )

                        state.workspaceTags.forEach { tag ->
                            val selected = tag.id in state.filter.selectedTagIds
                            val resolvedColor = TagColorResolver.resolveTagColor(
                                tag, groupsById, wallpaperColors, colorScheme
                            )
                            FilterChip(
                                selected = selected,
                                onClick = { onToggleFilterTag(tag.id) },
                                label = { Text("${tag.name} (${tag.fileCount})") },
                                leadingIcon = if (resolvedColor != null) {
                                    {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(resolvedColor)
                                        )
                                    }
                                } else {
                                    null
                                }
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TagBarLayoutToggle(
                            expanded = false,
                            onToggle = { onSetTagBarExpanded(true) }
                        )
                        Spacer(Modifier.width(8.dp))
                        DashedVerticalDivider()
                        Spacer(Modifier.width(8.dp))
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(end = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            item(key = "__untagged__") {
                                FilterChip(
                                    selected = state.filter.untaggedOnly,
                                    onClick = onToggleUntaggedOnly,
                                    label = { Text(stringResource(R.string.filter_untagged)) }
                                )
                            }
                            items(state.workspaceTags, key = { it.id }) { tag ->
                                val selected = tag.id in state.filter.selectedTagIds
                                val resolvedColor = TagColorResolver.resolveTagColor(
                                    tag, groupsById, wallpaperColors, colorScheme
                                )
                                FilterChip(
                                    selected = selected,
                                    onClick = { onToggleFilterTag(tag.id) },
                                    label = { Text("${tag.name} (${tag.fileCount})") },
                                    leadingIcon = if (resolvedColor != null) {
                                        {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(resolvedColor)
                                            )
                                        }
                                    } else {
                                        null
                                    }
                                )
                            }
                        }
                    }
                }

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
                                text = stringResource(R.string.filter_match_logic),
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
                            Text(stringResource(R.string.action_clear))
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
                                TextButton(onClick = onClearFilters) {
                                    Text(stringResource(R.string.action_clear_filters))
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
                            val activeFrameTs = remember(file.tags, state.filter.selectedTagIds) {
                                if (state.filter.selectedTagIds.isEmpty()) null
                                else file.tags.firstOrNull {
                                    it.id in state.filter.selectedTagIds && it.timestampMs != null
                                }?.timestampMs
                            }
                            FileListRow(
                                file = file,
                                videoFrameTimestampMs = activeFrameTs,
                                groupsById = groupsById,
                                wallpaperTagColors = wallpaperColors,
                                selected = file.id in state.selectedFileIds,
                                inSelectionMode = inSelectionMode,
                                tapAction = tapAction,
                                onClick = {
                                    when {
                                        inSelectionMode -> onToggleFileSelection(file.id)
                                        tapAction == FileTapAction.EDIT_TAGS -> taggingFileId = file.id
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
                                        taggingFileId = file.id
                                    }
                                },
                                onLongClick = { onToggleFileSelection(file.id) },
                                onEditTags = { taggingFileId = file.id },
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
                            val activeFrameTs = remember(file.tags, state.filter.selectedTagIds) {
                                if (state.filter.selectedTagIds.isEmpty()) null
                                else file.tags.firstOrNull {
                                    it.id in state.filter.selectedTagIds && it.timestampMs != null
                                }?.timestampMs
                            }
                            FileGridCard(
                                file = file,
                                videoFrameTimestampMs = activeFrameTs,
                                groupsById = groupsById,
                                wallpaperTagColors = wallpaperColors,
                                selected = file.id in state.selectedFileIds,
                                tapAction = tapAction,
                                onClick = {
                                    when {
                                        inSelectionMode -> onToggleFileSelection(file.id)
                                        tapAction == FileTapAction.EDIT_TAGS -> taggingFileId = file.id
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
                                        taggingFileId = file.id
                                    }
                                },
                                onLongClick = { onToggleFileSelection(file.id) },
                                onEditTags = { taggingFileId = file.id },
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
            colorGroups = state.colorGroups,
            tagSortOrder = state.preferences.tagSortOrder,
            tagGroupByColor = state.preferences.tagGroupByColor,
            wallpaperTagColors = wallpaperColors,
            showColorGroupNames = state.preferences.showColorGroupNames,
            onDismiss = { showTagManagerSheet = false },
            onSetSortOrder = onSetTagSortOrder,
            onSetGroupByColor = onSetTagGroupByColor,
            onCreateTag = { name, color, groupId -> onCreateOrAttachTag(name, color, groupId) {} },
            onUpdateTag = onUpdateTag,
            onRemoveTagFromWorkspace = onRemoveTagFromWorkspace,
            onCreateColorGroup = onCreateColorGroup,
            onUpdateColorGroup = onUpdateColorGroup,
            onDeleteColorGroup = onDeleteColorGroup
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
            onCreateOrAttachTag = onCreateOrAttachTag,
            onCommitChanges = { tagIds, timestamps -> onSetFileTags(file.id, tagIds, timestamps) }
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
            onCreateOrAttachTag = onCreateOrAttachTag,
            onCommitBatch = { toAdd, toRemove ->
                onBatchApplyTagChanges(batchIds, toAdd, toRemove)
            }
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
    videoFrameTimestampMs: Long?,
    groupsById: Map<Long, ColorGroupItem>,
    wallpaperTagColors: Boolean,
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
    val missingLabel = stringResource(R.string.file_missing_suffix)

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
                        if (file.isMissing) append(" · $missingLabel")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (file.isMissing) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                if (file.tags.isNotEmpty()) {
                    TagPillsRow(
                        tags = file.tags,
                        groupsById = groupsById,
                        wallpaperTagColors = wallpaperTagColors
                    )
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
                            contentDescription = stringResource(
                                if (tapAction == FileTapAction.EDIT_TAGS) R.string.action_open_file
                                else R.string.action_edit_tags
                            ),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more))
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
    videoFrameTimestampMs: Long?,
    groupsById: Map<Long, ColorGroupItem>,
    wallpaperTagColors: Boolean,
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
                    videoFrameTimestampMs = videoFrameTimestampMs,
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
                        contentDescription = stringResource(
                            if (tapAction == FileTapAction.EDIT_TAGS) R.string.action_open_file
                            else R.string.action_edit_tags
                        ),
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
                            contentDescription = stringResource(R.string.action_more),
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
fun TagPillsRow(
    tags: List<TagItem>,
    groupsById: Map<Long, ColorGroupItem> = emptyMap(),
    wallpaperTagColors: Boolean = false
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tags.forEach { tag ->
            val resolvedColor = TagColorResolver.resolveTagColor(
                tag, groupsById, wallpaperTagColors, colorScheme
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (resolvedColor != null) {
                            resolvedColor.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        }
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (resolvedColor != null) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(resolvedColor)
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

@Composable
private fun TagBarLayoutToggle(
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(
                if (expanded) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    Color.Transparent
                }
            )
            .border(
                width = 1.dp,
                color = if (expanded) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = shape
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (expanded) Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,
            contentDescription = stringResource(
                if (expanded) R.string.tag_bar_collapse else R.string.tag_bar_expand
            ),
            tint = if (expanded) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun DashedVerticalDivider() {
    val color = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        modifier = Modifier
            .width(1.5.dp)
            .height(22.dp)
    ) {
        drawLine(
            color = color,
            start = Offset(size.width / 2f, 0f),
            end = Offset(size.width / 2f, size.height),
            strokeWidth = size.width,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
        )
    }
}
