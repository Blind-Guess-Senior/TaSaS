package io.github.blindguesssenior.tasas.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.blindguesssenior.tasas.AppContainer
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.GlobalSearchHit
import io.github.blindguesssenior.tasas.data.repository.SearchQueryParser
import io.github.blindguesssenior.tasas.data.repository.TagColorPalette
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.TagSorting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    val workspaceColorGroups: List<ColorGroupItem> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModel(container: AppContainer) : ViewModel() {
    private val repo = container.repository
    private val whileSubscribed = SharingStarted.WhileSubscribed(5_000)
    private val activeWorkspaceIdFlow = container.observeActiveWorkspace()
        .map { it?.id }
        .distinctUntilChanged()
        .shareIn(viewModelScope, whileSubscribed, replay = 1)

    private val workspaceColorGroupsFlow = activeWorkspaceIdFlow
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repo.observeColorGroups(id) }
        .shareIn(viewModelScope, whileSubscribed, replay = 1)

    private val _searchState = MutableStateFlow(SearchState())
    val searchState = _searchState.asStateFlow()

    val uiState: StateFlow<SearchUiState> = combine(
        repo.observeAllTags(),
        activeWorkspaceIdFlow,
        workspaceColorGroupsFlow,
        container.preferencesRepository.preferences.map { it.tagSortOrder }.distinctUntilChanged()
    ) { tags, workspaceId, groups, sortOrder ->
        val workspaceTags = tags.filter { it.workspaceId == workspaceId }
        val allGlobalTags = tags.groupBy { it.name.lowercase(Locale.ROOT) }.values.map { matching ->
            val preferred = matching.firstOrNull { it.workspaceId == workspaceId } ?: matching.first()
            preferred.copy(
                fileCount = matching.sumOf { it.fileCount },
                colorArgb = TagColorPalette.NO_COLOR,
                colorGroupId = null
            )
        }
        SearchUiState(
            workspaceTags = TagSorting.sortTags(workspaceTags, sortOrder, groups.associateBy { it.id }),
            allGlobalTags = allGlobalTags,
            workspaceColorGroups = groups
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, whileSubscribed, SearchUiState())

    val searchHits: StateFlow<List<GlobalSearchHit>> = combine(
        repo.observeAllWorkspaceFiles(),
        activeWorkspaceIdFlow,
        workspaceColorGroupsFlow,
        searchState
    ) { hits, workspaceId, groups, search ->
        val parsed = SearchQueryParser.parse(search.query)
        val groupsById = groups.associateBy { it.id }
        hits.filter { hit ->
            (search.searchAllWorkspaces || hit.workspaceId == workspaceId) &&
                SearchQueryParser.matches(hit.file, parsed) &&
                matchesSelectedTags(hit.file.tags, search) &&
                (search.searchAllWorkspaces || search.selectedColorKeys.isEmpty() ||
                    hit.file.tags.any { TagSorting.colorBucketKey(it, groupsById) in search.selectedColorKeys })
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
        _searchState.update {
            val names = it.selectedTagNames
            it.copy(selectedTagNames = if (name in names) names - name else names + name)
        }
    }

    fun toggleFilterMode() {
        _searchState.update {
            it.copy(filterMode = if (it.filterMode == FilterMode.AND) FilterMode.OR else FilterMode.AND)
        }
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

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(container) as T
    }
}
