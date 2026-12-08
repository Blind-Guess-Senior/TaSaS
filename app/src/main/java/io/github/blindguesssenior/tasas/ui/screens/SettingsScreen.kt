package io.github.blindguesssenior.tasas.ui.screens

import android.content.Intent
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FolderCopy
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.BuildConfig
import io.github.blindguesssenior.tasas.R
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
    onSetWallpaperTagColors: (Boolean) -> Unit,
    onSetShowColorGroupNames: (Boolean) -> Unit,
    onSetFileTapAction: (FileTapAction) -> Unit,
    onSetAlwaysAskOpenWith: (Boolean) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onRestoreBackup: (Uri) -> Unit,
    onOpenRecoveryScan: () -> Unit,
    onOpenWatchedFolders: () -> Unit,
    onOpenAutoTag: () -> Unit
) {
    val context = LocalContext.current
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
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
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
            SectionHeader(stringResource(R.string.settings_section_appearance))
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_theme)) },
                supportingContent = {
                    Text(
                        stringResource(
                            when (preferences.themeMode) {
                                ThemeMode.SYSTEM -> R.string.theme_system
                                ThemeMode.LIGHT -> R.string.theme_light
                                ThemeMode.DARK -> R.string.theme_dark
                            }
                        )
                    )
                },
                modifier = Modifier.clickable { showThemeDialog = true }
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_dynamic_color)) },
                    trailingContent = {
                        Switch(
                            checked = preferences.dynamicColor,
                            onCheckedChange = onSetDynamicColor
                        )
                    }
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_wallpaper_tag_colors)) },
                trailingContent = {
                    Switch(
                        checked = preferences.wallpaperTagColors,
                        onCheckedChange = onSetWallpaperTagColors
                    )
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_show_color_group_names)) },
                trailingContent = {
                    Switch(
                        checked = preferences.showColorGroupNames,
                        onCheckedChange = onSetShowColorGroupNames
                    )
                }
            )

            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_section_interaction))

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_tap_action)) },
                supportingContent = {
                    Text(
                        stringResource(
                            when (preferences.fileTapAction) {
                                FileTapAction.OPEN_FILE -> R.string.tap_action_open
                                FileTapAction.EDIT_TAGS -> R.string.tap_action_tag
                            }
                        )
                    )
                },
                modifier = Modifier.clickable { showTapActionDialog = true }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_always_ask_open)) },
                trailingContent = {
                    Switch(
                        checked = preferences.alwaysAskOpenWith,
                        onCheckedChange = onSetAlwaysAskOpenWith
                    )
                }
            )

            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_section_data))

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_export_backup)) },
                leadingContent = { Icon(Icons.Default.Backup, contentDescription = null) },
                modifier = Modifier.clickable {
                    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    exportLauncher.launch("tasas_backup_$ts.db")
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_restore_backup)) },
                leadingContent = { Icon(Icons.Default.Restore, contentDescription = null) },
                modifier = Modifier.clickable {
                    restoreLauncher.launch(arrayOf("*/*"))
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_recover_missing)) },
                leadingContent = { Icon(Icons.Default.FindReplace, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenRecoveryScan)
            )

            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_section_automation))

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_watched_folders)) },
                leadingContent = { Icon(Icons.Default.FolderCopy, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenWatchedFolders)
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_auto_tag)) },
                leadingContent = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenAutoTag)
            )

            HorizontalDivider()
            SectionHeader(stringResource(R.string.settings_section_about))
            ListItem(
                headlineContent = { Text(stringResource(R.string.app_name)) },
                supportingContent = { Text("${BuildConfig.VERSION_NAME} · GPL-3.0") }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.keep_android_open_title)) },
                supportingContent = { Text("keepandroidopen.org") },
                trailingContent = {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                },
                modifier = Modifier.clickable {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://keepandroidopen.org"))
                        )
                    }
                }
            )
        }
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text(stringResource(R.string.settings_theme)) },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    stringResource(
                                        when (mode) {
                                            ThemeMode.SYSTEM -> R.string.theme_system
                                            ThemeMode.LIGHT -> R.string.theme_light
                                            ThemeMode.DARK -> R.string.theme_dark
                                        }
                                    )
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
                TextButton(onClick = { showThemeDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    if (showTapActionDialog) {
        AlertDialog(
            onDismissRequest = { showTapActionDialog = false },
            title = { Text(stringResource(R.string.settings_tap_action)) },
            text = {
                Column {
                    FileTapAction.entries.forEach { action ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    stringResource(
                                        when (action) {
                                            FileTapAction.OPEN_FILE -> R.string.tap_action_open
                                            FileTapAction.EDIT_TAGS -> R.string.tap_action_tag
                                        }
                                    )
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
                TextButton(onClick = { showTapActionDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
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
