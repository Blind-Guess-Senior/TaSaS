package io.github.blindguesssenior.tasas.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.PictureAsPdf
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SingleFileTagSheet(
    file: FileItem,
    workspaceTags: List<TagItem>,
    colorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    onDismiss: () -> Unit,
    onCreateOrAttachTag: (String, Int?, Long?, (Long?) -> Unit) -> Unit,
    onCommitChanges: (List<Long>, Map<Long, Long?>, Map<Long, Int?>) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val groupsById = remember(colorGroups) { colorGroups.associateBy { it.id } }
    val initialIds = remember(file.id) { file.tags.map { it.id } }
    val initialTimestamps = remember(file.id) { file.tags.associate { it.id to it.timestampMs } }
    val initialPageIndices = remember(file.id) { file.tags.associate { it.id to it.pageIndex } }

    var selectedIds by remember(file.id) { mutableStateOf(initialIds) }
    var draftTimestamps by remember(file.id) { mutableStateOf(initialTimestamps) }
    var draftPageIndices by remember(file.id) { mutableStateOf(initialPageIndices) }
    var newTagName by remember { mutableStateOf("") }
    var activeGroupFilterId by remember(file.id) { mutableStateOf<Long?>(null) }
    var reorderExpanded by remember(file.id) { mutableStateOf(false) }
    var frameSectionExpanded by remember(file.id) { mutableStateOf(false) }
    var pdfSectionExpanded by remember(file.id) { mutableStateOf(false) }
    var pickingFrameForTag by remember { mutableStateOf<TagItem?>(null) }
    var pickingPageForTag by remember { mutableStateOf<TagItem?>(null) }

    val isVideo = remember(file.mimeType, file.isMissing) {
        MimeUtils.isVideo(file.mimeType) && !file.isMissing
    }
    val isPdf = remember(file.mimeType, file.isMissing) {
        MimeUtils.isPdf(file.mimeType) && !file.isMissing
    }

    val tagLookup = remember(workspaceTags, file.tags) {
        (workspaceTags + file.tags).associateBy { it.id }
    }

    val selectedTagsOrdered = remember(selectedIds, tagLookup) {
        selectedIds.mapNotNull { tagLookup[it] }
    }

    val visibleTags = rememberVisibleTags(workspaceTags, activeGroupFilterId, newTagName)
    val scope = rememberCoroutineScope()
    val creations = remember(scope) { PendingTagCreations(scope) }

    fun commitAndDismiss() = creations.commit {
        val deduped = selectedIds.distinct()
        if (deduped != initialIds || draftTimestamps != initialTimestamps || draftPageIndices != initialPageIndices) {
            onCommitChanges(deduped, draftTimestamps, draftPageIndices)
        }
        onDismiss()
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = ::commitAndDismiss,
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
                TextButton(onClick = ::commitAndDismiss, enabled = !creations.isCommitting) {
                    Text(stringResource(R.string.action_save))
                }
            }
            Spacer(Modifier.height(8.dp))

            TagSheetSearchAndCreateBar(
                query = newTagName,
                enabled = !creations.isCommitting,
                onQueryChange = { newTagName = it },
                onCreate = { name ->
                    val targetGroup = activeGroupFilterId?.let { groupsById[it] }
                    creations.create(
                        start = { onCreateOrAttachTag(name, targetGroup?.colorArgb, targetGroup?.id, it) }
                    ) { tagId ->
                        selectedIds = (selectedIds + tagId).distinct()
                    }
                    newTagName = ""
                }
            )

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
                        TagFilterChip(
                            label = tag.name,
                            selected = checked,
                            color = resolved,
                            onClick = {
                                selectedIds = if (checked) selectedIds - tag.id else selectedIds + tag.id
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
                TagAnchorBindingSection(
                    title = stringResource(R.string.video_frame_section_title),
                    expanded = frameSectionExpanded,
                    onToggleExpanded = { frameSectionExpanded = !frameSectionExpanded },
                    tags = selectedTagsOrdered,
                    groupsById = groupsById,
                    wallpaperTagColors = wallpaperTagColors,
                    icon = Icons.Default.MovieFilter,
                    labelForTag = { tag ->
                        draftTimestamps[tag.id]?.let(MimeUtils::formatTimestamp)
                    },
                    unsetLabel = stringResource(R.string.video_frame_unset),
                    onPickTag = { pickingFrameForTag = it }
                )
            }

            if (isPdf && selectedTagsOrdered.isNotEmpty()) {
                TagAnchorBindingSection(
                    title = stringResource(R.string.pdf_page_section_title),
                    expanded = pdfSectionExpanded,
                    onToggleExpanded = { pdfSectionExpanded = !pdfSectionExpanded },
                    tags = selectedTagsOrdered,
                    groupsById = groupsById,
                    wallpaperTagColors = wallpaperTagColors,
                    icon = Icons.Default.PictureAsPdf,
                    labelForTag = { tag ->
                        draftPageIndices[tag.id]?.let { "P.${it + 1}" }
                    },
                    unsetLabel = stringResource(R.string.pdf_page_unset),
                    onPickTag = { pickingPageForTag = it }
                )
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

    pickingPageForTag?.let { tag ->
        PdfPagePickerDialog(
            filePath = file.filePath,
            tagName = tag.name,
            initialPageIndex = draftPageIndices[tag.id],
            lastModified = file.lastModified,
            onDismiss = { pickingPageForTag = null },
            onConfirm = { pageIdx ->
                draftPageIndices = draftPageIndices + (tag.id to pageIdx)
                pickingPageForTag = null
            }
        )
    }
}

@Composable
private fun TagAnchorBindingSection(
    title: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    tags: List<TagItem>,
    groupsById: Map<Long, ColorGroupItem>,
    wallpaperTagColors: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    labelForTag: (TagItem) -> String?,
    unsetLabel: String,
    onPickTag: (TagItem) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Spacer(Modifier.height(12.dp))
    HorizontalDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpanded)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Icon(
            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    AnimatedVisibility(visible = expanded) {
        Column {
            tags.forEach { tag ->
                val boundLabel = labelForTag(tag)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPickTag(tag) }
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
                            text = boundLabel ?: unsetLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (boundLabel != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Icon(
                            imageVector = icon,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchTagSheet(
    selectedCount: Int,
    workspaceTags: List<TagItem>,
    colorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    onDismiss: () -> Unit,
    onCreateOrAttachTag: (String, Int?, Long?, (Long?) -> Unit) -> Unit,
    onCommitBatch: (Set<Long>, Set<Long>) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val groupsById = remember(colorGroups) { colorGroups.associateBy { it.id } }
    var newTagName by remember { mutableStateOf("") }
    var activeGroupFilterId by remember { mutableStateOf<Long?>(null) }
    var tagsToAdd by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var tagsToRemove by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val visibleTags = rememberVisibleTags(workspaceTags, activeGroupFilterId, newTagName)
    val scope = rememberCoroutineScope()
    val creations = remember(scope) { PendingTagCreations(scope) }

    fun commitAndDismiss() = creations.commit {
        if (tagsToAdd.isNotEmpty() || tagsToRemove.isNotEmpty()) {
            onCommitBatch(tagsToAdd, tagsToRemove)
        }
        onDismiss()
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = ::commitAndDismiss,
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
                TextButton(onClick = ::commitAndDismiss, enabled = !creations.isCommitting) {
                    Text(stringResource(R.string.action_save))
                }
            }
            Spacer(Modifier.height(8.dp))

            TagSheetSearchAndCreateBar(
                query = newTagName,
                enabled = !creations.isCommitting,
                onQueryChange = { newTagName = it },
                onCreate = { name ->
                    val targetGroup = activeGroupFilterId?.let { groupsById[it] }
                    creations.create(
                        start = { onCreateOrAttachTag(name, targetGroup?.colorArgb, targetGroup?.id, it) }
                    ) { tagId ->
                        tagsToAdd = tagsToAdd + tagId
                        tagsToRemove = tagsToRemove - tagId
                    }
                    newTagName = ""
                }
            )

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

            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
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
private fun TagSheetSearchAndCreateBar(
    query: String,
    enabled: Boolean,
    onQueryChange: (String) -> Unit,
    onCreate: (String) -> Unit
) {
    val name = query.trim()
    val canCreate = enabled && name.isNotEmpty()
    val submit = { if (canCreate) onCreate(name) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            enabled = enabled,
            label = { Text(stringResource(R.string.tag_input_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.weight(1f)
        )
        Button(enabled = canCreate, onClick = submit) {
            Text(stringResource(R.string.action_add))
        }
    }
}

@Composable
private fun rememberVisibleTags(tags: List<TagItem>, groupId: Long?, query: String): List<TagItem> =
    remember(tags, groupId, query) {
        val name = query.trim()
        tags.filter { tag ->
            (groupId == null || tag.colorGroupId == groupId) && tag.name.contains(name, ignoreCase = true)
        }
    }

private class PendingTagCreations(private val scope: CoroutineScope) {
    private val pending = mutableSetOf<CompletableDeferred<Unit>>()
    var isCommitting by mutableStateOf(false)
        private set

    fun create(start: ((Long?) -> Unit) -> Unit, onCreated: (Long) -> Unit) {
        if (isCommitting) return
        val completion = CompletableDeferred<Unit>()
        pending += completion
        start { tagId ->
            try {
                if (tagId != null) onCreated(tagId)
            } finally {
                pending -= completion
                completion.complete(Unit)
            }
        }
    }

    fun commit(onReady: () -> Unit) {
        if (isCommitting) return
        isCommitting = true
        val outstanding = pending.toList()
        scope.launch {
            outstanding.awaitAll()
            onReady()
        }
    }
}
