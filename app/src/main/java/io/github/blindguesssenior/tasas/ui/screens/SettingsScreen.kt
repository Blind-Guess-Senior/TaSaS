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
    onExportBackup: (Uri) -> Unit,
    onRestoreBackup: (Uri) -> Unit,
    onOpenRecoveryScan: () -> Unit
) {
    var showThemeDialog by remember { mutableStateOf(false) }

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
            SectionHeader("数据与维护")

            ListItem(
                headlineContent = { Text("导出 SQLite 数据库快照") },
                supportingContent = { Text("使用 VACUUM INTO 生成一致性 .db 单文件备份") },
                leadingContent = { Icon(Icons.Default.Backup, contentDescription = null) },
                modifier = Modifier.clickable {
                    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    exportLauncher.launch("tasas_backup_$ts.db")
                }
            )
            ListItem(
                headlineContent = { Text("从 SQLite 快照恢复") },
                supportingContent = { Text("校验完整性与表结构后替换当前数据库") },
                leadingContent = { Icon(Icons.Default.Restore, contentDescription = null) },
                modifier = Modifier.clickable {
                    restoreLauncher.launch(arrayOf("*/*"))
                }
            )
            ListItem(
                headlineContent = { Text("扫描目录找回缺失文件") },
                supportingContent = { Text("通过文件大小与抽样 Hash 混合指纹自动重新关联") },
                leadingContent = { Icon(Icons.Default.FindReplace, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenRecoveryScan)
            )

            HorizontalDivider()
            SectionHeader("关于 TaSaS")
            ListItem(
                headlineContent = { Text("TaSaS (Tag Space and Search)") },
                supportingContent = {
                    Text(
                        "版本 ${BuildConfig.VERSION_NAME} · GPL-3.0 开源软件\n" +
                            "纯本地运行 · 无 INTERNET 权限 · 原始文件零修改"
                    )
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
