package io.github.blindguesssenior.tasas.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.WorkspaceItem
import io.github.blindguesssenior.tasas.ui.screens.LibraryNavTarget

@Composable
internal fun LibraryDrawer(
    workspaces: List<WorkspaceItem>,
    activeWorkspaceId: Long?,
    tagCount: Int,
    watchedFolderCount: Int,
    autoTagRuleCount: Int,
    onSelectWorkspace: (Long) -> Unit,
    onManageWorkspaces: () -> Unit,
    onManageTags: () -> Unit,
    onNavigate: (LibraryNavTarget) -> Unit
) {
    ModalDrawerSheet(modifier = Modifier.width(304.dp)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Label,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = stringResource(R.string.app_name),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 30.sp,
                    letterSpacing = 1.5.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))
            Text(
                text = stringResource(R.string.drawer_workspaces),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
            )
            workspaces.forEach { workspace ->
                LibraryDrawerItem(
                    label = workspace.name,
                    icon = Icons.Default.Folder,
                    onClick = { onSelectWorkspace(workspace.id) },
                    selected = workspace.id == activeWorkspaceId,
                    count = workspace.fileCount,
                    workspaceItem = true
                )
            }
            LibraryDrawerItem(
                label = stringResource(R.string.drawer_manage_workspaces),
                icon = Icons.Default.Edit,
                onClick = onManageWorkspaces,
                workspaceItem = true
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
            LibraryDrawerItem(
                label = stringResource(R.string.drawer_manage_tags),
                icon = Icons.AutoMirrored.Filled.Label,
                count = tagCount.takeIf { it > 0 },
                onClick = onManageTags
            )
            LibraryDrawerItem(
                label = stringResource(R.string.settings_watched_folders),
                icon = Icons.Default.FolderCopy,
                count = watchedFolderCount.takeIf { it > 0 },
                onClick = { onNavigate(LibraryNavTarget.WatchedFolders) }
            )
            LibraryDrawerItem(
                label = stringResource(R.string.settings_auto_tag),
                icon = Icons.Default.AutoAwesome,
                count = autoTagRuleCount.takeIf { it > 0 },
                onClick = { onNavigate(LibraryNavTarget.AutoTag) }
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
            LibraryDrawerItem(
                label = stringResource(R.string.drawer_settings),
                icon = Icons.Default.Settings,
                onClick = { onNavigate(LibraryNavTarget.Settings) }
            )
        }
    }
}

@Composable
private fun LibraryDrawerItem(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    selected: Boolean = false,
    count: Int? = null,
    workspaceItem: Boolean = false
) {
    NavigationDrawerItem(
        label = {
            Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        icon = {
            Icon(icon, contentDescription = null, modifier = Modifier.size(if (workspaceItem) 20.dp else 22.dp))
        },
        badge = if (count != null) {
            { Text(count.toString(), style = MaterialTheme.typography.labelMedium) }
        } else {
            null
        },
        selected = selected,
        onClick = onClick,
        modifier = Modifier
            .padding(NavigationDrawerItemDefaults.ItemPadding)
            .height(if (workspaceItem) 48.dp else 50.dp)
    )
}

@Composable
internal fun TagBarLayoutToggle(
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(
                if (expanded) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    Color.Transparent
                }
            )
            .border(
                width = 1.dp,
                color = if (expanded) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = shape
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (expanded) Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,
            contentDescription = stringResource(
                if (expanded) R.string.tag_bar_collapse else R.string.tag_bar_expand
            ),
            tint = if (expanded) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun DashedVerticalDivider() {
    val color = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        modifier = Modifier
            .width(1.5.dp)
            .height(22.dp)
    ) {
        drawLine(
            color = color,
            start = Offset(size.width / 2f, 0f),
            end = Offset(size.width / 2f, size.height),
            strokeWidth = size.width,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
        )
    }
}
