package io.github.blindguesssenior.tasas

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import io.github.blindguesssenior.tasas.data.backup.DatabaseBackupManager
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.preferences.UserPreferencesRepository
import io.github.blindguesssenior.tasas.data.repository.TaSaSRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppContainer(val appContext: Context) {
    @Volatile
    private var _database: TaSaSDatabase = TaSaSDatabase.create(appContext)

    private val _dbGeneration = MutableStateFlow(0)
    val dbGeneration: StateFlow<Int> = _dbGeneration.asStateFlow()

    val database: TaSaSDatabase
        get() = _database

    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(appContext)

    val repository: TaSaSRepository = TaSaSRepository(dbProvider = { _database })

    val backupManager: DatabaseBackupManager = DatabaseBackupManager(
        context = appContext,
        databaseProvider = { _database },
        onDatabaseReplaced = {
            _database = TaSaSDatabase.create(appContext)
            _dbGeneration.value = _dbGeneration.value + 1
        }
    )
}

class TaSaSApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .build()
    }
}
