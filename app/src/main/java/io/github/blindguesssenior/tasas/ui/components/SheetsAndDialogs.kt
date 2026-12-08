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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.WorkspaceItem
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver
import io.github.blindguesssenior.tasas.util.MimeUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceSheet(
    workspaces: List<WorkspaceItem>,
    activeWorkspaceId: Long?,
    onDismiss: () -> Unit,
    onSelect: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingWorkspace by remember { mutableStateOf<WorkspaceItem?>(null) }
    var deletingWorkspace by remember { mutableStateOf<WorkspaceItem?>(null) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.workspace_sheet_title), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_new))
                }
            }
            HorizontalDivider()
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(workspaces, key = { it.id }) { ws ->
                    val isActive = ws.id == activeWorkspaceId
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(ws.name) },
                        supportingContent = { Text(stringResource(R.string.workspace_file_count, ws.fileCount)) },
                        leadingContent = {
                            if (isActive) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { renamingWorkspace = ws }) {
                                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_rename))
                                }
                                if (workspaces.size > 1) {
                                    IconButton(onClick = { deletingWorkspace = ws }) {
                                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                                    }
                                }
                            }
                        },
                        modifier = Modifier.clickable {
                            onSelect(ws.id)
                            onDismiss()
                        }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showCreateDialog) {
        TextInputDialog(
            title = stringResource(R.string.workspace_new_title),
            label = stringResource(R.string.workspace_name_label),
            initialValue = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = {
                onCreate(it)
                showCreateDialog = false
            }
        )
    }

    renamingWorkspace?.let { ws ->
        TextInputDialog(
            title = stringResource(R.string.workspace_rename_title),
            label = stringResource(R.string.workspace_new_name_label),
            initialValue = ws.name,
            onDismiss = { renamingWorkspace = null },
            onConfirm = {
                onRename(ws.id, it)
                renamingWorkspace = null
            }
        )
    }

    deletingWorkspace?.let { ws ->
        AlertDialog(
            onDismissRequest = { deletingWorkspace = null },
            title = { Text(stringResource(R.string.workspace_delete_title, ws.name)) },
            text = { Text(stringResource(R.string.workspace_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(ws.id)
                    deletingWorkspace = null
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingWorkspace = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SingleFileTagSheet(
    file: FileItem,
    workspaceTags: List<TagItem>,
    colorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    onDismiss: () -> Unit,
    onCreateOrAttachTag: (String, Int?, Long?, (Long) -> Unit) -> Unit,
    onCommitChanges: (List<Long>, Map<Long, Long?>) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val groupsById = remember(colorGroups) { colorGroups.associateBy { it.id } }
    val initialIds = remember(file.id) { file.tags.map { it.id } }
    val initialTimestamps = remember(file.id) { file.tags.associate { it.id to it.timestampMs } }

    var selectedIds by remember(file.id) { mutableStateOf(initialIds) }
    var draftTimestamps by remember(file.id) { mutableStateOf(initialTimestamps) }
    var newTagName by remember { mutableStateOf("") }
    var activeGroupFilterId by remember(file.id) { mutableStateOf<Long?>(null) }
    var reorderExpanded by remember(file.id) { mutableStateOf(false) }
    var frameSectionExpanded by remember(file.id) { mutableStateOf(false) }
    var pickingFrameForTag by remember { mutableStateOf<TagItem?>(null) }

    val isVideo = remember(file.mimeType, file.isMissing) {
        MimeUtils.isVideo(file.mimeType) && !file.isMissing
    }

    val tagLookup = remember(workspaceTags, file.tags) {
        (workspaceTags + file.tags).associateBy { it.id }
    }

    val selectedTagsOrdered = remember(selectedIds, tagLookup) {
        selectedIds.mapNotNull { tagLookup[it] }
    }

    val visibleTags = remember(workspaceTags, activeGroupFilterId, newTagName) {
        val q = newTagName.trim()
        workspaceTags.filter { tag ->
            val matchesGroup = activeGroupFilterId == null || tag.colorGroupId == activeGroupFilterId
            val matchesQuery = q.isEmpty() || tag.name.contains(q, ignoreCase = true)
            matchesGroup && matchesQuery
        }
    }

    fun commitAndDismiss() {
        val deduped = selectedIds.distinct()
        if (deduped != initialIds || draftTimestamps != initialTimestamps) {
            onCommitChanges(deduped, draftTimestamps)
        }
        onDismiss()
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { commitAndDismiss() },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = file.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { commitAndDismiss() }) {
                    Text(stringResource(R.string.action_save))
                }
            }
            Spacer(Modifier.height(8.dp))

            val submitNewTag = {
                val name = newTagName.trim()
                if (name.isNotEmpty()) {
                    val targetGroup = activeGroupFilterId?.let { groupsById[it] }
                    onCreateOrAttachTag(
                        name,
                        targetGroup?.colorArgb,
                        targetGroup?.id
                    ) { tagId ->
                        selectedIds = (selectedIds + tagId).distinct()
                    }
                    newTagName = ""
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newTagName,
                    onValueChange = { newTagName = it },
                    label = { Text(stringResource(R.string.tag_input_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitNewTag() }),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = newTagName.trim().isNotEmpty(),
                    onClick = submitNewTag
                ) {
                    Text(stringResource(R.string.action_add))
                }
            }

            if (colorGroups.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                ColorGroupFilterStrip(
                    colorGroups = colorGroups,
                    selectedGroupId = activeGroupFilterId,
                    wallpaperTagColors = wallpaperTagColors,
                    showColorGroupNames = showColorGroupNames,
                    onToggleGroup = { id ->
                        activeGroupFilterId = if (activeGroupFilterId == id) null else id
                    }
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 6.dp)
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
                Text(
                    text = stringResource(R.string.tag_workspace_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    visibleTags.forEach { tag ->
                        val checked = tag.id in selectedIds
                        val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                        FilterChip(
                            selected = checked,
                            onClick = {
                                selectedIds = if (checked) {
                                    selectedIds - tag.id
                                } else {
                                    (selectedIds + tag.id).distinct()
                                }
                            },
                            label = { Text(tag.name) },
                            leadingIcon = if (resolved != null) {
                                {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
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
            }

            if (selectedTagsOrdered.size >= 2) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { reorderExpanded = !reorderExpanded }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.tag_order_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = if (reorderExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AnimatedVisibility(visible = reorderExpanded) {
                    Column {
                        selectedTagsOrdered.forEachIndexed { index, tag ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                                    if (resolved != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(resolved)
                                        )
                                    }
                                    Text(
                                        text = tag.name,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                Row {
                                    IconButton(
                                        enabled = index > 0,
                                        onClick = {
                                            val prevId = selectedTagsOrdered.getOrNull(index - 1)?.id ?: return@IconButton
                                            val mutable = selectedIds.toMutableList()
                                            val curIdx = mutable.indexOf(tag.id)
                                            val prevIdx = mutable.indexOf(prevId)
                                            if (curIdx > 0 && prevIdx >= 0) {
                                                mutable[curIdx] = prevId
                                                mutable[prevIdx] = tag.id
                                                selectedIds = mutable
                                            }
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.KeyboardArrowUp,
                                            contentDescription = stringResource(R.string.tag_move_up),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        enabled = index < selectedTagsOrdered.lastIndex,
                                        onClick = {
                                            val nextId = selectedTagsOrdered.getOrNull(index + 1)?.id ?: return@IconButton
                                            val mutable = selectedIds.toMutableList()
                                            val curIdx = mutable.indexOf(tag.id)
                                            val nextIdx = mutable.indexOf(nextId)
                                            if (curIdx >= 0 && nextIdx >= 0) {
                                                mutable[curIdx] = nextId
                                                mutable[nextIdx] = tag.id
                                                selectedIds = mutable
                                            }
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.tag_move_down),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isVideo && selectedTagsOrdered.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { frameSectionExpanded = !frameSectionExpanded }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.video_frame_section_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = if (frameSectionExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AnimatedVisibility(visible = frameSectionExpanded) {
                    Column {
                        selectedTagsOrdered.forEach { tag ->
                            val boundMs = draftTimestamps[tag.id]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { pickingFrameForTag = tag }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                                    if (resolved != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(resolved)
                                        )
                                    }
                                    Text(
                                        text = tag.name,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (boundMs != null) {
                                            MimeUtils.formatTimestamp(boundMs)
                                        } else {
                                            stringResource(R.string.video_frame_unset)
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (boundMs != null) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Icon(
                                        imageVector = Icons.Default.MovieFilter,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    pickingFrameForTag?.let { tag ->
        VideoFramePickerDialog(
            filePath = file.filePath,
            tagName = tag.name,
            initialTimestampMs = draftTimestamps[tag.id],
            lastModified = file.lastModified,
            onDismiss = { pickingFrameForTag = null },
            onConfirm = { ts ->
                draftTimestamps = draftTimestamps + (tag.id to ts)
                pickingFrameForTag = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchTagSheet(
    selectedCount: Int,
    workspaceTags: List<TagItem>,
    colorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    onDismiss: () -> Unit,
    onCreateOrAttachTag: (String, Int?, Long?, (Long) -> Unit) -> Unit,
    onCommitBatch: (Set<Long>, Set<Long>) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val groupsById = remember(colorGroups) { colorGroups.associateBy { it.id } }
    var newTagName by remember { mutableStateOf("") }
    var activeGroupFilterId by remember { mutableStateOf<Long?>(null) }
    var tagsToAdd by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var tagsToRemove by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val visibleTags = remember(workspaceTags, activeGroupFilterId, newTagName) {
        val q = newTagName.trim()
        workspaceTags.filter { tag ->
            val matchesGroup = activeGroupFilterId == null || tag.colorGroupId == activeGroupFilterId
            val matchesQuery = q.isEmpty() || tag.name.contains(q, ignoreCase = true)
            matchesGroup && matchesQuery
        }
    }

    fun commitAndDismiss() {
        if (tagsToAdd.isNotEmpty() || tagsToRemove.isNotEmpty()) {
            onCommitBatch(tagsToAdd, tagsToRemove)
        }
        onDismiss()
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { commitAndDismiss() },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.batch_tag_title, selectedCount),
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(onClick = { commitAndDismiss() }) {
                    Text(stringResource(R.string.action_save))
                }
            }
            Spacer(Modifier.height(8.dp))

            val submitBatchTag = {
                val name = newTagName.trim()
                if (name.isNotEmpty()) {
                    val targetGroup = activeGroupFilterId?.let { groupsById[it] }
                    onCreateOrAttachTag(
                        name,
                        targetGroup?.colorArgb,
                        targetGroup?.id
                    ) { tagId ->
                        tagsToAdd = tagsToAdd + tagId
                        tagsToRemove = tagsToRemove - tagId
                    }
                    newTagName = ""
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newTagName,
                    onValueChange = { newTagName = it },
                    label = { Text(stringResource(R.string.tag_input_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitBatchTag() }),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = newTagName.trim().isNotEmpty(),
                    onClick = submitBatchTag
                ) {
                    Text(stringResource(R.string.action_add))
                }
            }

            if (colorGroups.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                ColorGroupFilterStrip(
                    colorGroups = colorGroups,
                    selectedGroupId = activeGroupFilterId,
                    wallpaperTagColors = wallpaperTagColors,
                    showColorGroupNames = showColorGroupNames,
                    onToggleGroup = { id ->
                        activeGroupFilterId = if (activeGroupFilterId == id) null else id
                    }
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 4.dp)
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
            HorizontalDivider()

            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(visibleTags, key = { it.id }) { tag ->
                    val willAdd = tag.id in tagsToAdd
                    val willRemove = tag.id in tagsToRemove
                    val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(tag.name) },
                        leadingContent = if (resolved != null) {
                            {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(resolved)
                                )
                            }
                        } else {
                            null
                        },
                        trailingContent = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = willAdd,
                                    onClick = {
                                        if (willAdd) {
                                            tagsToAdd = tagsToAdd - tag.id
                                        } else {
                                            tagsToAdd = tagsToAdd + tag.id
                                            tagsToRemove = tagsToRemove - tag.id
                                        }
                                    },
                                    label = { Text(stringResource(R.string.batch_tag_add)) }
                                )
                                FilterChip(
                                    selected = willRemove,
                                    onClick = {
                                        if (willRemove) {
                                            tagsToRemove = tagsToRemove - tag.id
                                        } else {
                                            tagsToRemove = tagsToRemove + tag.id
                                            tagsToAdd = tagsToAdd - tag.id
                                        }
                                    },
                                    label = { Text(stringResource(R.string.batch_tag_remove)) }
                                )
                            }
                        }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ColorGroupFilterStrip(
    colorGroups: List<ColorGroupItem>,
    selectedGroupId: Long?,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    onToggleGroup: (Long) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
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

@Composable
fun AddToWorkspaceDialog(
    workspaces: List<WorkspaceItem>,
    activeWorkspaceId: Long?,
    onDismiss: () -> Unit,
    onTargetSelected: (Long) -> Unit
) {
    val candidates = workspaces.filter { it.id != activeWorkspaceId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_to_workspace_title)) },
        text = {
            if (candidates.isEmpty()) {
                Text(stringResource(R.string.add_to_workspace_empty))
            } else {
                Column {
                    candidates.forEach { ws ->
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(ws.name) },
                            supportingContent = { Text(stringResource(R.string.workspace_file_count, ws.fileCount)) },
                            modifier = Modifier.clickable {
                                onTargetSelected(ws.id)
                                onDismiss()
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.trim().isNotEmpty(),
                onClick = { onConfirm(text.trim()) }
            ) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
