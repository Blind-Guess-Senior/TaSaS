package io.github.blindguesssenior.tasas.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "color_groups",
    indices = [Index(value = ["name"], unique = true)]
)
data class ColorGroupEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE)
    val name: String,
    @ColumnInfo(name = "color_argb", defaultValue = "0")
    val colorArgb: Int = 0,
    @ColumnInfo(name = "dynamic_slot", defaultValue = "0")
    val dynamicSlot: Int = 0,
    @ColumnInfo(name = "sort_order", defaultValue = "0")
    val sortOrder: Int = 0
)
