package io.github.blindguesssenior.tasas.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import io.github.blindguesssenior.tasas.data.local.entity.WatchedFolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AutomationDao {

    // --- Watched Folders ---

    @Query("SELECT * FROM watched_folders WHERE workspace_id = :workspaceId ORDER BY folder_path ASC")
    fun observeWatchedFolders(workspaceId: Long): Flow<List<WatchedFolderEntity>>

    @Query("SELECT COUNT(*) FROM watched_folders WHERE workspace_id = :workspaceId")
    fun observeWatchedFolderCount(workspaceId: Long): Flow<Int>

    @Query("SELECT * FROM watched_folders WHERE enabled = 1")
    suspend fun getAllEnabledWatchedFolders(): List<WatchedFolderEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWatchedFolder(folder: WatchedFolderEntity): Long

    @Query("UPDATE watched_folders SET enabled = :enabled WHERE id = :id")
    suspend fun setWatchedFolderEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE watched_folders SET recursive = :recursive WHERE id = :id")
    suspend fun setWatchedFolderRecursive(id: Long, recursive: Boolean)

    @Query("UPDATE watched_folders SET watch_mode = :watchMode WHERE id = :id")
    suspend fun setWatchedFolderMode(id: Long, watchMode: String)

    @Query("UPDATE watched_folders SET last_synced_at = :timestamp WHERE id = :id")
    suspend fun updateLastSyncedAt(id: Long, timestamp: Long)

    @Query("DELETE FROM watched_folders WHERE id = :id")
    suspend fun deleteWatchedFolder(id: Long)

    // --- Auto-Tag Rules ---

    @Query("SELECT * FROM auto_tag_rules WHERE workspace_id = :workspaceId ORDER BY sort_order ASC, id ASC")
    fun observeAutoTagRules(workspaceId: Long): Flow<List<AutoTagRuleEntity>>

    @Query("SELECT COUNT(*) FROM auto_tag_rules WHERE workspace_id = :workspaceId")
    fun observeAutoTagRuleCount(workspaceId: Long): Flow<Int>

    @Query("SELECT * FROM auto_tag_rules WHERE workspace_id = :workspaceId AND enabled = 1 ORDER BY sort_order ASC, id ASC")
    suspend fun getEnabledAutoTagRules(workspaceId: Long): List<AutoTagRuleEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRule(rule: AutoTagRuleEntity): Long

    @Update
    suspend fun updateRule(rule: AutoTagRuleEntity)

    @Query("UPDATE auto_tag_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setRuleEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM auto_tag_rules WHERE id = :id")
    suspend fun deleteRule(id: Long)
}
