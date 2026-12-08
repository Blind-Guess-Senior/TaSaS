package io.github.blindguesssenior.tasas.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "color_groups",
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
data class ColorGroupEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "workspace_id")
    val workspaceId: Long,
    @ColumnInfo(collate = ColumnInfo.NOCASE)
    val name: String = "",
    @ColumnInfo(name = "color_argb", defaultValue = "0")
    val colorArgb: Int = 0,
    @ColumnInfo(name = "dynamic_slot", defaultValue = "-1")
    val dynamicSlot: Int = -1,
    @ColumnInfo(name = "is_builtin", defaultValue = "0")
    val isBuiltin: Boolean = false,
    @ColumnInfo(name = "sort_order", defaultValue = "0")
    val sortOrder: Int = 0
)
