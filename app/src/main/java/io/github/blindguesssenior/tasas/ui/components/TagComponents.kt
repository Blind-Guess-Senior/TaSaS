package io.github.blindguesssenior.tasas.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.ui.screens.LibraryAction
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver
import io.github.blindguesssenior.tasas.ui.viewmodel.LibraryFilterState

@Composable
internal fun TagFilterChip(
    label: String,
    selected: Boolean,
    color: Color?,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (color != null) {
            { Box(Modifier.size(10.dp).clip(CircleShape).background(color)) }
        } else {
            null
        }
    )
}

@Composable
internal fun MatchModeBar(
    mode: FilterMode,
    onToggleMode: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = false,
    onClear: (() -> Unit)? = null
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showLabel) {
                Text(
                    text = stringResource(R.string.filter_match_logic),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilterMode.entries.forEach { option ->
                FilterChip(
                    selected = mode == option,
                    onClick = { if (mode != option) onToggleMode() },
                    label = { Text(option.name) }
                )
            }
        }
        if (onClear != null) {
            TextButton(onClick = onClear) { Text(stringResource(R.string.action_clear)) }
        }
    }
}

@Composable
internal fun SelectedTagsFilterBar(
    selectedCount: Int,
    mode: FilterMode,
    onToggleMode: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (selectedCount <= 0) return
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectedCount >= 2) {
            MatchModeBar(mode = mode, onToggleMode = onToggleMode, showLabel = true)
        } else {
            Text(
                text = stringResource(R.string.selected_tags_count, selectedCount),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onClear) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.action_clear_selected_tags, selectedCount))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryTagFilterBar(
    tags: List<TagItem>,
    filter: LibraryFilterState,
    expanded: Boolean,
    groupsById: Map<Long, ColorGroupItem>,
    wallpaperTagColors: Boolean,
    onAction: (LibraryAction) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val tagChip: @Composable (TagItem) -> Unit = { tag ->
        TagFilterChip(
            label = "${tag.name} (${tag.fileCount})",
            selected = tag.id in filter.selectedTagIds,
            color = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme),
            onClick = { onAction(LibraryAction.ToggleFilterTag(tag.id)) }
        )
    }
    val untaggedChip: @Composable () -> Unit = {
        FilterChip(
            selected = filter.untaggedOnly,
            onClick = { onAction(LibraryAction.ToggleUntaggedOnly) },
            label = { Text(stringResource(R.string.filter_untagged)) }
        )
    }
    val layoutToggle: @Composable () -> Unit = {
        TagBarLayoutToggle(
            expanded = expanded,
            onToggle = { onAction(LibraryAction.SetTagBarExpanded(!expanded)) }
        )
    }

    if (expanded) {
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
                layoutToggle()
                DashedVerticalDivider()
            }
            untaggedChip()
            tags.forEach { tagChip(it) }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            layoutToggle()
            Spacer(Modifier.width(8.dp))
            DashedVerticalDivider()
            Spacer(Modifier.width(8.dp))
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "__untagged__") { untaggedChip() }
                items(tags, key = { it.id }) { tagChip(it) }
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
internal fun ColorGroupFilterStrip(
    colorGroups: List<ColorGroupItem>,
    selectedGroupId: Long?,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    onToggleGroup: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = stringResource(R.string.color_group_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                colorGroups.forEach { group ->
                    val groupColor = TagColorResolver.resolveGroupColor(group, wallpaperTagColors, colorScheme)
                    val isSelected = selectedGroupId == group.id
                    if (showColorGroupNames) {
                        val label = group.name.ifBlank { TagColorResolver.toHex(groupColor) }
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (isSelected) {
                                groupColor.copy(alpha = 0.22f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) groupColor else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(20.dp)
                                )
                                .clickable { onToggleGroup(group.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(groupColor)
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(groupColor)
                                .then(
                                    if (isSelected) {
                                        Modifier.border(
                                            2.5.dp,
                                            MaterialTheme.colorScheme.onSurface,
                                            CircleShape
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { onToggleGroup(group.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
