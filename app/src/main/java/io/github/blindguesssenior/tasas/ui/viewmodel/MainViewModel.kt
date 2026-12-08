package io.github.blindguesssenior.tasas.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.blindguesssenior.tasas.AppContainer
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import io.github.blindguesssenior.tasas.data.local.entity.WatchedFolderEntity
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.GlobalSearchHit
import io.github.blindguesssenior.tasas.data.repository.SearchQueryParser
import io.github.blindguesssenior.tasas.data.repository.SortOrder
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.TagSortOrder
import io.github.blindguesssenior.tasas.data.repository.ThemeMode
import io.github.blindguesssenior.tasas.data.repository.UserPreferences
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import io.github.blindguesssenior.tasas.data.repository.WorkspaceItem
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

data class LibraryFilterState(
    val selectedTagIds: Set<Long> = emptySet(),
    val filterMode: FilterMode = FilterMode.AND,
    val untaggedOnly: Boolean = false
)

data class SearchState(
    val query: String = "",
    val selectedTagIds: Set<Long> = emptySet(),
    val selectedColorKeys: Set<String> = emptySet(),
    val filterMode: FilterMode = FilterMode.AND,
    val searchAllWorkspaces: Boolean = false
)

data class LibraryUiState(
    val workspaces: List<WorkspaceItem> = emptyList(),
    val activeWorkspace: WorkspaceItem? = null,
    val workspaceTags: List<TagItem> = emptyList(),
    val allGlobalTags: List<TagItem> = emptyList(),
    val colorGroups: List<ColorGroupItem> = emptyList(),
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

    private fun str(resId: Int, vararg args: Any): String = container.appContext.getString(resId, *args)
    private fun errorMessage(t: Throwable): String = when (t) {
        is LocalizedMessageException -> t.resolve(container.appContext)
        else -> t.message ?: str(R.string.msg_operation_failed)
    }

    private val _filter = MutableStateFlow(LibraryFilterState())
    private val _selectedFileIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _busyCount = MutableStateFlow(0)
    private val _isBusyFlow = _busyCount.map { it > 0 }

    private val _snackbarChannel = Channel<String>(Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarChannel.receiveAsFlow()

    private val _searchState = MutableStateFlow(SearchState())
    val searchState: StateFlow<SearchState> = _searchState.asStateFlow()

    private val _kaoDismissedForSession = MutableStateFlow(false)
    val kaoDismissedForSession: StateFlow<Boolean> = _kaoDismissedForSession.asStateFlow()

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferences.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        UserPreferences()
    )

    private val workspacesFlow = container.dbGeneration
        .flatMapLatest { repo.observeWorkspaces() }
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val allGlobalTagsFlow = container.dbGeneration
        .flatMapLatest { repo.observeAllTags() }
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val allColorGroupsFlow = container.dbGeneration
        .flatMapLatest { repo.observeAllColorGroups() }
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val allColorGroups: StateFlow<List<ColorGroupItem>> = allColorGroupsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    private val activeWorkspaceFlow = combine(workspacesFlow, preferences) { list, prefs ->
        list.firstOrNull { it.id == prefs.activeWorkspaceId } ?: list.firstOrNull()
    }.shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val workspaceColorGroupsFlow = combine(container.dbGeneration, activeWorkspaceFlow) { _, ws -> ws }
        .flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repo.observeColorGroups(ws.id)
        }
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val workspaceTagsFlow = combine(container.dbGeneration, activeWorkspaceFlow) { _, ws -> ws }
        .flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repo.observeWorkspaceTags(ws.id)
        }
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val workspaceFilesFlow = combine(container.dbGeneration, activeWorkspaceFlow) { _, ws -> ws }
        .flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repo.observeWorkspaceFiles(ws.id)
        }
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val baseDataFlow = combine(
        workspacesFlow,
        activeWorkspaceFlow,
        workspaceTagsFlow,
        allGlobalTagsFlow,
        workspaceFilesFlow
    ) { workspaces, activeWs, wsTags, allTags, files ->
        BaseData(workspaces, activeWs, wsTags, allTags, files)
    }.combine(workspaceColorGroupsFlow) { base, groups ->
        base.copy(colorGroups = groups)
    }

    val libraryState: StateFlow<LibraryUiState> = combine(
        baseDataFlow,
        _filter,
        _selectedFileIds,
        preferences,
        _isBusyFlow
    ) { base, filter, selectedIds, prefs, busy ->
        val filtered = applyFilterAndSort(base.files, filter, prefs.sortOrder)
        val visibleIds = filtered.mapTo(HashSet(filtered.size)) { it.id }
        val activeSelection = selectedIds.filterTo(HashSet()) { it in visibleIds }
        val groupsById = base.colorGroups.associateBy { it.id }
        val sortedWsTags = TagColorResolver.sortTags(
            tags = base.workspaceTags,
            sortOrder = prefs.tagSortOrder,
            colorGroupsById = groupsById
        )
        LibraryUiState(
            workspaces = base.workspaces,
            activeWorkspace = base.activeWorkspace,
            workspaceTags = sortedWsTags,
            allGlobalTags = base.allGlobalTags,
            colorGroups = base.colorGroups,
            files = filtered,
            totalWorkspaceFileCount = base.files.size,
            missingFileCount = base.files.count { it.isMissing },
            filter = filter,
            selectedFileIds = activeSelection,
            preferences = prefs,
            isBusy = busy
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        LibraryUiState()
    )

    val watchedFolders: StateFlow<List<WatchedFolderEntity>> =
        combine(container.dbGeneration, activeWorkspaceFlow) { _, ws -> ws }
            .flatMapLatest { ws ->
                if (ws == null) flowOf(emptyList()) else repo.observeWatchedFolders(ws.id)
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                emptyList()
            )

    val autoTagRules: StateFlow<List<AutoTagRuleEntity>> =
        combine(container.dbGeneration, activeWorkspaceFlow) { _, ws -> ws }
            .flatMapLatest { ws ->
                if (ws == null) flowOf(emptyList()) else repo.observeAutoTagRules(ws.id)
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                emptyList()
            )

    val searchHits: StateFlow<List<GlobalSearchHit>> = combine(
        container.dbGeneration.flatMapLatest { repo.observeAllWorkspaceFiles() },
        activeWorkspaceFlow,
        workspaceColorGroupsFlow,
        _searchState
    ) { allHits, activeWs, wsGroups, search ->
        val scopedHits = when {
            search.searchAllWorkspaces -> allHits
            activeWs == null -> emptyList()
            else -> allHits.filter { it.workspaceId == activeWs.id }
        }
        val groupsById = wsGroups.associateBy { it.id }
        val parsed = SearchQueryParser.parse(search.query)
        scopedHits.filter { hit ->
            val matchesQuery = SearchQueryParser.matches(hit.file, parsed)
            val fileTagIds = hit.file.tags.mapTo(HashSet(hit.file.tags.size)) { it.id }
            val matchesTags = if (search.selectedTagIds.isEmpty()) {
                true
            } else {
                when (search.filterMode) {
                    FilterMode.AND -> search.selectedTagIds.all { it in fileTagIds }
                    FilterMode.OR -> search.selectedTagIds.any { it in fileTagIds }
                }
            }
            val matchesColors = if (search.searchAllWorkspaces || search.selectedColorKeys.isEmpty()) {
                true
            } else {
                val fileColorKeys = hit.file.tags.mapNotNullTo(HashSet()) {
                    TagColorResolver.colorBucketKey(it, groupsById)
                }
                search.selectedColorKeys.any { it in fileColorKeys }
            }
            matchesQuery && matchesTags && matchesColors
        }.sortedBy { it.file.displayName.lowercase(Locale.ROOT) }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    init {
        viewModelScope.launch {
            val defaultId = repo.ensureDefaultWorkspace()
            if (prefsRepo.preferences.first().activeWorkspaceId == null) {
                prefsRepo.setActiveWorkspaceId(defaultId)
            }
        }
        // Keep selection strictly synchronized with the currently visible filtered list (#36)
        viewModelScope.launch {
            combine(workspaceFilesFlow, _filter) { files, filter ->
                buildSet {
                    for (file in files) {
                        if (matchesLibraryFilter(file, filter)) add(file.id)
                    }
                }
            }.collect { visibleIds ->
                val cur = _selectedFileIds.value
                if (cur.isNotEmpty()) {
                    val pruned = cur.filterTo(HashSet()) { it in visibleIds }
                    if (pruned.size != cur.size) {
                        _selectedFileIds.value = pruned
                    }
                }
            }
        }
    }

    private suspend inline fun <T> withBusy(block: () -> T): T {
        _busyCount.update { it + 1 }
        return try {
            block()
        } finally {
            _busyCount.update { (it - 1).coerceAtLeast(0) }
        }
    }

    private fun showMessage(msg: String) {
        _snackbarChannel.trySend(msg)
    }

    // --- Workspace actions ---

    fun selectWorkspace(workspaceId: Long) {
        viewModelScope.launch {
            prefsRepo.setActiveWorkspaceId(workspaceId)
            _filter.value = LibraryFilterState()
            _selectedFileIds.value = emptySet()
            _searchState.value = SearchState()
        }
    }

    fun createWorkspace(name: String) {
        viewModelScope.launch {
            repo.createWorkspace(name)
                .onSuccess { newId ->
                    prefsRepo.setActiveWorkspaceId(newId)
                    _filter.value = LibraryFilterState()
                    _selectedFileIds.value = emptySet()
                    showMessage(str(R.string.msg_workspace_created, name.trim()))
                }
                .onFailure { showMessage(errorMessage(it)) }
        }
    }

    fun renameWorkspace(id: Long, newName: String) {
        viewModelScope.launch {
            repo.renameWorkspace(id, newName)
                .onSuccess { showMessage(str(R.string.msg_workspace_renamed, newName.trim())) }
                .onFailure { showMessage(errorMessage(it)) }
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
                    showMessage(str(R.string.msg_workspace_deleted))
                }
                .onFailure { showMessage(errorMessage(it)) }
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
            selectedTagIds = emptySet(),
            selectedColorKeys = emptySet()
        )
    }

    fun toggleSearchColorKey(colorKey: String) {
        val cur = _searchState.value
        if (cur.searchAllWorkspaces) return
        val next = if (colorKey in cur.selectedColorKeys) {
            cur.selectedColorKeys - colorKey
        } else {
            cur.selectedColorKeys + colorKey
        }
        _searchState.value = cur.copy(selectedColorKeys = next)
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

    fun resetSearchState() {
        _searchState.value = SearchState()
    }

    fun dismissKeepAndroidOpenForSession() {
        _kaoDismissedForSession.value = true
    }

    fun dismissKeepAndroidOpen() {
        _kaoDismissedForSession.value = true
        viewModelScope.launch { prefsRepo.dismissKeepAndroidOpen() }
    }

    fun setTagSortOrder(order: TagSortOrder) {
        viewModelScope.launch { prefsRepo.setTagSortOrder(order) }
    }

    fun setTagGroupByColor(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setTagGroupByColor(enabled) }
    }

    fun setWallpaperTagColors(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setWallpaperTagColors(enabled) }
    }

    fun setShowColorGroupNames(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setShowColorGroupNames(enabled) }
    }

    fun setTagBarExpanded(expanded: Boolean) {
        viewModelScope.launch { prefsRepo.setTagBarExpanded(expanded) }
    }

    // --- Color Groups ---

    fun createColorGroup(name: String, colorArgb: Int, onCreated: (Long) -> Unit = {}) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.createColorGroup(wsId, name, colorArgb)
                .onSuccess { onCreated(it) }
                .onFailure { showMessage(errorMessage(it)) }
        }
    }

    fun updateColorGroup(id: Long, name: String, colorArgb: Int) {
        viewModelScope.launch {
            repo.updateColorGroup(id, name, colorArgb)
                .onFailure { showMessage(errorMessage(it)) }
        }
    }

    fun deleteColorGroup(id: Long) {
        viewModelScope.launch {
            repo.deleteColorGroup(id)
        }
    }

    // --- Files & Tags ---

    fun importFiles(files: List<File>) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            withBusy {
                val count = repo.importFiles(wsId, files)
                showMessage(str(R.string.msg_files_imported, count))
            }
        }
    }

    fun removeFilesFromActiveWorkspace(fileIds: Collection<Long>) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.removeFilesFromWorkspace(wsId, fileIds)
            _selectedFileIds.value = _selectedFileIds.value - fileIds.toSet()
            showMessage(str(R.string.msg_files_removed, fileIds.size))
        }
    }

    fun addFilesToWorkspace(targetWorkspaceId: Long, fileIds: Collection<Long>) {
        viewModelScope.launch {
            repo.addFilesToWorkspace(targetWorkspaceId, fileIds)
            _selectedFileIds.value = emptySet()
            showMessage(str(R.string.msg_files_added_to_workspace, fileIds.size))
        }
    }

    fun createTagInActiveWorkspace(
        name: String,
        colorArgb: Int? = null,
        colorGroupId: Long? = null,
        onCreated: (Long) -> Unit = {}
    ) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.createOrAttachTagToWorkspace(wsId, name, colorArgb, colorGroupId)
                .onSuccess { tagId -> onCreated(tagId) }
                .onFailure { showMessage(errorMessage(it)) }
        }
    }

    fun updateTag(tagId: Long, newName: String, colorArgb: Int, colorGroupId: Long? = null) {
        viewModelScope.launch {
            repo.updateTag(tagId, newName, colorArgb, colorGroupId)
                .onSuccess { showMessage(str(R.string.msg_tag_updated)) }
                .onFailure { showMessage(errorMessage(it)) }
        }
    }

    fun removeTagFromActiveWorkspace(tagId: Long) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.removeTagFromWorkspace(wsId, tagId)
            _filter.value = _filter.value.copy(selectedTagIds = _filter.value.selectedTagIds - tagId)
            showMessage(str(R.string.msg_tag_removed))
        }
    }

    fun setFileTags(
        fileId: Long,
        orderedTagIds: List<Long>,
        timestampsOverride: Map<Long, Long?>? = null
    ) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.setFileTagsInWorkspace(wsId, fileId, orderedTagIds, timestampsOverride)
        }
    }

    fun batchApplyTagChanges(
        fileIds: Collection<Long>,
        tagsToAdd: Collection<Long>,
        tagsToRemove: Collection<Long>
    ) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        if (fileIds.isEmpty() || (tagsToAdd.isEmpty() && tagsToRemove.isEmpty())) return
        viewModelScope.launch {
            repo.batchApplyTagChanges(wsId, fileIds, tagsToAdd, tagsToRemove)
            if (tagsToAdd.isNotEmpty()) {
                showMessage(str(R.string.msg_batch_tag_added, fileIds.size))
            } else {
                showMessage(str(R.string.msg_batch_tag_removed, fileIds.size))
            }
        }
    }

    // --- Broken-link recovery ---

    fun relinkFile(fileId: Long, newFile: File) {
        viewModelScope.launch {
            repo.relinkFile(fileId, newFile)
                .onSuccess { showMessage(str(R.string.msg_relinked, newFile.name)) }
                .onFailure { showMessage(errorMessage(it)) }
        }
    }

    fun recoverMissingFiles(rootDir: File) {
        viewModelScope.launch {
            withBusy {
                val count = repo.recoverMissingFilesInDirectory(rootDir)
                if (count > 0) {
                    showMessage(str(R.string.msg_recovered_count, count))
                } else {
                    showMessage(str(R.string.msg_recovered_none))
                }
            }
        }
    }

    // --- Automation: Watched folders & Auto-tagging ---

    fun addWatchedFolder(dir: File, recursive: Boolean = true) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            withBusy {
                repo.addWatchedFolder(wsId, dir, recursive)
                    .onSuccess {
                        val imported = repo.syncWatchedFoldersForWorkspace(wsId)
                        if (imported > 0) {
                            showMessage(str(R.string.msg_watched_folder_added_imported, imported))
                        } else {
                            showMessage(str(R.string.msg_watched_folder_added))
                        }
                    }
                    .onFailure { showMessage(errorMessage(it)) }
            }
        }
    }

    fun setWatchedFolderEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            repo.setWatchedFolderEnabled(id, enabled)
        }
    }

    fun setWatchedFolderRecursive(id: Long, recursive: Boolean) {
        viewModelScope.launch {
            repo.setWatchedFolderRecursive(id, recursive)
        }
    }

    fun deleteWatchedFolder(id: Long) {
        viewModelScope.launch {
            repo.deleteWatchedFolder(id)
            showMessage(str(R.string.msg_watched_folder_removed))
        }
    }

    fun syncWatchedFolders(silent: Boolean = false) {
        viewModelScope.launch {
            val runSync: suspend () -> Unit = {
                val count = if (silent) {
                    repo.syncAllEnabledWatchedFolders()
                } else {
                    val wsId = libraryState.value.activeWorkspace?.id
                    if (wsId != null) repo.syncWatchedFoldersForWorkspace(wsId) else 0
                }
                if (count > 0) {
                    showMessage(str(R.string.msg_sync_imported_count, count))
                } else if (!silent) {
                    showMessage(str(R.string.msg_sync_up_to_date))
                }
            }
            if (silent) runSync() else withBusy { runSync() }
        }
    }

    fun saveAutoTagRule(rule: AutoTagRuleEntity) {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            val scoped = if (rule.workspaceId == 0L) rule.copy(workspaceId = wsId) else rule
            repo.saveAutoTagRule(scoped)
                .onSuccess { showMessage(str(R.string.msg_rule_saved)) }
                .onFailure { showMessage(errorMessage(it)) }
        }
    }

    fun setAutoTagRuleEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            repo.setAutoTagRuleEnabled(id, enabled)
        }
    }

    fun deleteAutoTagRule(id: Long) {
        viewModelScope.launch {
            repo.deleteAutoTagRule(id)
            showMessage(str(R.string.msg_rule_deleted))
        }
    }

    fun applyAutoTagRulesToActiveWorkspace() {
        val wsId = libraryState.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            withBusy {
                val count = repo.applyAutoTagRulesToWorkspace(wsId)
                if (count > 0) {
                    showMessage(str(R.string.msg_rules_applied_count, count))
                } else {
                    showMessage(str(R.string.msg_rules_applied_none))
                }
            }
        }
    }

    // --- SQLite Backup & Restore ---

    fun exportDatabaseBackup(uri: Uri) {
        viewModelScope.launch {
            withBusy {
                backupManager.exportBackup(uri)
                    .onSuccess { showMessage(str(R.string.msg_backup_exported)) }
                    .onFailure { showMessage(errorMessage(it)) }
            }
        }
    }

    fun restoreDatabaseBackup(uri: Uri) {
        viewModelScope.launch {
            withBusy {
                backupManager.restoreBackup(uri)
                    .onSuccess {
                        val wsId = repo.ensureDefaultWorkspace()
                        prefsRepo.setActiveWorkspaceId(wsId)
                        _filter.value = LibraryFilterState()
                        _selectedFileIds.value = emptySet()
                        showMessage(str(R.string.msg_backup_restored))
                    }
                    .onFailure { showMessage(errorMessage(it)) }
            }
        }
    }

    private fun matchesLibraryFilter(file: FileItem, filter: LibraryFilterState): Boolean = when {
        filter.untaggedOnly -> file.tags.isEmpty()
        filter.selectedTagIds.isEmpty() -> true
        filter.filterMode == FilterMode.AND -> {
            val fileTagIds = file.tags.mapTo(HashSet(file.tags.size)) { it.id }
            filter.selectedTagIds.all { it in fileTagIds }
        }
        else -> {
            val fileTagIds = file.tags.mapTo(HashSet(file.tags.size)) { it.id }
            filter.selectedTagIds.any { it in fileTagIds }
        }
    }

    private fun applyFilterAndSort(
        files: List<FileItem>,
        filter: LibraryFilterState,
        sortOrder: SortOrder
    ): List<FileItem> {
        val filtered = files.filter { matchesLibraryFilter(it, filter) }
        return when (sortOrder) {
            SortOrder.NAME_ASC -> filtered.sortedBy { it.displayName.lowercase(Locale.ROOT) }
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
        val files: List<FileItem>,
        val colorGroups: List<ColorGroupItem> = emptyList()
    )

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(container) as T
        }
    }
}
