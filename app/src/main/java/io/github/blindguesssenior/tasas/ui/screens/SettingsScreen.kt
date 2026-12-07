package io.github.blindguesssenior.tasas.ui.screens

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.BuildConfig
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.ThemeMode
import io.github.blindguesssenior.tasas.data.repository.UserPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    onNavigateBack: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetFileTapAction: (FileTapAction) -> Unit,
    onSetAlwaysAskOpenWith: (Boolean) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onRestoreBackup: (Uri) -> Unit,
    onOpenRecoveryScan: () -> Unit
) {
    var showThemeDialog by remember { mutableStateOf(false) }
    var showTapActionDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-sqlite3")
    ) { uri ->
        if (uri != null) onExportBackup(uri)
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onRestoreBackup(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置与数据") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            SectionHeader("外观")
            ListItem(
                headlineContent = { Text("深浅色主题") },
                supportingContent = {
                    Text(
                        when (preferences.themeMode) {
                            ThemeMode.SYSTEM -> "跟随系统"
                            ThemeMode.LIGHT -> "浅色"
                            ThemeMode.DARK -> "深色"
                        }
                    )
                },
                modifier = Modifier.clickable { showThemeDialog = true }
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = { Text("Material You 动态取色") },
                    supportingContent = { Text("跟随系统壁纸配色") },
                    trailingContent = {
                        Switch(
                            checked = preferences.dynamicColor,
                            onCheckedChange = onSetDynamicColor
                        )
                    }
                )
            }

            HorizontalDivider()
            SectionHeader("交互")

            ListItem(
                headlineContent = { Text("单击文件行为") },
                supportingContent = {
                    Text(
                        when (preferences.fileTapAction) {
                            FileTapAction.OPEN_FILE -> "打开文件（右侧按钮改标签）"
                            FileTapAction.EDIT_TAGS -> "修改标签（右侧按钮打开文件）"
                        }
                    )
                },
                modifier = Modifier.clickable { showTapActionDialog = true }
            )
            ListItem(
                headlineContent = { Text("每次打开文件时询问应用") },
                supportingContent = { Text("关闭后直接使用系统默认应用打开") },
                trailingContent = {
                    Switch(
                        checked = preferences.alwaysAskOpenWith,
                        onCheckedChange = onSetAlwaysAskOpenWith
                    )
                }
            )

            HorizontalDivider()
            SectionHeader("数据与维护")

            ListItem(
                headlineContent = { Text("导出备份") },
                supportingContent = { Text("将数据导出为本地备份文件") },
                leadingContent = { Icon(Icons.Default.Backup, contentDescription = null) },
                modifier = Modifier.clickable {
                    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    exportLauncher.launch("tasas_backup_$ts.db")
                }
            )
            ListItem(
                headlineContent = { Text("恢复备份") },
                supportingContent = { Text("从本地备份文件恢复数据") },
                leadingContent = { Icon(Icons.Default.Restore, contentDescription = null) },
                modifier = Modifier.clickable {
                    restoreLauncher.launch(arrayOf("*/*"))
                }
            )
            ListItem(
                headlineContent = { Text("找回缺失文件") },
                supportingContent = { Text("扫描目录并重新关联已移动或重命名的文件") },
                leadingContent = { Icon(Icons.Default.FindReplace, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenRecoveryScan)
            )

            HorizontalDivider()
            SectionHeader("关于")
            ListItem(
                headlineContent = { Text("TaSaS") },
                supportingContent = {
                    Text("版本 ${BuildConfig.VERSION_NAME} · GPL-3.0")
                }
            )
        }
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("选择主题") },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "跟随系统"
                                        ThemeMode.LIGHT -> "浅色"
                                        ThemeMode.DARK -> "深色"
                                    }
                                )
                            },
                            leadingContent = {
                                RadioButton(
                                    selected = preferences.themeMode == mode,
                                    onClick = {
                                        onSetThemeMode(mode)
                                        showThemeDialog = false
                                    }
                                )
                            },
                            modifier = Modifier.clickable {
                                onSetThemeMode(mode)
                                showThemeDialog = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showTapActionDialog) {
        AlertDialog(
            onDismissRequest = { showTapActionDialog = false },
            title = { Text("单击文件行为") },
            text = {
                Column {
                    FileTapAction.entries.forEach { action ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    when (action) {
                                        FileTapAction.OPEN_FILE -> "打开文件"
                                        FileTapAction.EDIT_TAGS -> "修改标签"
                                    }
                                )
                            },
                            supportingContent = {
                                Text(
                                    when (action) {
                                        FileTapAction.OPEN_FILE -> "右侧快捷按钮一键改标签"
                                        FileTapAction.EDIT_TAGS -> "右侧快捷按钮一键打开文件"
                                    }
                                )
                            },
                            leadingContent = {
                                RadioButton(
                                    selected = preferences.fileTapAction == action,
                                    onClick = {
                                        onSetFileTapAction(action)
                                        showTapActionDialog = false
                                    }
                                )
                            },
                            modifier = Modifier.clickable {
                                onSetFileTapAction(action)
                                showTapActionDialog = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTapActionDialog = false }) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    )
}
