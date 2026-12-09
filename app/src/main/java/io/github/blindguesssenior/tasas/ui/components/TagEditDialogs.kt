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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.TagColorPalette
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagEditDialog(
    title: String,
    initialName: String,
    initialColorArgb: Int,
    initialGroupId: Long?,
    colorGroups: List<ColorGroupItem>,
    wallpaperTagColors: Boolean,
    showColorGroupNames: Boolean,
    onCreateColorGroup: (String, Int, (Long) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String, Int, Long?) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    var name by remember(initialName, initialColorArgb, initialGroupId) { mutableStateOf(initialName) }
    var selectedColor by remember(initialName, initialColorArgb, initialGroupId) { mutableIntStateOf(initialColorArgb) }
    var selectedGroupId by remember(initialName, initialColorArgb, initialGroupId) { mutableStateOf(initialGroupId) }
    var showCreateGroupDialog by remember(initialName, initialColorArgb, initialGroupId) { mutableStateOf(false) }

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
internal fun ColorGroupEditDialog(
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
