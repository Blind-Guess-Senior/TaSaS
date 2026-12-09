package io.github.blindguesssenior.tasas.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.WorkspaceItem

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
