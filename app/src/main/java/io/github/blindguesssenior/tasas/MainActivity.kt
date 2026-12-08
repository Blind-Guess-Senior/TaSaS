package io.github.blindguesssenior.tasas

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.blindguesssenior.tasas.data.repository.ThemeMode
import io.github.blindguesssenior.tasas.ui.screens.AutoTagScreen
import io.github.blindguesssenior.tasas.ui.screens.FilePickerScreen
import io.github.blindguesssenior.tasas.ui.screens.LibraryScreen
import io.github.blindguesssenior.tasas.ui.screens.PermissionScreen
import io.github.blindguesssenior.tasas.ui.screens.PickerMode
import io.github.blindguesssenior.tasas.ui.screens.SearchScreen
import io.github.blindguesssenior.tasas.ui.screens.SettingsScreen
import io.github.blindguesssenior.tasas.ui.screens.WatchedFoldersScreen
import io.github.blindguesssenior.tasas.ui.theme.TaSaSTheme
import io.github.blindguesssenior.tasas.ui.viewmodel.MainViewModel
import io.github.blindguesssenior.tasas.util.FileActions

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as TaSaSApplication
        setContent {
            val viewModel: MainViewModel = viewModel(
                factory = MainViewModel.Factory(app.container)
            )
            TaSaSApp(viewModel = viewModel)
        }
    }
}

private object Routes {
    const val LIBRARY = "library"
    const val IMPORT_PICKER = "picker/import"
    const val RECOVERY_PICKER = "picker/recovery"
    const val WATCH_PICKER = "picker/watch"
    const val RELINK_PICKER = "picker/relink/{fileId}"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val WATCHED_FOLDERS = "automation/watched_folders"
    const val AUTO_TAG = "automation/auto_tag"

    fun relinkPicker(fileId: Long) = "picker/relink/$fileId"
}

@Composable
private fun TaSaSApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val darkTheme = when (preferences.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    // Keep system status/navigation bar icon contrast in sync with in-app theme overrides
    DisposableEffect(context, darkTheme) {
        val activity = context as? ComponentActivity
        val barStyle = if (darkTheme) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        activity?.enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        onDispose {}
    }

    var hasStoragePermission by remember { mutableStateOf(FileActions.hasAllFilesAccess()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStoragePermission = FileActions.hasAllFilesAccess()
                if (hasStoragePermission) {
                    viewModel.syncWatchedFolders(silent = true)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    TaSaSTheme(
        themeMode = preferences.themeMode,
        dynamicColor = preferences.dynamicColor
    ) {
        if (!hasStoragePermission) {
            PermissionScreen(
                onRequestPermission = {
                    context.startActivity(FileActions.createAllFilesAccessIntent(context))
                }
            )
        } else {
            val navController = rememberNavController()
            Scaffold(
                contentWindowInsets = WindowInsets(0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.navigationBarsPadding()
                    )
                }
            ) { _ ->
                Box(modifier = Modifier.fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.LIBRARY
                    ) {
                        composable(Routes.LIBRARY) {
                            val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
                            val kaoDismissedForSession by viewModel.kaoDismissedForSession.collectAsStateWithLifecycle()
                            val watchedFolders by viewModel.watchedFolders.collectAsStateWithLifecycle()
                            val autoTagRules by viewModel.autoTagRules.collectAsStateWithLifecycle()
                            LibraryScreen(
                                state = libraryState,
                                onOpenImportPicker = {
                                    viewModel.dismissKeepAndroidOpenForSession()
                                    navController.navigate(Routes.IMPORT_PICKER)
                                },
                                onOpenRelinkPicker = { fileId ->
                                    viewModel.dismissKeepAndroidOpenForSession()
                                    navController.navigate(Routes.relinkPicker(fileId))
                                },
                                onOpenRecoveryScanPicker = {
                                    viewModel.dismissKeepAndroidOpenForSession()
                                    navController.navigate(Routes.RECOVERY_PICKER)
                                },
                                onOpenSearch = {
                                    viewModel.dismissKeepAndroidOpenForSession()
                                    navController.navigate(Routes.SEARCH)
                                },
                                onOpenSettings = {
                                    viewModel.dismissKeepAndroidOpenForSession()
                                    navController.navigate(Routes.SETTINGS)
                                },
                                onOpenWatchedFolders = {
                                    viewModel.dismissKeepAndroidOpenForSession()
                                    navController.navigate(Routes.WATCHED_FOLDERS)
                                },
                                onOpenAutoTag = {
                                    viewModel.dismissKeepAndroidOpenForSession()
                                    navController.navigate(Routes.AUTO_TAG)
                                },
                                watchedFolderCount = watchedFolders.size,
                                autoTagRuleCount = autoTagRules.size,
                                onSelectWorkspace = viewModel::selectWorkspace,
                                onCreateWorkspace = viewModel::createWorkspace,
                                onRenameWorkspace = viewModel::renameWorkspace,
                                onDeleteWorkspace = viewModel::deleteWorkspace,
                                onToggleFilterTag = viewModel::toggleFilterTag,
                                onToggleFilterMode = viewModel::toggleFilterMode,
                                onToggleUntaggedOnly = viewModel::toggleUntaggedOnly,
                                onClearFilters = viewModel::clearFilters,
                                onToggleFileSelection = viewModel::toggleFileSelection,
                                onSelectAllVisible = viewModel::selectAllVisibleFiles,
                                onClearSelection = viewModel::clearSelection,
                                onSetViewMode = viewModel::setViewMode,
                                onSetSortOrder = viewModel::setSortOrder,
                                onRemoveFiles = viewModel::removeFilesFromActiveWorkspace,
                                onAddFilesToWorkspace = viewModel::addFilesToWorkspace,
                                onCreateOrAttachTag = viewModel::createTagInActiveWorkspace,
                                onUpdateTag = viewModel::updateTag,
                                onRemoveTagFromWorkspace = viewModel::removeTagFromActiveWorkspace,
                                onSetTagSortOrder = viewModel::setTagSortOrder,
                                onSetTagGroupByColor = viewModel::setTagGroupByColor,
                                onSetTagBarExpanded = viewModel::setTagBarExpanded,
                                onCreateColorGroup = viewModel::createColorGroup,
                                onUpdateColorGroup = viewModel::updateColorGroup,
                                onDeleteColorGroup = viewModel::deleteColorGroup,
                                onSetFileTags = viewModel::setFileTags,
                                onBatchApplyTagChanges = viewModel::batchApplyTagChanges,
                                kaoDismissedForSession = kaoDismissedForSession,
                                onDismissKeepAndroidOpenForSession = viewModel::dismissKeepAndroidOpenForSession,
                                onDismissKeepAndroidOpen = viewModel::dismissKeepAndroidOpen
                            )
                        }

                        composable(Routes.IMPORT_PICKER) {
                            FilePickerScreen(
                                mode = PickerMode.IMPORT_FILES,
                                onNavigateBack = { navController.popBackStack() },
                                onFilesPicked = viewModel::importFiles
                            )
                        }

                        composable(Routes.RECOVERY_PICKER) {
                            FilePickerScreen(
                                mode = PickerMode.PICK_DIRECTORY_FOR_RECOVERY,
                                onNavigateBack = { navController.popBackStack() },
                                onFilesPicked = {},
                                onDirectoryPicked = viewModel::recoverMissingFiles
                            )
                        }

                        composable(
                            route = Routes.RELINK_PICKER,
                            arguments = listOf(navArgument("fileId") { type = NavType.LongType })
                        ) { backStackEntry ->
                            val fileId = backStackEntry.arguments?.getLong("fileId") ?: return@composable
                            FilePickerScreen(
                                mode = PickerMode.RELINK_SINGLE_FILE,
                                onNavigateBack = { navController.popBackStack() },
                                onFilesPicked = { picked ->
                                    picked.firstOrNull()?.let { viewModel.relinkFile(fileId, it) }
                                }
                            )
                        }

                        composable(Routes.SEARCH) {
                            val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
                            val searchState by viewModel.searchState.collectAsStateWithLifecycle()
                            val searchHits by viewModel.searchHits.collectAsStateWithLifecycle()
                            SearchScreen(
                                searchState = searchState,
                                workspaceTags = libraryState.workspaceTags,
                                allGlobalTags = libraryState.allGlobalTags,
                                workspaceColorGroups = libraryState.colorGroups,
                                wallpaperTagColors = preferences.wallpaperTagColors,
                                showColorGroupNames = preferences.showColorGroupNames,
                                hits = searchHits,
                                alwaysAskOpenWith = preferences.alwaysAskOpenWith,
                                onNavigateBack = {
                                    viewModel.resetSearchState()
                                    navController.popBackStack()
                                },
                                onQueryChange = viewModel::updateSearchScreenQuery,
                                onToggleTag = viewModel::toggleSearchScreenTag,
                                onToggleColorKey = viewModel::toggleSearchColorKey,
                                onToggleMode = viewModel::toggleSearchScreenMode,
                                onToggleAllWorkspaces = viewModel::toggleSearchAllWorkspaces
                            )
                        }

                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                preferences = preferences,
                                onNavigateBack = { navController.popBackStack() },
                                onSetThemeMode = viewModel::setThemeMode,
                                onSetDynamicColor = viewModel::setDynamicColor,
                                onSetWallpaperTagColors = viewModel::setWallpaperTagColors,
                                onSetShowColorGroupNames = viewModel::setShowColorGroupNames,
                                onSetFileTapAction = viewModel::setFileTapAction,
                                onSetAlwaysAskOpenWith = viewModel::setAlwaysAskOpenWith,
                                onExportBackup = viewModel::exportDatabaseBackup,
                                onRestoreBackup = viewModel::restoreDatabaseBackup,
                                onOpenRecoveryScan = {
                                    navController.navigate(Routes.RECOVERY_PICKER)
                                }
                            )
                        }

                        composable(Routes.WATCHED_FOLDERS) {
                            val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
                            val watchedFolders by viewModel.watchedFolders.collectAsStateWithLifecycle()
                            WatchedFoldersScreen(
                                workspaceName = libraryState.activeWorkspace?.name.orEmpty(),
                                folders = watchedFolders,
                                onNavigateBack = { navController.popBackStack() },
                                onAddFolder = { navController.navigate(Routes.WATCH_PICKER) },
                                onSyncNow = { viewModel.syncWatchedFolders(silent = false) },
                                onSetEnabled = viewModel::setWatchedFolderEnabled,
                                onSetRecursive = viewModel::setWatchedFolderRecursive,
                                onDelete = viewModel::deleteWatchedFolder
                            )
                        }

                        composable(Routes.WATCH_PICKER) {
                            FilePickerScreen(
                                mode = PickerMode.PICK_DIRECTORY_FOR_WATCH,
                                onNavigateBack = { navController.popBackStack() },
                                onFilesPicked = {},
                                onDirectoryPicked = { dir -> viewModel.addWatchedFolder(dir) }
                            )
                        }

                        composable(Routes.AUTO_TAG) {
                            val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
                            val autoTagRules by viewModel.autoTagRules.collectAsStateWithLifecycle()
                            AutoTagScreen(
                                workspaceName = libraryState.activeWorkspace?.name.orEmpty(),
                                rules = autoTagRules,
                                onNavigateBack = { navController.popBackStack() },
                                onSaveRule = viewModel::saveAutoTagRule,
                                onSetEnabled = viewModel::setAutoTagRuleEnabled,
                                onDeleteRule = viewModel::deleteAutoTagRule,
                                onApplyNow = viewModel::applyAutoTagRulesToActiveWorkspace
                            )
                        }
                    }
                }
            }
        }
    }
}
