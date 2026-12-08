package io.github.blindguesssenior.tasas.data.local.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceEntity
import kotlinx.coroutines.flow.Flow

data class WorkspaceWithCount(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int,
    @ColumnInfo(name = "file_count")
    val fileCount: Int
)

@Dao
interface WorkspaceDao {

    @Query(
        """
        SELECT w.id, w.name, w.created_at, w.sort_order, COUNT(wf.file_id) AS file_count
        FROM workspaces w
        LEFT JOIN workspace_files wf ON w.id = wf.workspace_id
        GROUP BY w.id
        ORDER BY w.sort_order ASC, w.created_at ASC
        """
    )
    fun observeAllWithFileCount(): Flow<List<WorkspaceWithCount>>

    @Query("SELECT * FROM workspaces ORDER BY sort_order ASC, created_at ASC")
    suspend fun getAll(): List<WorkspaceEntity>

    @Query("SELECT * FROM workspaces WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): WorkspaceEntity?

    @Query("SELECT COUNT(*) FROM workspaces")
    suspend fun count(): Int

    @Query("SELECT MAX(sort_order) FROM workspaces")
    suspend fun getMaxSortOrder(): Int?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(workspace: WorkspaceEntity): Long

    @Query("UPDATE workspaces SET name = :newName WHERE id = :id")
    suspend fun rename(id: Long, newName: String)

    @Query("DELETE FROM workspaces WHERE id = :id")
    suspend fun deleteById(id: Long)
}
