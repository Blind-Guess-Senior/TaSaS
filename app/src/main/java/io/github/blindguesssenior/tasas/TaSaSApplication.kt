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
import io.github.blindguesssenior.tasas.util.ThumbnailDiskCache
import io.github.blindguesssenior.tasas.util.VideoFrameLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicBoolean

class AppContainer(val appContext: Context) {
    private val coordinator = DatabaseCoordinator(dbFactory = { TaSaSDatabase.create(appContext) })

    val dbGeneration: StateFlow<Int> = coordinator.generation

    val database: TaSaSDatabase
        get() = coordinator.database

    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(appContext)

    val repository: TaSaSRepository = TaSaSRepository(coordinator)
    val backupManager: DatabaseBackupManager = DatabaseBackupManager(appContext, coordinator)
    internal val workspaceMutex = Mutex()
    internal val watchedFolderSyncMutex = Mutex()
    internal val startupWorkspaceApplied = AtomicBoolean(false)
    internal var lastThumbnailPruneElapsedMs: Long? = null

    init {
        ThumbnailDiskCache.init(appContext)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            preferencesRepository.preferences.map { it.thumbnailCachePolicy }.distinctUntilChanged().collect { policy ->
                ThumbnailDiskCache.policy = policy
            }
        }
    }

    internal fun observeActiveWorkspace(
        workspaces: Flow<List<WorkspaceItem>> = repository.observeWorkspaces()
    ): Flow<WorkspaceItem?> {
        val workspaceIds = preferencesRepository.preferences
            .map { it.activeWorkspaceId to it.startupWorkspaceId }
            .distinctUntilChanged()
        return combine(workspaces, workspaceIds) { list, (activeId, startupId) ->
            val startupWorkspace = if (!startupWorkspaceApplied.get() && startupId != null) {
                list.firstOrNull { it.id == startupId }
            } else {
                null
            }
            startupWorkspace ?: list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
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
