package io.github.blindguesssenior.tasas.data.local

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.backup.DatabaseBackupManager
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceEntity
import io.github.blindguesssenior.tasas.data.repository.TaSaSRepository
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseLifecycleTest {
    @get:Rule val tempFolder = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var coordinator: DatabaseCoordinator
    private lateinit var backupManager: DatabaseBackupManager

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(TaSaSDatabase.DB_NAME)
        coordinator = DatabaseCoordinator(dbFactory = { openDb(TaSaSDatabase.DB_NAME) })
        backupManager = DatabaseBackupManager(context, coordinator)
    }

    @After fun tearDown() {
        runCatching { coordinator.close() }
        context.deleteDatabase(TaSaSDatabase.DB_NAME)
    }

    @Test fun migrationsCoverContiguousChainAndUpgradeV1V2AndV4ToLatestSchema() = runTest {
        val sorted = TaSaSDatabase.ALL_MIGRATIONS.sortedBy { it.startVersion }
        assertEquals(TaSaSDatabase.SCHEMA_VERSION - 1, sorted.size)
        sorted.forEachIndexed { idx, m -> assertEquals(idx + 1 to idx + 2, m.startVersion to m.endVersion) }

        withRawDb("mig_v1.db", 1) { db ->
            createBaseTables(db); createLegacyTagTables(db, includeTimestamp = false)
            db.execSQL("INSERT INTO workspaces VALUES (1, 'Default', 1000, 0)")
            db.execSQL("INSERT INTO tags VALUES (1, 'Docs', 0, 1000)")
            db.execSQL("INSERT INTO workspace_tags VALUES (1, 1, 1000)")
        }
        openDb("mig_v1.db").useDb { assertEquals(listOf("Docs"), it.tagDao().observeWorkspaceTagsWithCount(1L).first().map { t -> t.name }) }

        withRawDb("mig_v2.db", 2) { db ->
            createBaseTables(db); createLegacyTagTables(db, includeTimestamp = true)
            db.execSQL("INSERT INTO workspaces VALUES (1, 'Work', 1000, 0), (2, 'Home', 1001, 1)")
            db.execSQL("INSERT INTO managed_files VALUES (10, '/tmp/clip.mp4', 'clip.mp4', 'video/mp4', 1024, 'abc', 1000, 1000)")
            db.execSQL("INSERT INTO workspace_files VALUES (1, 10, 1000), (2, 10, 1000)")
            db.execSQL("INSERT INTO tags VALUES (100, 'Important', -16776961, 1000), (101, 'UnusedInWs1', 0, 1000)")
            db.execSQL("INSERT INTO workspace_tags VALUES (1, 100, 1000), (1, 101, 1000), (2, 100, 1000)")
            db.execSQL("INSERT INTO workspace_file_tags VALUES (1, 10, 100, 2000, 0, 45000), (2, 10, 100, 2001, 0, NULL)")
        }
        openDb("mig_v2.db").useDb { db ->
            val ws1Tags = db.tagDao().observeWorkspaceTagsWithCount(1L).first()
            val ws2Tags = db.tagDao().observeWorkspaceTagsWithCount(2L).first()
            val imp1 = ws1Tags.first { it.name == "Important" }
            val imp2 = ws2Tags.first { it.name == "Important" }
            assertEquals(setOf("Important", "UnusedInWs1"), ws1Tags.map { it.name }.toSet())
            assertTrue(imp1.id != imp2.id && imp1.colorArgb == -16776961 && imp1.fileCount == 1 && imp2.fileCount == 1)
            val ft = db.fileDao().observeWorkspaceFileTags(1L).first().single()
            assertEquals(45_000L to imp1.id, ft.timestampMs to ft.tagId)
        }

        withRawDb("mig_v4.db", 3) { db ->
            createBaseTables(db); createV3Tables(db)
            db.execSQL("INSERT INTO workspaces VALUES (1, 'Docs', 1000, 0)")
            db.execSQL("INSERT INTO managed_files VALUES (10, '/tmp/book.pdf', 'book.pdf', 'application/pdf', 2048, 'hash', 1000, 1000)")
            db.execSQL("INSERT INTO workspace_files VALUES (1, 10, 1000)")
            db.execSQL("INSERT INTO tags VALUES (100, 1, 'Chapter1', 0, 1000, 1000, NULL)")
            db.execSQL("INSERT INTO workspace_file_tags VALUES (1, 10, 100, 2000, 0, NULL)")
        }
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name("mig_v4.db")
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("Expected v3 fixture")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = TaSaSDatabase.MIGRATION_3_4.migrate(db)
                }).build()
        ).use { helper ->
            helper.writableDatabase.execSQL("UPDATE workspace_file_tags SET page_index = 4 WHERE tag_id = 100")
            helper.writableDatabase.execSQL("INSERT INTO watched_folders (id, workspace_id, folder_path) VALUES (20, 1, '/tmp/docs')")
        }
        openDb("mig_v4.db").useDb { db ->
            assertFalse(db.fileDao().observeWorkspaceFiles(1L).first().single().isDirectory)
            val tag = db.fileDao().observeWorkspaceFileTags(1L).first().single()
            assertTrue(tag.pageIndex == 4 && tag.childPath == null && db.fileDao().getExcludedPathsInWorkspace(1L).isEmpty())
            assertEquals("FILES", db.automationDao().observeWatchedFolders(1L).first().single().watchMode)
            db.fileDao().updateFileTagChildPath(1L, 10L, 100L, "chapter.pdf")
            db.automationDao().setWatchedFolderMode(20L, "FOLDERS")
            assertEquals("chapter.pdf", db.fileDao().observeWorkspaceFileTags(1L).first().single().childPath)
            assertEquals("FOLDERS", db.automationDao().observeWatchedFolders(1L).first().single().watchMode)
            val migratedTag = db.tagDao().observeWorkspaceTagsWithCount(1L).first().single()
            assertEquals(0, migratedTag.selectionCount)
            db.tagDao().incrementSelectionCounts(listOf(migratedTag.id))
            assertEquals(1, db.tagDao().observeWorkspaceTagsWithCount(1L).first().single().selectionCount)
        }
    }

    @Test fun backupExportAndCoordinatedRestoreUpdatesCollectorsAndPreservesDbOnInvalidRestore() = runTest {
        val repo = TaSaSRepository(coordinator)
        val uri = Uri.fromFile(File(tempFolder.root, "snapshot.db"))
        repo.createWorkspace("Saved").getOrThrow()
        backupManager.exportBackup(uri).getOrThrow()
        repo.createWorkspace("Later").getOrThrow()

        val emissions = Channel<List<String>>(Channel.UNLIMITED)
        backgroundScope.launch { repo.observeWorkspaces().collect { emissions.send(it.map { w -> w.name }) } }
        assertEquals(listOf("Saved", "Later"), emissions.receive())

        val corrupt = File(tempFolder.root, "corrupt.db").apply { writeBytes(ByteArray(200) { 0x42 }) }
        assertTrue(backupManager.restoreBackup(Uri.fromFile(corrupt)).isFailure)
        assertEquals(listOf("Saved", "Later"), coordinator.withSharedAccess { it.workspaceDao().getAll().map { w -> w.name } })

        backupManager.restoreBackup(uri).getOrThrow()
        assertEquals(listOf("Saved"), emissions.receive())
        assertEquals(1, coordinator.generation.value)
        coordinator.withSharedAccess { it.workspaceDao().insert(WorkspaceEntity(name = "PostRestore")) }
        assertEquals(listOf("Saved", "PostRestore"), emissions.receive())
    }

    @Test fun backupValidationRejectsInvalidFilesFutureVersionAndMissingTables() {
        fun expectError(res: Int, file: File) {
            try { backupManager.validateSqliteBackup(file); fail("Expected $res") } catch (e: LocalizedMessageException) { assertEquals(res, e.resId) }
        }
        expectError(R.string.err_backup_invalid_file, File(tempFolder.root, "tiny.db").apply { writeText("hi") })
        expectError(R.string.err_backup_invalid_header, File(tempFolder.root, "fake.db").apply { writeBytes(ByteArray(128) { 1 }) })
        val futureDb = File(tempFolder.root, "future.db")
        SQLiteDatabase.openOrCreateDatabase(futureDb, null).use { raw ->
            listOf("workspaces", "managed_files", "workspace_files", "tags", "workspace_file_tags").forEach { raw.execSQL("CREATE TABLE $it (id INTEGER PRIMARY KEY)") }
            raw.version = TaSaSDatabase.SCHEMA_VERSION + 1
        }
        expectError(R.string.err_backup_unsupported_version, futureDb)
        val missingDb = File(tempFolder.root, "incomplete.db")
        SQLiteDatabase.openOrCreateDatabase(missingDb, null).use { it.execSQL("CREATE TABLE workspaces (id INTEGER PRIMARY KEY)"); it.version = 3 }
        expectError(R.string.err_backup_missing_tables, missingDb)
    }

    private fun openDb(name: String): TaSaSDatabase =
        Room.databaseBuilder(context, TaSaSDatabase::class.java, name).addMigrations(*TaSaSDatabase.ALL_MIGRATIONS).allowMainThreadQueries().build()

    private inline fun withRawDb(name: String, version: Int, block: (SQLiteDatabase) -> Unit) {
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { block(it); it.version = version }
    }

    private inline fun TaSaSDatabase.useDb(block: (TaSaSDatabase) -> Unit) = try { block(this) } finally { close() }

    private fun createBaseTables(db: SQLiteDatabase) = listOf(
        "CREATE TABLE `workspaces` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX `index_workspaces_name` ON `workspaces` (`name`)",
        "CREATE TABLE `managed_files` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `file_path` TEXT NOT NULL, `display_name` TEXT NOT NULL, `mime_type` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `partial_hash` TEXT NOT NULL, `last_modified` INTEGER NOT NULL, `added_at` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX `index_managed_files_file_path` ON `managed_files` (`file_path`)",
        "CREATE INDEX `index_managed_files_size_bytes_partial_hash` ON `managed_files` (`size_bytes`, `partial_hash`)",
        "CREATE TABLE `workspace_files` (`workspace_id` INTEGER NOT NULL, `file_id` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`workspace_id`, `file_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON DELETE CASCADE, FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON DELETE CASCADE)",
        "CREATE INDEX `index_workspace_files_workspace_id` ON `workspace_files` (`workspace_id`)",
        "CREATE INDEX `index_workspace_files_file_id` ON `workspace_files` (`file_id`)"
    ).forEach(db::execSQL)

    private fun createLegacyTagTables(db: SQLiteDatabase, includeTimestamp: Boolean) = listOf(
        "CREATE TABLE `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `color_argb` INTEGER NOT NULL, `created_at` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX `index_tags_name` ON `tags` (`name`)",
        "CREATE TABLE `workspace_tags` (`workspace_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`workspace_id`, `tag_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON DELETE CASCADE, FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON DELETE CASCADE)",
        "CREATE INDEX `index_workspace_tags_workspace_id` ON `workspace_tags` (`workspace_id`)",
        "CREATE INDEX `index_workspace_tags_tag_id` ON `workspace_tags` (`tag_id`)",
        "CREATE TABLE `workspace_file_tags` (`workspace_id` INTEGER NOT NULL, `file_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, `tagged_at` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL DEFAULT 0${if (includeTimestamp) ", `timestamp_ms` INTEGER" else ""}, PRIMARY KEY(`workspace_id`, `file_id`, `tag_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON DELETE CASCADE, FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON DELETE CASCADE, FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON DELETE CASCADE)",
        "CREATE INDEX `index_workspace_file_tags_workspace_id_file_id` ON `workspace_file_tags` (`workspace_id`, `file_id`)",
        "CREATE INDEX `index_workspace_file_tags_workspace_id_tag_id` ON `workspace_file_tags` (`workspace_id`, `tag_id`)",
        "CREATE INDEX `index_workspace_file_tags_tag_id` ON `workspace_file_tags` (`tag_id`)",
        "CREATE INDEX `index_workspace_file_tags_file_id` ON `workspace_file_tags` (`file_id`)"
    ).forEach(db::execSQL)

    private fun createV3Tables(db: SQLiteDatabase) = listOf(
        "CREATE TABLE `color_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workspace_id` INTEGER NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `color_argb` INTEGER NOT NULL DEFAULT 0, `dynamic_slot` INTEGER NOT NULL DEFAULT -1, `is_builtin` INTEGER NOT NULL DEFAULT 0, `sort_order` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON DELETE CASCADE)",
        "CREATE INDEX `index_color_groups_workspace_id` ON `color_groups` (`workspace_id`)",
        "CREATE TABLE `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workspace_id` INTEGER NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `color_argb` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL DEFAULT 0, `color_group_id` INTEGER DEFAULT NULL, FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON DELETE CASCADE, FOREIGN KEY(`color_group_id`) REFERENCES `color_groups`(`id`) ON DELETE SET NULL)",
        "CREATE UNIQUE INDEX `index_tags_workspace_id_name` ON `tags` (`workspace_id`, `name`)",
        "CREATE INDEX `index_tags_workspace_id` ON `tags` (`workspace_id`)",
        "CREATE INDEX `index_tags_color_group_id` ON `tags` (`color_group_id`)",
        "CREATE TABLE `workspace_file_tags` (`workspace_id` INTEGER NOT NULL, `file_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, `tagged_at` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL DEFAULT 0, `timestamp_ms` INTEGER DEFAULT NULL, PRIMARY KEY(`workspace_id`, `file_id`, `tag_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON DELETE CASCADE, FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON DELETE CASCADE, FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON DELETE CASCADE)",
        "CREATE INDEX `index_workspace_file_tags_workspace_id_file_id` ON `workspace_file_tags` (`workspace_id`, `file_id`)",
        "CREATE INDEX `index_workspace_file_tags_workspace_id_tag_id` ON `workspace_file_tags` (`workspace_id`, `tag_id`)",
        "CREATE INDEX `index_workspace_file_tags_tag_id` ON `workspace_file_tags` (`tag_id`)",
        "CREATE INDEX `index_workspace_file_tags_file_id` ON `workspace_file_tags` (`file_id`)",
        "CREATE TABLE `watched_folders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workspace_id` INTEGER NOT NULL, `folder_path` TEXT NOT NULL, `recursive` INTEGER NOT NULL DEFAULT 1, `enabled` INTEGER NOT NULL DEFAULT 1, `last_synced_at` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON DELETE CASCADE)",
        "CREATE UNIQUE INDEX `index_watched_folders_workspace_id_folder_path` ON `watched_folders` (`workspace_id`, `folder_path`)",
        "CREATE INDEX `index_watched_folders_workspace_id` ON `watched_folders` (`workspace_id`)",
        "CREATE TABLE `auto_tag_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workspace_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `is_script` INTEGER NOT NULL DEFAULT 0, `match_field` TEXT NOT NULL DEFAULT 'EXT', `match_pattern` TEXT NOT NULL DEFAULT '', `tag_names` TEXT NOT NULL DEFAULT '', `script_body` TEXT NOT NULL DEFAULT '', `enabled` INTEGER NOT NULL DEFAULT 1, `sort_order` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON DELETE CASCADE)",
        "CREATE INDEX `index_auto_tag_rules_workspace_id` ON `auto_tag_rules` (`workspace_id`)"
    ).forEach(db::execSQL)
}
