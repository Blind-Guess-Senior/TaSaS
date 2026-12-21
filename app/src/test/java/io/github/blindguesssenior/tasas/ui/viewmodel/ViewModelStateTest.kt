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
import io.github.blindguesssenior.tasas.data.repository.UserPreferences
import io.github.blindguesssenior.tasas.ui.screens.LibraryAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var container: AppContainer
    private val repo get() = container.repository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(TaSaSDatabase.DB_NAME)
        container = AppContainer(context)
    }

    @After
    fun tearDown() {
        container.close()
        context.deleteDatabase(TaSaSDatabase.DB_NAME)
    }

    @Test
    fun defaultPreferencesUseEditTagsOnTapAndPersistCollapsedGroups() = viewModelTest { store ->
        val workspace = repo.ensureDefaultWorkspace()
        val groupId = repo.createColorGroup(workspace, "Focus", 0xFF1565C0.toInt()).getOrThrow()
        val prefs = container.preferencesRepository
        assertEquals(UserPreferences(), prefs.fromPreferences(emptyPreferences()))
        prefs.setActiveWorkspaceId(workspace)

        assertEquals(FileTapAction.EDIT_TAGS, UserPreferences().fileTapAction)
        assertEquals(FileTapAction.EDIT_TAGS, prefs.preferences.first().fileTapAction)

        val vm = mainViewModel(store)
        val states = vm.libraryState
        collectForTest(states)
        states.first { it.colorGroups.any { group -> group.id == groupId } }

        vm.onLibraryAction(LibraryAction.SetCollapsedTagGroupIds(setOf(groupId, -1L)))
        assertEquals(setOf(groupId, -1L), prefs.preferences.first { it.collapsedTagGroupIds.isNotEmpty() }.collapsedTagGroupIds)

        vm.onLibraryAction(LibraryAction.DeleteColorGroup(groupId))
        assertEquals(setOf(-1L), prefs.preferences.first { groupId !in it.collapsedTagGroupIds }.collapsedTagGroupIds)
    }

    @Test
    fun selectionIsPrunedWhenFilterHidesTaggedFile() = viewModelTest { store ->
        val workspace = repo.ensureDefaultWorkspace()
        val tagged = importFile(workspace, "tagged.txt")
        val untagged = importFile(workspace, "untagged.txt")
        val todo = createTag(workspace, tagged, "TODO")
        container.preferencesRepository.setActiveWorkspaceId(workspace)

        val vm = mainViewModel(store)
        val states = vm.libraryState
        collectForTest(states)
        states.first { state -> state.files.any { it.id == tagged && it.tags.any { tag -> tag.id == todo } } }
        vm.onLibraryAction(LibraryAction.SelectAllVisible)
        states.first { it.selectedFileIds == setOf(tagged, untagged) }

        vm.onLibraryAction(LibraryAction.ToggleUntaggedOnly)
        val filtered = states.first { it.filter.untaggedOnly }
        assertEquals(listOf(untagged), filtered.files.map { it.id })
        assertEquals(setOf(untagged), filtered.selectedFileIds)

        vm.onLibraryAction(LibraryAction.ClearFilters)
        val cleared = states.first { !it.filter.untaggedOnly && it.files.size == 2 }
        assertEquals(setOf(untagged), cleared.selectedFileIds)
    }

    @Test
    fun deletingInactiveWorkspacePreservesActiveWorkspaceFilterAndSelection() = viewModelTest { store ->
        val fallback = repo.ensureDefaultWorkspace()
        val inactive = repo.createWorkspace("Inactive").getOrThrow()
        val active = repo.createWorkspace("Active").getOrThrow()
        val file = importFile(active, "active.txt")
        val todo = createTag(active, file, "TODO")
        container.preferencesRepository.setActiveWorkspaceId(active)

        val vm = mainViewModel(store)
        val states = vm.libraryState
        collectForTest(states)
        states.first { it.activeWorkspace?.id == active && it.files.any { item -> item.id == file } }
        vm.onLibraryAction(LibraryAction.ToggleFilterTag(todo))
        states.first { it.filter.selectedTagIds == setOf(todo) && it.files.size == 1 }
        vm.onLibraryAction(LibraryAction.ToggleFileSelection(file))
        val before = states.first { it.selectedFileIds == setOf(file) }

        vm.onLibraryAction(LibraryAction.DeleteWorkspace(inactive))
        assertEquals(context.getString(R.string.msg_workspace_deleted), vm.snackbarMessages.first())
        val after = states.first { state -> state.workspaces.none { it.id == inactive } }
        assertEquals(setOf(fallback, active), after.workspaces.map { it.id }.toSet())
        assertEquals(active, after.activeWorkspace?.id)
        assertEquals(active, container.preferencesRepository.preferences.first().activeWorkspaceId)
        assertEquals(before.filter, after.filter)
        assertEquals(before.selectedFileIds, after.selectedFileIds)
    }

    @Test
    fun startupWorkspaceIsAppliedOnEachColdStart() = viewModelTest { store ->
        val lastUsed = repo.ensureDefaultWorkspace()
        val startup = repo.createWorkspace("Startup").getOrThrow()
        val prefs = container.preferencesRepository
        prefs.setActiveWorkspaceId(lastUsed)
        prefs.setStartupWorkspaceId(startup)

        val vm = mainViewModel(store)
        vm.libraryState.first { it.activeWorkspace?.id == startup }
        prefs.preferences.first { it.activeWorkspaceId == startup }

        vm.onLibraryAction(LibraryAction.SelectWorkspace(lastUsed))
        vm.libraryState.first { it.activeWorkspace?.id == lastUsed }
        assertEquals(startup, prefs.preferences.first().startupWorkspaceId)

        store.clear()
        container.close()
        container = AppContainer(context)
        val coldStart = mainViewModel(store)
        coldStart.libraryState.first { it.activeWorkspace?.id == startup }
        container.preferencesRepository.preferences.first { it.activeWorkspaceId == startup }
    }

    @Test
    fun deletingStartupWorkspaceClearsPreference() = viewModelTest { store ->
        val remaining = repo.ensureDefaultWorkspace()
        val startup = repo.createWorkspace("Startup").getOrThrow()
        val prefs = container.preferencesRepository
        prefs.setStartupWorkspaceId(startup)

        val vm = mainViewModel(store)
        vm.libraryState.first { it.activeWorkspace?.id == startup }
        prefs.preferences.first { it.activeWorkspaceId == startup }

        vm.onLibraryAction(LibraryAction.DeleteWorkspace(startup))
        assertEquals(context.getString(R.string.msg_workspace_deleted), vm.snackbarMessages.first())
        assertNull(prefs.preferences.first().startupWorkspaceId)
        assertEquals(remaining, prefs.preferences.first().activeWorkspaceId)
    }

    @Test
    fun restoreDatabaseBackupReloadsExistingLibraryFlow() = viewModelTest { store ->
        val workspace = repo.ensureDefaultWorkspace()
        val saved = importFile(workspace, "saved.txt")
        val savedTag = createTag(workspace, saved, "Saved")
        container.preferencesRepository.setActiveWorkspaceId(workspace)
        val backup = Uri.fromFile(File(tempFolder.root, "snapshot.db"))
        container.backupManager.exportBackup(backup).getOrThrow()

        val vm = mainViewModel(store)
        val states = vm.libraryState
        collectForTest(states)
        states.first { it.files.map { item -> item.id } == listOf(saved) }
        val later = importFile(workspace, "later.txt")
        val laterTag = createTag(workspace, later, "Later")
        states.first { state ->
            state.files.any { it.id == later && it.tags.any { tag -> tag.id == laterTag } }
        }
        vm.onLibraryAction(LibraryAction.ToggleFilterTag(laterTag))
        states.first { it.filter.selectedTagIds == setOf(laterTag) && it.files.map { item -> item.id } == listOf(later) }
        vm.onLibraryAction(LibraryAction.SelectAllVisible)
        states.first { it.selectedFileIds == setOf(later) }

        vm.restoreDatabaseBackup(backup)
        assertEquals(context.getString(R.string.msg_backup_restored), vm.snackbarMessages.first())
        val restored = states.first {
            !it.isBusy && it.filter == LibraryFilterState() &&
                it.files.map { item -> item.displayName } == listOf("saved.txt") &&
                it.workspaceTags.map { tag -> tag.id } == listOf(savedTag)
        }
        assertEquals(workspace, restored.activeWorkspace?.id)
        assertEquals(listOf(savedTag), restored.files.single().tags.map { it.id })
        assertTrue(restored.selectedFileIds.isEmpty())

        importFile(workspace, "after-restore.txt")
        states.first { state -> state.files.any { it.displayName == "after-restore.txt" } }
    }

    @Test
    fun selectingDeduplicatedTodoChipFindsFilesInBothWorkspaces() = viewModelTest { store ->
        val workspaceA = repo.createWorkspace("Workspace A").getOrThrow()
        val workspaceB = repo.createWorkspace("Workspace B").getOrThrow()
        val fileA = importFile(workspaceA, "alpha.txt")
        val fileB = importFile(workspaceB, "beta.txt")
        val untagged = importFile(workspaceB, "other.txt")
        val tagA = createTag(workspaceA, fileA, "TODO")
        val tagB = createTag(workspaceB, fileB, "todo")
        assertNotEquals(tagA, tagB)
        container.preferencesRepository.setActiveWorkspaceId(workspaceA)

        val vm = ViewModelProvider(store, SearchViewModel.Factory(container))[SearchViewModel::class.java]
        collectForTest(vm.uiState)
        collectForTest(vm.searchHits)
        vm.toggleAllWorkspaces()
        assertTrue(vm.searchState.value.searchAllWorkspaces)
        vm.searchHits.first { hits -> hits.map { it.file.id }.toSet() == setOf(fileA, fileB, untagged) }

        val chip = vm.uiState.first { it.allGlobalTags.isNotEmpty() }.allGlobalTags.single()
        assertEquals("TODO", chip.name)
        assertEquals(2, chip.fileCount)
        vm.toggleTagName(chip.name)

        val hits = vm.searchHits.first { it.size == 2 }
        assertEquals(setOf(workspaceA to fileA, workspaceB to fileB), hits.map { it.workspaceId to it.file.id }.toSet())
    }

    private fun viewModelTest(block: suspend TestScope.(ViewModelStore) -> Unit) = runTest(timeout = 20.seconds) {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            block(store)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    private fun TestScope.collectForTest(state: StateFlow<*>) {
        backgroundScope.launch { state.collect {} }
    }

    private fun mainViewModel(store: ViewModelStore): MainViewModel =
        ViewModelProvider(store, MainViewModel.Factory(container))[MainViewModel::class.java]

    private suspend fun importFile(workspace: Long, name: String): Long {
        val file = tempFolder.newFile(name).apply { writeText(name) }
        assertEquals(1, repo.importFiles(workspace, listOf(file)))
        return repo.observeWorkspaceFiles(workspace).first().single { it.filePath == file.absolutePath }.id
    }

    private suspend fun createTag(workspace: Long, file: Long, name: String): Long {
        val tagId = repo.createOrAttachTagToWorkspace(workspace, name).getOrThrow()
        repo.setFileTagsInWorkspace(workspace, file, listOf(tagId))
        return tagId
    }
}
