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
import io.github.blindguesssenior.tasas.ui.screens.LibraryAction
import io.github.blindguesssenior.tasas.ui.screens.LibraryNavTarget
import io.github.blindguesssenior.tasas.ui.screens.LibraryScreen
import io.github.blindguesssenior.tasas.ui.screens.PermissionScreen
import io.github.blindguesssenior.tasas.ui.screens.PickerMode
import io.github.blindguesssenior.tasas.ui.screens.SearchScreen
import io.github.blindguesssenior.tasas.ui.screens.SettingsScreen
import io.github.blindguesssenior.tasas.ui.screens.WatchedFoldersScreen
import io.github.blindguesssenior.tasas.ui.theme.TaSaSTheme
import io.github.blindguesssenior.tasas.ui.viewmodel.AutomationViewModel
import io.github.blindguesssenior.tasas.ui.viewmodel.MainViewModel
import io.github.blindguesssenior.tasas.ui.viewmodel.SearchViewModel
import io.github.blindguesssenior.tasas.util.FileActions
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as TaSaSApplication
        setContent {
            val viewModel: MainViewModel = viewModel(
                factory = MainViewModel.Factory(app.container)
            )
            TaSaSApp(viewModel = viewModel, container = app.container)
        }
    }
}

private object Routes {
    const val LIBRARY = "library"
    const val IMPORT_PICKER = "picker/import"
    const val RECOVERY_PICKER = "picker/recovery"
    const val WATCH_PICKER = "picker/watch"
    const val RELINK_PICKER = "picker/relink/{fileId}?isDir={isDir}"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val WATCHED_FOLDERS = "automation/watched_folders"
    const val AUTO_TAG = "automation/auto_tag"

    fun relinkPicker(fileId: Long, isDirectory: Boolean) = "picker/relink/$fileId?isDir=$isDirectory"
}

@Composable
private fun TaSaSApp(viewModel: MainViewModel, container: AppContainer) {
    val automationViewModel: AutomationViewModel = viewModel(factory = AutomationViewModel.Factory(container))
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

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStoragePermission = FileActions.hasAllFilesAccess()
                if (hasStoragePermission) {
                    viewModel.onAppResume()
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

    LaunchedEffect(automationViewModel) {
        automationViewModel.snackbarMessages.collect { msg ->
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
                            val watchedFolderCount by viewModel.watchedFolderCount.collectAsStateWithLifecycle()
                            val autoTagRuleCount by viewModel.autoTagRuleCount.collectAsStateWithLifecycle()
                            LibraryScreen(
                                state = libraryState,
                                watchedFolderCount = watchedFolderCount,
                                autoTagRuleCount = autoTagRuleCount,
                                kaoDismissedForSession = kaoDismissedForSession,
                                onAction = viewModel::onLibraryAction,
                                onNavigate = { target ->
                                    viewModel.onLibraryAction(LibraryAction.DismissKeepAndroidOpenForSession)
                                    navController.navigate(
                                        when (target) {
                                            LibraryNavTarget.ImportPicker -> Routes.IMPORT_PICKER
                                            LibraryNavTarget.RecoveryPicker -> Routes.RECOVERY_PICKER
                                            is LibraryNavTarget.RelinkPicker -> Routes.relinkPicker(target.fileId, target.isDirectory)
                                            LibraryNavTarget.Search -> Routes.SEARCH
                                            LibraryNavTarget.Settings -> Routes.SETTINGS
                                            LibraryNavTarget.WatchedFolders -> Routes.WATCHED_FOLDERS
                                            LibraryNavTarget.AutoTag -> Routes.AUTO_TAG
                                        }
                                    )
                                }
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
                                onDirectoryPicked = viewModel::recoverMissingFiles
                            )
                        }

                        composable(
                            route = Routes.RELINK_PICKER,
                            arguments = listOf(
                                navArgument("fileId") { type = NavType.LongType },
                                navArgument("isDir") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                }
                            )
                        ) { backStackEntry ->
                            val fileId = backStackEntry.arguments?.getLong("fileId") ?: return@composable
                            val isDirectory = backStackEntry.arguments?.getBoolean("isDir") == true
                            val relink: (File) -> Unit = { viewModel.onLibraryAction(LibraryAction.RelinkFile(fileId, it)) }
                            FilePickerScreen(
                                mode = if (isDirectory) PickerMode.RELINK_SINGLE_DIRECTORY else PickerMode.RELINK_SINGLE_FILE,
                                onNavigateBack = { navController.popBackStack() },
                                onFilesPicked = { picked, _ -> picked.firstOrNull()?.let(relink) },
                                onDirectoryPicked = relink
                            )
                        }

                        composable(Routes.SEARCH) {
                            val (initialTags, initialMode) = remember { viewModel.currentSelectedTagFilter() }
                            val searchViewModel: SearchViewModel = viewModel(
                                factory = SearchViewModel.Factory(
                                    container = container,
                                    initialSelectedTagNames = initialTags,
                                    initialFilterMode = initialMode
                                )
                            )
                            LaunchedEffect(searchViewModel) {
                                searchViewModel.snackbarMessages.collect { msg ->
                                    snackbarHostState.showSnackbar(msg)
                                }
                            }
                            val searchState by searchViewModel.searchState.collectAsStateWithLifecycle()
                            val searchUiState by searchViewModel.uiState.collectAsStateWithLifecycle()
                            val searchHits by searchViewModel.searchHits.collectAsStateWithLifecycle()
                            SearchScreen(
                                searchState = searchState,
                                selectedTagNames = searchState.selectedTagNames,
                                workspaceTags = searchUiState.workspaceTags,
                                allGlobalTags = searchUiState.allGlobalTags,
                                workspaceColorGroups = searchUiState.workspaceColorGroups,
                                allTagsByWorkspace = searchUiState.allTagsByWorkspace,
                                colorGroupsByWorkspace = searchUiState.colorGroupsByWorkspace,
                                workspaces = searchUiState.workspaces,
                                wallpaperTagColors = preferences.wallpaperTagColors,
                                showColorGroupNames = preferences.showColorGroupNames,
                                hits = searchHits,
                                fileTapAction = preferences.fileTapAction,
                                alwaysAskOpenWith = preferences.alwaysAskOpenWith,
                                onNavigateBack = {
                                    if (searchViewModel.hasModifiedTagFilter) {
                                        val latest = searchViewModel.searchState.value
                                        viewModel.onLibraryAction(
                                            LibraryAction.ApplySearchTagSelection(
                                                tagNames = latest.selectedTagNames,
                                                filterMode = latest.filterMode
                                            )
                                        )
                                    }
                                    navController.popBackStack()
                                },
                                onQueryChange = searchViewModel::updateQuery,
                                onToggleTag = searchViewModel::toggleTagName,
                                onClearSelectedTags = searchViewModel::clearSelectedTags,
                                onToggleColorKey = searchViewModel::toggleColorKey,
                                onToggleMode = searchViewModel::toggleFilterMode,
                                onToggleAllWorkspaces = searchViewModel::toggleAllWorkspaces,
                                onCreateOrAttachTag = searchViewModel::createOrAttachTag,
                                onSetFileTags = searchViewModel::setFileTags,
                                onAddFileToWorkspace = searchViewModel::addFileToWorkspace,
                                onRemoveFileFromWorkspace = searchViewModel::removeFileFromWorkspace,
                                onRelinkFile = { fileId, isDirectory ->
                                    navController.navigate(Routes.relinkPicker(fileId, isDirectory))
                                }
                            )
                        }

                        composable(Routes.SETTINGS) {
                            val workspaces by viewModel.workspaces.collectAsStateWithLifecycle()
                            SettingsScreen(
                                preferences = preferences,
                                workspaces = workspaces,
                                onNavigateBack = { navController.popBackStack() },
                                onSetThemeMode = viewModel::setThemeMode,
                                onSetDynamicColor = viewModel::setDynamicColor,
                                onSetWallpaperTagColors = viewModel::setWallpaperTagColors,
                                onSetShowColorGroupNames = viewModel::setShowColorGroupNames,
                                onSetFileTapAction = viewModel::setFileTapAction,
                                onSetAlwaysAskOpenWith = viewModel::setAlwaysAskOpenWith,
                                onSetStartupWorkspaceId = viewModel::setStartupWorkspaceId,
                                onSetThumbnailCachePolicy = viewModel::setThumbnailCachePolicy,
                                onClearThumbnailCache = viewModel::clearThumbnailCache,
                                onExportBackup = viewModel::exportDatabaseBackup,
                                onRestoreBackup = viewModel::restoreDatabaseBackup,
                                onOpenRecoveryScan = {
                                    navController.navigate(Routes.RECOVERY_PICKER)
                                }
                            )
                        }

                        composable(Routes.WATCHED_FOLDERS) {
                            val workspaceName by automationViewModel.activeWorkspaceName.collectAsStateWithLifecycle()
                            val watchedFolders by automationViewModel.watchedFolders.collectAsStateWithLifecycle()
                            val isBusy by automationViewModel.isBusy.collectAsStateWithLifecycle()
                            WatchedFoldersScreen(
                                workspaceName = workspaceName,
                                folders = watchedFolders,
                                isBusy = isBusy,
                                onNavigateBack = { navController.popBackStack() },
                                onAddFolder = { navController.navigate(Routes.WATCH_PICKER) },
                                onSyncNow = automationViewModel::syncWatchedFolders,
                                onSetEnabled = automationViewModel::setWatchedFolderEnabled,
                                onSetRecursive = automationViewModel::setWatchedFolderRecursive,
                                onSetWatchMode = automationViewModel::setWatchedFolderMode,
                                onDelete = automationViewModel::deleteWatchedFolder
                            )
                        }

                        composable(Routes.WATCH_PICKER) {
                            FilePickerScreen(
                                mode = PickerMode.PICK_DIRECTORY_FOR_WATCH,
                                onNavigateBack = { navController.popBackStack() },
                                onDirectoryPicked = viewModel::addWatchedFolder
                            )
                        }

                        composable(Routes.AUTO_TAG) {
                            val workspaceName by automationViewModel.activeWorkspaceName.collectAsStateWithLifecycle()
                            val autoTagRules by automationViewModel.autoTagRules.collectAsStateWithLifecycle()
                            val isBusy by automationViewModel.isBusy.collectAsStateWithLifecycle()
                            AutoTagScreen(
                                workspaceName = workspaceName,
                                rules = autoTagRules,
                                isBusy = isBusy,
                                onNavigateBack = { navController.popBackStack() },
                                onSaveRule = automationViewModel::saveAutoTagRule,
                                onSetEnabled = automationViewModel::setAutoTagRuleEnabled,
                                onDeleteRule = automationViewModel::deleteAutoTagRule,
                                onApplyNow = automationViewModel::applyAutoTagRulesToActiveWorkspace
                            )
                        }
                    }
                }
            }
        }
    }
}
