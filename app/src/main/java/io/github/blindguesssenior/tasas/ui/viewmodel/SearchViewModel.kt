package io.github.blindguesssenior.tasas.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.blindguesssenior.tasas.AppContainer
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.GlobalSearchHit
import io.github.blindguesssenior.tasas.data.repository.SearchQueryParser
import io.github.blindguesssenior.tasas.data.repository.TagColorPalette
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.TagSortOrder
import io.github.blindguesssenior.tasas.data.repository.TagSorting
import io.github.blindguesssenior.tasas.data.repository.WorkspaceItem
import io.github.blindguesssenior.tasas.util.localizedMessage
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.util.Locale

data class SearchState(
    val query: String = "",
    val selectedTagNames: Set<String> = emptySet(),
    val selectedColorKeys: Set<String> = emptySet(),
    val filterMode: FilterMode = FilterMode.AND,
    val searchAllWorkspaces: Boolean = false
)

data class SearchUiState(
    val workspaceTags: List<TagItem> = emptyList(),
    val allGlobalTags: List<TagItem> = emptyList(),
    val workspaceColorGroups: List<ColorGroupItem> = emptyList(),
    val allTagsByWorkspace: Map<Long, List<TagItem>> = emptyMap(),
    val colorGroupsByWorkspace: Map<Long, List<ColorGroupItem>> = emptyMap(),
    val workspaces: List<WorkspaceItem> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val container: AppContainer,
    initialSelectedTagNames: Set<String> = emptySet(),
    initialFilterMode: FilterMode = FilterMode.AND
) : ViewModel() {
    private val repo = container.repository
    private val workspaceMutex = container.workspaceMutex
    private val whileSubscribed = SharingStarted.WhileSubscribed(5_000)

    private val activeWorkspaceIdFlow = container.observeActiveWorkspace()
        .map { it?.id }
        .distinctUntilChanged()
        .shareIn(viewModelScope, whileSubscribed, replay = 1)

    private val allColorGroupsFlow = repo.observeAllColorGroups()
        .shareIn(viewModelScope, whileSubscribed, replay = 1)

    private val _searchState = MutableStateFlow(
        SearchState(
            selectedTagNames = initialSelectedTagNames.mapTo(HashSet()) { it.lowercase(Locale.ROOT) },
            filterMode = initialFilterMode
        )
    )
    val searchState = _searchState.asStateFlow()

    var hasModifiedTagFilter: Boolean = false
        private set

    private val _snackbarChannel = Channel<String>(Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarChannel.receiveAsFlow()

    // Frozen on first non-empty tag load so selecting tags never jumps their order during a search session.
    @Volatile
    private var frozenSelectionCounts: Map<Long, Int>? = null

    val uiState: StateFlow<SearchUiState> = combine(
        repo.observeAllTags(),
        activeWorkspaceIdFlow,
        allColorGroupsFlow,
        repo.observeWorkspaces(),
        container.preferencesRepository.preferences.map { it.tagSortOrder }.distinctUntilChanged()
    ) { tags, workspaceId, allGroups, workspaces, sortOrder ->
        val snapshot = frozenSelectionCounts ?: tags.takeIf { it.isNotEmpty() }
            ?.associate { it.id to it.selectionCount }
            ?.also { frozenSelectionCounts = it }

        val tagsForSort = if (snapshot != null && sortOrder == TagSortOrder.SELECTION_FREQ_DESC) {
            tags.map { tag ->
                snapshot[tag.id]?.let { count -> tag.copy(selectionCount = count) } ?: tag
            }
        } else {
            tags
        }

        val groupsByWorkspace = allGroups.groupBy { it.workspaceId }
        val activeGroups = workspaceId?.let { groupsByWorkspace[it] }.orEmpty()
        val sortedByWorkspace = tagsForSort
            .groupBy { it.workspaceId }
            .mapValues { (wsId, wsTags) ->
                val wsGroups = groupsByWorkspace[wsId].orEmpty().associateBy { it.id }
                TagSorting.sortTags(wsTags, sortOrder, wsGroups)
            }
        val workspaceTags = workspaceId?.let { sortedByWorkspace[it] }.orEmpty()

        val globalTagsRaw = tagsForSort.groupBy { it.name.lowercase(Locale.ROOT) }.values.map { matching ->
            val preferred = matching.firstOrNull { it.workspaceId == workspaceId } ?: matching.first()
            preferred.copy(
                fileCount = matching.sumOf { it.fileCount },
                selectionCount = matching.sumOf { it.selectionCount },
                colorArgb = TagColorPalette.NO_COLOR,
                colorGroupId = null
            )
        }
        val allGlobalTags = TagSorting.sortTags(globalTagsRaw, sortOrder, emptyMap())

        SearchUiState(
            workspaceTags = workspaceTags,
            allGlobalTags = allGlobalTags,
            workspaceColorGroups = activeGroups,
            allTagsByWorkspace = sortedByWorkspace,
            colorGroupsByWorkspace = groupsByWorkspace,
            workspaces = workspaces
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, whileSubscribed, SearchUiState())

    val searchHits: StateFlow<List<GlobalSearchHit>> = combine(
        repo.observeAllWorkspaceFiles(),
        activeWorkspaceIdFlow,
        allColorGroupsFlow,
        searchState
    ) { hits, workspaceId, allGroups, search ->
        val parsed = SearchQueryParser.parse(search.query)
        val activeGroupsById = allGroups
            .filter { it.workspaceId == workspaceId }
            .associateBy { it.id }
        hits.filter { hit ->
            (search.searchAllWorkspaces || hit.workspaceId == workspaceId) &&
                SearchQueryParser.matches(hit.file, parsed) &&
                matchesSelectedTags(hit.file.tags, search) &&
                (search.searchAllWorkspaces || search.selectedColorKeys.isEmpty() ||
                    hit.file.tags.any { TagSorting.colorBucketKey(it, activeGroupsById) in search.selectedColorKeys })
        }.sortedBy { it.file.displayName.lowercase(Locale.ROOT) }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, whileSubscribed, emptyList())

    private fun matchesSelectedTags(tags: List<TagItem>, search: SearchState): Boolean {
        if (search.selectedTagNames.isEmpty()) return true
        val names = tags.mapTo(HashSet(tags.size)) { it.name.lowercase(Locale.ROOT) }
        return when (search.filterMode) {
            FilterMode.AND -> names.containsAll(search.selectedTagNames)
            FilterMode.OR -> search.selectedTagNames.any { it in names }
        }
    }

    fun updateQuery(query: String) {
        _searchState.update { it.copy(query = query) }
    }

    fun toggleTagName(tagName: String) {
        val name = tagName.lowercase(Locale.ROOT)
        var isSelecting = false
        var isAllWorkspaces = false
        _searchState.update {
            val names = it.selectedTagNames
            isSelecting = name !in names
            isAllWorkspaces = it.searchAllWorkspaces
            it.copy(selectedTagNames = if (isSelecting) names + name else names - name)
        }
        hasModifiedTagFilter = true
        if (isSelecting) {
            recordTagSelection(name, isAllWorkspaces)
        }
    }

    fun clearSelectedTags() {
        if (_searchState.value.selectedTagNames.isEmpty()) return
        _searchState.update { it.copy(selectedTagNames = emptySet()) }
        hasModifiedTagFilter = true
    }

    fun toggleFilterMode() {
        _searchState.update {
            it.copy(filterMode = if (it.filterMode == FilterMode.AND) FilterMode.OR else FilterMode.AND)
        }
        hasModifiedTagFilter = true
    }

    fun toggleAllWorkspaces() {
        _searchState.update {
            it.copy(searchAllWorkspaces = !it.searchAllWorkspaces, selectedColorKeys = emptySet())
        }
    }

    fun toggleColorKey(colorKey: String) {
        _searchState.update {
            if (it.searchAllWorkspaces) return@update it
            val keys = it.selectedColorKeys
            it.copy(selectedColorKeys = if (colorKey in keys) keys - colorKey else keys + colorKey)
        }
    }

    fun createOrAttachTag(
        workspaceId: Long,
        name: String,
        colorArgb: Int?,
        colorGroupId: Long?,
        onComplete: (Long?) -> Unit = {}
    ) = launchGuarded {
        var tagId: Long? = null
        try {
            tagId = repo.createOrAttachTagToWorkspace(workspaceId, name, colorArgb, colorGroupId).getOrThrow()
        } finally {
            onComplete(tagId)
        }
    }

    fun setFileTags(
        workspaceId: Long,
        fileId: Long,
        orderedTagIds: List<Long>,
        timestampsOverride: Map<Long, Long?>,
        pageIndicesOverride: Map<Long, Int?> = emptyMap(),
        childPathsOverride: Map<Long, String?> = emptyMap()
    ) = launchGuarded {
        repo.setFileTagsInWorkspace(
            workspaceId = workspaceId,
            fileId = fileId,
            orderedTagIds = orderedTagIds,
            timestampsOverride = timestampsOverride,
            pageIndicesOverride = pageIndicesOverride,
            childPathsOverride = childPathsOverride
        )
    }

    fun addFileToWorkspace(targetWorkspaceId: Long, fileId: Long) = launchGuarded {
        workspaceMutex.withLock {
            repo.addFilesToWorkspace(targetWorkspaceId, listOf(fileId))
            showMessage(R.string.msg_files_added_to_workspace, 1)
        }
    }

    fun removeFileFromWorkspace(workspaceId: Long, fileId: Long) = launchGuarded {
        workspaceMutex.withLock {
            repo.removeFilesFromWorkspace(workspaceId, listOf(fileId))
            showMessage(R.string.msg_files_removed, 1)
        }
    }

    private fun recordTagSelection(normalizedName: String, allWorkspaces: Boolean) = launchGuarded {
        val tagIds = if (allWorkspaces) {
            repo.observeAllTags().first()
                .filter { it.name.lowercase(Locale.ROOT) == normalizedName }
                .map { it.id }
        } else {
            val activeWsId = container.observeActiveWorkspace().first()?.id ?: return@launchGuarded
            repo.observeWorkspaceTags(activeWsId).first()
                .filter { it.name.lowercase(Locale.ROOT) == normalizedName }
                .map { it.id }
        }
        repo.incrementTagSelectionCounts(tagIds)
    }

    private fun launchGuarded(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _snackbarChannel.trySend(e.localizedMessage(container.appContext))
            }
        }
    }

    private fun showMessage(resId: Int, vararg args: Any) {
        _snackbarChannel.trySend(container.appContext.getString(resId, *args))
    }

    class Factory(
        private val container: AppContainer,
        private val initialSelectedTagNames: Set<String> = emptySet(),
        private val initialFilterMode: FilterMode = FilterMode.AND
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SearchViewModel(container, initialSelectedTagNames, initialFilterMode) as T
    }
}
