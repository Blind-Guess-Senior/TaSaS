package io.github.blindguesssenior.tasas.data.repository

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.local.DatabaseCoordinator
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TaSaSRepositoryTest {
    @get:Rule val tempFolder = TemporaryFolder()
    private lateinit var db: TaSaSDatabase
    private lateinit var repo: TaSaSRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TaSaSDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = TaSaSRepository(DatabaseCoordinator(dbFactory = { db }, initialDb = db))
    }

    @After fun tearDown() = db.close()

    @Test fun workspacesIsolateTagsColorGroupsAndSupportSharedFilesAndBatchTagging() = runTest {
        val wsA = repo.createWorkspace("Work").getOrThrow()
        val wsB = repo.createWorkspace("Study").getOrThrow()
        repo.deleteWorkspace(repo.createWorkspace("Temp").getOrThrow()).getOrThrow()
        val wsC = repo.createWorkspace("Later").getOrThrow()
        val wsAll = db.workspaceDao().getAll()
        assertTrue(wsAll.first { it.id == wsC }.sortOrder > wsAll.first { it.id == wsB }.sortOrder)

        val workOnly = repo.createOrAttachTagToWorkspace(wsA, "Q4").getOrThrow()
        val todoA = repo.createOrAttachTagToWorkspace(wsA, "TODO").getOrThrow()
        val todoB = repo.createOrAttachTagToWorkspace(wsB, "todo").getOrThrow()
        assertTrue(todoA != todoB)
        assertEquals(setOf(workOnly, todoA), repo.observeWorkspaceTags(wsA).first().map { it.id }.toSet())
        assertEquals(setOf(todoB), repo.observeWorkspaceTags(wsB).first().map { it.id }.toSet())

        val groupsA = repo.observeColorGroups(wsA).first()
        val groupsB = repo.observeColorGroups(wsB).first()
        assertTrue(groupsA.size == 5 && groupsA.map { it.id }.intersect(groupsB.map { it.id }.toSet()).isEmpty())
        val customA = repo.createColorGroup(wsA, "CustomA", 0xFF123456.toInt()).getOrThrow()
        assertTrue(repo.createOrAttachTagToWorkspace(wsB, "Cross", colorGroupId = customA).isFailure)
        assertTrue(repo.updateTag(todoB, "todo", 0xFF123456.toInt(), colorGroupId = customA).isFailure)

        val wsColors = repo.createWorkspace("Colors").getOrThrow()
        val tBuiltIn = repo.createOrAttachTagToWorkspace(wsColors, "Green", TagColorPalette.defaultGroupColors[0]).getOrThrow()
        val tCustom = repo.createOrAttachTagToWorkspace(wsColors, "Teal", 0xFF00838F.toInt()).getOrThrow()
        val tPlain = repo.createOrAttachTagToWorkspace(wsColors, "Plain").getOrThrow()
        repo.ensureDefaultColorGroupsForWorkspace(wsColors)
        val cGroups = repo.observeColorGroups(wsColors).first()
        val builtins = cGroups.filter { it.isBuiltin }
        val custom = cGroups.single { !it.isBuiltin }
        val cTags = repo.observeWorkspaceTags(wsColors).first().associateBy { it.id }
        assertEquals(listOf(0, 1, 2, 3, 4), builtins.map { it.dynamicSlot })
        assertTrue(cTags[tBuiltIn]?.colorGroupId == builtins[0].id && cTags[tCustom]?.colorGroupId == custom.id && cTags[tPlain]?.colorGroupId == null)
        repo.deleteColorGroup(builtins[0].id)
        assertEquals(5, repo.observeColorGroups(wsColors).first().count { it.isBuiltin })
        repo.updateColorGroup(custom.id, "High", 0xFF654321.toInt()).getOrThrow()
        assertEquals(0xFF654321.toInt(), repo.observeWorkspaceTags(wsColors).first().first { it.id == tCustom }.colorArgb)
        repo.deleteColorGroup(custom.id)
        assertFalse(repo.observeColorGroups(wsColors).first().any { it.id == custom.id })

        val shared = tempFolder.newFile("paper.pdf").apply { writeText("pdf") }
        val extra = tempFolder.newFile("notes.txt").apply { writeText("txt") }
        assertEquals(2, repo.importFiles(wsA, listOf(shared, extra)))
        assertEquals(0, repo.importFiles(wsA, listOf(shared)))
        assertEquals(1, repo.importFiles(wsB, listOf(shared)))
        val filesA = repo.observeWorkspaceFiles(wsA).first().associateBy { it.displayName }
        val sharedId = filesA.getValue("paper.pdf").id
        val extraId = filesA.getValue("notes.txt").id
        assertEquals(sharedId, repo.observeWorkspaceFiles(wsB).first().single().id)
        repo.setFileTagsInWorkspace(wsA, sharedId, listOf(todoA))
        repo.setFileTagsInWorkspace(wsB, sharedId, listOf(todoB))
        assertTrue(repo.observeWorkspaceFiles(wsA).first().first { it.id == extraId }.tags.isEmpty())
        assertEquals(3, repo.observeAllWorkspaceFiles().first().size)
        repo.batchApplyTagChanges(wsA, listOf(sharedId, extraId), tagsToAdd = listOf(workOnly), tagsToRemove = listOf(todoA))
        assertEquals(
            mapOf(sharedId to listOf(workOnly), extraId to listOf(workOnly)),
            repo.observeWorkspaceFiles(wsA).first().associate { it.id to it.tags.map { t -> t.id } }
        )

        repo.incrementTagSelectionCounts(listOf(todoA, todoA))
        repo.incrementTagSelectionCounts(listOf(todoA, workOnly))
        repo.incrementTagSelectionCounts(emptyList())
        val countsA = repo.observeWorkspaceTags(wsA).first().associate { it.id to it.selectionCount }
        assertEquals(mapOf(todoA to 2, workOnly to 1), countsA)
        assertTrue(repo.observeAllColorGroups().first().any { it.id == customA })
    }

    @Test fun tagOrderAndMediaBindingsSurviveReorderAndClear() = runTest {
        val ws = repo.ensureDefaultWorkspace()
        val otherWs = repo.createWorkspace("Other").getOrThrow()
        repo.importFiles(ws, listOf(tempFolder.newFile("clip.mp4").apply { writeText("v") }))
        repo.importFiles(ws, listOf(tempFolder.newFolder("album")), importFoldersAsUnits = true)
        val byName = repo.observeWorkspaceFiles(ws).first().associateBy { it.displayName }
        val videoId = byName.getValue("clip.mp4").id
        val folderId = byName.getValue("album").id
        val t1 = repo.createOrAttachTagToWorkspace(ws, "First").getOrThrow()
        val t2 = repo.createOrAttachTagToWorkspace(ws, "Second").getOrThrow()
        val otherTag = repo.createOrAttachTagToWorkspace(otherWs, "First").getOrThrow()

        repo.setFileTagsInWorkspace(ws, videoId, listOf(t2, t1), pageIndicesOverride = mapOf(t1 to 11))
        repo.setFileTagTimestamp(ws, videoId, t1, 83_000L)
        repo.setFileTagsInWorkspace(ws, videoId, listOf(t1, t2))
        val reordered = repo.observeWorkspaceFiles(ws).first().first { it.id == videoId }.tags
        assertEquals(listOf("First", "Second"), reordered.map { it.name })
        assertEquals(83_000L to 11, reordered.first { it.id == t1 }.let { it.timestampMs to it.pageIndex })
        repo.setFileTagPageIndex(ws, videoId, t1, null)
        assertNull(repo.observeWorkspaceFiles(ws).first().first { it.id == videoId }.tags.first { it.id == t1 }.pageIndex)

        repo.addFilesToWorkspace(otherWs, listOf(folderId))
        repo.setFileTagsInWorkspace(otherWs, folderId, listOf(otherTag))
        repo.setFileTagsInWorkspace(ws, folderId, listOf(t1, t2), childPathsOverride = mapOf(t1 to "disc/track.mp3"))
        repo.setFileTagChildPath(ws, folderId, t2, "notes.txt")
        repo.setFileTagsInWorkspace(ws, folderId, listOf(t2, t1))
        val hits = repo.observeAllWorkspaceFiles().first().filter { it.file.id == folderId }.associateBy { it.workspaceId }
        assertEquals(listOf("notes.txt", "disc/track.mp3"), hits.getValue(ws).file.tags.map { it.childPath })
        assertNull(hits.getValue(otherWs).file.tags.single().childPath)
        repo.setFileTagsInWorkspace(ws, folderId, listOf(t2, t1), childPathsOverride = mapOf(t1 to null))
        assertEquals(listOf("notes.txt", null), repo.observeWorkspaceFiles(ws).first().first { it.id == folderId }.tags.map { it.childPath })
    }

    @Test fun directoryImportFolderUnitsRelinkAndFingerprintRecoveryPreserveDisk() = runTest {
        val wsFlat = repo.createWorkspace("Books").getOrThrow()
        val root = tempFolder.newFolder("library")
        File(root, "top.pdf").writeText("a"); File(root, ".secret").writeText("c")
        File(File(root, "sci-fi").apply { mkdirs() }, "dune.epub").writeText("b")
        File(File(root, ".hidden").apply { mkdirs() }, "ignored.txt").writeText("d")
        assertEquals(2, repo.importFiles(wsFlat, listOf(root)))
        assertEquals(setOf("top.pdf", "dune.epub"), repo.observeWorkspaceFiles(wsFlat).first().map { it.displayName }.toSet())

        val wsUnit = repo.createWorkspace("Units").getOrThrow()
        val folder = tempFolder.newFolder("album")
        val notes = tempFolder.newFile("notes.txt").apply { writeText("n") }
        assertEquals(2, repo.importFiles(wsUnit, listOf(folder, notes), importFoldersAsUnits = true))
        val unitFolder = repo.observeWorkspaceFiles(wsUnit).first().first { it.isDirectory }
        assertEquals(MimeUtils.MIME_DIRECTORY to 0L, unitFolder.mimeType to unitFolder.sizeBytes)
        val coverTag = repo.createOrAttachTagToWorkspace(wsUnit, "Cover").getOrThrow()
        repo.setFileTagsInWorkspace(wsUnit, unitFolder.id, listOf(coverTag), childPathsOverride = mapOf(coverTag to "cover.jpg"))
        assertEquals(R.string.err_invalid_folder, (repo.relinkFile(unitFolder.id, notes).exceptionOrNull() as LocalizedMessageException).resId)
        val replacement = tempFolder.newFolder("album_moved")
        repo.relinkFile(unitFolder.id, replacement).getOrThrow()
        val relinked = repo.observeWorkspaceFiles(wsUnit).first().first { it.id == unitFolder.id }
        assertTrue(relinked.filePath == replacement.canonicalPath && relinked.tags.single().childPath == "cover.jpg" && folder.isDirectory && replacement.isDirectory)

        val wsRec = repo.createWorkspace("Recovery").getOrThrow()
        val scanRoot = tempFolder.newFolder("storage")
        val original = File(scanRoot, "photo.jpg").apply { writeBytes(ByteArray(4096) { (it * 7).toByte() }) }
        repo.importFiles(wsRec, listOf(original))
        val fav = repo.createOrAttachTagToWorkspace(wsRec, "Favorite").getOrThrow()
        repo.setFileTagsInWorkspace(wsRec, repo.observeWorkspaceFiles(wsRec).first().single().id, listOf(fav))
        val relocated = File(File(scanRoot, "archive").apply { mkdirs() }, "photo_2026.jpg")
        assertTrue(original.renameTo(relocated))
        repo.refreshFileExistence()
        assertTrue(repo.observeWorkspaceFiles(wsRec).first().single().isMissing)
        assertEquals(1, repo.recoverMissingFilesInDirectory(scanRoot))
        val after = repo.observeWorkspaceFiles(wsRec).first().single()
        assertTrue(!after.isMissing && after.filePath == relocated.canonicalPath && after.tags.map { it.name } == listOf("Favorite"))
    }

    @Test fun autoTagRulesRunOnImportAndRetroactivelyWithinOwningWorkspace() = runTest {
        val wsA = repo.createWorkspace("A").getOrThrow()
        val wsB = repo.createWorkspace("B").getOrThrow()
        val existing = File(tempFolder.root, "report.pdf").apply { writeText("r") }
        val pdf = File(tempFolder.root, "Invoice_2026.pdf").apply { writeText("pdf") }
        repo.importFiles(wsA, listOf(existing)); repo.importFiles(wsB, listOf(existing))
        repo.saveAutoTagRule(AutoTagRuleEntity(workspaceId = wsA, name = "PDFs", matchField = "EXT", matchPattern = "pdf", tagNames = "Document")).getOrThrow()
        repo.saveAutoTagRule(AutoTagRuleEntity(workspaceId = wsA, name = "Inv", isScript = true, scriptBody = """name contains "Invoice" -> #Finance""")).getOrThrow()
        assertEquals(1, repo.applyAutoTagRulesToWorkspace(wsA))
        repo.importFiles(wsA, listOf(pdf)); repo.importFiles(wsB, listOf(pdf))
        assertEquals(
            mapOf("report.pdf" to setOf("Document"), "Invoice_2026.pdf" to setOf("Document", "Finance")),
            repo.observeWorkspaceFiles(wsA).first().associate { it.displayName to it.tags.map { t -> t.name }.toSet() }
        )
        assertTrue(repo.observeWorkspaceFiles(wsB).first().all { it.tags.isEmpty() })
    }

    @Test fun watchedFoldersSyncFilesAndFoldersWithExclusionSemantics() = runTest {
        val wsFiles = repo.createWorkspace("Gallery").getOrThrow()
        repo.saveAutoTagRule(AutoTagRuleEntity(workspaceId = wsFiles, name = "Photos", matchField = "EXT", matchPattern = "jpg", tagNames = "Photo")).getOrThrow()
        val camDir = File(tempFolder.root, "Camera").apply { mkdirs() }
        val keep = File(camDir, "a.jpg").apply { writeText("1") }
        val removeMe = File(File(camDir, "2026").apply { mkdirs() }, "b.jpg").apply { writeText("2") }

        val watchId = repo.addWatchedFolder(wsFiles, camDir, recursive = true).getOrThrow()
        assertTrue(!repo.observeWatchedFolders(wsFiles).first().single().enabled && repo.syncWatchedFoldersForWorkspace(wsFiles) == 0)
        repo.setWatchedFolderEnabled(watchId, true)
        assertEquals(2, repo.syncWatchedFoldersForWorkspace(wsFiles))
        assertTrue(repo.observeWorkspaceFiles(wsFiles).first().all { f -> f.tags.any { it.name == "Photo" } })
        assertEquals(0, repo.syncWatchedFoldersForWorkspace(wsFiles))
        repo.removeFilesFromWorkspace(wsFiles, listOf(repo.observeWorkspaceFiles(wsFiles).first().first { it.displayName == "b.jpg" }.id))
        assertEquals(0, repo.syncWatchedFoldersForWorkspace(wsFiles))
        assertEquals(1, repo.importFiles(wsFiles, listOf(removeMe)))
        assertTrue(keep.exists() && removeMe.exists())

        val wsFolders = repo.createWorkspace("Folders").getOrThrow()
        val root = tempFolder.newFolder("watched_dirs")
        val visible = File(root, "visible").apply { mkdir(); File(this, "nested").mkdir() }
        File(root, ".hidden").mkdir(); File(root, "file.txt").writeText("f")
        val dirWatch = repo.addWatchedFolder(wsFolders, root, enabled = true, watchMode = WatchedFolderMode.FOLDERS).getOrThrow()
        repo.setWatchedFolderMode(dirWatch, WatchedFolderMode.FILES)
        repo.setWatchedFolderMode(dirWatch, WatchedFolderMode.FOLDERS)
        assertEquals(1, repo.syncWatchedFoldersForWorkspace(wsFolders))
        val importedDir = repo.observeWorkspaceFiles(wsFolders).first().single()
        assertTrue(importedDir.isDirectory && importedDir.filePath == visible.canonicalPath)
        repo.removeFilesFromWorkspace(wsFolders, listOf(importedDir.id))
        val newDir = File(root, "new").apply { mkdir() }
        assertEquals(1, repo.syncWatchedFoldersForWorkspace(wsFolders))
        assertEquals(newDir.canonicalPath, repo.observeWorkspaceFiles(wsFolders).first().single().filePath)
        assertTrue(visible.isDirectory)
    }
}
