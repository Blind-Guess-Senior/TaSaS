package io.github.blindguesssenior.tasas.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.blindguesssenior.tasas.data.local.dao.FileDao
import io.github.blindguesssenior.tasas.data.local.dao.TagDao
import io.github.blindguesssenior.tasas.data.local.dao.WorkspaceDao
import io.github.blindguesssenior.tasas.data.local.entity.ManagedFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.TagEntity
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
        WorkspaceFileTagEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class TaSaSDatabase : RoomDatabase() {
    abstract fun workspaceDao(): WorkspaceDao
    abstract fun tagDao(): TagDao
    abstract fun fileDao(): FileDao

    companion object {
        const val DB_NAME = "tasas.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE workspace_file_tags ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        fun create(context: Context): TaSaSDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TaSaSDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
        }
    }
}
