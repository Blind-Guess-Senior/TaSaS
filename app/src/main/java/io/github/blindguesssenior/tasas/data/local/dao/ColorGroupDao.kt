package io.github.blindguesssenior.tasas.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.blindguesssenior.tasas.data.local.entity.ColorGroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ColorGroupDao {

    @Query("SELECT * FROM color_groups WHERE workspace_id = :workspaceId ORDER BY is_builtin DESC, sort_order ASC, id ASC")
    fun observeByWorkspace(workspaceId: Long): Flow<List<ColorGroupEntity>>

    @Query("SELECT * FROM color_groups ORDER BY is_builtin DESC, sort_order ASC, id ASC")
    fun observeAll(): Flow<List<ColorGroupEntity>>

    @Query("SELECT * FROM color_groups WHERE workspace_id = :workspaceId ORDER BY is_builtin DESC, sort_order ASC, id ASC")
    suspend fun getByWorkspace(workspaceId: Long): List<ColorGroupEntity>

    @Query("SELECT * FROM color_groups WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ColorGroupEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(group: ColorGroupEntity): Long

    @Query("UPDATE color_groups SET name = :name, color_argb = :colorArgb, dynamic_slot = :dynamicSlot WHERE id = :id")
    suspend fun update(id: Long, name: String, colorArgb: Int, dynamicSlot: Int)

    @Query("DELETE FROM color_groups WHERE id = :id AND is_builtin = 0")
    suspend fun deleteById(id: Long)
}
