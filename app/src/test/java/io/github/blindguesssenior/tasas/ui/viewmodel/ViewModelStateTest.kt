package io.github.blindguesssenior.tasas.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import io.github.blindguesssenior.tasas.AppContainer
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.FilterMode
import io.github.blindguesssenior.tasas.data.repository.TagSortOrder
import io.github.blindguesssenior.tasas.data.repository.UserPreferences
import io.github.blindguesssenior.tasas.ui.screens.LibraryAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.time.Duration.Companion.seconds

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelStateTest {
    @get:Rule val tempFolder = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var container: AppContainer
    private val repo get() = container.repository

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(TaSaSDatabase.DB_NAME)
        container = AppContainer(context)
    }

    @After fun tearDown() {
        container.close()
        context.deleteDatabase(TaSaSDatabase.DB_NAME)
    }

    @Test fun mainViewModelPersistsPreferencesAppliesStartupWorkspaceAndHandlesDeletion() = viewModelTest { store ->
        val fallback = repo.ensureDefaultWorkspace()
        val inactive = repo.createWorkspace("Inactive").getOrThrow()
        val startup = repo.createWorkspace("Startup").getOrThrow()
        val groupId = repo.createColorGroup(startup, "Focus", 0xFF1565C0.toInt()).getOrThrow()
        val file = importFile(startup, "active.txt")
        val todo = createTag(startup, file, "TODO")
        val prefs = container.preferencesRepository
        assertEquals(UserPreferences(), prefs.fromPreferences(emptyPreferences()))
        assertEquals(FileTapAction.EDIT_TAGS, prefs.preferences.first().fileTapAction)
        prefs.setActiveWorkspaceId(fallback); prefs.setStartupWorkspaceId(startup)

        val vm = mainVm(store); val states = vm.libraryState; collectForTest(states)
        states.first { it.activeWorkspace?.id == startup && it.colorGroups.any { g -> g.id == groupId } && it.files.isNotEmpty() }
        vm.onLibraryAction(LibraryAction.SetCollapsedTagGroupIds(setOf(groupId, -1L)))
        assertEquals(setOf(groupId, -1L), prefs.preferences.first { it.collapsedTagGroupIds.isNotEmpty() }.collapsedTagGroupIds)
        vm.onLibraryAction(LibraryAction.DeleteColorGroup(groupId))
        assertEquals(setOf(-1L), prefs.preferences.first { groupId !in it.collapsedTagGroupIds }.collapsedTagGroupIds)

        vm.onLibraryAction(LibraryAction.ToggleFilterTag(todo))
        vm.onLibraryAction(LibraryAction.ToggleFileSelection(file))
        val before = states.first { it.filter.selectedTagIds == setOf(todo) && it.selectedFileIds == setOf(file) }
        vm.onLibraryAction(LibraryAction.DeleteWorkspace(inactive))
        assertEquals(context.getString(R.string.msg_workspace_deleted), vm.snackbarMessages.first())
        val after = states.first { s -> s.workspaces.none { it.id == inactive } }
        assertTrue(after.activeWorkspace?.id == startup && after.filter == before.filter && after.selectedFileIds == before.selectedFileIds)

        vm.onLibraryAction(LibraryAction.SelectWorkspace(fallback))
        states.first { it.activeWorkspace?.id == fallback }
        assertEquals(startup, prefs.preferences.first().startupWorkspaceId)
        store.clear(); container.close(); container = AppContainer(context)
        val coldVm = mainVm(store)
        coldVm.libraryState.first { it.activeWorkspace?.id == startup }
        coldVm.onLibraryAction(LibraryAction.DeleteWorkspace(startup))
        assertEquals(context.getString(R.string.msg_workspace_deleted), coldVm.snackbarMessages.first())
        val finalPrefs = container.preferencesRepository.preferences.first()
        assertTrue(finalPrefs.startupWorkspaceId == null && finalPrefs.activeWorkspaceId == fallback)
    }

    @Test fun mainViewModelPrunesSelectionOnFilterAndReloadsLiveStateAfterBackupRestore() = viewModelTest { store ->
        val ws = repo.ensureDefaultWorkspace()
        val tagged = importFile(ws, "tagged.txt")
        val untagged = importFile(ws, "untagged.txt")
        val todo = createTag(ws, tagged, "TODO")
        container.preferencesRepository.setActiveWorkspaceId(ws)
        val backup = Uri.fromFile(File(tempFolder.root, "snapshot.db"))
        container.backupManager.exportBackup(backup).getOrThrow()

        val vm = mainVm(store); val states = vm.libraryState; collectForTest(states)
        states.first { s -> s.files.size == 2 && s.files.any { it.id == tagged && it.tags.any { t -> t.id == todo } } }
        vm.onLibraryAction(LibraryAction.SelectAllVisible)
        states.first { it.selectedFileIds == setOf(tagged, untagged) }
        vm.onLibraryAction(LibraryAction.ToggleUntaggedOnly)
        val filtered = states.first { it.filter.untaggedOnly }
        assertTrue(filtered.files.map { it.id } == listOf(untagged) && filtered.selectedFileIds == setOf(untagged))

        val later = importFile(ws, "later.txt")
        val laterTag = createTag(ws, later, "Later")
        vm.onLibraryAction(LibraryAction.ClearFilters)
        states.first { !it.filter.untaggedOnly && it.files.any { f -> f.id == later && f.tags.any { t -> t.id == laterTag } } }
        vm.onLibraryAction(LibraryAction.ToggleFilterTag(laterTag))
        states.first { it.filter.selectedTagIds == setOf(laterTag) }

        vm.restoreDatabaseBackup(backup)
        assertEquals(context.getString(R.string.msg_backup_restored), vm.snackbarMessages.first())
        val restored = states.first { !it.isBusy && it.filter == LibraryFilterState() && it.files.size == 2 && it.workspaceTags.map { t -> t.id } == listOf(todo) }
        assertTrue(restored.selectedFileIds.isEmpty())
        importFile(ws, "after-restore.txt")
        states.first { s -> s.files.any { it.displayName == "after-restore.txt" } }
    }

    @Test fun searchViewModelScopesToActiveWorkspaceFiltersByColorAndDeduplicatesGlobalChips() = viewModelTest { store ->
        val wsA = repo.createWorkspace("Workspace A").getOrThrow()
        val wsB = repo.createWorkspace("Workspace B").getOrThrow()
        val fileA = importFile(wsA, "shared-report.txt")
        val fileB = importFile(wsB, "shared-report-b.txt")
        val untaggedB = importFile(wsB, "other.txt")
        val groupA = repo.createColorGroup(wsA, "Urgent", 0xFFD32F2F.toInt()).getOrThrow()
        val tagA = repo.createOrAttachTagToWorkspace(wsA, "TODO", colorGroupId = groupA).getOrThrow()
        repo.setFileTagsInWorkspace(wsA, fileA, listOf(tagA))
        assertNotEquals(tagA, createTag(wsB, fileB, "todo"))
        container.preferencesRepository.setActiveWorkspaceId(wsA)

        val vm = ViewModelProvider(store, SearchViewModel.Factory(container))[SearchViewModel::class.java]
        collectForTest(vm.uiState); collectForTest(vm.searchHits)
        assertFalse(vm.searchState.value.searchAllWorkspaces)
        vm.updateQuery("shared-report")
        assertEquals(listOf(wsA to fileA), vm.searchHits.first { it.isNotEmpty() }.map { it.workspaceId to it.file.id })
        assertEquals(listOf(wsA), vm.uiState.first { it.workspaceTags.isNotEmpty() }.workspaceTags.map { it.workspaceId }.distinct())

        // Normal query matches filenames only (not tag names); `#` query does not filter file hits.
        vm.updateQuery("TODO")
        assertTrue(vm.searchHits.first { it.isEmpty() }.isEmpty())
        vm.updateQuery("#todo")
        assertEquals(listOf(wsA to fileA), vm.searchHits.first { it.isNotEmpty() }.map { it.workspaceId to it.file.id })
        vm.updateQuery("")

        vm.toggleColorKey("group:$groupA")
        assertEquals(listOf(wsA to fileA), vm.searchHits.first { it.isNotEmpty() }.map { it.workspaceId to it.file.id })
        vm.toggleAllWorkspaces()
        assertTrue(vm.searchState.value.searchAllWorkspaces && vm.searchState.value.selectedColorKeys.isEmpty())
        vm.searchHits.first { hits -> hits.map { it.file.id }.toSet() == setOf(fileA, fileB, untaggedB) }
        val chip = vm.uiState.first { it.allGlobalTags.isNotEmpty() }.allGlobalTags.single()
        assertTrue(chip.name == "TODO" && chip.fileCount == 2)
        vm.toggleTagName(chip.name)
        assertEquals(setOf(wsA to fileA, wsB to fileB), vm.searchHits.first { it.size == 2 }.map { it.workspaceId to it.file.id }.toSet())
        assertTrue(vm.hasModifiedTagFilter)
        vm.clearSelectedTags()
        assertTrue(vm.searchState.value.selectedTagNames.isEmpty())

        // Search results support editing tags inside each hit's owning workspace.
        var createdInB: Long? = null
        vm.createOrAttachTag(wsB, "Reviewed", null, null) { createdInB = it }
        val reviewedTag = vm.uiState.first { it.allTagsByWorkspace[wsB].orEmpty().any { t -> t.name == "Reviewed" } }
            .allTagsByWorkspace.getValue(wsB).single { it.name == "Reviewed" }
        assertEquals(reviewedTag.id, createdInB)
        vm.setFileTags(wsB, untaggedB, listOf(reviewedTag.id), emptyMap())
        val updatedHit = vm.searchHits.first { hits ->
            hits.any { it.workspaceId == wsB && it.file.id == untaggedB && it.file.tags.any { t -> t.id == reviewedTag.id } }
        }.single { it.workspaceId == wsB && it.file.id == untaggedB }
        assertEquals(listOf("Reviewed"), updatedHit.file.tags.map { it.name })
    }

    @Test fun searchSyncsSelectedTagsToLibraryAndSelectionFrequencySortsWithoutMidSelectionJump() = viewModelTest { store ->
        val ws = repo.ensureDefaultWorkspace()
        val otherWs = repo.createWorkspace("Other").getOrThrow()
        val f1 = importFile(ws, "alpha.txt")
        val f2 = importFile(ws, "beta.txt")
        val tagA = createTag(ws, f1, "Alpha")
        val tagB = createTag(ws, f2, "Beta")
        createTag(otherWs, importFile(otherWs, "gamma.txt"), "OtherOnly")
        container.preferencesRepository.setActiveWorkspaceId(ws)

        val main = mainVm(store)
        collectForTest(main.libraryState)
        main.libraryState.first { it.workspaceTags.size == 2 }
        main.onLibraryAction(LibraryAction.SetTagSortOrder(TagSortOrder.SELECTION_FREQ_DESC))
        main.libraryState.first { it.preferences.tagSortOrder == TagSortOrder.SELECTION_FREQ_DESC }

        // Selecting Beta increments its frequency in DB, but order stays frozen until filters clear.
        main.onLibraryAction(LibraryAction.ToggleFilterTag(tagB))
        val whileSelected = main.libraryState.first { it.filter.selectedTagIds == setOf(tagB) }
        assertEquals(listOf("Alpha", "Beta"), whileSelected.workspaceTags.map { it.name })

        // Clearing all selected tags releases the freeze so Beta moves ahead of Alpha.
        main.onLibraryAction(LibraryAction.ClearFilters)
        val afterClear = main.libraryState.first { it.filter.selectedTagIds.isEmpty() && it.workspaceTags.first().name == "Beta" }
        assertEquals(listOf("Beta", "Alpha"), afterClear.workspaceTags.map { it.name })

        // Selecting tags in Search and returning syncs active-workspace tags + filterMode to Library.
        val (initialTags, initialMode) = main.currentSelectedTagFilter()
        assertTrue(initialTags.isEmpty() && initialMode == FilterMode.AND)
        val searchVm = ViewModelProvider(
            store,
            SearchViewModel.Factory(container, initialTags, initialMode)
        )[SearchViewModel::class.java]
        collectForTest(searchVm.uiState)
        searchVm.uiState.first { it.workspaceTags.size == 2 }
        searchVm.toggleTagName("Alpha")
        searchVm.toggleTagName("OtherOnly")
        searchVm.toggleFilterMode()
        assertTrue(searchVm.hasModifiedTagFilter)

        main.onLibraryAction(
            LibraryAction.ApplySearchTagSelection(
                tagNames = searchVm.searchState.value.selectedTagNames,
                filterMode = searchVm.searchState.value.filterMode
            )
        )
        val synced = main.libraryState.first { it.filter.selectedTagIds == setOf(tagA) && it.filter.filterMode == FilterMode.OR }
        assertEquals(listOf(f1), synced.files.map { it.id })
    }

    private fun viewModelTest(block: suspend TestScope.(ViewModelStore) -> Unit) = runTest(timeout = 20.seconds) {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try { block(store) } finally { store.clear(); Dispatchers.resetMain() }
    }
    private fun TestScope.collectForTest(state: StateFlow<*>) { backgroundScope.launch { state.collect {} } }
    private fun mainVm(store: ViewModelStore) = ViewModelProvider(store, MainViewModel.Factory(container))[MainViewModel::class.java]
    private suspend fun importFile(ws: Long, name: String) = tempFolder.newFile(name).apply { writeText(name) }.let { f ->
        assertEquals(1, repo.importFiles(ws, listOf(f)))
        repo.observeWorkspaceFiles(ws).first().single { it.filePath == f.absolutePath }.id
    }
    private suspend fun createTag(ws: Long, file: Long, name: String) =
        repo.createOrAttachTagToWorkspace(ws, name).getOrThrow().also { repo.setFileTagsInWorkspace(ws, file, listOf(it)) }
}
