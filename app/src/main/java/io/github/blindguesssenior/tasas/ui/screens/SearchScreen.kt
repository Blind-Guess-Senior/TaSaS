package io.github.blindguesssenior.tasas.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.GlobalSearchHit
import io.github.blindguesssenior.tasas.data.repository.SearchQueryParser
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.ui.components.FileThumbnail
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver
import io.github.blindguesssenior.tasas.ui.viewmodel.SearchState
import io.github.blindguesssenior.tasas.util.FileActions
import io.github.blindguesssenior.tasas.util.MimeUtils

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    searchState: SearchState,
    workspaceTags: List<TagItem>,
    allGlobalTags: List<TagItem>,
    workspaceColorGroups: List<ColorGroupItem>,
    allColorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    hits: List<GlobalSearchHit>,
    alwaysAskOpenWith: Boolean,
    onNavigateBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onToggleTag: (Long) -> Unit,
    onToggleColorKey: (String) -> Unit,
    onToggleMode: () -> Unit,
    onToggleAllWorkspaces: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val activeColorGroups = if (searchState.searchAllWorkspaces) allColorGroups else workspaceColorGroups
    val groupsById = remember(activeColorGroups) { activeColorGroups.associateBy { it.id } }
    var showColorGroupMenu by remember { mutableStateOf(false) }

    BackHandler { onNavigateBack() }

    val availableTags = if (searchState.searchAllWorkspaces) allGlobalTags else workspaceTags
    val parsed = remember(searchState.query) { SearchQueryParser.parse(searchState.query) }

    // Preserve exact stable tag order: selecting a tag NEVER jumps it to the front
    val visibleTags = remember(
        availableTags,
        searchState.selectedTagIds,
        searchState.selectedColorKeys,
        groupsById,
        parsed.activeHashPrefix
    ) {
        val hashPrefix = parsed.activeHashPrefix
        availableTags.filter { tag ->
            val isSelected = tag.id in searchState.selectedTagIds
            val matchesHash = hashPrefix.isNullOrEmpty() ||
                tag.name.contains(hashPrefix, ignoreCase = true)
            val matchesColor = searchState.selectedColorKeys.isEmpty() ||
                TagColorResolver.colorBucketKey(tag, groupsById) in searchState.selectedColorKeys
            isSelected || (matchesHash && matchesColor)
        }
    }
    val selectedTagCount = remember(availableTags, searchState.selectedTagIds) {
        availableTags.count { it.id in searchState.selectedTagIds }
    }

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
                    // Top-right color group filter button: shows ALL color groups (including empty ones)
                    Box {
                        val hasColorFilter = searchState.selectedColorKeys.isNotEmpty()
                        IconButton(onClick = { showColorGroupMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = stringResource(R.string.color_group_title),
                                tint = if (hasColorFilter) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        DropdownMenu(
                            expanded = showColorGroupMenu,
                            onDismissRequest = { showColorGroupMenu = false }
                        ) {
                            activeColorGroups.forEachIndexed { idx, group ->
                                val key = "group:${group.id}"
                                val selected = key in searchState.selectedColorKeys
                                val resolved = TagColorResolver.resolveGroupColor(
                                    group = group,
                                    wallpaperMode = wallpaperTagColors,
                                    colorScheme = colorScheme
                                )
                                val label = if (showColorGroupNames) {
                                    group.name.ifBlank {
                                        stringResource(R.string.color_group_default_name, idx + 1)
                                    }
                                } else {
                                    group.name.ifBlank {
                                        stringResource(R.string.color_group_default_name, idx + 1)
                                    }
                                }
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
            // Rows 1–2: Tags in a 2-row vertically scrollable FlowRow (scroll UP/DOWN, never horizontal, stable order)
            if (visibleTags.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 96.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    visibleTags.forEach { tag ->
                        val isSelected = tag.id in searchState.selectedTagIds
                        val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                onToggleTag(tag.id)
                                if (!isSelected && parsed.activeHashPrefix != null) {
                                    onQueryChange(SearchQueryParser.stripTrailingHashToken(searchState.query))
                                }
                            },
                            label = { Text("#${tag.name}") },
                            leadingIcon = if (resolved != null) {
                                {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(resolved)
                                    )
                                }
                            } else {
                                null
                            }
                        )
                    }
                }

                if (selectedTagCount >= 2) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.filter_match_logic),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilterChip(
                            selected = searchState.filterMode == FilterMode.AND,
                            onClick = {
                                if (searchState.filterMode != FilterMode.AND) onToggleMode()
                            },
                            label = { Text("AND") }
                        )
                        FilterChip(
                            selected = searchState.filterMode == FilterMode.OR,
                            onClick = {
                                if (searchState.filterMode != FilterMode.OR) onToggleMode()
                            },
                            label = { Text("OR") }
                        )
                    }
                }
            }

            HorizontalDivider()

            if (hits.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = stringResource(R.string.search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    SecondaryWorkspaceScopeFooter(
                        includeOtherWorkspaces = searchState.searchAllWorkspaces,
                        onToggle = onToggleAllWorkspaces
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(hits, key = { "${it.workspaceId}_${it.file.id}" }) { hit ->
                        val activeFrameTs = remember(hit.file.tags, searchState.selectedTagIds, parsed.tagOnlyTerms) {
                            hit.file.tags.firstOrNull { tag ->
                                tag.timestampMs != null && (
                                    tag.id in searchState.selectedTagIds ||
                                        parsed.tagOnlyTerms.any { term ->
                                            tag.name.contains(term, ignoreCase = true)
                                        }
                                    )
                            }?.timestampMs
                        }
                        ListItem(
                            leadingContent = {
                                FileThumbnail(
                                    filePath = hit.file.filePath,
                                    mimeType = hit.file.mimeType,
                                    isMissing = hit.file.isMissing,
                                    videoFrameTimestampMs = activeFrameTs,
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
                                    val meta = buildString {
                                        if (searchState.searchAllWorkspaces) {
                                            append(hit.workspaceName)
                                            append(" · ")
                                        }
                                        append(MimeUtils.formatFileSize(hit.file.sizeBytes))
                                    }
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (hit.file.tags.isNotEmpty()) {
                                        TagPillsRow(
                                            tags = hit.file.tags,
                                            groupsById = groupsById,
                                            wallpaperTagColors = wallpaperTagColors
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.clickable {
                                if (!hit.file.isMissing) {
                                    FileActions.openWithDefaultApp(
                                        context = context,
                                        filePath = hit.file.filePath,
                                        mimeType = hit.file.mimeType,
                                        alwaysAsk = alwaysAskOpenWith
                                    )
                                }
                            }
                        )
                    }

                    // Low-key footer at the very bottom of results (secondary, never clutters top UI)
                    item(key = "workspace_scope_footer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            SecondaryWorkspaceScopeFooter(
                                includeOtherWorkspaces = searchState.searchAllWorkspaces,
                                onToggle = onToggleAllWorkspaces
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecondaryWorkspaceScopeFooter(
    includeOtherWorkspaces: Boolean,
    onToggle: () -> Unit
) {
    TextButton(onClick = onToggle) {
        if (includeOtherWorkspaces) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.size(6.dp))
        }
        Text(
            text = stringResource(R.string.search_include_other_workspaces),
            style = MaterialTheme.typography.labelMedium,
            color = if (includeOtherWorkspaces) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}
