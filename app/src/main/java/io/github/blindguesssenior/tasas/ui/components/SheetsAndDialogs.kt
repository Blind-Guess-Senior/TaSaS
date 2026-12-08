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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.TagColorPalette
import io.github.blindguesssenior.tasas.data.repository.TagDisplayMode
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
    allGlobalTags: List<TagItem>,
    colorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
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
    var reorderExpanded by remember(file.id) { mutableStateOf(false) }
    var frameSectionExpanded by remember(file.id) { mutableStateOf(false) }
    var pickingFrameForTag by remember { mutableStateOf<TagItem?>(null) }

    val isVideo = remember(file.mimeType, file.isMissing) {
        MimeUtils.isVideo(file.mimeType) && !file.isMissing
    }

    val tagLookup = remember(workspaceTags, allGlobalTags, file.tags) {
        (workspaceTags + allGlobalTags + file.tags).associateBy { it.id }
    }

    val selectedTagsOrdered = remember(selectedIds, tagLookup) {
        selectedIds.mapNotNull { tagLookup[it] }
    }

    val suggestions = remember(newTagName, allGlobalTags, workspaceTags) {
        val q = newTagName.trim()
        if (q.isEmpty()) {
            emptyList()
        } else {
            val wsIds = workspaceTags.map { it.id }.toSet()
            allGlobalTags.filter {
                it.id !in wsIds && it.name.contains(q, ignoreCase = true)
            }.take(5)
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
                    onCreateOrAttachTag(name, null, null) { tagId ->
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

            if (suggestions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    suggestions.forEach { tag ->
                        AssistChip(
                            onClick = {
                                onCreateOrAttachTag(tag.name, tag.colorArgb, tag.colorGroupId) { tagId ->
                                    selectedIds = (selectedIds + tagId).distinct()
                                }
                                newTagName = ""
                            },
                            label = { Text(tag.name) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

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
                    workspaceTags.forEach { tag ->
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
                                    if (tag.colorArgb != 0) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(Color(tag.colorArgb))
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
                                            val mutable = selectedIds.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index - 1, item)
                                            selectedIds = mutable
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
                                            val mutable = selectedIds.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index + 1, item)
                                            selectedIds = mutable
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
                                    if (tag.colorArgb != 0) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(Color(tag.colorArgb))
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
    onDismiss: () -> Unit,
    onCreateOrAttachTag: (String, Int?, Long?, (Long) -> Unit) -> Unit,
    onCommitBatch: (Set<Long>, Set<Long>) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val groupsById = remember(colorGroups) { colorGroups.associateBy { it.id } }
    var newTagName by remember { mutableStateOf("") }
    var tagsToAdd by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var tagsToRemove by remember { mutableStateOf<Set<Long>>(emptySet()) }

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
                    onCreateOrAttachTag(name, null, null) { tagId ->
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

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()

            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(workspaceTags, key = { it.id }) { tag ->
                    val willAdd = tag.id in tagsToAdd
                    val willRemove = tag.id in tagsToRemove
                    val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                    ListItem(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagManagerSheet(
    workspaceName: String,
    workspaceTags: List<TagItem>,
    colorGroups: List<ColorGroupItem>,
    tagDisplayMode: TagDisplayMode,
    wallpaperTagColors: Boolean,
    onDismiss: () -> Unit,
    onSetDisplayMode: (TagDisplayMode) -> Unit,
    onCreateTag: (String, Int, Long?) -> Unit,
    onUpdateTag: (Long, String, Int, Long?) -> Unit,
    onRemoveTagFromWorkspace: (Long) -> Unit,
    onCreateColorGroup: (String, Int, Int, (Long) -> Unit) -> Unit,
    onDeleteColorGroup: (Long) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val groupsById = remember(colorGroups) { colorGroups.associateBy { it.id } }

    var editingTag by remember { mutableStateOf<TagItem?>(null) }
    var showCreate by remember { mutableStateOf(false) }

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
                Text(
                    text = stringResource(R.string.tag_manager_title, workspaceName),
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(onClick = { showCreate = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.tag_new))
                }
            }

            // Sort / Group mode selector (#29)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TagDisplayMode.entries.forEach { mode ->
                    FilterChip(
                        selected = tagDisplayMode == mode,
                        onClick = { onSetDisplayMode(mode) },
                        label = {
                            Text(
                                stringResource(
                                    when (mode) {
                                        TagDisplayMode.NAME -> R.string.tag_display_name
                                        TagDisplayMode.COLOR_SORT -> R.string.tag_display_color_sort
                                        TagDisplayMode.COLOR_GROUP -> R.string.tag_display_color_group
                                    }
                                )
                            )
                        }
                    )
                }
            }

            HorizontalDivider()

            if (workspaceTags.isEmpty()) {
                Text(
                    text = stringResource(R.string.tag_workspace_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else if (tagDisplayMode == TagDisplayMode.COLOR_GROUP) {
                val noColorLabel = stringResource(R.string.tag_no_color)
                val grouped = remember(workspaceTags, groupsById, wallpaperTagColors, colorScheme, noColorLabel) {
                    val buckets = linkedMapOf<String, Triple<String, Color?, MutableList<TagItem>>>()
                    for (tag in workspaceTags) {
                        val key = TagColorResolver.colorBucketKey(tag, groupsById, wallpaperTagColors) ?: "__none__"
                        val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                        val group = tag.colorGroupId?.let { groupsById[it] }
                        val header = when {
                            key == "__none__" -> noColorLabel
                            group != null -> group.name
                            resolved != null -> TagColorResolver.toHex(resolved)
                            else -> noColorLabel
                        }
                        buckets.getOrPut(key) { Triple(header, resolved, mutableListOf()) }.third.add(tag)
                    }
                    buckets.entries.toList()
                }

                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    grouped.forEach { (key, triple) ->
                        val (headerTitle, headerColor, tagsInGroup) = triple
                        item(key = "header_$key") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 4.dp, start = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (headerColor != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(headerColor)
                                    )
                                }
                                Text(
                                    text = headerTitle,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        items(tagsInGroup, key = { it.id }) { tag ->
                            val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                            ListItem(
                                headlineContent = { Text(tag.name) },
                                supportingContent = { Text(stringResource(R.string.workspace_file_count, tag.fileCount)) },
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
                                    Row {
                                        IconButton(onClick = { editingTag = tag }) {
                                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit))
                                        }
                                        IconButton(onClick = { onRemoveTagFromWorkspace(tag.id) }) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(workspaceTags, key = { it.id }) { tag ->
                        val resolved = TagColorResolver.resolveTagColor(tag, groupsById, wallpaperTagColors, colorScheme)
                        val groupName = tag.colorGroupId?.let { groupsById[it]?.name }
                        ListItem(
                            headlineContent = { Text(tag.name) },
                            supportingContent = {
                                Text(
                                    buildString {
                                        append(stringResource(R.string.workspace_file_count, tag.fileCount))
                                        if (groupName != null) append(" · $groupName")
                                    }
                                )
                            },
                            leadingContent = if (resolved != null) {
                                {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(resolved)
                                    )
                                }
                            } else {
                                null
                            },
                            trailingContent = {
                                Row {
                                    IconButton(onClick = { editingTag = tag }) {
                                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit))
                                    }
                                    IconButton(onClick = { onRemoveTagFromWorkspace(tag.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                                    }
                                }
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showCreate) {
        TagEditDialog(
            title = stringResource(R.string.tag_new),
            initialName = "",
            initialColor = TagColorPalette.NO_COLOR,
            initialGroupId = null,
            colorGroups = colorGroups,
            wallpaperTagColors = wallpaperTagColors,
            onCreateColorGroup = onCreateColorGroup,
            onDeleteColorGroup = onDeleteColorGroup,
            onDismiss = { showCreate = false },
            onConfirm = { name, color, groupId ->
                onCreateTag(name, color, groupId)
                showCreate = false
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
            onCreateColorGroup = onCreateColorGroup,
            onDeleteColorGroup = onDeleteColorGroup,
            onDismiss = { editingTag = null },
            onConfirm = { name, color, groupId ->
                onUpdateTag(tag.id, name, color, groupId)
                editingTag = null
            }
        )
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

@Composable
private fun TagEditDialog(
    title: String,
    initialName: String,
    initialColor: Int,
    initialGroupId: Long?,
    colorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
    onCreateColorGroup: (String, Int, Int, (Long) -> Unit) -> Unit,
    onDeleteColorGroup: (Long) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String, Int, Long?) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(initialName) }
    var selectedColor by remember { mutableIntStateOf(initialColor) }
    var selectedGroupId by remember { mutableStateOf(initialGroupId) }
    var showCustomPicker by remember { mutableStateOf(false) }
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

                // Named Color Groups (mandatory for color in wallpaper mode; optional in custom mode)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.color_group_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = { showCreateGroupDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.color_group_new))
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selectedGroupId == null && (wallpaperTagColors || selectedColor == TagColorPalette.NO_COLOR),
                        onClick = {
                            selectedGroupId = null
                            selectedColor = TagColorPalette.NO_COLOR
                            showCustomPicker = false
                        },
                        label = { Text(stringResource(R.string.tag_no_color)) }
                    )

                    colorGroups.forEach { group ->
                        val groupColor = TagColorResolver.resolveGroupColor(group, wallpaperTagColors, colorScheme)
                        FilterChip(
                            selected = selectedGroupId == group.id,
                            onClick = {
                                selectedGroupId = group.id
                                selectedColor = group.colorArgb
                                showCustomPicker = false
                            },
                            label = { Text(group.name) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(groupColor)
                                )
                            }
                        )
                    }
                }

                // Preset swatches + Custom HSV Color Picker (#28) when not in wallpaper-only mode
                if (!wallpaperTagColors) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TagColorPalette.colors.forEach { argb ->
                            val isSelected = selectedGroupId == null && argb == selectedColor && !showCustomPicker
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
                                        selectedGroupId = null
                                        selectedColor = argb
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
                            onClick = {
                                selectedGroupId = null
                                showCustomPicker = !showCustomPicker
                            },
                            label = { Text(stringResource(R.string.tag_custom_color)) }
                        )
                    }

                    AnimatedVisibility(visible = showCustomPicker) {
                        HsvColorPicker(
                            initialArgb = selectedColor,
                            onColorChanged = { argb ->
                                selectedGroupId = null
                                selectedColor = argb
                            }
                        )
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
        CreateColorGroupDialog(
            wallpaperTagColors = wallpaperTagColors,
            onDismiss = { showCreateGroupDialog = false },
            onConfirm = { groupName, argb, slot ->
                onCreateColorGroup(groupName, argb, slot) { newGroupId ->
                    selectedGroupId = newGroupId
                    selectedColor = argb
                }
                showCreateGroupDialog = false
            }
        )
    }
}

@Composable
private fun CreateColorGroupDialog(
    wallpaperTagColors: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, Int, Int) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    var groupName by remember { mutableStateOf("") }
    var selectedSlot by remember { mutableIntStateOf(0) }
    var selectedArgb by remember { mutableIntStateOf(TagColorPalette.colors.first()) }
    var showCustomPicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.color_group_new)) },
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

                if (wallpaperTagColors) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        for (slot in 0 until TagColorResolver.WALLPAPER_SLOT_COUNT) {
                            val slotColor = TagColorResolver.wallpaperSlotColor(slot, colorScheme)
                            val isSelected = slot == selectedSlot
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(slotColor)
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
                                    .clickable { selectedSlot = slot },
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
                enabled = groupName.trim().isNotEmpty(),
                onClick = {
                    val argb = if (wallpaperTagColors) TagColorPalette.NO_COLOR else selectedArgb
                    onConfirm(groupName.trim(), argb, selectedSlot)
                }
            ) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
