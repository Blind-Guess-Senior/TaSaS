package io.github.blindguesssenior.tasas

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import io.github.blindguesssenior.tasas.data.backup.DatabaseBackupManager
import io.github.blindguesssenior.tasas.data.local.DatabaseCoordinator
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.preferences.UserPreferencesRepository
import io.github.blindguesssenior.tasas.data.repository.TaSaSRepository
import io.github.blindguesssenior.tasas.data.repository.WorkspaceItem
import io.github.blindguesssenior.tasas.ui.components.PdfThumbnailCache
import io.github.blindguesssenior.tasas.util.VideoFrameLoader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex

class AppContainer(val appContext: Context) {
    private val coordinator = DatabaseCoordinator(dbFactory = { TaSaSDatabase.create(appContext) })

    val dbGeneration: StateFlow<Int> = coordinator.generation

    val database: TaSaSDatabase
        get() = coordinator.database

    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(appContext)

    val repository: TaSaSRepository = TaSaSRepository(coordinator)
    val backupManager: DatabaseBackupManager = DatabaseBackupManager(appContext, coordinator)
    internal val watchedFolderSyncMutex = Mutex()

    internal fun observeActiveWorkspace(
        workspaces: Flow<List<WorkspaceItem>> = repository.observeWorkspaces()
    ): Flow<WorkspaceItem?> {
        val preferredId = preferencesRepository.preferences.map { it.activeWorkspaceId }.distinctUntilChanged()
        return combine(workspaces, preferredId) { list, id ->
            list.firstOrNull { it.id == id } ?: list.firstOrNull()
        }
    }
}

class TaSaSApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            VideoFrameLoader.clearCache()
            PdfThumbnailCache.clearCache()
        }
    }
}
