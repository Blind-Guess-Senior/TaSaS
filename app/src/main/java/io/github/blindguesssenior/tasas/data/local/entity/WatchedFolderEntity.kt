package io.github.blindguesssenior.tasas.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "watched_folders",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspace_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["workspace_id", "folder_path"], unique = true),
        Index(value = ["workspace_id"])
    ]
)
data class WatchedFolderEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "workspace_id")
    val workspaceId: Long,
    @ColumnInfo(name = "folder_path")
    val folderPath: String,
    @ColumnInfo(name = "recursive", defaultValue = "1")
    val recursive: Boolean = true,
    @ColumnInfo(name = "enabled", defaultValue = "1")
    val enabled: Boolean = true,
    @ColumnInfo(name = "last_synced_at", defaultValue = "0")
    val lastSyncedAt: Long = 0L,
    @ColumnInfo(name = "watch_mode", defaultValue = "'FILES'")
    val watchMode: String = "FILES"
)
