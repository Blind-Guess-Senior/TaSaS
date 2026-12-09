package io.github.blindguesssenior.tasas.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "workspace_excluded_paths",
    primaryKeys = ["workspace_id", "file_path"],
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspace_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["workspace_id"])
    ]
)
data class WorkspaceExcludedPathEntity(
    @ColumnInfo(name = "workspace_id")
    val workspaceId: Long,
    @ColumnInfo(name = "file_path")
    val filePath: String,
    @ColumnInfo(name = "excluded_at")
    val excludedAt: Long = System.currentTimeMillis()
)
