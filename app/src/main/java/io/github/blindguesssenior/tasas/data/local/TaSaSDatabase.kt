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
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileTagEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceTagEntity

@Database(
    entities = [
        WorkspaceEntity::class,
        ManagedFileEntity::class,
        WorkspaceFileEntity::class,
        TagEntity::class,
        WorkspaceTagEntity::class,
        WorkspaceFileTagEntity::class,
        ColorGroupEntity::class,
        WatchedFolderEntity::class,
        AutoTagRuleEntity::class
    ],
    version = 4,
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

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE workspace_file_tags ADD COLUMN timestamp_ms INTEGER DEFAULT NULL"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `color_groups` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL COLLATE NOCASE,
                        `color_argb` INTEGER NOT NULL DEFAULT 0,
                        `dynamic_slot` INTEGER NOT NULL DEFAULT 0,
                        `sort_order` INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_color_groups_name` ON `color_groups` (`name`)"
                )
                db.execSQL(
                    "ALTER TABLE `tags` ADD COLUMN `color_group_id` INTEGER DEFAULT NULL REFERENCES `color_groups`(`id`) ON DELETE SET NULL"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_tags_color_group_id` ON `tags` (`color_group_id`)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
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

        fun create(context: Context): TaSaSDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TaSaSDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
        }
    }
}
