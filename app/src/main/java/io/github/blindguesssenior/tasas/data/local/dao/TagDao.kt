package io.github.blindguesssenior.tasas.data.local.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.blindguesssenior.tasas.data.local.entity.TagEntity
import kotlinx.coroutines.flow.Flow

data class TagWithCount(
    val id: Long,
    @ColumnInfo(name = "workspace_id")
    val workspaceId: Long,
    val name: String,
    @ColumnInfo(name = "color_argb")
    val colorArgb: Int,
    @ColumnInfo(name = "color_group_id")
    val colorGroupId: Long?,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "selection_count")
    val selectionCount: Int,
    @ColumnInfo(name = "file_count")
    val fileCount: Int
)

@Dao
interface TagDao {

    @Query(
        """
        SELECT t.id, t.workspace_id, t.name, t.color_argb, t.color_group_id, t.created_at, t.updated_at,
               t.selection_count, COUNT(wft.file_id) AS file_count
        FROM tags t
        LEFT JOIN workspace_file_tags wft
            ON wft.workspace_id = t.workspace_id AND wft.tag_id = t.id
        WHERE t.workspace_id = :workspaceId
        GROUP BY t.id
        ORDER BY t.name COLLATE NOCASE ASC
        """
    )
    fun observeWorkspaceTagsWithCount(workspaceId: Long): Flow<List<TagWithCount>>

    @Query(
        """
        SELECT t.id, t.workspace_id, t.name, t.color_argb, t.color_group_id, t.created_at, t.updated_at,
               t.selection_count, COUNT(wft.file_id) AS file_count
        FROM tags t
        LEFT JOIN workspace_file_tags wft
            ON wft.workspace_id = t.workspace_id AND wft.tag_id = t.id
        GROUP BY t.id
        ORDER BY t.name COLLATE NOCASE ASC
        """
    )
    fun observeAllTagsWithCount(): Flow<List<TagWithCount>>

    @Query("SELECT * FROM tags WHERE workspace_id = :workspaceId AND name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByNameInWorkspace(workspaceId: Long, name: String): TagEntity?

    @Query("SELECT * FROM tags WHERE workspace_id = :workspaceId")
    suspend fun getByWorkspace(workspaceId: Long): List<TagEntity>

    @Query("SELECT * FROM tags WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TagEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTag(tag: TagEntity): Long

    @Query(
        "UPDATE tags SET name = :name, color_argb = :colorArgb, color_group_id = :colorGroupId, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateTag(
        id: Long,
        name: String,
        colorArgb: Int,
        colorGroupId: Long?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("SELECT DISTINCT color_argb FROM tags WHERE workspace_id = :workspaceId AND color_group_id IS NULL AND color_argb != 0")
    suspend fun getDistinctUnassignedColors(workspaceId: Long): List<Int>

    @Query("UPDATE tags SET color_group_id = :groupId WHERE workspace_id = :workspaceId AND color_group_id IS NULL AND color_argb = :colorArgb")
    suspend fun linkUnassignedTagsByColor(workspaceId: Long, colorArgb: Int, groupId: Long)

    @Query("UPDATE tags SET color_argb = :colorArgb WHERE color_group_id = :groupId")
    suspend fun updateColorArgbForGroup(groupId: Long, colorArgb: Int)

    @Query("UPDATE tags SET selection_count = selection_count + 1 WHERE id IN (:tagIds)")
    suspend fun incrementSelectionCounts(tagIds: List<Long>)

    @Query("DELETE FROM workspace_file_tags WHERE workspace_id = :workspaceId AND tag_id = :tagId")
    suspend fun deleteWorkspaceFileTagsForTag(workspaceId: Long, tagId: Long)

    @Query("DELETE FROM tags WHERE id = :tagId AND workspace_id = :workspaceId")
    suspend fun deleteTagInWorkspace(workspaceId: Long, tagId: Long)
}
