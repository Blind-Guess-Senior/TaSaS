package io.github.blindguesssenior.tasas.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "auto_tag_rules",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspace_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["workspace_id"])]
)
data class AutoTagRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "workspace_id")
    val workspaceId: Long = 0,
    val name: String,
    @ColumnInfo(name = "is_script", defaultValue = "0")
    val isScript: Boolean = false,
    @ColumnInfo(name = "match_field", defaultValue = "'EXT'")
    val matchField: String = "EXT",
    @ColumnInfo(name = "match_pattern", defaultValue = "''")
    val matchPattern: String = "",
    @ColumnInfo(name = "tag_names", defaultValue = "''")
    val tagNames: String = "",
    @ColumnInfo(name = "script_body", defaultValue = "''")
    val scriptBody: String = "",
    @ColumnInfo(name = "enabled", defaultValue = "1")
    val enabled: Boolean = true,
    @ColumnInfo(name = "sort_order", defaultValue = "0")
    val sortOrder: Int = 0
)
