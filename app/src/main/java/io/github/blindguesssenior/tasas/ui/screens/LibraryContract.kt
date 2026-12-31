package io.github.blindguesssenior.tasas.ui.screens

import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.SortOrder
import io.github.blindguesssenior.tasas.data.repository.TagSortOrder
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import java.io.File

sealed interface LibraryAction {
    data class SelectWorkspace(val workspaceId: Long) : LibraryAction
    data class CreateWorkspace(val name: String) : LibraryAction
    data class RenameWorkspace(val workspaceId: Long, val name: String) : LibraryAction
    data class DeleteWorkspace(val workspaceId: Long) : LibraryAction

    data class ToggleFilterTag(val tagId: Long) : LibraryAction
    data object ToggleFilterMode : LibraryAction
    data object ToggleUntaggedOnly : LibraryAction
    data object ClearFilters : LibraryAction
    data class ApplySearchTagSelection(
        val tagNames: Set<String>,
        val filterMode: FilterMode
    ) : LibraryAction
    data class ToggleFileSelection(val fileId: Long) : LibraryAction
    data object SelectAllVisible : LibraryAction
    data object ClearSelection : LibraryAction

    data class SetViewMode(val mode: ViewMode) : LibraryAction
    data class SetSortOrder(val order: SortOrder) : LibraryAction
    data class SetTagSortOrder(val order: TagSortOrder) : LibraryAction
    data class SetTagGroupByColor(val enabled: Boolean) : LibraryAction
    data class SetCollapsedTagGroupIds(val groupIds: Set<Long>) : LibraryAction
    data class SetTagBarExpanded(val expanded: Boolean) : LibraryAction

    data class CreateOrAttachTag(
        val name: String,
        val colorArgb: Int?,
        val colorGroupId: Long?,
        val onComplete: (Long?) -> Unit = {}
    ) : LibraryAction

    data class UpdateTag(val tagId: Long, val name: String, val colorArgb: Int, val colorGroupId: Long?) : LibraryAction
    data class RemoveTag(val tagId: Long) : LibraryAction
    data class CreateColorGroup(val name: String, val colorArgb: Int, val onCreated: (Long) -> Unit) : LibraryAction
    data class UpdateColorGroup(val groupId: Long, val name: String, val colorArgb: Int) : LibraryAction
    data class DeleteColorGroup(val groupId: Long) : LibraryAction

    data class SetFileTags(
        val fileId: Long,
        val orderedTagIds: List<Long>,
        val timestampsOverride: Map<Long, Long?>,
        val pageIndicesOverride: Map<Long, Int?> = emptyMap(),
        val childPathsOverride: Map<Long, String?> = emptyMap()
    ) : LibraryAction

    data class BatchApplyTagChanges(
        val fileIds: Collection<Long>,
        val tagsToAdd: Collection<Long>,
        val tagsToRemove: Collection<Long>
    ) : LibraryAction

    data class AddFilesToWorkspace(val workspaceId: Long, val fileIds: Collection<Long>) : LibraryAction
    data class RemoveFiles(val fileIds: Collection<Long>) : LibraryAction
    data class RelinkFile(val fileId: Long, val newFile: File) : LibraryAction
    data object DismissKeepAndroidOpenForSession : LibraryAction
    data object DismissKeepAndroidOpen : LibraryAction
}

sealed interface LibraryNavTarget {
    data object ImportPicker : LibraryNavTarget
    data object RecoveryPicker : LibraryNavTarget
    data class RelinkPicker(val fileId: Long, val isDirectory: Boolean = false) : LibraryNavTarget
    data object Search : LibraryNavTarget
    data object Settings : LibraryNavTarget
    data object WatchedFolders : LibraryNavTarget
    data object AutoTag : LibraryNavTarget
}
