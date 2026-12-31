package io.github.blindguesssenior.tasas.data.repository

import io.github.blindguesssenior.tasas.data.local.DatabaseCoordinator
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import io.github.blindguesssenior.tasas.data.local.entity.WatchedFolderEntity
import kotlinx.coroutines.flow.Flow
import java.io.File

class TaSaSRepository(
    coordinator: DatabaseCoordinator,
    existenceTracker: FileExistenceTracker = FileExistenceTracker()
) {
    private val tags = TagAndColorStore(coordinator)
    private val workspaces = WorkspaceStore(coordinator, tags)
    private val files = FileLibraryStore(coordinator, existenceTracker)
    private val automation = AutomationStore(coordinator, files)

    init {
        coordinator.onDatabaseReplaced(existenceTracker::clear)
    }

    fun observeWorkspaces(): Flow<List<WorkspaceItem>> = workspaces.observeWorkspaces()
    suspend fun ensureDefaultWorkspace(): Long = workspaces.ensureDefaultWorkspace()
    suspend fun createWorkspace(name: String): Result<Long> = workspaces.createWorkspace(name)
    suspend fun renameWorkspace(id: Long, newName: String): Result<Unit> = workspaces.renameWorkspace(id, newName)
    suspend fun deleteWorkspace(id: Long): Result<Unit> = workspaces.deleteWorkspace(id)

    fun observeColorGroups(workspaceId: Long): Flow<List<ColorGroupItem>> = tags.observeColorGroups(workspaceId)
    fun observeAllColorGroups(): Flow<List<ColorGroupItem>> = tags.observeAllColorGroups()
    suspend fun ensureDefaultColorGroupsForAllWorkspaces() = tags.ensureDefaultColorGroupsForAllWorkspaces()
    suspend fun ensureDefaultColorGroupsForWorkspace(workspaceId: Long) =
        tags.ensureDefaultColorGroupsForWorkspace(workspaceId)

    suspend fun createColorGroup(workspaceId: Long, name: String, colorArgb: Int): Result<Long> =
        tags.createColorGroup(workspaceId, name, colorArgb)

    suspend fun updateColorGroup(id: Long, name: String, colorArgb: Int): Result<Unit> =
        tags.updateColorGroup(id, name, colorArgb)

    suspend fun deleteColorGroup(id: Long) = tags.deleteColorGroup(id)

    fun observeWorkspaceTags(workspaceId: Long): Flow<List<TagItem>> = tags.observeWorkspaceTags(workspaceId)
    fun observeAllTags(): Flow<List<TagItem>> = tags.observeAllTags()
    suspend fun incrementTagSelectionCounts(tagIds: Collection<Long>) = tags.incrementTagSelectionCounts(tagIds)

    suspend fun createOrAttachTagToWorkspace(
        workspaceId: Long,
        name: String,
        colorArgb: Int? = null,
        colorGroupId: Long? = null
    ): Result<Long> = tags.createOrAttachTagToWorkspace(workspaceId, name, colorArgb, colorGroupId)

    suspend fun updateTag(tagId: Long, newName: String, colorArgb: Int, colorGroupId: Long? = null): Result<Unit> =
        tags.updateTag(tagId, newName, colorArgb, colorGroupId)

    suspend fun removeTagFromWorkspace(workspaceId: Long, tagId: Long) =
        tags.removeTagFromWorkspace(workspaceId, tagId)

    fun observeWorkspaceFiles(workspaceId: Long): Flow<List<FileItem>> = files.observeWorkspaceFiles(workspaceId)
    fun observeAllWorkspaceFiles(): Flow<List<GlobalSearchHit>> = files.observeAllWorkspaceFiles()
    suspend fun refreshFileExistence() = files.refreshFileExistence()
    suspend fun importFiles(workspaceId: Long, files: List<File>, importFoldersAsUnits: Boolean = false): Int =
        this.files.importFiles(workspaceId, files, importFoldersAsUnits)

    suspend fun addFilesToWorkspace(targetWorkspaceId: Long, fileIds: Collection<Long>) =
        files.addFilesToWorkspace(targetWorkspaceId, fileIds)

    suspend fun removeFilesFromWorkspace(workspaceId: Long, fileIds: Collection<Long>) =
        files.removeFilesFromWorkspace(workspaceId, fileIds)

    suspend fun setFileTagsInWorkspace(
        workspaceId: Long,
        fileId: Long,
        orderedTagIds: List<Long>,
        timestampsOverride: Map<Long, Long?>? = null,
        pageIndicesOverride: Map<Long, Int?>? = null,
        childPathsOverride: Map<Long, String?>? = null
    ) = files.setFileTagsInWorkspace(
        workspaceId, fileId, orderedTagIds, timestampsOverride, pageIndicesOverride, childPathsOverride
    )

    suspend fun batchApplyTagChanges(
        workspaceId: Long,
        fileIds: Collection<Long>,
        tagsToAdd: Collection<Long>,
        tagsToRemove: Collection<Long>
    ) = files.batchApplyTagChanges(workspaceId, fileIds, tagsToAdd, tagsToRemove)

    suspend fun setFileTagTimestamp(workspaceId: Long, fileId: Long, tagId: Long, timestampMs: Long?) =
        files.setFileTagTimestamp(workspaceId, fileId, tagId, timestampMs)

    suspend fun setFileTagPageIndex(workspaceId: Long, fileId: Long, tagId: Long, pageIndex: Int?) =
        files.setFileTagPageIndex(workspaceId, fileId, tagId, pageIndex)

    suspend fun setFileTagChildPath(workspaceId: Long, fileId: Long, tagId: Long, childPath: String?) =
        files.setFileTagChildPath(workspaceId, fileId, tagId, childPath)

    suspend fun relinkFile(fileId: Long, newFile: File): Result<Unit> = files.relinkFile(fileId, newFile)
    suspend fun recoverMissingFilesInDirectory(rootDir: File): Int = files.recoverMissingFilesInDirectory(rootDir)

    fun observeWatchedFolders(workspaceId: Long): Flow<List<WatchedFolderEntity>> =
        automation.observeWatchedFolders(workspaceId)

    fun observeWatchedFolderCount(workspaceId: Long): Flow<Int> =
        automation.observeWatchedFolderCount(workspaceId)

    suspend fun addWatchedFolder(
        workspaceId: Long,
        dir: File,
        recursive: Boolean = true,
        enabled: Boolean = false,
        watchMode: WatchedFolderMode = WatchedFolderMode.FILES
    ): Result<Long> =
        automation.addWatchedFolder(workspaceId, dir, recursive, enabled, watchMode)

    suspend fun setWatchedFolderEnabled(id: Long, enabled: Boolean) = automation.setWatchedFolderEnabled(id, enabled)
    suspend fun setWatchedFolderRecursive(id: Long, recursive: Boolean) =
        automation.setWatchedFolderRecursive(id, recursive)

    suspend fun setWatchedFolderMode(id: Long, mode: WatchedFolderMode) = automation.setWatchedFolderMode(id, mode)

    suspend fun deleteWatchedFolder(id: Long) = automation.deleteWatchedFolder(id)
    suspend fun syncWatchedFolder(folder: WatchedFolderEntity): Int = automation.syncWatchedFolder(folder)
    suspend fun syncWatchedFoldersForWorkspace(workspaceId: Long): Int =
        automation.syncWatchedFoldersForWorkspace(workspaceId)

    suspend fun syncAllEnabledWatchedFolders(): Int = automation.syncAllEnabledWatchedFolders()

    fun observeAutoTagRules(workspaceId: Long): Flow<List<AutoTagRuleEntity>> = automation.observeAutoTagRules(workspaceId)
    fun observeAutoTagRuleCount(workspaceId: Long): Flow<Int> = automation.observeAutoTagRuleCount(workspaceId)
    suspend fun saveAutoTagRule(rule: AutoTagRuleEntity): Result<Unit> = automation.saveAutoTagRule(rule)
    suspend fun setAutoTagRuleEnabled(id: Long, enabled: Boolean) = automation.setAutoTagRuleEnabled(id, enabled)
    suspend fun deleteAutoTagRule(id: Long) = automation.deleteAutoTagRule(id)
    suspend fun applyAutoTagRulesToWorkspace(workspaceId: Long): Int = automation.applyAutoTagRulesToWorkspace(workspaceId)
}
