package io.github.blindguesssenior.tasas.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "workspace_files",
    primaryKeys = ["workspace_id", "file_id"],
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspace_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ManagedFileEntity::class,
            parentColumns = ["id"],
            childColumns = ["file_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["workspace_id"]),
        Index(value = ["file_id"])
    ]
)
data class WorkspaceFileEntity(
    @ColumnInfo(name = "workspace_id")
    val workspaceId: Long,
    @ColumnInfo(name = "file_id")
    val fileId: Long,
    @ColumnInfo(name = "added_at")
    val addedAt: Long = System.currentTimeMillis()
)
