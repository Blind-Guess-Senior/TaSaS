package io.github.blindguesssenior.tasas.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TaSaSDatabaseMigrationTest {

    @Test
    fun allMigrationsCoverContiguousChainToSchemaVersion() {
        val migrations = TaSaSDatabase.ALL_MIGRATIONS.sortedBy { it.startVersion }
        assertEquals(TaSaSDatabase.SCHEMA_VERSION - 1, migrations.size)
        migrations.forEachIndexed { index, migration ->
            val expectedStart = index + 1
            assertEquals("Expected migration start $expectedStart", expectedStart, migration.startVersion)
            assertEquals("Expected migration end ${expectedStart + 1}", expectedStart + 1, migration.endVersion)
        }
    }

    @Test
    fun migrate2To3PreservesTagsTimestampsAndPassesRoomValidation() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_2_to_3_test.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create schema v2 database matching app/schemas/.../2.json
        val raw = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspaces` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workspaces_name` ON `workspaces` (`name`)")

            raw.execSQL("CREATE TABLE IF NOT EXISTS `managed_files` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `file_path` TEXT NOT NULL, `display_name` TEXT NOT NULL, `mime_type` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `partial_hash` TEXT NOT NULL, `last_modified` INTEGER NOT NULL, `added_at` INTEGER NOT NULL)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_managed_files_file_path` ON `managed_files` (`file_path`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_managed_files_size_bytes_partial_hash` ON `managed_files` (`size_bytes`, `partial_hash`)")

            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspace_files` (`workspace_id` INTEGER NOT NULL, `file_id` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`workspace_id`, `file_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_files_workspace_id` ON `workspace_files` (`workspace_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_files_file_id` ON `workspace_files` (`file_id`)")

            raw.execSQL("CREATE TABLE IF NOT EXISTS `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `color_argb` INTEGER NOT NULL, `created_at` INTEGER NOT NULL)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)")

            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspace_tags` (`workspace_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`workspace_id`, `tag_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_tags_workspace_id` ON `workspace_tags` (`workspace_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_tags_tag_id` ON `workspace_tags` (`tag_id`)")

            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspace_file_tags` (`workspace_id` INTEGER NOT NULL, `file_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, `tagged_at` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL DEFAULT 0, `timestamp_ms` INTEGER, PRIMARY KEY(`workspace_id`, `file_id`, `tag_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_workspace_id_file_id` ON `workspace_file_tags` (`workspace_id`, `file_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_workspace_id_tag_id` ON `workspace_file_tags` (`workspace_id`, `tag_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_tag_id` ON `workspace_file_tags` (`tag_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_file_id` ON `workspace_file_tags` (`file_id`)")

            // Seed data: 2 workspaces sharing tag 'Important' in BOTH workspace_tags AND workspace_file_tags
            raw.execSQL("INSERT INTO workspaces VALUES (1, 'Work', 1000, 0)")
            raw.execSQL("INSERT INTO workspaces VALUES (2, 'Home', 1001, 1)")
            raw.execSQL("INSERT INTO managed_files VALUES (10, '/tmp/clip.mp4', 'clip.mp4', 'video/mp4', 1024, 'abc', 1000, 1000)")
            raw.execSQL("INSERT INTO workspace_files VALUES (1, 10, 1000)")
            raw.execSQL("INSERT INTO workspace_files VALUES (2, 10, 1000)")
            raw.execSQL("INSERT INTO tags VALUES (100, 'Important', -16776961, 1000)")
            raw.execSQL("INSERT INTO tags VALUES (101, 'UnusedInWs1', 0, 1000)")
            // Tag 100 exists in BOTH workspace_tags and workspace_file_tags (previously triggered UNIQUE crash)
            raw.execSQL("INSERT INTO workspace_tags VALUES (1, 100, 1000)")
            raw.execSQL("INSERT INTO workspace_tags VALUES (1, 101, 1000)")
            raw.execSQL("INSERT INTO workspace_tags VALUES (2, 100, 1000)")
            raw.execSQL("INSERT INTO workspace_file_tags VALUES (1, 10, 100, 2000, 0, 45000)")
            raw.execSQL("INSERT INTO workspace_file_tags VALUES (2, 10, 100, 2001, 0, NULL)")
            raw.version = 2
        } finally {
            raw.close()
        }

        val migrated = Room.databaseBuilder(context, TaSaSDatabase::class.java, dbName)
            .addMigrations(*TaSaSDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            // Triggers Room migration & full schema validation
            val ws1Tags = migrated.tagDao().observeWorkspaceTagsWithCount(1L).first()
            val ws2Tags = migrated.tagDao().observeWorkspaceTagsWithCount(2L).first()

            assertEquals(setOf("Important", "UnusedInWs1"), ws1Tags.map { it.name }.toSet())
            assertEquals(setOf("Important"), ws2Tags.map { it.name }.toSet())
            // Each workspace gets its own isolated tag ID
            val imp1 = ws1Tags.first { it.name == "Important" }
            val imp2 = ws2Tags.first { it.name == "Important" }
            assertTrue(imp1.id != imp2.id)
            assertEquals(-16776961, imp1.colorArgb)
            assertEquals(1, imp1.fileCount)
            assertEquals(1, imp2.fileCount)

            val ws1FileTags = migrated.fileDao().observeWorkspaceFileTags(1L).first()
            assertEquals(1, ws1FileTags.size)
            assertEquals(45_000L, ws1FileTags.single().timestampMs)
            assertEquals(imp1.id, ws1FileTags.single().tagId)
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate1To2To3SucceedsCleanly() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_1_to_3_test.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val raw = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspaces` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workspaces_name` ON `workspaces` (`name`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `managed_files` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `file_path` TEXT NOT NULL, `display_name` TEXT NOT NULL, `mime_type` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `partial_hash` TEXT NOT NULL, `last_modified` INTEGER NOT NULL, `added_at` INTEGER NOT NULL)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_managed_files_file_path` ON `managed_files` (`file_path`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_managed_files_size_bytes_partial_hash` ON `managed_files` (`size_bytes`, `partial_hash`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspace_files` (`workspace_id` INTEGER NOT NULL, `file_id` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`workspace_id`, `file_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_files_workspace_id` ON `workspace_files` (`workspace_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_files_file_id` ON `workspace_files` (`file_id`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `color_argb` INTEGER NOT NULL, `created_at` INTEGER NOT NULL)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspace_tags` (`workspace_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`workspace_id`, `tag_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_tags_workspace_id` ON `workspace_tags` (`workspace_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_tags_tag_id` ON `workspace_tags` (`tag_id`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspace_file_tags` (`workspace_id` INTEGER NOT NULL, `file_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, `tagged_at` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`workspace_id`, `file_id`, `tag_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_workspace_id_file_id` ON `workspace_file_tags` (`workspace_id`, `file_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_workspace_id_tag_id` ON `workspace_file_tags` (`workspace_id`, `tag_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_tag_id` ON `workspace_file_tags` (`tag_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_file_id` ON `workspace_file_tags` (`file_id`)")

            raw.execSQL("INSERT INTO workspaces VALUES (1, 'Default', 1000, 0)")
            raw.execSQL("INSERT INTO tags VALUES (1, 'Docs', 0, 1000)")
            raw.execSQL("INSERT INTO workspace_tags VALUES (1, 1, 1000)")
            raw.version = 1
        } finally {
            raw.close()
        }

        val migrated = Room.databaseBuilder(context, TaSaSDatabase::class.java, dbName)
            .addMigrations(*TaSaSDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val tags = migrated.tagDao().observeWorkspaceTagsWithCount(1L).first()
            assertEquals(listOf("Docs"), tags.map { it.name })
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate3To4AddsPageIndexAndExcludedPathsTable() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_3_to_4_test.db"
        createV3Fixture(context, dbName)
        val migrated = openMigratedDatabase(context, dbName)
        try {
            val rows = migrated.fileDao().observeWorkspaceFileTags(1L).first()
            assertNull(rows.single().pageIndex)
            migrated.fileDao().updateFileTagPageIndex(1L, 10L, 100L, 4)
            assertEquals(4, migrated.fileDao().observeWorkspaceFileTags(1L).first().single().pageIndex)
            assertTrue(migrated.fileDao().getExcludedPathsInWorkspace(1L).isEmpty())
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate4To5AddsIsDirectoryChildPathAndWatchMode() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_4_to_5_test.db"
        createV3Fixture(context, dbName)

        val v4Config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) = error("Expected an existing v3 fixture")

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    TaSaSDatabase.MIGRATION_3_4.migrate(db)
                }
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(v4Config).use { helper ->
            val db = helper.writableDatabase
            db.execSQL("UPDATE workspace_file_tags SET page_index = 4 WHERE tag_id = 100")
            db.execSQL("INSERT INTO watched_folders (id, workspace_id, folder_path) VALUES (20, 1, '/tmp/docs')")
        }

        val migrated = openMigratedDatabase(context, dbName)
        try {
            val fileDao = migrated.fileDao()
            val file = fileDao.observeWorkspaceFiles(1L).first().single()
            assertEquals("/tmp/book.pdf", file.filePath)
            assertFalse(file.isDirectory)
            val tag = fileDao.observeWorkspaceFileTags(1L).first().single()
            assertEquals(4, tag.pageIndex)
            assertNull(tag.childPath)
            val automationDao = migrated.automationDao()
            assertEquals("FILES", automationDao.observeWatchedFolders(1L).first().single().watchMode)

            fileDao.updateFileTagChildPath(1L, 10L, 100L, "chapter.pdf")
            automationDao.setWatchedFolderMode(20L, "FOLDERS")
            assertEquals("chapter.pdf", fileDao.observeWorkspaceFileTags(1L).first().single().childPath)
            assertEquals("FOLDERS", automationDao.observeWatchedFolders(1L).first().single().watchMode)
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun createV3Fixture(context: Context, dbName: String) {
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val raw = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspaces` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workspaces_name` ON `workspaces` (`name`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `managed_files` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `file_path` TEXT NOT NULL, `display_name` TEXT NOT NULL, `mime_type` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `partial_hash` TEXT NOT NULL, `last_modified` INTEGER NOT NULL, `added_at` INTEGER NOT NULL)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_managed_files_file_path` ON `managed_files` (`file_path`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_managed_files_size_bytes_partial_hash` ON `managed_files` (`size_bytes`, `partial_hash`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspace_files` (`workspace_id` INTEGER NOT NULL, `file_id` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`workspace_id`, `file_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_files_workspace_id` ON `workspace_files` (`workspace_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_files_file_id` ON `workspace_files` (`file_id`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `color_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workspace_id` INTEGER NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `color_argb` INTEGER NOT NULL DEFAULT 0, `dynamic_slot` INTEGER NOT NULL DEFAULT -1, `is_builtin` INTEGER NOT NULL DEFAULT 0, `sort_order` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_color_groups_workspace_id` ON `color_groups` (`workspace_id`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workspace_id` INTEGER NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `color_argb` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL DEFAULT 0, `color_group_id` INTEGER DEFAULT NULL, FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`color_group_id`) REFERENCES `color_groups`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_workspace_id_name` ON `tags` (`workspace_id`, `name`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_tags_workspace_id` ON `tags` (`workspace_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_tags_color_group_id` ON `tags` (`color_group_id`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `workspace_file_tags` (`workspace_id` INTEGER NOT NULL, `file_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, `tagged_at` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL DEFAULT 0, `timestamp_ms` INTEGER DEFAULT NULL, PRIMARY KEY(`workspace_id`, `file_id`, `tag_id`), FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_workspace_id_file_id` ON `workspace_file_tags` (`workspace_id`, `file_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_workspace_id_tag_id` ON `workspace_file_tags` (`workspace_id`, `tag_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_tag_id` ON `workspace_file_tags` (`tag_id`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_file_id` ON `workspace_file_tags` (`file_id`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `watched_folders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workspace_id` INTEGER NOT NULL, `folder_path` TEXT NOT NULL, `recursive` INTEGER NOT NULL DEFAULT 1, `enabled` INTEGER NOT NULL DEFAULT 1, `last_synced_at` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_watched_folders_workspace_id_folder_path` ON `watched_folders` (`workspace_id`, `folder_path`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_watched_folders_workspace_id` ON `watched_folders` (`workspace_id`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `auto_tag_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workspace_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `is_script` INTEGER NOT NULL DEFAULT 0, `match_field` TEXT NOT NULL DEFAULT 'EXT', `match_pattern` TEXT NOT NULL DEFAULT '', `tag_names` TEXT NOT NULL DEFAULT '', `script_body` TEXT NOT NULL DEFAULT '', `enabled` INTEGER NOT NULL DEFAULT 1, `sort_order` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_tag_rules_workspace_id` ON `auto_tag_rules` (`workspace_id`)")

            raw.execSQL("INSERT INTO workspaces VALUES (1, 'Docs', 1000, 0)")
            raw.execSQL("INSERT INTO managed_files VALUES (10, '/tmp/book.pdf', 'book.pdf', 'application/pdf', 2048, 'hash', 1000, 1000)")
            raw.execSQL("INSERT INTO workspace_files VALUES (1, 10, 1000)")
            raw.execSQL("INSERT INTO tags VALUES (100, 1, 'Chapter1', 0, 1000, 1000, NULL)")
            raw.execSQL("INSERT INTO workspace_file_tags VALUES (1, 10, 100, 2000, 0, NULL)")
            raw.version = 3
        } finally {
            raw.close()
        }
    }

    private fun openMigratedDatabase(context: Context, dbName: String): TaSaSDatabase =
        Room.databaseBuilder(context, TaSaSDatabase::class.java, dbName)
            .addMigrations(*TaSaSDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
}
