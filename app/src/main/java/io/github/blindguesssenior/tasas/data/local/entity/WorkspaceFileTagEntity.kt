package io.github.blindguesssenior.tasas.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "workspace_file_tags",
    primaryKeys = ["workspace_id", "file_id", "tag_id"],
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
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tag_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["workspace_id", "file_id"]),
        Index(value = ["workspace_id", "tag_id"]),
        Index(value = ["tag_id"]),
        Index(value = ["file_id"])
    ]
)
data class WorkspaceFileTagEntity(
    @ColumnInfo(name = "workspace_id")
    val workspaceId: Long,
    @ColumnInfo(name = "file_id")
    val fileId: Long,
    @ColumnInfo(name = "tag_id")
    val tagId: Long,
    @ColumnInfo(name = "tagged_at")
    val taggedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "sort_order", defaultValue = "0")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long? = null,
    @ColumnInfo(name = "page_index")
    val pageIndex: Int? = null,
    @ColumnInfo(name = "child_path")
    val childPath: String? = null
)
