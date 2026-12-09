package io.github.blindguesssenior.tasas.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.SortOrder
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import io.github.blindguesssenior.tasas.ui.screens.LibraryAction

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryTopBar(
    workspaceName: String?,
    viewMode: ViewMode,
    selectedFileIds: Set<Long>,
    onAction: (LibraryAction) -> Unit,
    onOpenDrawer: () -> Unit,
    onSearch: () -> Unit,
    onBatchTag: () -> Unit,
    onAddToWorkspace: () -> Unit
) {
    var showSortMenu by remember { mutableStateOf(false) }
    var showSelectionMenu by remember { mutableStateOf(false) }

    if (selectedFileIds.isNotEmpty()) {
        TopAppBar(
            title = { Text(stringResource(R.string.selection_count, selectedFileIds.size)) },
            navigationIcon = {
                IconButton(onClick = { onAction(LibraryAction.ClearSelection) }) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_cancel_selection)
                    )
                }
            },
            actions = {
                TextButton(onClick = onBatchTag) {
                    Icon(
                        Icons.AutoMirrored.Filled.Label,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_tag))
                }
                Box {
                    IconButton(onClick = { showSelectionMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more))
                    }
                    DropdownMenu(
                        expanded = showSelectionMenu,
                        onDismissRequest = { showSelectionMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_select_all_visible)) },
                            onClick = {
                                showSelectionMenu = false
                                onAction(LibraryAction.SelectAllVisible)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_add_to_other_workspace)) },
                            onClick = {
                                showSelectionMenu = false
                                onAddToWorkspace()
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.action_remove_from_workspace),
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showSelectionMenu = false
                                onAction(LibraryAction.RemoveFiles(selectedFileIds))
                            }
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        )
    } else {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onOpenDrawer) {
                    Icon(
                        Icons.Default.Menu,
                        contentDescription = stringResource(R.string.action_open_drawer)
                    )
                }
            },
            title = {
                Text(
                    text = workspaceName ?: stringResource(R.string.app_name),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            actions = {
                IconButton(onClick = onSearch) {
                    Icon(Icons.Default.Search, contentDescription = stringResource(R.string.action_search))
                }
                IconButton(onClick = {
                    val next = if (viewMode == ViewMode.LIST) {
                        ViewMode.GRID
                    } else {
                        ViewMode.LIST
                    }
                    onAction(LibraryAction.SetViewMode(next))
                }) {
                    Icon(
                        imageVector = if (viewMode == ViewMode.LIST) {
                            Icons.Default.GridView
                        } else {
                            Icons.AutoMirrored.Filled.ViewList
                        },
                        contentDescription = stringResource(R.string.action_switch_view)
                    )
                }
                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.action_sort))
                    }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        SortOrder.entries.forEach { order ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            when (order) {
                                                SortOrder.NAME_ASC -> R.string.sort_name_asc
                                                SortOrder.ADDED_DESC -> R.string.sort_added_desc
                                                SortOrder.MODIFIED_DESC -> R.string.sort_modified_desc
                                                SortOrder.SIZE_DESC -> R.string.sort_size_desc
                                            }
                                        )
                                    )
                                },
                                onClick = {
                                    onAction(LibraryAction.SetSortOrder(order))
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }
        )
    }
}
