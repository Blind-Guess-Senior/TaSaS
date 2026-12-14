package io.github.blindguesssenior.tasas.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.local.DatabaseCoordinator
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceEntity
import io.github.blindguesssenior.tasas.data.repository.TaSaSRepository
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseBackupManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: TaSaSDatabase
    private lateinit var manager: DatabaseBackupManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(TaSaSDatabase.DB_NAME)
        db = openDb()
        manager = DatabaseBackupManager(
            context = context,
            databaseProvider = { db },
            onDatabaseReplaced = {
                db = openDb()
            }
        )
    }

    @After
    fun tearDown() {
        runCatching { db.close() }
        context.deleteDatabase(TaSaSDatabase.DB_NAME)
    }

    private fun openDb(): TaSaSDatabase =
        Room.databaseBuilder(context, TaSaSDatabase::class.java, TaSaSDatabase.DB_NAME)
            .addMigrations(
                TaSaSDatabase.MIGRATION_1_2,
                TaSaSDatabase.MIGRATION_2_3,
                TaSaSDatabase.MIGRATION_3_4,
                TaSaSDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

    @Test
    fun exportAndRestoreV3BackupSucceeds() = runTest {
        db.workspaceDao().insert(WorkspaceEntity(name = "BackupTest"))
        val backupFile = File(tempFolder.root, "export_v3.db")
        val uri = Uri.fromFile(backupFile)

        val exportResult = manager.exportBackup(uri)
        assertTrue(exportResult.isSuccess)
        assertTrue(backupFile.exists() && backupFile.length() > 100)

        // Mutate live DB, then restore snapshot
        db.workspaceDao().insert(WorkspaceEntity(name = "ShouldBeReverted"))
        assertEquals(2, db.workspaceDao().getAll().size)

        val restoreResult = manager.restoreBackup(uri)
        assertTrue("Restore should succeed for v3 backup: ${restoreResult.exceptionOrNull()}", restoreResult.isSuccess)
        val restoredNames = db.workspaceDao().getAll().map { it.name }
        assertEquals(listOf("BackupTest"), restoredNames)
    }

    @Test
    fun coordinatedRestoreUpdatesAnExistingRepositoryCollector() = runTest {
        val coordinator = DatabaseCoordinator(dbFactory = ::openDb, initialDb = db)
        val repo = TaSaSRepository(coordinator)
        val coordinatedBackup = DatabaseBackupManager(context, coordinator)
        val uri = Uri.fromFile(File(tempFolder.root, "coordinated.db"))
        repo.createWorkspace("Saved").getOrThrow()
        coordinatedBackup.exportBackup(uri).getOrThrow()
        repo.createWorkspace("Later").getOrThrow()

        val names = Channel<List<String>>(Channel.UNLIMITED)
        backgroundScope.launch {
            repo.observeWorkspaces().collect { workspaces -> names.send(workspaces.map { it.name }) }
        }
        assertEquals(listOf("Saved", "Later"), names.receive())

        val result = coordinatedBackup.restoreBackup(uri)
        db = coordinator.database
        result.getOrThrow()
        assertEquals(listOf("Saved"), names.receive())
        assertEquals(1, coordinator.generation.value)
    }

    @Test
    fun validateRejectsFutureSchemaVersion() {
        val futureDbFile = File(tempFolder.root, "future.db")
        val raw = SQLiteDatabase.openOrCreateDatabase(futureDbFile, null)
        try {
            raw.execSQL("CREATE TABLE workspaces (id INTEGER PRIMARY KEY)")
            raw.execSQL("CREATE TABLE managed_files (id INTEGER PRIMARY KEY)")
            raw.execSQL("CREATE TABLE workspace_files (id INTEGER PRIMARY KEY)")
            raw.execSQL("CREATE TABLE tags (id INTEGER PRIMARY KEY)")
            raw.execSQL("CREATE TABLE workspace_file_tags (id INTEGER PRIMARY KEY)")
            raw.version = TaSaSDatabase.SCHEMA_VERSION + 1
        } finally {
            raw.close()
        }

        try {
            manager.validateSqliteBackup(futureDbFile)
            fail("Expected LocalizedMessageException for future schema version")
        } catch (e: LocalizedMessageException) {
            assertEquals(R.string.err_backup_unsupported_version, e.resId)
        }
    }

    @Test
    fun validateRejectsMissingRequiredTables() {
        val badFile = File(tempFolder.root, "incomplete.db")
        val raw = SQLiteDatabase.openOrCreateDatabase(badFile, null)
        try {
            raw.execSQL("CREATE TABLE workspaces (id INTEGER PRIMARY KEY)")
            raw.version = 3
        } finally {
            raw.close()
        }

        try {
            manager.validateSqliteBackup(badFile)
            fail("Expected LocalizedMessageException for missing tables")
        } catch (e: LocalizedMessageException) {
            assertEquals(R.string.err_backup_missing_tables, e.resId)
        }
    }
}
