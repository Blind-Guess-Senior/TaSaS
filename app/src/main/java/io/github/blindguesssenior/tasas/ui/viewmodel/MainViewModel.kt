package io.github.blindguesssenior.tasas.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.blindguesssenior.tasas.AppContainer
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.GlobalSearchHit
import io.github.blindguesssenior.tasas.data.repository.SortOrder
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.ThemeMode
import io.github.blindguesssenior.tasas.data.repository.UserPreferences
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import io.github.blindguesssenior.tasas.data.repository.WorkspaceItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class LibraryFilterState(
    val selectedTagIds: Set<Long> = emptySet(),
    val filterMode: FilterMode = FilterMode.AND,
    val untaggedOnly: Boolean = false,
    val query: String = ""
)

data class SearchState(
    val query: String = "",
    val selectedTagIds: Set<Long> = emptySet(),
    val filterMode: FilterMode = FilterMode.AND,
    val searchAllWorkspaces: Boolean = false
)

data class LibraryUiState(
    val workspaces: List<WorkspaceItem> = emptyList(),
    val activeWorkspace: WorkspaceItem? = null,
    val workspaceTags: List<TagItem> = emptyList(),
    val allGlobalTags: List<TagItem> = emptyList(),
    val files: List<FileItem> = emptyList(),
    val totalWorkspaceFileCount: Int = 0,
    val missingFileCount: Int = 0,
    val filter: LibraryFilterState = LibraryFilterState(),
    val selectedFileIds: Set<Long> = emptySet(),
    val preferences: UserPreferences = UserPreferences(),
    val isBusy: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val repo get() = container.repository
    private val prefsRepo get() = container.preferencesRepository
    private val backupManager get() = container.backupManager

    private val _filter = MutableStateFlow(LibraryFilterState())
    private val _selectedFileIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _isBusy = MutableStateFlow(false)
    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _searchState = MutableStateFlow(SearchState())
    val searchState: StateFlow<SearchState> = _searchState.asStateFlow()

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferences.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        UserPreferences()
    )

    private val workspacesFlow = container.dbGeneration.flatMapLatest {
        repo.observeWorkspaces()
    }

    private val allGlobalTagsFlow = container.dbGeneration.flatMapLatest {
        repo.observeAllTags()
    }

    private val activeWorkspaceFlow = combine(workspacesFlow, preferences) { list, prefs ->
        list.firstOrNull { it.id == prefs.activeWorkspaceId } ?: list.firstOrNull()
    }

    private val workspaceTagsFlow = combine(container.dbGeneration, activeWorkspaceFlow) { _, ws -> ws }
        .flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repo.observeWorkspaceTags(ws.id)
        }

    private val workspaceFilesFlow = combine(container.dbGeneration, activeWorkspaceFlow) { _, ws -> ws }
        .flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repo.observeWorkspaceFiles(ws.id)
        }

    private val baseDataFlow = combine(
        workspacesFlow,
        activeWorkspaceFlow,
        workspaceTagsFlow,
        allGlobalTagsFlow,
        workspaceFilesFlow
    ) { workspaces, activeWs, wsTags, allTags, files ->
        BaseData(workspaces, activeWs, wsTags, allTags, files)
    }

    val libraryState: StateFlow<LibraryUiState> = combine(
        baseDataFlow,
        _filter,
        _selectedFileIds,
        preferences,
        _isBusy
    ) { base, filter, selectedIds, prefs, busy ->
        val filtered = applyFilterAndSort(base.files, filter, prefs.sortOrder)
        LibraryUiState(
            workspaces = base.workspaces,
            activeWorkspace = base.activeWorkspace,
            workspaceTags = base.workspaceTags,
            allGlobalTags = base.allGlobalTags,
            files = filtered,
            totalWorkspaceFileCount = base.files.size,
            missingFileCount = base.files.count { it.isMissing },
            filter = filter,
            selectedFileIds = selectedIds,
            preferences = prefs,
            isBusy = busy
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        LibraryUiState()
    )

    val searchHits: StateFlow<List<GlobalSearchHit>> = combine(
        container.dbGeneration.flatMapLatest { repo.observeAllWorkspaceFiles() },
        activeWorkspaceFlow,
        _searchState
    ) { allHits, activeWs, search ->
        val scopedHits = if (search.searchAllWorkspaces || activeWs == null) {
            allHits
        } else {
            allHits.filter { it.workspaceId == activeWs.id }
        }
        val q = search.query.trim()
        scopedHits.filter { hit ->
            val matchesQuery = q.isEmpty() ||
                hit.file.tags.any { it.name.contains(q, ignoreCase = true) } ||
                hit.file.displayName.contains(q, ignoreCase = true)
            val fileTagIds = hit.file.tags.map { it.id }.toSet()
            val matchesTags = if (search.selectedTagIds.isEmpty()) {
                true
            } else {
                when (search.filterMode) {
                    FilterMode.AND -> search.selectedTagIds.all { it in fileTagIds }
                    FilterMode.OR -> search.selectedTagIds.any { it in fileTagIds }
                }
            }
            matchesQuery && matchesTags
        }.sortedBy { it.file.displayName.lowercase() }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    init {
        viewModelScope.launch {
            val defaultId = repo.ensureDefaultWorkspace()
            if (preferences.value.activeWorkspaceId == null) {
                prefsRepo.setActiveWorkspaceId(defaultId)
            }
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    private fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    // --- Workspace actions ---

    fun selectWorkspace(workspaceId: Long) {
        viewModelScope.launch {
            prefsRepo.setActiveWorkspaceId(workspaceId)
            _filter.value = LibraryFilterState()
            _selectedFileIds.value = emptySet()
        }
    }

    fun createWorkspace(name: String) {
        viewModelScope.launch {
            repo.createWorkspace(name)
                .onSuccess { newId ->
                    prefsRepo.setActiveWorkspaceId(newId)
                    _filter.value = LibraryFilterState()
                    _selectedFileIds.value = emptySet()
                    showMessage("已创建工作区「${name.trim()}」")
                }
                .onFailure { showMessage(it.message ?: "创建工作区失败") }
        }
    }

    fun renameWorkspace(id: Long, newName: String) {
        viewModelScope.launch {
            repo.renameWorkspace(id, newName)
                .onSuccess { showMessage("已重命名为「${newName.trim()}」") }
                .onFailure { showMessage(it.message ?: "重命名失败") }
        }
    }

    fun deleteWorkspace(id: Long) {
        viewModelScope.launch {
            repo.deleteWorkspace(id)
                .onSuccess {
                    val fallback = libraryState.value.workspaces.firstOrNull { it.id != id }
                    if (fallback != null) {
                        prefsRepo.setActiveWorkspaceId(fallback.id)
                    }
                    _filter.value = LibraryFilterState()
                    _selectedFileIds.value = emptySet()
                    showMessage("已删除工作区（本地文件未受影响）")
                }
                .onFailure { showMessage(it.message ?: "删除失败") }
        }
    }

    // --- Filter & Search ---

    fun toggleFilterTag(tagId: Long) {
        val cur = _filter.value
        val nextTags = if (tagId in cur.selectedTagIds) {
            cur.selectedTagIds - tagId
        } else {
            cur.selectedTagIds + tagId
        }
        _filter.value = cur.copy(selectedTagIds = nextTags, untaggedOnly = false)
    }

    fun toggleFilterMode() {
        val cur = _filter.value
        val next = if (cur.filterMode == FilterMode.AND) FilterMode.OR else FilterMode.AND
        _filter.value = cur.copy(filterMode = next)
    }

    fun toggleUntaggedOnly() {
        val cur = _filter.value
        val next = !cur.untaggedOnly
        _filter.value = cur.copy(
            untaggedOnly = next,
            selectedTagIds = if (next) emptySet() else cur.selectedTagIds
        )
    }

    fun updateSearchQuery(query: String) {
        _filter.value = _filter.value.copy(query = query)
    }

    fun clearFilters() {
        _filter.value = LibraryFilterState()
    }

    fun updateSearchScreenQuery(query: String) {
        _searchState.value = _searchState.value.copy(query = query)
    }

    fun toggleSearchScreenTag(tagId: Long) {
        val cur = _searchState.value
        val next = if (tagId in cur.selectedTagIds) cur.selectedTagIds - tagId else cur.selectedTagIds + tagId
        _searchState.value = cur.copy(selectedTagIds = next)
    }

    fun toggleSearchScreenMode() {
        val cur = _searchState.value
        val next = if (cur.filterMode == FilterMode.AND) FilterMode.OR else FilterMode.AND
        _searchState.value = cur.copy(filterMode = next)
    }

    fun toggleSearchAllWorkspaces() {
        val cur = _searchState.value
        _searchState.value = cur.copy(
            searchAllWorkspaces = !cur.searchAllWorkspaces,
            selectedTagIds = emptySet()
        )
    }

    // --- Selection ---

    fun toggleFileSelection(fileId: Long) {
        val cur = _selectedFileIds.value
        _selectedFileIds.value = if (fileId in cur) cur - fileId else cur + fileId
    }

    fun selectAllVisibleFiles() {
        _selectedFileIds.value = libraryState.value.files.map { it.id }.toSet()
    }

    fun clearSelection() {
        _selectedFileIds.value = emptySet()
    }

    // --- Preferences ---

    fun setViewMode(mode: ViewMode) {
        viewModelScope.launch { prefsRepo.setViewMode(mode) }
    }

    fun setSortOrder(order: SortOrder) {
        viewModelScope.launch { prefsRepo.setSortOrder(order) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDynamicColor(enabled) }
    }

    fun setFileTapAction(action: FileTapAction) {
        viewModelScope.launch { prefsRepo.setFileTapAction(action) }
    }

    fun setAlwaysAskOpenWith(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAlwaysAskOpenWith(enabled) }
    }

    // --- Files & Tags ---

    fun importFiles(files: List<File>) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val count = repo.importFiles(wsId, files)
                showMessage("已导入 $count 个文件到当前工作区")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun removeFilesFromActiveWorkspace(fileIds: Collection<Long>) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.removeFilesFromWorkspace(wsId, fileIds)
            _selectedFileIds.value = _selectedFileIds.value - fileIds.toSet()
            showMessage("已从当前工作区移除 ${fileIds.size} 个文件（原文件不受影响）")
        }
    }

    fun addFilesToWorkspace(targetWorkspaceId: Long, fileIds: Collection<Long>) {
        viewModelScope.launch {
            repo.addFilesToWorkspace(targetWorkspaceId, fileIds)
            _selectedFileIds.value = emptySet()
            showMessage("已将 ${fileIds.size} 个文件加入目标工作区")
        }
    }

    fun createTagInActiveWorkspace(name: String, colorArgb: Int? = null, onCreated: (Long) -> Unit = {}) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.createOrAttachTagToWorkspace(wsId, name, colorArgb)
                .onSuccess { tagId ->
                    onCreated(tagId)
                }
                .onFailure { showMessage(it.message ?: "创建标签失败") }
        }
    }

    fun updateTag(tagId: Long, newName: String, colorArgb: Int) {
        viewModelScope.launch {
            repo.updateTag(tagId, newName, colorArgb)
                .onSuccess { showMessage("已更新标签") }
                .onFailure { showMessage(it.message ?: "更新标签失败") }
        }
    }

    fun removeTagFromActiveWorkspace(tagId: Long) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.removeTagFromWorkspace(wsId, tagId)
            _filter.value = _filter.value.copy(selectedTagIds = _filter.value.selectedTagIds - tagId)
            showMessage("已从当前工作区移除标签")
        }
    }

    fun setFileTags(fileId: Long, tagIds: Set<Long>) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.setFileTagsInWorkspace(wsId, fileId, tagIds)
        }
    }

    fun batchAddTag(fileIds: Collection<Long>, tagId: Long) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.batchAddTag(wsId, fileIds, tagId)
            showMessage("已为 ${fileIds.size} 个文件添加标签")
        }
    }

    fun batchRemoveTag(fileIds: Collection<Long>, tagId: Long) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.batchRemoveTag(wsId, fileIds, tagId)
            showMessage("已从 ${fileIds.size} 个文件移除标签")
        }
    }

    // --- Broken-link recovery ---

    fun relinkFile(fileId: Long, newFile: File) {
        viewModelScope.launch {
            repo.relinkFile(fileId, newFile)
                .onSuccess { showMessage("已重新关联到 ${newFile.name}") }
                .onFailure { showMessage(it.message ?: "重新关联失败") }
        }
    }

    fun recoverMissingFiles(rootDir: File) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val count = repo.recoverMissingFilesInDirectory(rootDir)
                if (count > 0) {
                    showMessage("已找回 $count 个缺失文件")
                } else {
                    showMessage("未在所选目录中找到匹配的缺失文件")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    // --- SQLite Backup & Restore ---

    fun exportDatabaseBackup(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                backupManager.exportBackup(uri)
                    .onSuccess { showMessage("备份已导出") }
                    .onFailure { showMessage("导出失败: ${it.message}") }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun restoreDatabaseBackup(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                backupManager.restoreBackup(uri)
                    .onSuccess {
                        val wsId = repo.ensureDefaultWorkspace()
                        prefsRepo.setActiveWorkspaceId(wsId)
                        _filter.value = LibraryFilterState()
                        _selectedFileIds.value = emptySet()
                        showMessage("备份已恢复")
                    }
                    .onFailure { showMessage("恢复失败: ${it.message}") }
            } finally {
                _isBusy.value = false
            }
        }
    }

    private fun applyFilterAndSort(
        files: List<FileItem>,
        filter: LibraryFilterState,
        sortOrder: SortOrder
    ): List<FileItem> {
        val q = filter.query.trim()
        val filtered = files.filter { file ->
            val matchesQuery = q.isEmpty() || file.displayName.contains(q, ignoreCase = true)
            val matchesTag = when {
                filter.untaggedOnly -> file.tags.isEmpty()
                filter.selectedTagIds.isEmpty() -> true
                filter.filterMode == FilterMode.AND -> {
                    val fileTagIds = file.tags.map { it.id }.toSet()
                    filter.selectedTagIds.all { it in fileTagIds }
                }
                else -> {
                    val fileTagIds = file.tags.map { it.id }.toSet()
                    filter.selectedTagIds.any { it in fileTagIds }
                }
            }
            matchesQuery && matchesTag
        }

        return when (sortOrder) {
            SortOrder.NAME_ASC -> filtered.sortedBy { it.displayName.lowercase() }
            SortOrder.ADDED_DESC -> filtered.sortedByDescending { it.addedAt }
            SortOrder.MODIFIED_DESC -> filtered.sortedByDescending { it.lastModified }
            SortOrder.SIZE_DESC -> filtered.sortedByDescending { it.sizeBytes }
        }
    }

    private data class BaseData(
        val workspaces: List<WorkspaceItem>,
        val activeWorkspace: WorkspaceItem?,
        val workspaceTags: List<TagItem>,
        val allGlobalTags: List<TagItem>,
        val files: List<FileItem>
    )

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(container) as T
        }
    }
}
