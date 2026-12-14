package io.github.blindguesssenior.tasas.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver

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

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = ::commitAndDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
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

            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                item {
                    Column {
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
                    }
                }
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
        }
    }
}
