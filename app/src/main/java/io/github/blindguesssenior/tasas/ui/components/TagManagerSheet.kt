package io.github.blindguesssenior.tasas.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.TagColorPalette
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.TagSortOrder
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagManagerSheet(
    workspaceName: String,
    workspaceTags: List<TagItem>,
    colorGroups: List<ColorGroupItem>,
    tagSortOrder: TagSortOrder,
    tagGroupByColor: Boolean,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    onDismiss: () -> Unit,
    onSetSortOrder: (TagSortOrder) -> Unit,
    onSetGroupByColor: (Boolean) -> Unit,
    onCreateTag: (String, Int, Long?) -> Unit,
    onUpdateTag: (Long, String, Int, Long?) -> Unit,
    onRemoveTagFromWorkspace: (Long) -> Unit,
    onCreateColorGroup: (String, Int, (Long) -> Unit) -> Unit,
    onUpdateColorGroup: (Long, String, Int) -> Unit,
    onDeleteColorGroup: (Long) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val groupsById = remember(colorGroups) { colorGroups.associateBy { it.id } }

    var showSortMenu by remember { mutableStateOf(false) }
    var editingTag by remember { mutableStateOf<TagItem?>(null) }
    var createTagInitialGroupId by remember { mutableStateOf<Long?>(null) }
    var showCreateTag by remember { mutableStateOf(false) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<ColorGroupItem?>(null) }

    // 3-stage sheet:
    // 1. PartiallyExpanded (low half-sheet) <-> 2. Expanded (high sheet) <-> 3. Inner list scroll
    // Snapshot on every new finger-down (PointerEventPass.Initial):
    // - If the list was scrolled when touched down, hitting top stops cleanly ("顿住").
    // - If the list was ALREADY at top when touched down, pulling down smoothly enters low / dismiss.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val groupedListState = rememberLazyListState()
    val flatListState = rememberLazyListState()
    val activeListState = if (tagGroupByColor) groupedListState else flatListState

    var gestureStartedAtTop by remember(activeListState) { mutableStateOf(true) }

    val trackTouchAtTop = Modifier.pointerInput(activeListState) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.pressed && !it.previousPressed }) {
                    gestureStartedAtTop = !activeListState.canScrollBackward
                }
            }
        }
    }

    val listScrollGuard = remember(activeListState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (activeListState.canScrollBackward) {
                    gestureStartedAtTop = false
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                return if (available.y > 0f && !gestureStartedAtTop) {
                    Offset(0f, available.y)
                } else {
                    Offset.Zero
                }
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                return if (available.y > 0f && !gestureStartedAtTop) {
                    Velocity(0f, available.y)
                } else {
                    Velocity.Zero
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        // Fixed 90% max height guarantees both PartiallyExpanded (50%) and Expanded (90%) stops
        // always exist regardless of how many tags are present.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 16.dp)
        ) {
            // Header row: title + creation actions (always visible in both low & high stops)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.tag_manager_title, workspaceName),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { showCreateGroup = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.color_group_new))
                    }
                    TextButton(
                        onClick = {
                            createTagInitialGroupId = null
                            showCreateTag = true
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.tag_new))
                    }
                }
            }

            // View controls row: Sort selector on LEFT | subtle vertical divider | Group toggle on RIGHT
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    AssistChip(
                        onClick = { showSortMenu = true },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.Sort,
                                contentDescription = stringResource(R.string.action_sort),
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        trailingIcon = {
                            Icon(
                                Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = {
                            Text(
                                stringResource(
                                    when (tagSortOrder) {
                                        TagSortOrder.NAME_ASC -> R.string.tag_sort_name
                                        TagSortOrder.COLOR -> R.string.tag_sort_color
                                        TagSortOrder.CREATED_DESC -> R.string.tag_sort_created
                                        TagSortOrder.UPDATED_DESC -> R.string.tag_sort_updated
                                    }
                                )
                            )
                        }
                    )
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        TagSortOrder.entries.forEach { order ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            when (order) {
                                                TagSortOrder.NAME_ASC -> R.string.tag_sort_name
                                                TagSortOrder.COLOR -> R.string.tag_sort_color
                                                TagSortOrder.CREATED_DESC -> R.string.tag_sort_created
                                                TagSortOrder.UPDATED_DESC -> R.string.tag_sort_updated
                                            }
                                        )
                                    )
                                },
                                trailingIcon = if (tagSortOrder == order) {
                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                } else {
                                    null
                                },
                                onClick = {
                                    showSortMenu = false
                                    onSetSortOrder(order)
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                VerticalDivider(
                    modifier = Modifier
                        .height(24.dp)
                        .padding(horizontal = 12.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )

                FilterChip(
                    selected = tagGroupByColor,
                    onClick = { onSetGroupByColor(!tagGroupByColor) },
                    label = { Text(stringResource(R.string.tag_group_by_color)) }
                )
            }

            HorizontalDivider()

            if (tagGroupByColor) {
                val tagsByGroupId = remember(workspaceTags) {
                    workspaceTags.filter { it.colorGroupId != null }.groupBy { it.colorGroupId!! }
                }
                val ungroupedTags = remember(workspaceTags, groupsById) {
                    workspaceTags.filter { it.colorGroupId == null || it.colorGroupId !in groupsById }
                }

                LazyColumn(
                    state = groupedListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .then(trackTouchAtTop)
                        .nestedScroll(listScrollGuard),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
                ) {
                    colorGroups.forEach { group ->
                        val groupColor = TagColorResolver.resolveGroupColor(group, wallpaperTagColors, colorScheme)
                        val groupTags = tagsByGroupId[group.id].orEmpty()
                        item(key = "group_header_${group.id}") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, bottom = 4.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { editingGroup = group }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(4.dp)
                                                .height(20.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(groupColor)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(14.dp)
                                                .clip(CircleShape)
                                                .background(groupColor)
                                        )
                                        if (showColorGroupNames) {
                                            Text(
                                                text = group.name.ifBlank { TagColorResolver.toHex(groupColor) },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            shape = CircleShape
                                        ) {
                                            Text(
                                                text = "${groupTags.size}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                createTagInitialGroupId = group.id
                                                showCreateTag = true
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Add,
                                                contentDescription = stringResource(R.string.tag_new),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { editingGroup = group },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Edit,
                                                contentDescription = stringResource(R.string.color_group_edit),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        if (!group.isBuiltin) {
                                            IconButton(
                                                onClick = { onDeleteColorGroup(group.id) },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = stringResource(R.string.action_delete),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        items(groupTags, key = { it.id }) { tag ->
                            TagSheetRow(
                                tag = tag,
                                resolvedColor = groupColor,
                                groupLabel = null,
                                onEdit = { editingTag = tag },
                                onDelete = { onRemoveTagFromWorkspace(tag.id) },
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        }
                    }

                    if (ungroupedTags.isNotEmpty()) {
                        item(key = "ungrouped_header") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp, bottom = 4.dp, start = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Label,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = stringResource(R.string.tag_ungrouped_section),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${ungroupedTags.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        items(ungroupedTags, key = { it.id }) { tag ->
                            val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                            TagSheetRow(
                                tag = tag,
                                resolvedColor = resolved,
                                groupLabel = null,
                                onEdit = { editingTag = tag },
                                onDelete = { onRemoveTagFromWorkspace(tag.id) }
                            )
                        }
                    }
                }
            } else {
                if (colorGroups.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 8.dp)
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
                                    if (showColorGroupNames) {
                                        Surface(
                                            shape = RoundedCornerShape(20.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(20.dp))
                                                .border(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.outlineVariant,
                                                    RoundedCornerShape(20.dp)
                                                )
                                                .clickable { editingGroup = group }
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
                                                    text = group.name.ifBlank { TagColorResolver.toHex(groupColor) },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(groupColor)
                                                .clickable { editingGroup = group }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp, start = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Label,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(R.string.section_tags),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (workspaceTags.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Text(
                            text = stringResource(R.string.tag_workspace_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 32.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        state = flatListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .then(trackTouchAtTop)
                            .nestedScroll(listScrollGuard),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        items(workspaceTags, key = { it.id }) { tag ->
                            val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                            val groupName = if (showColorGroupNames) {
                                tag.colorGroupId?.let { groupsById[it]?.name?.takeIf { n -> n.isNotBlank() } }
                            } else {
                                null
                            }
                            TagSheetRow(
                                tag = tag,
                                resolvedColor = resolved,
                                groupLabel = groupName,
                                onEdit = { editingTag = tag },
                                onDelete = { onRemoveTagFromWorkspace(tag.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateTag) {
        val initGroup = createTagInitialGroupId?.let { groupsById[it] }
        TagEditDialog(
            title = stringResource(R.string.tag_new),
            initialName = "",
            initialColor = initGroup?.colorArgb ?: TagColorPalette.NO_COLOR,
            initialGroupId = createTagInitialGroupId,
            colorGroups = colorGroups,
            wallpaperTagColors = wallpaperTagColors,
            showColorGroupNames = showColorGroupNames,
            onCreateColorGroup = onCreateColorGroup,
            onDismiss = { showCreateTag = false },
            onConfirm = { name, color, groupId ->
                onCreateTag(name, color, groupId)
                showCreateTag = false
            }
        )
    }

    editingTag?.let { tag ->
        TagEditDialog(
            title = stringResource(R.string.tag_edit),
            initialName = tag.name,
            initialColor = tag.colorArgb,
            initialGroupId = tag.colorGroupId,
            colorGroups = colorGroups,
            wallpaperTagColors = wallpaperTagColors,
            showColorGroupNames = showColorGroupNames,
            onCreateColorGroup = onCreateColorGroup,
            onDismiss = { editingTag = null },
            onConfirm = { name, color, groupId ->
                onUpdateTag(tag.id, name, color, groupId)
                editingTag = null
            }
        )
    }

    if (showCreateGroup) {
        ColorGroupEditDialog(
            initial = null,
            wallpaperTagColors = wallpaperTagColors,
            onDismiss = { showCreateGroup = false },
            onSave = { name, argb ->
                onCreateColorGroup(name, argb) {}
                showCreateGroup = false
            }
        )
    }

    editingGroup?.let { group ->
        ColorGroupEditDialog(
            initial = group,
            wallpaperTagColors = wallpaperTagColors,
            onDismiss = { editingGroup = null },
            onSave = { name, argb ->
                onUpdateColorGroup(group.id, name, argb)
                editingGroup = null
            },
            onDelete = if (!group.isBuiltin) {
                {
                    onDeleteColorGroup(group.id)
                    editingGroup = null
                }
            } else {
                null
            }
        )
    }
}

@Composable
private fun TagSheetRow(
    tag: TagItem,
    resolvedColor: Color?,
    groupLabel: String?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    ListItem(
        modifier = modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(tag.name) },
        supportingContent = {
            Text(
                buildString {
                    append(stringResource(R.string.workspace_file_count, tag.fileCount))
                    if (!groupLabel.isNullOrBlank()) append(" · $groupLabel")
                }
            )
        },
        leadingContent = if (resolvedColor != null) {
            {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(resolvedColor)
                )
            }
        } else {
            null
        },
        trailingContent = {
            Row {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagEditDialog(
    title: String,
    initialName: String,
    initialColor: Int,
    initialGroupId: Long?,
    colorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    onCreateColorGroup: (String, Int, (Long) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String, Int, Long?) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(initialName) }
    var selectedColor by remember { mutableIntStateOf(initialColor) }
    var selectedGroupId by remember { mutableStateOf(initialGroupId) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.tag_input_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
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

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            colorGroups.forEach { group ->
                                val groupColor = TagColorResolver.resolveGroupColor(group, wallpaperTagColors, colorScheme)
                                val isSelected = selectedGroupId == group.id
                                if (showColorGroupNames) {
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            if (isSelected) {
                                                selectedGroupId = null
                                                selectedColor = TagColorPalette.NO_COLOR
                                            } else {
                                                selectedGroupId = group.id
                                                selectedColor = group.colorArgb
                                            }
                                        },
                                        label = {
                                            Text(group.name.ifBlank { TagColorResolver.toHex(groupColor) })
                                        },
                                        leadingIcon = {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(groupColor)
                                            )
                                        }
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(groupColor)
                                            .then(
                                                if (isSelected) {
                                                    Modifier.border(
                                                        3.dp,
                                                        MaterialTheme.colorScheme.onSurface,
                                                        CircleShape
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clickable {
                                                if (isSelected) {
                                                    selectedGroupId = null
                                                    selectedColor = TagColorPalette.NO_COLOR
                                                } else {
                                                    selectedGroupId = group.id
                                                    selectedColor = group.colorArgb
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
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

                            IconButton(
                                onClick = { showCreateGroupDialog = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = stringResource(R.string.color_group_new)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.trim().isNotEmpty(),
                onClick = { onConfirm(name.trim(), selectedColor, selectedGroupId) }
            ) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )

    if (showCreateGroupDialog) {
        ColorGroupEditDialog(
            initial = null,
            wallpaperTagColors = wallpaperTagColors,
            onDismiss = { showCreateGroupDialog = false },
            onSave = { groupName, argb ->
                onCreateColorGroup(groupName, argb) { newGroupId ->
                    selectedGroupId = newGroupId
                    selectedColor = argb
                }
                showCreateGroupDialog = false
            }
        )
    }
}

@Composable
private fun ColorGroupEditDialog(
    initial: ColorGroupItem?,
    wallpaperTagColors: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, Int) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val isBuiltinWallpaperLocked = initial?.isBuiltin == true && wallpaperTagColors
    var groupName by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var selectedArgb by remember(initial) {
        mutableIntStateOf(
            initial?.colorArgb?.takeIf { it != TagColorPalette.NO_COLOR }
                ?: TagColorPalette.colors.first()
        )
    }
    var showCustomPicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial == null) R.string.color_group_new else R.string.color_group_edit
                )
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text(stringResource(R.string.color_group_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (isBuiltinWallpaperLocked) {
                    val liveColor = TagColorResolver.resolveGroupColor(initial!!, true, colorScheme)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(liveColor)
                        )
                        Text(
                            text = stringResource(R.string.settings_wallpaper_tag_colors),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TagColorPalette.colors.forEach { argb ->
                            val isSelected = argb == selectedArgb && !showCustomPicker
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(
                                                3.dp,
                                                MaterialTheme.colorScheme.onSurface,
                                                CircleShape
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable {
                                        selectedArgb = argb
                                        showCustomPicker = false
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        FilterChip(
                            selected = showCustomPicker,
                            onClick = { showCustomPicker = !showCustomPicker },
                            label = { Text(stringResource(R.string.tag_custom_color)) }
                        )
                    }
                    AnimatedVisibility(visible = showCustomPicker) {
                        HsvColorPicker(
                            initialArgb = selectedArgb,
                            onColorChanged = { selectedArgb = it }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(groupName.trim(), selectedArgb) }
            ) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(
                            stringResource(R.string.action_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    )
}
