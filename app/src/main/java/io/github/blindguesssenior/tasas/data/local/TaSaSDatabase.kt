package io.github.blindguesssenior.tasas.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.blindguesssenior.tasas.data.local.dao.AutomationDao
import io.github.blindguesssenior.tasas.data.local.dao.ColorGroupDao
import io.github.blindguesssenior.tasas.data.local.dao.FileDao
import io.github.blindguesssenior.tasas.data.local.dao.TagDao
import io.github.blindguesssenior.tasas.data.local.dao.WorkspaceDao
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import io.github.blindguesssenior.tasas.data.local.entity.ColorGroupEntity
import io.github.blindguesssenior.tasas.data.local.entity.ManagedFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.TagEntity
import io.github.blindguesssenior.tasas.data.local.entity.WatchedFolderEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceExcludedPathEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileTagEntity

@Database(
    entities = [
        WorkspaceEntity::class,
        ManagedFileEntity::class,
        WorkspaceFileEntity::class,
        WorkspaceExcludedPathEntity::class,
        TagEntity::class,
        WorkspaceFileTagEntity::class,
        ColorGroupEntity::class,
        WatchedFolderEntity::class,
        AutoTagRuleEntity::class
    ],
    version = TaSaSDatabase.SCHEMA_VERSION,
    exportSchema = true
)
abstract class TaSaSDatabase : RoomDatabase() {
    abstract fun workspaceDao(): WorkspaceDao
    abstract fun tagDao(): TagDao
    abstract fun fileDao(): FileDao
    abstract fun colorGroupDao(): ColorGroupDao
    abstract fun automationDao(): AutomationDao

    companion object {
        const val DB_NAME = "tasas.db"
        const val SCHEMA_VERSION = 6

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE workspace_file_tags ADD COLUMN timestamp_ms INTEGER DEFAULT NULL"
                )
            }
        }

        /**
         * Migrates v0.2.0 / v0.2.1 (schema v2) cleanly to schema v3:
         * - Everything lives strictly under a workspace (`color_groups`, `tags`, `watched_folders`, `auto_tag_rules`).
         * - Preserves all existing tags, colors, and file-tag bindings (including timestamps) per workspace.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1) Workspace-scoped color groups
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `color_groups` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `workspace_id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL COLLATE NOCASE,
                        `color_argb` INTEGER NOT NULL DEFAULT 0,
                        `dynamic_slot` INTEGER NOT NULL DEFAULT -1,
                        `is_builtin` INTEGER NOT NULL DEFAULT 0,
                        `sort_order` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_color_groups_workspace_id` ON `color_groups` (`workspace_id`)"
                )

                // 2) Rebuild tags strictly scoped by workspace_id
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tags_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `workspace_id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL COLLATE NOCASE,
                        `color_argb` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `color_group_id` INTEGER DEFAULT NULL,
                        FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`color_group_id`) REFERENCES `color_groups`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `tags_new` (`workspace_id`, `name`, `color_argb`, `created_at`, `updated_at`, `color_group_id`)
                    SELECT src.`workspace_id`, t.`name`, t.`color_argb`, t.`created_at`, t.`created_at`, NULL
                    FROM (
                        SELECT `workspace_id`, `tag_id` FROM `workspace_tags`
                        UNION
                        SELECT `workspace_id`, `tag_id` FROM `workspace_file_tags`
                    ) src
                    INNER JOIN `tags` t ON t.`id` = src.`tag_id`
                    GROUP BY src.`workspace_id`, t.`name` COLLATE NOCASE
                    """.trimIndent()
                )

                // 3) Rebuild workspace_file_tags pointing to the new workspace-scoped tag IDs
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workspace_file_tags_new` (
                        `workspace_id` INTEGER NOT NULL,
                        `file_id` INTEGER NOT NULL,
                        `tag_id` INTEGER NOT NULL,
                        `tagged_at` INTEGER NOT NULL,
                        `sort_order` INTEGER NOT NULL DEFAULT 0,
                        `timestamp_ms` INTEGER DEFAULT NULL,
                        PRIMARY KEY(`workspace_id`, `file_id`, `tag_id`),
                        FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`file_id`) REFERENCES `managed_files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `workspace_file_tags_new` (`workspace_id`, `file_id`, `tag_id`, `tagged_at`, `sort_order`, `timestamp_ms`)
                    SELECT wft.`workspace_id`, wft.`file_id`, tn.`id`, wft.`tagged_at`, wft.`sort_order`, wft.`timestamp_ms`
                    FROM `workspace_file_tags` wft
                    INNER JOIN `tags` old_t ON old_t.`id` = wft.`tag_id`
                    INNER JOIN `tags_new` tn ON tn.`workspace_id` = wft.`workspace_id` AND tn.`name` = old_t.`name` COLLATE NOCASE
                    """.trimIndent()
                )

                db.execSQL("DROP TABLE `workspace_file_tags`")
                db.execSQL("DROP TABLE `workspace_tags`")
                db.execSQL("DROP TABLE `tags`")
                db.execSQL("ALTER TABLE `tags_new` RENAME TO `tags`")
                db.execSQL("ALTER TABLE `workspace_file_tags_new` RENAME TO `workspace_file_tags`")

                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_workspace_id_name` ON `tags` (`workspace_id`, `name`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tags_workspace_id` ON `tags` (`workspace_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tags_color_group_id` ON `tags` (`color_group_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_workspace_id_file_id` ON `workspace_file_tags` (`workspace_id`, `file_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_workspace_id_tag_id` ON `workspace_file_tags` (`workspace_id`, `tag_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_tag_id` ON `workspace_file_tags` (`tag_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_file_tags_file_id` ON `workspace_file_tags` (`file_id`)")

                // 4) Watched folders & workspace-scoped auto-tag rules
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `watched_folders` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `workspace_id` INTEGER NOT NULL,
                        `folder_path` TEXT NOT NULL,
                        `recursive` INTEGER NOT NULL DEFAULT 1,
                        `enabled` INTEGER NOT NULL DEFAULT 1,
                        `last_synced_at` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_watched_folders_workspace_id_folder_path` ON `watched_folders` (`workspace_id`, `folder_path`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_watched_folders_workspace_id` ON `watched_folders` (`workspace_id`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `auto_tag_rules` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `workspace_id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `is_script` INTEGER NOT NULL DEFAULT 0,
                        `match_field` TEXT NOT NULL DEFAULT 'EXT',
                        `match_pattern` TEXT NOT NULL DEFAULT '',
                        `tag_names` TEXT NOT NULL DEFAULT '',
                        `script_body` TEXT NOT NULL DEFAULT '',
                        `enabled` INTEGER NOT NULL DEFAULT 1,
                        `sort_order` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_auto_tag_rules_workspace_id` ON `auto_tag_rules` (`workspace_id`)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `workspace_file_tags` ADD COLUMN `page_index` INTEGER DEFAULT NULL"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workspace_excluded_paths` (
                        `workspace_id` INTEGER NOT NULL,
                        `file_path` TEXT NOT NULL,
                        `excluded_at` INTEGER NOT NULL,
                        PRIMARY KEY(`workspace_id`, `file_path`),
                        FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workspace_excluded_paths_workspace_id` ON `workspace_excluded_paths` (`workspace_id`)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `managed_files` ADD COLUMN `is_directory` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `workspace_file_tags` ADD COLUMN `child_path` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `watched_folders` ADD COLUMN `watch_mode` TEXT NOT NULL DEFAULT 'FILES'")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tags` ADD COLUMN `selection_count` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6
        )

        fun create(context: Context): TaSaSDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TaSaSDatabase::class.java,
                DB_NAME
            )
                .addMigrations(*ALL_MIGRATIONS)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
        }
    }
}
