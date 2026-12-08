package io.github.blindguesssenior.tasas.data.local.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.blindguesssenior.tasas.data.local.entity.TagEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceTagEntity
import kotlinx.coroutines.flow.Flow

data class TagWithCount(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "color_argb")
    val colorArgb: Int,
    @ColumnInfo(name = "color_group_id")
    val colorGroupId: Long?,
    @ColumnInfo(name = "file_count")
    val fileCount: Int
)

@Dao
interface TagDao {

    /**
     * Strictly returns ONLY tags registered in [workspaceId], preventing tag pollution
     * from other workspaces.
     */
    @Query(
        """
        SELECT t.id, t.name, t.color_argb, t.color_group_id, COUNT(wft.file_id) AS file_count
        FROM workspace_tags wt
        INNER JOIN tags t ON t.id = wt.tag_id
        LEFT JOIN workspace_file_tags wft
            ON wft.workspace_id = wt.workspace_id AND wft.tag_id = wt.tag_id
        WHERE wt.workspace_id = :workspaceId
        GROUP BY t.id
        ORDER BY t.name COLLATE NOCASE ASC
        """
    )
    fun observeWorkspaceTagsWithCount(workspaceId: Long): Flow<List<TagWithCount>>

    /**
     * Returns all global tags across workspaces (used for global cross-workspace search
     * and tag name auto-completion).
     */
    @Query(
        """
        SELECT t.id, t.name, t.color_argb, t.color_group_id, COUNT(wft.file_id) AS file_count
        FROM tags t
        LEFT JOIN workspace_file_tags wft ON wft.tag_id = t.id
        GROUP BY t.id
        ORDER BY t.name COLLATE NOCASE ASC
        """
    )
    fun observeAllTagsWithCount(): Flow<List<TagWithCount>>

    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): TagEntity?

    @Query("SELECT * FROM tags WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TagEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTag(tag: TagEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWorkspaceTag(workspaceTag: WorkspaceTagEntity)

    @Query("UPDATE tags SET name = :name, color_argb = :colorArgb, color_group_id = :colorGroupId WHERE id = :id")
    suspend fun updateTag(id: Long, name: String, colorArgb: Int, colorGroupId: Long?)

    @Query("DELETE FROM workspace_tags WHERE workspace_id = :workspaceId AND tag_id = :tagId")
    suspend fun deleteWorkspaceTag(workspaceId: Long, tagId: Long)

    @Query("DELETE FROM workspace_file_tags WHERE workspace_id = :workspaceId AND tag_id = :tagId")
    suspend fun deleteWorkspaceFileTagsForTag(workspaceId: Long, tagId: Long)

    @Query(
        """
        DELETE FROM tags
        WHERE id NOT IN (SELECT DISTINCT tag_id FROM workspace_tags)
          AND id NOT IN (SELECT DISTINCT tag_id FROM workspace_file_tags)
        """
    )
    suspend fun deleteOrphanTags()
}
