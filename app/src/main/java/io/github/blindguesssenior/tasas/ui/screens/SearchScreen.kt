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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    searchState: SearchState,
    workspaceTags: List<TagItem>,
    allGlobalTags: List<TagItem>,
    colorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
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
    val groupsById = remember(colorGroups) { colorGroups.associateBy { it.id } }
    var showMenu by remember { mutableStateOf(false) }

    val availableTags = if (searchState.searchAllWorkspaces) allGlobalTags else workspaceTags
    val parsed = remember(searchState.query) { SearchQueryParser.parse(searchState.query) }

    val selectedTags = remember(availableTags, searchState.selectedTagIds) {
        availableTags.filter { it.id in searchState.selectedTagIds }
    }

    val candidateTags = remember(availableTags, searchState.selectedTagIds, parsed.activeHashPrefix) {
        val unselected = availableTags.filter { it.id !in searchState.selectedTagIds }
        val hashPrefix = parsed.activeHashPrefix
        if (hashPrefix != null) {
            if (hashPrefix.isEmpty()) unselected
            else unselected.filter { it.name.contains(hashPrefix, ignoreCase = true) }
        } else {
            unselected
        }
    }

    // Distinct colors / color groups present in the active search scope (#27)
    val availableColorFilters = remember(availableTags, groupsById, wallpaperTagColors, colorScheme) {
        val seen = linkedMapOf<String, Pair<String, Color>>()
        for (tag in availableTags) {
            val key = TagColorResolver.colorBucketKey(tag, groupsById, wallpaperTagColors) ?: continue
            if (key in seen) continue
            val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme) ?: continue
            val group = tag.colorGroupId?.let { groupsById[it] }
            val label = group?.name ?: TagColorResolver.toHex(resolved)
            seen[key] = label to resolved
        }
        seen.entries.map { Triple(it.key, it.value.first, it.value.second) }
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
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.action_more)
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.search_include_other_workspaces)) },
                                trailingIcon = if (searchState.searchAllWorkspaces) {
                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                } else {
                                    null
                                },
                                onClick = {
                                    showMenu = false
                                    onToggleAllWorkspaces()
                                }
                            )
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
            if (selectedTags.isNotEmpty() || candidateTags.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    selectedTags.forEach { tag ->
                        val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                        FilterChip(
                            selected = true,
                            onClick = { onToggleTag(tag.id) },
                            label = { Text(tag.name) },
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
                            },
                            trailingIcon = {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.action_clear),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }

                    candidateTags.forEach { tag ->
                        val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                        FilterChip(
                            selected = false,
                            onClick = {
                                onToggleTag(tag.id)
                                if (parsed.activeHashPrefix != null) {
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

                if (selectedTags.size >= 2) {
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

            // Color / Color-group filter strip (#27)
            if (availableColorFilters.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    availableColorFilters.forEach { (key, label, color) ->
                        val selected = key in searchState.selectedColorKeys
                        FilterChip(
                            selected = selected,
                            onClick = { onToggleColorKey(key) },
                            label = { Text(label) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(11.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                )
                            }
                        )
                    }
                }
            }

            HorizontalDivider()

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
                }
            }
        }
    }
}
