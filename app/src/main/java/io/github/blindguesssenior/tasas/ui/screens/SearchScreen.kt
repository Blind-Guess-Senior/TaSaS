package io.github.blindguesssenior.tasas.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.GlobalSearchHit
import io.github.blindguesssenior.tasas.data.repository.SearchQueryParser
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.WorkspaceItem
import io.github.blindguesssenior.tasas.ui.components.AddToWorkspaceDialog
import io.github.blindguesssenior.tasas.ui.components.FileItemActions
import io.github.blindguesssenior.tasas.ui.components.FileListRow
import io.github.blindguesssenior.tasas.ui.components.FolderOpenChooserDialog
import io.github.blindguesssenior.tasas.ui.components.MatchModeBar
import io.github.blindguesssenior.tasas.ui.components.SingleFileTagSheet
import io.github.blindguesssenior.tasas.ui.components.TagFilterChip
import io.github.blindguesssenior.tasas.ui.components.openFileOrFolder
import io.github.blindguesssenior.tasas.ui.components.resolveActiveFolderChildPath
import io.github.blindguesssenior.tasas.ui.components.resolveActivePdfPageIndex
import io.github.blindguesssenior.tasas.ui.components.resolveActiveVideoFrameMs
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver
import io.github.blindguesssenior.tasas.ui.viewmodel.SearchState
import io.github.blindguesssenior.tasas.util.FileActions
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    searchState: SearchState,
    selectedTagNames: Set<String>,
    workspaceTags: List<TagItem>,
    allGlobalTags: List<TagItem>,
    workspaceColorGroups: List<ColorGroupItem>,
    allTagsByWorkspace: Map<Long, List<TagItem>>,
    colorGroupsByWorkspace: Map<Long, List<ColorGroupItem>>,
    workspaces: List<WorkspaceItem>,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    hits: List<GlobalSearchHit>,
    fileTapAction: FileTapAction,
    alwaysAskOpenWith: Boolean,
    onNavigateBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onToggleTag: (String) -> Unit,
    onClearSelectedTags: () -> Unit,
    onToggleColorKey: (String) -> Unit,
    onToggleMode: () -> Unit,
    onToggleAllWorkspaces: () -> Unit,
    onCreateOrAttachTag: (Long, String, Int?, Long?, (Long?) -> Unit) -> Unit,
    onSetFileTags: (Long, Long, List<Long>, Map<Long, Long?>, Map<Long, Int?>, Map<Long, String?>) -> Unit,
    onAddFileToWorkspace: (Long, Long) -> Unit,
    onRemoveFileFromWorkspace: (Long, Long) -> Unit,
    onRelinkFile: (Long, Boolean) -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val groupsById = remember(workspaceColorGroups) { workspaceColorGroups.associateBy { it.id } }
    val groupsByIdPerWorkspace = remember(colorGroupsByWorkspace) {
        colorGroupsByWorkspace.mapValues { (_, list) -> list.associateBy { it.id } }
    }
    var showColorGroupMenu by remember { mutableStateOf(false) }
    var pendingFolderChoice by remember { mutableStateOf<Pair<FileActions.FolderOpenResult.ChooseApp, Boolean>?>(null) }
    var taggingWorkspaceId by rememberSaveable { mutableStateOf<Long?>(null) }
    var taggingFileId by rememberSaveable { mutableStateOf<Long?>(null) }
    var addToWorkspaceTarget by remember { mutableStateOf<Pair<Long, Long>?>(null) }

    val taggingHit = remember(taggingWorkspaceId, taggingFileId, hits) {
        val wsId = taggingWorkspaceId
        val fId = taggingFileId
        if (wsId != null && fId != null) {
            hits.firstOrNull { it.workspaceId == wsId && it.file.id == fId }
        } else {
            null
        }
    }

    val colorGroupFilterEnabled = !searchState.searchAllWorkspaces && workspaceColorGroups.isNotEmpty()
    LaunchedEffect(colorGroupFilterEnabled) {
        if (!colorGroupFilterEnabled) showColorGroupMenu = false
    }

    BackHandler { onNavigateBack() }

    val availableTags = remember(searchState.searchAllWorkspaces, allGlobalTags, workspaceTags, selectedTagNames) {
        if (searchState.searchAllWorkspaces) {
            allGlobalTags
        } else {
            val workspaceNames = workspaceTags.mapTo(HashSet()) { it.name.lowercase(Locale.ROOT) }
            // Keep selections from other workspaces visible so they can still be cleared here.
            workspaceTags + allGlobalTags.filter {
                val name = it.name.lowercase(Locale.ROOT)
                name in selectedTagNames && name !in workspaceNames
            }
        }
    }
    val parsed = remember(searchState.query) { SearchQueryParser.parse(searchState.query) }
    val hasHashTagQuery = parsed.tagOnlyTerms.isNotEmpty()

    // Preserve exact stable tag order: selecting a tag NEVER jumps it to the front.
    // When `#...` terms are present, filter the tag section strictly by those `#` terms.
    val visibleTags = remember(
        availableTags,
        selectedTagNames,
        searchState.selectedColorKeys,
        searchState.searchAllWorkspaces,
        groupsById,
        parsed
    ) {
        availableTags.filter { tag ->
            val isSelected = tag.name.lowercase(Locale.ROOT) in selectedTagNames
            val matchesColor = searchState.searchAllWorkspaces ||
                searchState.selectedColorKeys.isEmpty() ||
                TagColorResolver.colorBucketKey(tag, groupsById) in searchState.selectedColorKeys
            if (hasHashTagQuery) {
                SearchQueryParser.matchesTag(tag.name, parsed) && matchesColor
            } else {
                isSelected || matchesColor
            }
        }
    }

    val editOnTap = fileTapAction == FileTapAction.EDIT_TAGS

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                title = {
                    BasicTextField(
                        value = searchState.query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (searchState.query.isEmpty()) {
                                    Text(
                                        text = stringResource(
                                            if (searchState.searchAllWorkspaces) {
                                                R.string.search_hint_all
                                            } else {
                                                R.string.search_hint_workspace
                                            }
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                actions = {
                    if (searchState.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.action_clear)
                            )
                        }
                    }
                    // Tag group filter: strictly scoped to active workspace, disabled in all-workspaces mode
                    Box {
                        val hasColorFilter = colorGroupFilterEnabled && searchState.selectedColorKeys.isNotEmpty()
                        IconButton(
                            enabled = colorGroupFilterEnabled,
                            onClick = { showColorGroupMenu = true }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = stringResource(R.string.color_group_title),
                                tint = when {
                                    !colorGroupFilterEnabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                    hasColorFilter -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        DropdownMenu(
                            expanded = showColorGroupMenu && colorGroupFilterEnabled,
                            onDismissRequest = { showColorGroupMenu = false }
                        ) {
                            if (showColorGroupNames) {
                                workspaceColorGroups.forEach { group ->
                                    val key = "group:${group.id}"
                                    val selected = key in searchState.selectedColorKeys
                                    val resolved = TagColorResolver.resolveGroupColor(
                                        group = group,
                                        wallpaperMode = wallpaperTagColors,
                                        colorScheme = colorScheme
                                    )
                                    val label = group.name.ifBlank { TagColorResolver.toHex(resolved) }
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Box(
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clip(CircleShape)
                                                    .background(resolved)
                                            )
                                        },
                                        text = { Text(label) },
                                        trailingIcon = if (selected) {
                                            { Icon(Icons.Default.Check, contentDescription = null) }
                                        } else {
                                            null
                                        },
                                        onClick = { onToggleColorKey(key) }
                                    )
                                }
                            } else {
                                FlowRow(
                                    modifier = Modifier
                                        .widthIn(min = 180.dp, max = 240.dp)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    workspaceColorGroups.forEach { group ->
                                        val key = "group:${group.id}"
                                        val selected = key in searchState.selectedColorKeys
                                        val resolved = TagColorResolver.resolveGroupColor(
                                            group = group,
                                            wallpaperMode = wallpaperTagColors,
                                            colorScheme = colorScheme
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(resolved)
                                                .then(
                                                    if (selected) {
                                                        Modifier.border(
                                                            2.5.dp,
                                                            MaterialTheme.colorScheme.onSurface,
                                                            CircleShape
                                                        )
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .clickable { onToggleColorKey(key) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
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
            // Elevated header separating tag/scope filters from the scrollable file results
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(1f)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 2 full rows of vertically scrollable tags (116dp fits 2 full FilterChip rows + borders cleanly)
                    if (visibleTags.isNotEmpty() || hasHashTagQuery) {
                        if (visibleTags.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 116.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                visibleTags.forEach { tag ->
                                    val isSelected = tag.name.lowercase(Locale.ROOT) in selectedTagNames
                                    val resolved = TagColorResolver.resolveTagColor(
                                        tag,
                                        if (searchState.searchAllWorkspaces) emptyMap() else groupsById,
                                        wallpaperTagColors,
                                        colorScheme
                                    )
                                    TagFilterChip(
                                        label = "#${tag.name}",
                                        selected = isSelected,
                                        color = resolved,
                                        onClick = {
                                            onToggleTag(tag.name)
                                            if (!isSelected && hasHashTagQuery) {
                                                val stripped = SearchQueryParser.stripTrailingHashToken(searchState.query)
                                                if (stripped != searchState.query) {
                                                    onQueryChange(stripped)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.search_no_matching_tags),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }

                        // Subtle grey shadow line separating tags from the "Include other workspaces" row
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                    }

                    // Scope toggle ("Include other workspaces") + one-click clear selected tags
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = searchState.searchAllWorkspaces,
                            onClick = onToggleAllWorkspaces,
                            label = { Text(stringResource(R.string.search_include_other_workspaces)) },
                            leadingIcon = if (searchState.searchAllWorkspaces) {
                                {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else {
                                null
                            }
                        )

                        if (selectedTagNames.isNotEmpty()) {
                            TextButton(onClick = onClearSelectedTags) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.action_clear_selected_tags, selectedTagNames.size))
                            }
                        }
                    }

                    if (selectedTagNames.size >= 2) {
                        MatchModeBar(
                            mode = searchState.filterMode,
                            onToggleMode = onToggleMode,
                            showLabel = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }

            if (hits.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(hits, key = { "${it.workspaceId}_${it.file.id}" }) { hit ->
                        fun matchesFilter(tag: TagItem): Boolean =
                            tag.name.lowercase(Locale.ROOT) in selectedTagNames

                        val activeFrameTs = resolveActiveVideoFrameMs(hit.file.tags, ::matchesFilter)
                        val activePdfPage = resolveActivePdfPageIndex(hit.file.tags, ::matchesFilter)
                        val activeChildPath = resolveActiveFolderChildPath(hit.file.tags, ::matchesFilter)
                        val hitGroupsById = groupsByIdPerWorkspace[hit.workspaceId].orEmpty()
                        val editTags = {
                            taggingWorkspaceId = hit.workspaceId
                            taggingFileId = hit.file.id
                        }
                        val relink = { onRelinkFile(hit.file.id, hit.file.isDirectory) }
                        fun openHit(alwaysAsk: Boolean) {
                            openFileOrFolder(
                                context = context,
                                file = hit.file,
                                alwaysAsk = alwaysAsk,
                                alwaysAskOpenDefault = alwaysAskOpenWith,
                                onRelink = relink,
                                onChooseFolderApp = { choice, allowRemember ->
                                    pendingFolderChoice = choice to allowRemember
                                }
                            )
                        }
                        val openDefault = { openHit(alwaysAskOpenWith) }

                        FileListRow(
                            file = hit.file,
                            videoFrameTimestampMs = activeFrameTs,
                            pdfPageIndex = activePdfPage,
                            activeChildPath = activeChildPath,
                            groupsById = hitGroupsById,
                            wallpaperTagColors = wallpaperTagColors,
                            selected = false,
                            workspaceName = hit.workspaceName.takeIf { searchState.searchAllWorkspaces },
                            modifier = Modifier.clickable {
                                if (editOnTap) editTags() else openDefault()
                            },
                            actions = {
                                FileItemActions(
                                    compact = false,
                                    editOnTap = editOnTap,
                                    isMissing = hit.file.isMissing,
                                    onQuickAction = if (editOnTap) openDefault else editTags,
                                    onEditTags = editTags,
                                    onOpenWith = { openHit(true) },
                                    onAddToOtherWorkspace = { addToWorkspaceTarget = hit.workspaceId to hit.file.id },
                                    onShare = if (hit.file.isDirectory) null else {
                                        { FileActions.shareFile(context, hit.file.filePath, hit.file.mimeType) }
                                    },
                                    onRelink = relink,
                                    onRemove = { onRemoveFileFromWorkspace(hit.workspaceId, hit.file.id) }
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    taggingHit?.let { hit ->
        SingleFileTagSheet(
            file = hit.file,
            workspaceTags = allTagsByWorkspace[hit.workspaceId].orEmpty(),
            colorGroups = colorGroupsByWorkspace[hit.workspaceId].orEmpty(),
            wallpaperTagColors = wallpaperTagColors,
            showColorGroupNames = showColorGroupNames,
            onDismiss = {
                taggingWorkspaceId = null
                taggingFileId = null
            },
            onCreateOrAttachTag = { name, color, groupId, onComplete ->
                onCreateOrAttachTag(hit.workspaceId, name, color, groupId, onComplete)
            },
            onCommitChanges = { tagIds, timestamps, pageIndices, childPathsOverride ->
                onSetFileTags(hit.workspaceId, hit.file.id, tagIds, timestamps, pageIndices, childPathsOverride)
            }
        )
    }

    addToWorkspaceTarget?.let { (sourceWorkspaceId, fileId) ->
        AddToWorkspaceDialog(
            workspaces = workspaces,
            activeWorkspaceId = sourceWorkspaceId,
            onDismiss = { addToWorkspaceTarget = null },
            onTargetSelected = { targetWsId -> onAddFileToWorkspace(targetWsId, fileId) }
        )
    }

    pendingFolderChoice?.let { (choice, allowRemember) ->
        FolderOpenChooserDialog(
            choice = choice,
            allowRememberDefault = allowRemember,
            onDismiss = { pendingFolderChoice = null }
        )
    }
}
