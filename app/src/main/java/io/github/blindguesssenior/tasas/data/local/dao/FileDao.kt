package io.github.blindguesssenior.tasas.data.local.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.blindguesssenior.tasas.data.local.entity.ManagedFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceExcludedPathEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileTagEntity
import kotlinx.coroutines.flow.Flow

data class WorkspaceFileRow(
    val id: Long,
    @ColumnInfo(name = "file_path")
    val filePath: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "partial_hash")
    val partialHash: String,
    @ColumnInfo(name = "last_modified")
    val lastModified: Long,
    @ColumnInfo(name = "workspace_added_at")
    val workspaceAddedAt: Long,
    @ColumnInfo(name = "is_directory")
    val isDirectory: Boolean
)

data class FileTagRow(
    @ColumnInfo(name = "workspace_id")
    val workspaceId: Long,
    @ColumnInfo(name = "file_id")
    val fileId: Long,
    @ColumnInfo(name = "tag_id")
    val tagId: Long,
    @ColumnInfo(name = "tag_name")
    val tagName: String,
    @ColumnInfo(name = "color_argb")
    val colorArgb: Int,
    @ColumnInfo(name = "color_group_id")
    val colorGroupId: Long?,
    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long?,
    @ColumnInfo(name = "page_index")
    val pageIndex: Int?,
    @ColumnInfo(name = "child_path")
    val childPath: String?
)

data class GlobalFileRow(
    @ColumnInfo(name = "workspace_id")
    val workspaceId: Long,
    @ColumnInfo(name = "workspace_name")
    val workspaceName: String,
    val id: Long,
    @ColumnInfo(name = "file_path")
    val filePath: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "partial_hash")
    val partialHash: String,
    @ColumnInfo(name = "last_modified")
    val lastModified: Long,
    @ColumnInfo(name = "workspace_added_at")
    val workspaceAddedAt: Long,
    @ColumnInfo(name = "is_directory")
    val isDirectory: Boolean
)

data class FileTagSortOrder(
    @ColumnInfo(name = "file_id")
    val fileId: Long,
    @ColumnInfo(name = "max_sort_order")
    val maxSortOrder: Int
)

@Dao
interface FileDao {

    @Query(
        """
        SELECT f.id, f.file_path, f.display_name, f.mime_type, f.size_bytes,
               f.partial_hash, f.last_modified, f.is_directory, wf.added_at AS workspace_added_at
        FROM workspace_files wf
        INNER JOIN managed_files f ON f.id = wf.file_id
        WHERE wf.workspace_id = :workspaceId
        """
    )
    fun observeWorkspaceFiles(workspaceId: Long): Flow<List<WorkspaceFileRow>>

    @Query(
        """
        SELECT wft.workspace_id, wft.file_id, t.id AS tag_id, t.name AS tag_name,
               t.color_argb, t.color_group_id, wft.timestamp_ms, wft.page_index, wft.child_path
        FROM workspace_file_tags wft
        INNER JOIN tags t ON t.id = wft.tag_id
        WHERE wft.workspace_id = :workspaceId
        ORDER BY wft.sort_order ASC, wft.tagged_at ASC, t.name COLLATE NOCASE ASC
        """
    )
    fun observeWorkspaceFileTags(workspaceId: Long): Flow<List<FileTagRow>>

    @Query(
        """
        SELECT w.id AS workspace_id, w.name AS workspace_name,
               f.id, f.file_path, f.display_name, f.mime_type, f.size_bytes,
               f.partial_hash, f.last_modified, f.is_directory, wf.added_at AS workspace_added_at
        FROM workspace_files wf
        INNER JOIN workspaces w ON w.id = wf.workspace_id
        INNER JOIN managed_files f ON f.id = wf.file_id
        """
    )
    fun observeAllWorkspaceFiles(): Flow<List<GlobalFileRow>>

    @Query(
        """
        SELECT wft.workspace_id, wft.file_id, t.id AS tag_id, t.name AS tag_name,
               t.color_argb, t.color_group_id, wft.timestamp_ms, wft.page_index, wft.child_path
        FROM workspace_file_tags wft
        INNER JOIN tags t ON t.id = wft.tag_id
        ORDER BY wft.sort_order ASC, wft.tagged_at ASC, t.name COLLATE NOCASE ASC
        """
    )
    fun observeAllFileTags(): Flow<List<FileTagRow>>

    @Query(
        """
        SELECT *
        FROM workspace_file_tags
        WHERE workspace_id = :workspaceId AND file_id = :fileId
        """
    )
    suspend fun getFileTagsForFileInWorkspace(
        workspaceId: Long,
        fileId: Long
    ): List<WorkspaceFileTagEntity>

    @Query(
        """
        UPDATE workspace_file_tags
        SET timestamp_ms = :timestampMs
        WHERE workspace_id = :workspaceId AND file_id = :fileId AND tag_id = :tagId
        """
    )
    suspend fun updateFileTagTimestamp(
        workspaceId: Long,
        fileId: Long,
        tagId: Long,
        timestampMs: Long?
    )

    @Query(
        """
        UPDATE workspace_file_tags
        SET page_index = :pageIndex
        WHERE workspace_id = :workspaceId AND file_id = :fileId AND tag_id = :tagId
        """
    )
    suspend fun updateFileTagPageIndex(
        workspaceId: Long,
        fileId: Long,
        tagId: Long,
        pageIndex: Int?
    )

    @Query(
        """
        UPDATE workspace_file_tags
        SET child_path = :childPath
        WHERE workspace_id = :workspaceId AND file_id = :fileId AND tag_id = :tagId
        """
    )
    suspend fun updateFileTagChildPath(
        workspaceId: Long,
        fileId: Long,
        tagId: Long,
        childPath: String?
    )

    @Query(
        """
        SELECT MAX(sort_order)
        FROM workspace_file_tags
        WHERE workspace_id = :workspaceId AND file_id = :fileId
        """
    )
    suspend fun getMaxTagSortOrder(workspaceId: Long, fileId: Long): Int?

    @Query(
        """
        SELECT file_id, MAX(sort_order) AS max_sort_order
        FROM workspace_file_tags
        WHERE workspace_id = :workspaceId
        GROUP BY file_id
        """
    )
    suspend fun getMaxTagSortOrders(workspaceId: Long): List<FileTagSortOrder>

    @Query("SELECT * FROM managed_files WHERE file_path = :filePath LIMIT 1")
    suspend fun findByPath(filePath: String): ManagedFileEntity?

    @Query("SELECT * FROM managed_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ManagedFileEntity?

    @Query("SELECT * FROM managed_files")
    suspend fun getAllFiles(): List<ManagedFileEntity>

    @Query(
        """
        SELECT f.*
        FROM workspace_files wf
        INNER JOIN managed_files f ON f.id = wf.file_id
        WHERE wf.workspace_id = :workspaceId
        """
    )
    suspend fun getFilesInWorkspace(workspaceId: Long): List<ManagedFileEntity>

    @Query(
        """
        SELECT f.file_path
        FROM workspace_files wf
        INNER JOIN managed_files f ON f.id = wf.file_id
        WHERE wf.workspace_id = :workspaceId
        """
    )
    suspend fun getFilePathsInWorkspace(workspaceId: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFile(file: ManagedFileEntity): Long

    @Query(
        """
        UPDATE managed_files
        SET file_path = :newPath,
            display_name = :displayName,
            mime_type = :mimeType,
            size_bytes = :sizeBytes,
            partial_hash = :partialHash,
            last_modified = :lastModified,
            is_directory = :isDirectory
        WHERE id = :fileId
        """
    )
    suspend fun updateFileMetadata(
        fileId: Long,
        newPath: String,
        displayName: String,
        mimeType: String,
        sizeBytes: Long,
        partialHash: String,
        lastModified: Long,
        isDirectory: Boolean
    )

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWorkspaceFile(workspaceFile: WorkspaceFileEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWorkspaceFileTag(workspaceFileTag: WorkspaceFileTagEntity)

    @Query(
        """
        DELETE FROM workspace_file_tags
        WHERE workspace_id = :workspaceId AND file_id = :fileId AND tag_id = :tagId
        """
    )
    suspend fun deleteWorkspaceFileTag(workspaceId: Long, fileId: Long, tagId: Long)

    @Query(
        """
        DELETE FROM workspace_file_tags
        WHERE workspace_id = :workspaceId AND file_id = :fileId
        """
    )
    suspend fun deleteAllTagsForFileInWorkspace(workspaceId: Long, fileId: Long)

    @Query(
        """
        DELETE FROM workspace_files
        WHERE workspace_id = :workspaceId AND file_id = :fileId
        """
    )
    suspend fun deleteWorkspaceFile(workspaceId: Long, fileId: Long)

    @Query(
        """
        DELETE FROM managed_files
        WHERE id NOT IN (SELECT DISTINCT file_id FROM workspace_files)
        """
    )
    suspend fun deleteOrphanFiles()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExcludedPath(excludedPath: WorkspaceExcludedPathEntity)

    @Query(
        """
        DELETE FROM workspace_excluded_paths
        WHERE workspace_id = :workspaceId AND file_path = :filePath
        """
    )
    suspend fun deleteExcludedPath(workspaceId: Long, filePath: String)

    @Query(
        """
        SELECT file_path
        FROM workspace_excluded_paths
        WHERE workspace_id = :workspaceId
        """
    )
    suspend fun getExcludedPathsInWorkspace(workspaceId: Long): List<String>
}
