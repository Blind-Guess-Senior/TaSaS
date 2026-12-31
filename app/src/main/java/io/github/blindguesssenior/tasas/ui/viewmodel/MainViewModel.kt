package io.github.blindguesssenior.tasas.ui.viewmodel

import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import io.github.blindguesssenior.tasas.AppContainer
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FileItem
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.SortOrder
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.TagSortOrder
import io.github.blindguesssenior.tasas.data.repository.TagSorting
import io.github.blindguesssenior.tasas.data.repository.ThemeMode
import io.github.blindguesssenior.tasas.data.repository.ThumbnailCachePolicy
import io.github.blindguesssenior.tasas.data.repository.UserPreferences
import io.github.blindguesssenior.tasas.data.repository.WorkspaceItem
import io.github.blindguesssenior.tasas.ui.components.PdfThumbnailCache
import io.github.blindguesssenior.tasas.ui.screens.LibraryAction
import io.github.blindguesssenior.tasas.util.ThumbnailDiskCache
import io.github.blindguesssenior.tasas.util.VideoFrameLoader
import io.github.blindguesssenior.tasas.util.localizedMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale

data class LibraryFilterState(
    val selectedTagIds: Set<Long> = emptySet(),
    val filterMode: FilterMode = FilterMode.AND,
    val untaggedOnly: Boolean = false
)

data class LibraryUiState(
    val workspaces: List<WorkspaceItem> = emptyList(),
    val activeWorkspace: WorkspaceItem? = null,
    val workspaceTags: List<TagItem> = emptyList(),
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
class MainViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.repository
    private val prefsRepo = container.preferencesRepository
    private val backupManager = container.backupManager
    private val syncMutex = container.watchedFolderSyncMutex
    private val workspaceMutex = container.workspaceMutex
    private val workspaceInitialized = CompletableDeferred<Unit>()

    private val _filter = MutableStateFlow(LibraryFilterState())
    private val _frozenSelectionCounts = MutableStateFlow<Map<Long, Int>?>(null)
    private val _selectedFileIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _busyCount = MutableStateFlow(0)
    private var filterRevision = 0L

    private val _snackbarChannel = Channel<String>(Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarChannel.receiveAsFlow()

    private val _kaoDismissedForSession = MutableStateFlow(false)
    val kaoDismissedForSession = _kaoDismissedForSession.asStateFlow()

    private val whileSubscribed = SharingStarted.WhileSubscribed(5_000)
    val preferences = prefsRepo.preferences.stateIn(viewModelScope, whileSubscribed, UserPreferences())

    private val workspacesFlow = repo.observeWorkspaces()
        .shareIn(viewModelScope, whileSubscribed, replay = 1)

    val workspaces = workspacesFlow.stateIn(viewModelScope, whileSubscribed, emptyList())

    private val activeWorkspaceFlow = container.observeActiveWorkspace(workspacesFlow)
        .onStart { workspaceInitialized.await() }
        .distinctUntilChanged()
        .shareIn(viewModelScope, whileSubscribed, replay = 1)

    private val activeWorkspaceIdFlow = activeWorkspaceFlow.map { it?.id }.distinctUntilChanged()

    private val workspaceDataFlow = activeWorkspaceIdFlow.flatMapLatest { id ->
        if (id == null) {
            flowOf(WorkspaceData())
        } else {
            val workspaceTagsFlow = repo.observeWorkspaceTags(id)
            val workspaceFilesFlow = repo.observeWorkspaceFiles(id)
            val workspaceColorGroupsFlow = repo.observeColorGroups(id)
            combine(workspaceTagsFlow, workspaceFilesFlow, workspaceColorGroupsFlow) { tags, files, groups ->
                WorkspaceData(id, tags, files, groups)
            }
        }
    }

    private val baseDataFlow = combine(workspacesFlow, activeWorkspaceFlow, workspaceDataFlow) { workspaces, active, data ->
        val currentData = if (data.workspaceId == active?.id) data else WorkspaceData()
        BaseData(workspaces, active, currentData)
    }

    val watchedFolderCount: StateFlow<Int> = activeWorkspaceIdFlow
        .flatMapLatest { id -> if (id == null) flowOf(0) else repo.observeWatchedFolderCount(id) }
        .stateIn(viewModelScope, whileSubscribed, 0)

    val autoTagRuleCount: StateFlow<Int> = activeWorkspaceIdFlow
        .flatMapLatest { id -> if (id == null) flowOf(0) else repo.observeAutoTagRuleCount(id) }
        .stateIn(viewModelScope, whileSubscribed, 0)

    private val filterAndFreezeFlow = combine(_filter, _frozenSelectionCounts) { filter, frozen ->
        filter to frozen
    }

    val libraryState: StateFlow<LibraryUiState> = combine(
        baseDataFlow, filterAndFreezeFlow, _selectedFileIds, preferences, _busyCount
    ) { base, (filter, frozenCounts), selectedIds, prefs, busyCount ->
        val data = base.workspaceData
        val filtered = applyFilterAndSort(data.files, filter, prefs.sortOrder)
        val visibleIds = filtered.mapTo(HashSet(filtered.size)) { it.id }
        val activeSelection = selectedIds.filterTo(HashSet()) { it in visibleIds }
        val tagsForSort = if (frozenCounts != null && prefs.tagSortOrder == TagSortOrder.SELECTION_FREQ_DESC) {
            data.tags.map { tag ->
                frozenCounts[tag.id]?.let { count -> tag.copy(selectionCount = count) } ?: tag
            }
        } else {
            data.tags
        }
        LibraryUiState(
            workspaces = base.workspaces,
            activeWorkspace = base.activeWorkspace,
            workspaceTags = TagSorting.sortTags(tagsForSort, prefs.tagSortOrder, data.colorGroups.associateBy { it.id }),
            colorGroups = data.colorGroups,
            files = filtered,
            totalWorkspaceFileCount = data.files.size,
            missingFileCount = data.files.count { it.isMissing },
            filter = filter,
            selectedFileIds = activeSelection,
            preferences = prefs,
            isBusy = busyCount > 0
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, whileSubscribed, LibraryUiState())

    init {
        launchGuarded {
            try {
                workspaceMutex.withLock { applyStartupPreferences() }
            } finally {
                workspaceInitialized.complete(Unit)
            }
        }
    }

    private suspend fun applyStartupPreferences() {
        if (container.startupWorkspaceApplied.get()) return
        val defaultId = repo.ensureDefaultWorkspace()
        val workspaces = repo.observeWorkspaces().first()
        val prefs = prefsRepo.preferences.first()
        if (!container.startupWorkspaceApplied.compareAndSet(false, true)) return

        val startupId = prefs.startupWorkspaceId
        if (startupId != null && workspaces.any { it.id == startupId }) {
            prefsRepo.setActiveWorkspaceId(startupId)
        } else {
            if (startupId != null) prefsRepo.setStartupWorkspaceId(null)
            if (workspaces.none { it.id == prefs.activeWorkspaceId }) {
                prefsRepo.setActiveWorkspaceId(defaultId)
            }
        }
        ThumbnailDiskCache.policy = prefs.thumbnailCachePolicy
        scheduleThumbnailPrune()
    }

    fun onLibraryAction(action: LibraryAction) {
        when (action) {
            is LibraryAction.SelectWorkspace -> selectWorkspace(action.workspaceId)
            is LibraryAction.CreateWorkspace -> createWorkspace(action.name)
            is LibraryAction.RenameWorkspace -> renameWorkspace(action.workspaceId, action.name)
            is LibraryAction.DeleteWorkspace -> deleteWorkspace(action.workspaceId)
            is LibraryAction.ToggleFilterTag -> toggleFilterTag(action.tagId)
            LibraryAction.ToggleFilterMode -> changeFilter {
                copy(filterMode = if (filterMode == FilterMode.AND) FilterMode.OR else FilterMode.AND)
            }
            LibraryAction.ToggleUntaggedOnly -> {
                _frozenSelectionCounts.value = null
                changeFilter {
                    copy(
                        untaggedOnly = !untaggedOnly,
                        selectedTagIds = if (untaggedOnly) selectedTagIds else emptySet()
                    )
                }
            }
            LibraryAction.ClearFilters -> {
                _frozenSelectionCounts.value = null
                changeFilter { LibraryFilterState() }
            }
            is LibraryAction.ApplySearchTagSelection -> applySearchTagSelection(action.tagNames, action.filterMode)
            is LibraryAction.ToggleFileSelection -> toggleFileSelection(action.fileId)
            LibraryAction.SelectAllVisible -> selectAllVisibleFiles()
            LibraryAction.ClearSelection -> _selectedFileIds.value = emptySet()
            is LibraryAction.SetViewMode -> launchGuarded { prefsRepo.setViewMode(action.mode) }
            is LibraryAction.SetSortOrder -> launchGuarded { prefsRepo.setSortOrder(action.order) }
            is LibraryAction.SetTagSortOrder -> {
                _frozenSelectionCounts.value = null
                launchGuarded { prefsRepo.setTagSortOrder(action.order) }
            }
            is LibraryAction.SetTagGroupByColor -> launchGuarded { prefsRepo.setTagGroupByColor(action.enabled) }
            is LibraryAction.SetCollapsedTagGroupIds -> launchGuarded {
                prefsRepo.setCollapsedTagGroupIds(action.groupIds)
            }
            is LibraryAction.SetTagBarExpanded -> launchGuarded { prefsRepo.setTagBarExpanded(action.expanded) }
            is LibraryAction.CreateOrAttachTag -> createTag(action)
            is LibraryAction.UpdateTag -> updateTag(action)
            is LibraryAction.RemoveTag -> removeTag(action.tagId)
            is LibraryAction.CreateColorGroup -> createColorGroup(action)
            is LibraryAction.UpdateColorGroup -> launchGuarded {
                repo.updateColorGroup(action.groupId, action.name, action.colorArgb).getOrThrow()
            }
            is LibraryAction.DeleteColorGroup -> launchGuarded {
                repo.deleteColorGroup(action.groupId)
                val collapsed = prefsRepo.preferences.first().collapsedTagGroupIds
                if (action.groupId in collapsed) {
                    prefsRepo.setCollapsedTagGroupIds(collapsed - action.groupId)
                }
            }
            is LibraryAction.SetFileTags -> setFileTags(action)
            is LibraryAction.BatchApplyTagChanges -> batchApplyTagChanges(action)
            is LibraryAction.AddFilesToWorkspace -> addFilesToWorkspace(action.workspaceId, action.fileIds)
            is LibraryAction.RemoveFiles -> removeFilesFromActiveWorkspace(action.fileIds)
            is LibraryAction.RelinkFile -> relinkFile(action.fileId, action.newFile)
            LibraryAction.DismissKeepAndroidOpenForSession -> _kaoDismissedForSession.value = true
            LibraryAction.DismissKeepAndroidOpen -> {
                _kaoDismissedForSession.value = true
                launchGuarded { prefsRepo.dismissKeepAndroidOpen() }
            }
        }
    }

    private fun selectWorkspace(workspaceId: Long) = launchGuarded {
        workspaceMutex.withLock { switchWorkspace(workspaceId) }
    }

    private fun createWorkspace(name: String) = launchGuarded {
        workspaceMutex.withLock {
            val newId = repo.createWorkspace(name).getOrThrow()
            switchWorkspace(newId)
            showMessage(R.string.msg_workspace_created, name.trim())
        }
    }

    private fun renameWorkspace(workspaceId: Long, name: String) = launchGuarded {
        repo.renameWorkspace(workspaceId, name).getOrThrow()
        showMessage(R.string.msg_workspace_renamed, name.trim())
    }

    private fun deleteWorkspace(workspaceId: Long) = launchGuarded {
        workspaceMutex.withLock {
            val currentActiveWorkspaceId = container.observeActiveWorkspace().first()?.id
            repo.deleteWorkspace(workspaceId).getOrThrow()
            if (workspaceId == prefsRepo.preferences.first().startupWorkspaceId) {
                prefsRepo.setStartupWorkspaceId(null)
            }
            if (workspaceId == currentActiveWorkspaceId) {
                val fallback = repo.observeWorkspaces().first().firstOrNull()
                if (fallback != null) switchWorkspace(fallback.id)
            }
            showMessage(R.string.msg_workspace_deleted)
        }
    }

    private suspend fun switchWorkspace(workspaceId: Long) {
        prefsRepo.setActiveWorkspaceId(workspaceId)
        filterRevision++
        _frozenSelectionCounts.value = null
        _filter.value = LibraryFilterState()
        _selectedFileIds.value = emptySet()
    }

    private suspend fun withActiveWorkspace(block: suspend (Long) -> Unit) {
        workspaceMutex.withLock {
            // A fresh read also works when the Library route hasn't started collecting after recreation.
            val workspaceId = container.observeActiveWorkspace().first()?.id ?: return@withLock
            block(workspaceId)
        }
    }

    fun currentSelectedTagFilter(): Pair<Set<String>, FilterMode> {
        val state = libraryState.value
        val selectedNames = state.workspaceTags
            .filter { it.id in state.filter.selectedTagIds }
            .mapTo(HashSet()) { it.name.lowercase(Locale.ROOT) }
        return selectedNames to state.filter.filterMode
    }

    private fun toggleFilterTag(tagId: Long) {
        val isSelecting = tagId !in _filter.value.selectedTagIds
        if (isSelecting) {
            if (_frozenSelectionCounts.value == null) {
                _frozenSelectionCounts.value = libraryState.value.workspaceTags.associate { it.id to it.selectionCount }
            }
            launchGuarded { repo.incrementTagSelectionCounts(listOf(tagId)) }
        }
        changeFilter {
            val nextTags = if (tagId in selectedTagIds) selectedTagIds - tagId else selectedTagIds + tagId
            copy(selectedTagIds = nextTags, untaggedOnly = false)
        }
        if (_filter.value.selectedTagIds.isEmpty()) {
            _frozenSelectionCounts.value = null
        }
    }

    private fun applySearchTagSelection(tagNames: Set<String>, filterMode: FilterMode) {
        val normalizedNames = tagNames.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        val state = libraryState.value
        val knownTags = state.workspaceTags
        if (normalizedNames.isEmpty()) {
            _frozenSelectionCounts.value = null
            changeFilter { LibraryFilterState(selectedTagIds = emptySet(), filterMode = filterMode, untaggedOnly = false) }
            return
        }
        val canResolveLocally = state.activeWorkspace != null &&
            normalizedNames.all { name -> knownTags.any { it.name.equals(name, ignoreCase = true) } }
        if (canResolveLocally) {
            val resolvedIds = knownTags
                .filter { it.name.lowercase(Locale.ROOT) in normalizedNames }
                .mapTo(HashSet()) { it.id }
            if (resolvedIds.isNotEmpty() && _frozenSelectionCounts.value == null) {
                _frozenSelectionCounts.value = knownTags.associate { it.id to it.selectionCount }
            }
            changeFilter {
                LibraryFilterState(selectedTagIds = resolvedIds, filterMode = filterMode, untaggedOnly = false)
            }
            return
        }
        val expectedRevision = ++filterRevision
        launchGuarded {
            withActiveWorkspace { id ->
                val freshTags = repo.observeWorkspaceTags(id).first()
                if (filterRevision != expectedRevision) return@withActiveWorkspace
                val resolvedIds = freshTags
                    .filter { it.name.lowercase(Locale.ROOT) in normalizedNames }
                    .mapTo(HashSet()) { it.id }
                _frozenSelectionCounts.value = if (resolvedIds.isNotEmpty()) {
                    freshTags.associate { it.id to it.selectionCount }
                } else {
                    null
                }
                _filter.value = LibraryFilterState(
                    selectedTagIds = resolvedIds,
                    filterMode = filterMode,
                    untaggedOnly = false
                )
                pruneSelectionAfterTagEdit(id)
            }
        }
    }

    private fun changeFilter(transform: LibraryFilterState.() -> LibraryFilterState) {
        filterRevision++
        _filter.update(transform)
        pruneSelectionToVisible(libraryState.value.files)
    }

    private fun pruneSelectionToVisible(files: List<FileItem>) {
        if (_selectedFileIds.value.isEmpty()) return
        val filter = _filter.value
        _selectedFileIds.update { selectedIds ->
            buildSet {
                for (file in files) {
                    if (file.id in selectedIds && matchesLibraryFilter(file, filter)) add(file.id)
                }
            }
        }
    }

    private suspend fun pruneSelectionAfterTagEdit(workspaceId: Long) {
        if (_selectedFileIds.value.isEmpty()) return
        pruneSelectionToVisible(repo.observeWorkspaceFiles(workspaceId).first())
    }

    private fun toggleFileSelection(fileId: Long) {
        val selected = _selectedFileIds.value
        if (fileId in selected) {
            _selectedFileIds.value = selected - fileId
        } else if (libraryState.value.files.any { it.id == fileId && matchesLibraryFilter(it, _filter.value) }) {
            _selectedFileIds.value = selected + fileId
        }
    }

    private fun selectAllVisibleFiles() {
        val filter = _filter.value
        _selectedFileIds.value = libraryState.value.files
            .filter { matchesLibraryFilter(it, filter) }
            .mapTo(HashSet()) { it.id }
    }

    fun setThemeMode(mode: ThemeMode) = launchGuarded { prefsRepo.setThemeMode(mode) }
    fun setDynamicColor(enabled: Boolean) = launchGuarded { prefsRepo.setDynamicColor(enabled) }
    fun setFileTapAction(action: FileTapAction) = launchGuarded { prefsRepo.setFileTapAction(action) }
    fun setAlwaysAskOpenWith(enabled: Boolean) = launchGuarded { prefsRepo.setAlwaysAskOpenWith(enabled) }
    fun setWallpaperTagColors(enabled: Boolean) = launchGuarded { prefsRepo.setWallpaperTagColors(enabled) }
    fun setShowColorGroupNames(enabled: Boolean) = launchGuarded { prefsRepo.setShowColorGroupNames(enabled) }

    fun setStartupWorkspaceId(workspaceId: Long?) = launchGuarded {
        workspaceMutex.withLock {
            if (workspaceId == null || repo.observeWorkspaces().first().any { it.id == workspaceId }) {
                prefsRepo.setStartupWorkspaceId(workspaceId)
            }
        }
    }

    fun setThumbnailCachePolicy(policy: ThumbnailCachePolicy) = launchGuarded {
        ThumbnailDiskCache.policy = policy
        prefsRepo.setThumbnailCachePolicy(policy)
        scheduleThumbnailPrune(force = true)
    }

    fun clearThumbnailCache(onDone: () -> Unit = {}) = launchGuarded {
        withContext(Dispatchers.IO) {
            VideoFrameLoader.clearCache()
            PdfThumbnailCache.clearCache()
            ThumbnailDiskCache.clearDisk()
            val imageLoader = SingletonImageLoader.get(container.appContext)
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        }
        showMessage(R.string.msg_thumbnail_cache_cleared)
        onDone()
    }

    private fun scheduleThumbnailPrune(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val last = container.lastThumbnailPruneElapsedMs
        if (!force && last != null && now - last < 15 * 60_000L) return
        container.lastThumbnailPruneElapsedMs = now
        launchGuarded { withContext(Dispatchers.IO) { ThumbnailDiskCache.prune() } }
    }

    private fun createColorGroup(action: LibraryAction.CreateColorGroup) = launchGuarded {
        withActiveWorkspace { id ->
            val groupId = repo.createColorGroup(id, action.name, action.colorArgb).getOrThrow()
            action.onCreated(groupId)
        }
    }

    fun importFiles(files: List<File>, importFoldersAsUnits: Boolean = false) = launchGuarded(busy = true) {
        withActiveWorkspace { id ->
            val count = repo.importFiles(id, files, importFoldersAsUnits)
            showMessage(R.string.msg_files_imported, count)
        }
    }

    private fun removeFilesFromActiveWorkspace(fileIds: Collection<Long>) = launchGuarded {
        withActiveWorkspace { id ->
            repo.removeFilesFromWorkspace(id, fileIds)
            _selectedFileIds.update { it - fileIds.toSet() }
            showMessage(R.string.msg_files_removed, fileIds.size)
        }
    }

    private fun addFilesToWorkspace(workspaceId: Long, fileIds: Collection<Long>) = launchGuarded {
        workspaceMutex.withLock {
            repo.addFilesToWorkspace(workspaceId, fileIds)
            _selectedFileIds.update { it - fileIds.toSet() }
            showMessage(R.string.msg_files_added_to_workspace, fileIds.size)
        }
    }

    private fun createTag(action: LibraryAction.CreateOrAttachTag) = launchGuarded {
        var tagId: Long? = null
        try {
            withActiveWorkspace { id ->
                tagId = repo.createOrAttachTagToWorkspace(id, action.name, action.colorArgb, action.colorGroupId)
                    .getOrThrow()
            }
        } finally {
            action.onComplete(tagId)
        }
    }

    private fun updateTag(action: LibraryAction.UpdateTag) = launchGuarded {
        repo.updateTag(action.tagId, action.name, action.colorArgb, action.colorGroupId).getOrThrow()
        showMessage(R.string.msg_tag_updated)
    }

    private fun removeTag(tagId: Long) = launchGuarded {
        withActiveWorkspace { id ->
            repo.removeTagFromWorkspace(id, tagId)
            _filter.update { it.copy(selectedTagIds = it.selectedTagIds - tagId) }
            pruneSelectionAfterTagEdit(id)
            showMessage(R.string.msg_tag_removed)
        }
    }

    private fun setFileTags(action: LibraryAction.SetFileTags) = launchGuarded {
        withActiveWorkspace { id ->
            repo.setFileTagsInWorkspace(
                id,
                action.fileId,
                action.orderedTagIds,
                action.timestampsOverride,
                action.pageIndicesOverride,
                action.childPathsOverride
            )
            pruneSelectionAfterTagEdit(id)
        }
    }

    private fun batchApplyTagChanges(action: LibraryAction.BatchApplyTagChanges) = launchGuarded {
        if (action.fileIds.isEmpty() || (action.tagsToAdd.isEmpty() && action.tagsToRemove.isEmpty())) return@launchGuarded
        withActiveWorkspace { id ->
            repo.batchApplyTagChanges(id, action.fileIds, action.tagsToAdd, action.tagsToRemove)
            pruneSelectionAfterTagEdit(id)
            val message = if (action.tagsToAdd.isEmpty()) R.string.msg_batch_tag_removed else R.string.msg_batch_tag_added
            showMessage(message, action.fileIds.size)
        }
    }

    private fun relinkFile(fileId: Long, newFile: File) = launchGuarded {
        repo.relinkFile(fileId, newFile).getOrThrow()
        showMessage(R.string.msg_relinked, newFile.name)
    }

    fun recoverMissingFiles(rootDir: File) = launchGuarded(busy = true) {
        val count = repo.recoverMissingFilesInDirectory(rootDir)
        if (count > 0) showMessage(R.string.msg_recovered_count, count)
        else showMessage(R.string.msg_recovered_none)
    }

    fun addWatchedFolder(dir: File) = launchGuarded(busy = true) {
        withActiveWorkspace { id ->
            repo.addWatchedFolder(id, dir).getOrThrow()
            showMessage(R.string.msg_watched_folder_added)
        }
    }

    fun onAppResume() = launchGuarded {
        if (container.startupWorkspaceApplied.get()) scheduleThumbnailPrune()
        if (!syncMutex.tryLock()) return@launchGuarded
        try {
            repo.refreshFileExistence()
            val count = repo.syncAllEnabledWatchedFolders()
            if (count > 0) showMessage(R.string.msg_sync_imported_count, count)
        } finally {
            syncMutex.unlock()
        }
    }

    fun exportDatabaseBackup(uri: Uri) = launchGuarded(busy = true) {
        backupManager.exportBackup(uri).getOrThrow()
        showMessage(R.string.msg_backup_exported)
    }

    fun restoreDatabaseBackup(uri: Uri) = launchGuarded(busy = true) {
        workspaceMutex.withLock {
            backupManager.restoreBackup(uri).getOrThrow()
            switchWorkspace(repo.ensureDefaultWorkspace())
            showMessage(R.string.msg_backup_restored)
        }
    }

    private fun launchGuarded(busy: Boolean = false, block: suspend () -> Unit) {
        viewModelScope.launch {
            if (busy) _busyCount.update { it + 1 }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _snackbarChannel.trySend(e.localizedMessage(container.appContext))
            } finally {
                if (busy) _busyCount.update { it - 1 }
            }
        }
    }

    private fun showMessage(resId: Int, vararg args: Any) {
        _snackbarChannel.trySend(container.appContext.getString(resId, *args))
    }

    private fun matchesLibraryFilter(file: FileItem, filter: LibraryFilterState): Boolean {
        if (filter.untaggedOnly) return file.tags.isEmpty()
        if (filter.selectedTagIds.isEmpty()) return true
        val fileTagIds = file.tags.mapTo(HashSet(file.tags.size)) { it.id }
        return when (filter.filterMode) {
            FilterMode.AND -> fileTagIds.containsAll(filter.selectedTagIds)
            FilterMode.OR -> filter.selectedTagIds.any { it in fileTagIds }
        }
    }

    private fun applyFilterAndSort(files: List<FileItem>, filter: LibraryFilterState, sortOrder: SortOrder): List<FileItem> {
        val filtered = files.filter { matchesLibraryFilter(it, filter) }
        return when (sortOrder) {
            SortOrder.NAME_ASC -> filtered.sortedBy { it.displayName.lowercase(Locale.ROOT) }
            SortOrder.ADDED_DESC -> filtered.sortedByDescending { it.addedAt }
            SortOrder.MODIFIED_DESC -> filtered.sortedByDescending { it.lastModified }
            SortOrder.SIZE_DESC -> filtered.sortedByDescending { it.sizeBytes }
        }
    }

    private data class WorkspaceData(
        val workspaceId: Long? = null,
        val tags: List<TagItem> = emptyList(),
        val files: List<FileItem> = emptyList(),
        val colorGroups: List<ColorGroupItem> = emptyList()
    )

    private data class BaseData(
        val workspaces: List<WorkspaceItem>,
        val activeWorkspace: WorkspaceItem?,
        val workspaceData: WorkspaceData
    )

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(container) as T
    }
}
