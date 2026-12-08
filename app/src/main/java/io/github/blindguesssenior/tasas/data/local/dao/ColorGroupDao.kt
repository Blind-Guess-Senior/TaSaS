package io.github.blindguesssenior.tasas.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.blindguesssenior.tasas.data.local.entity.ColorGroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ColorGroupDao {

    @Query("SELECT * FROM color_groups ORDER BY sort_order ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ColorGroupEntity>>

    @Query("SELECT * FROM color_groups WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ColorGroupEntity?

    @Query("SELECT COUNT(*) FROM color_groups")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(group: ColorGroupEntity): Long

    @Query("UPDATE color_groups SET name = :name, color_argb = :colorArgb, dynamic_slot = :dynamicSlot WHERE id = :id")
    suspend fun update(id: Long, name: String, colorArgb: Int, dynamicSlot: Int)

    @Query("DELETE FROM color_groups WHERE id = :id")
    suspend fun deleteById(id: Long)
}
