package io.github.blindguesssenior.tasas.data.repository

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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TaSaSRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: TaSaSDatabase
    private lateinit var repo: TaSaSRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TaSaSDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TaSaSRepository(DatabaseCoordinator(dbFactory = { db }, initialDb = db))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun workspaceTagsAndColorGroupsAreStrictlyIsolated() = runTest {
        val wsA = repo.createWorkspace("Work").getOrThrow()
        val wsB = repo.createWorkspace("Study").getOrThrow()

        val workOnlyId = repo.createOrAttachTagToWorkspace(wsA, "Q4").getOrThrow()
        val todoInA = repo.createOrAttachTagToWorkspace(wsA, "TODO").getOrThrow()
        val todoInB = repo.createOrAttachTagToWorkspace(wsB, "todo").getOrThrow()

        // Tags are completely independent per workspace (same name gets separate IDs)
        assertTrue(todoInA != todoInB)

        val tagsA = repo.observeWorkspaceTags(wsA).first().map { it.id }.toSet()
        val tagsB = repo.observeWorkspaceTags(wsB).first().map { it.id }.toSet()

        assertEquals(setOf(workOnlyId, todoInA), tagsA)
        assertEquals(setOf(todoInB), tagsB)
        assertFalse(workOnlyId in tagsB)

        // Color groups are also strictly workspace-scoped (each workspace gets its own 5 built-ins)
        val groupsA = repo.observeColorGroups(wsA).first()
        val groupsB = repo.observeColorGroups(wsB).first()
        assertEquals(5, groupsA.size)
        assertEquals(5, groupsB.size)
        assertTrue(groupsA.map { it.id }.intersect(groupsB.map { it.id }.toSet()).isEmpty())

        val customA = repo.createColorGroup(wsA, "CustomA", 0xFF123456.toInt()).getOrThrow()
        assertTrue(repo.observeColorGroups(wsA).first().any { it.id == customA })
        assertFalse(repo.observeColorGroups(wsB).first().any { it.id == customA })
        assertTrue(repo.createOrAttachTagToWorkspace(wsB, "Cross-workspace", colorGroupId = customA).isFailure)
        assertTrue(repo.updateTag(todoInB, "todo", 0xFF123456.toInt(), colorGroupId = customA).isFailure)
    }

    @Test
    fun sameFileInMultipleWorkspacesHasIndependentTagsAndGlobalSearchFindsBoth() = runTest {
        val wsA = repo.createWorkspace("Work").getOrThrow()
        val wsB = repo.createWorkspace("Study").getOrThrow()

        val sharedFile = tempFolder.newFile("paper.pdf").apply { writeText("pdf content") }
        repo.importFiles(wsA, listOf(sharedFile))
        repo.importFiles(wsB, listOf(sharedFile))

        val fileInA = repo.observeWorkspaceFiles(wsA).first().single()
        val fileInB = repo.observeWorkspaceFiles(wsB).first().single()
        assertEquals(fileInA.id, fileInB.id)

        val todoTag = repo.createOrAttachTagToWorkspace(wsA, "TODO").getOrThrow()
        val refTag = repo.createOrAttachTagToWorkspace(wsB, "Reference").getOrThrow()

        repo.setFileTagsInWorkspace(wsA, fileInA.id, listOf(todoTag))
        repo.setFileTagsInWorkspace(wsB, fileInB.id, listOf(refTag))

        val updatedA = repo.observeWorkspaceFiles(wsA).first().single()
        val updatedB = repo.observeWorkspaceFiles(wsB).first().single()
        assertEquals(listOf("TODO"), updatedA.tags.map { it.name })
        assertEquals(listOf("Reference"), updatedB.tags.map { it.name })

        // Cross-workspace search sees both workspace entries
        val allHits = repo.observeAllWorkspaceFiles().first()
        assertEquals(2, allHits.size)
        val todoHits = allHits.filter { hit -> hit.file.tags.any { it.id == todoTag } }
        assertEquals(1, todoHits.size)
        assertEquals("Work", todoHits.single().workspaceName)
    }

    @Test
    fun workspaceFilesExposeAssignedTagsAndIncludeUntaggedFiles() = runTest {
        val ws = repo.createWorkspace("Main").getOrThrow()
        val f1 = tempFolder.newFile("a.txt").apply { writeText("1") }
        val f2 = tempFolder.newFile("b.txt").apply { writeText("2") }
        val f3 = tempFolder.newFile("c.txt").apply { writeText("3") }
        repo.importFiles(ws, listOf(f1, f2, f3))

        val filesByName = repo.observeWorkspaceFiles(ws).first().associateBy { it.displayName }
        val t1 = repo.createOrAttachTagToWorkspace(ws, "Alpha").getOrThrow()
        val t2 = repo.createOrAttachTagToWorkspace(ws, "Beta").getOrThrow()

        repo.setFileTagsInWorkspace(ws, filesByName["a.txt"]!!.id, listOf(t1, t2))
        repo.setFileTagsInWorkspace(ws, filesByName["b.txt"]!!.id, listOf(t1))

        val tagsByFileName = repo.observeWorkspaceFiles(ws).first().associate { file ->
            file.displayName to file.tags.map { it.id }
        }
        assertEquals(mapOf("a.txt" to listOf(t1, t2), "b.txt" to listOf(t1), "c.txt" to emptyList()), tagsByFileName)
    }

    @Test
    fun missingFileIsRecoveredAutomaticallyByFingerprint() = runTest {
        val ws = repo.createWorkspace("Media").getOrThrow()
        val scanRoot = tempFolder.newFolder("storage")
        val original = File(scanRoot, "photo.jpg").apply {
            writeBytes(ByteArray(4096) { (it * 7).toByte() })
        }

        repo.importFiles(ws, listOf(original))
        val tagId = repo.createOrAttachTagToWorkspace(ws, "Favorite").getOrThrow()
        val imported = repo.observeWorkspaceFiles(ws).first().single()
        repo.setFileTagsInWorkspace(ws, imported.id, listOf(tagId))

        // Move & rename externally
        val newDir = File(scanRoot, "archive").apply { mkdirs() }
        val relocated = File(newDir, "photo_2026.jpg")
        assertTrue(original.renameTo(relocated))

        repo.refreshFileExistence()
        assertTrue(repo.observeWorkspaceFiles(ws).first().single().isMissing)
        assertTrue(repo.observeAllWorkspaceFiles().first().single().file.isMissing)

        val recovered = repo.recoverMissingFilesInDirectory(scanRoot)
        assertEquals(1, recovered)

        val after = repo.observeWorkspaceFiles(ws).first().single()
        assertFalse(after.isMissing)
        assertEquals("photo_2026.jpg", after.displayName)
        assertEquals(relocated.canonicalPath, after.filePath)
        assertEquals(listOf("Favorite"), after.tags.map { it.name })
    }

    @Test
    fun importDirectoryCollectsNestedFilesFlatlyAndSkipsHidden() = runTest {
        val ws = repo.createWorkspace("Books").getOrThrow()
        val root = tempFolder.newFolder("library")
        val sub = File(root, "sci-fi").apply { mkdirs() }
        val hiddenDir = File(root, ".hidden").apply { mkdirs() }

        File(root, "top.pdf").writeText("a")
        File(sub, "dune.epub").writeText("b")
        File(root, ".secret").writeText("c")
        File(hiddenDir, "ignored.txt").writeText("d")

        val imported = repo.importFiles(ws, listOf(root))
        assertEquals(2, imported)

        val names = repo.observeWorkspaceFiles(ws).first().map { it.displayName }.toSet()
        assertEquals(setOf("top.pdf", "dune.epub"), names)
    }

    @Test
    fun importFolderAsUnitKeepsFolderAndExplicitFiles() = runTest {
        val workspaceId = repo.ensureDefaultWorkspace()
        val folder = tempFolder.newFolder("album")
        val nested = File(folder, "disc").apply { mkdir() }
        val track = File(nested, "track.mp3").apply { writeText("track") }
        val notes = tempFolder.newFile("notes.txt").apply { writeText("notes") }

        assertEquals(2, repo.importFiles(workspaceId, listOf(folder, notes), importFoldersAsUnits = true))
        val units = repo.observeWorkspaceFiles(workspaceId).first().associateBy { it.filePath }
        assertEquals(setOf(folder.canonicalPath, notes.canonicalPath), units.keys)
        val folderItem = units.getValue(folder.canonicalPath)
        assertTrue(folderItem.isDirectory)
        assertEquals(MimeUtils.MIME_DIRECTORY, folderItem.mimeType)
        assertEquals(0L, folderItem.sizeBytes)
        assertEquals("", folderItem.partialHash)
        assertEquals(folder.lastModified(), folderItem.lastModified)
        assertFalse(units.getValue(notes.canonicalPath).isDirectory)

        val flatWorkspaceId = repo.createWorkspace("Flattened").getOrThrow()
        assertEquals(1, repo.importFiles(flatWorkspaceId, listOf(folder)))
        assertEquals(track.canonicalPath, repo.observeWorkspaceFiles(flatWorkspaceId).first().single().filePath)
    }

    @Test
    fun folderTagChildPathIsWorkspaceScopedAndSurvivesReordering() = runTest {
        val workspaceId = repo.ensureDefaultWorkspace()
        val otherWorkspaceId = repo.createWorkspace("Other").getOrThrow()
        val folder = tempFolder.newFolder("album")
        repo.importFiles(workspaceId, listOf(folder), importFoldersAsUnits = true)
        val fileId = repo.observeWorkspaceFiles(workspaceId).first().single().id
        val firstTag = repo.createOrAttachTagToWorkspace(workspaceId, "First").getOrThrow()
        val secondTag = repo.createOrAttachTagToWorkspace(workspaceId, "Second").getOrThrow()
        val otherTag = repo.createOrAttachTagToWorkspace(otherWorkspaceId, "First").getOrThrow()
        repo.addFilesToWorkspace(otherWorkspaceId, listOf(fileId))
        repo.setFileTagsInWorkspace(otherWorkspaceId, fileId, listOf(otherTag))

        repo.setFileTagsInWorkspace(
            workspaceId, fileId, listOf(firstTag, secondTag),
            childPathsOverride = mapOf(firstTag to "disc/track.mp3")
        )
        repo.setFileTagChildPath(workspaceId, fileId, secondTag, "notes.txt")
        repo.setFileTagsInWorkspace(workspaceId, fileId, listOf(secondTag, firstTag))

        val hits = repo.observeAllWorkspaceFiles().first().associateBy { it.workspaceId }
        val folderItem = hits.getValue(workspaceId).file
        assertTrue(folderItem.isDirectory)
        assertEquals(listOf(secondTag, firstTag), folderItem.tags.map { it.id })
        assertEquals(listOf("notes.txt", "disc/track.mp3"), folderItem.tags.map { it.childPath })
        assertNull(hits.getValue(otherWorkspaceId).file.tags.single().childPath)

        repo.setFileTagsInWorkspace(
            workspaceId, fileId, listOf(secondTag, firstTag),
            childPathsOverride = mapOf(firstTag to null)
        )
        val updated = repo.observeWorkspaceFiles(workspaceId).first().single().tags
        assertEquals(listOf("notes.txt", null), updated.map { it.childPath })
    }

    @Test
    fun relinkFolderRequiresDirectoryAndKeepsItsTagBindings() = runTest {
        val workspaceId = repo.ensureDefaultWorkspace()
        val original = tempFolder.newFolder("old")
        val replacement = tempFolder.newFolder("new")
        val regularFile = tempFolder.newFile("file.txt")
        repo.importFiles(workspaceId, listOf(original), importFoldersAsUnits = true)
        val fileId = repo.observeWorkspaceFiles(workspaceId).first().single().id
        val tagId = repo.createOrAttachTagToWorkspace(workspaceId, "Cover").getOrThrow()
        repo.setFileTagsInWorkspace(workspaceId, fileId, listOf(tagId), childPathsOverride = mapOf(tagId to "cover.jpg"))

        val error = repo.relinkFile(fileId, regularFile).exceptionOrNull() as LocalizedMessageException
        assertEquals(R.string.err_invalid_folder, error.resId)
        assertEquals(original.canonicalPath, repo.observeWorkspaceFiles(workspaceId).first().single().filePath)
        repo.relinkFile(fileId, replacement).getOrThrow()

        val updated = repo.observeWorkspaceFiles(workspaceId).first().single()
        assertEquals(fileId, updated.id)
        assertEquals(replacement.canonicalPath, updated.filePath)
        assertEquals(replacement.name, updated.displayName)
        assertEquals("cover.jpg", updated.tags.single().childPath)
        assertTrue(updated.isDirectory)
        assertTrue(original.isDirectory)
        assertTrue(replacement.isDirectory)
    }

    @Test
    fun watchedFolderModeImportsDirectVisibleFoldersAndRespectsManualRemoval() = runTest {
        val workspaceId = repo.ensureDefaultWorkspace()
        val root = tempFolder.newFolder("watched")
        val visible = File(root, "visible").apply { mkdir() }
        File(visible, "nested").mkdir()
        File(root, ".hidden").mkdir()
        File(root, "file.txt").writeText("file")

        val watchId = repo.addWatchedFolder(workspaceId, root, enabled = true, watchMode = WatchedFolderMode.FOLDERS)
            .getOrThrow()
        assertEquals("FOLDERS", repo.observeWatchedFolders(workspaceId).first().single().watchMode)
        repo.setWatchedFolderMode(watchId, WatchedFolderMode.FILES)
        assertEquals("FILES", repo.observeWatchedFolders(workspaceId).first().single().watchMode)
        repo.setWatchedFolderMode(watchId, WatchedFolderMode.FOLDERS)

        assertEquals(1, repo.syncWatchedFoldersForWorkspace(workspaceId))
        val imported = repo.observeWorkspaceFiles(workspaceId).first().single()
        assertEquals(visible.canonicalPath, imported.filePath)
        assertTrue(imported.isDirectory)
        assertEquals(0, repo.syncWatchedFoldersForWorkspace(workspaceId))

        repo.removeFilesFromWorkspace(workspaceId, listOf(imported.id))
        val newFolder = File(root, "new").apply { mkdir() }
        assertEquals(1, repo.syncWatchedFoldersForWorkspace(workspaceId))
        assertEquals(newFolder.canonicalPath, repo.observeWorkspaceFiles(workspaceId).first().single().filePath)
        assertTrue(visible.isDirectory)
    }

    @Test
    fun customPerFileTagOrderIsPersisted() = runTest {
        val ws = repo.createWorkspace("OrderTest").getOrThrow()
        val f = tempFolder.newFile("doc.md").apply { writeText("content") }
        repo.importFiles(ws, listOf(f))
        val fileId = repo.observeWorkspaceFiles(ws).first().single().id

        val tA = repo.createOrAttachTagToWorkspace(ws, "Alpha").getOrThrow()
        val tB = repo.createOrAttachTagToWorkspace(ws, "Beta").getOrThrow()
        val tC = repo.createOrAttachTagToWorkspace(ws, "Gamma").getOrThrow()

        repo.setFileTagsInWorkspace(ws, fileId, listOf(tC, tA, tB))
        assertEquals(
            listOf("Gamma", "Alpha", "Beta"),
            repo.observeWorkspaceFiles(ws).first().single().tags.map { it.name }
        )

        repo.setFileTagsInWorkspace(ws, fileId, listOf(tB, tC, tA))
        assertEquals(
            listOf("Beta", "Gamma", "Alpha"),
            repo.observeWorkspaceFiles(ws).first().single().tags.map { it.name }
        )
    }

    @Test
    fun videoFrameTimestampIsPersistedAndPreservedAcrossReorder() = runTest {
        val ws = repo.createWorkspace("Videos").getOrThrow()
        val video = tempFolder.newFile("clip.mp4").apply { writeText("video") }
        repo.importFiles(ws, listOf(video))
        val fileId = repo.observeWorkspaceFiles(ws).first().single().id

        val t1 = repo.createOrAttachTagToWorkspace(ws, "Highlight").getOrThrow()
        val t2 = repo.createOrAttachTagToWorkspace(ws, "Intro").getOrThrow()

        repo.setFileTagsInWorkspace(ws, fileId, listOf(t1, t2))
        repo.setFileTagTimestamp(ws, fileId, t1, 83_000L)

        val afterBind = repo.observeWorkspaceFiles(ws).first().single().tags
        assertEquals(83_000L, afterBind.first { it.id == t1 }.timestampMs)
        assertEquals(null, afterBind.first { it.id == t2 }.timestampMs)

        // Reorder tags and verify timestamp is preserved
        repo.setFileTagsInWorkspace(ws, fileId, listOf(t2, t1))
        val afterReorder = repo.observeWorkspaceFiles(ws).first().single().tags
        assertEquals(listOf("Intro", "Highlight"), afterReorder.map { it.name })
        assertEquals(83_000L, afterReorder.first { it.id == t1 }.timestampMs)
    }

    @Test
    fun defaultFiveColorGroupsSeedAndPreserveLegacyColors() = runTest {
        val ws = repo.createWorkspace("Colors").getOrThrow()

        // Create legacy tags with colorArgb set but colorGroupId == null (as in v0.2.1)
        val builtInColor = TagColorPalette.defaultGroupColors[0]
        val customColor = 0xFF00838F.toInt()
        val t1 = repo.createOrAttachTagToWorkspace(ws, "GreenTag", colorArgb = builtInColor).getOrThrow()
        val t2 = repo.createOrAttachTagToWorkspace(ws, "TealTag", colorArgb = customColor).getOrThrow()
        val t3 = repo.createOrAttachTagToWorkspace(ws, "PlainTag").getOrThrow()

        // Run startup seeding + migration
        repo.ensureDefaultColorGroupsForWorkspace(ws)

        val groups = repo.observeColorGroups(ws).first()
        val builtins = groups.filter { it.isBuiltin }
        assertEquals(5, builtins.size)
        assertEquals(listOf(0, 1, 2, 3, 4), builtins.map { it.dynamicSlot })

        // Legacy Teal color got a custom group automatically
        val customGroups = groups.filter { !it.isBuiltin }
        assertEquals(1, customGroups.size)
        assertEquals(customColor, customGroups.single().colorArgb)
        assertEquals(-1, customGroups.single().dynamicSlot)

        // All legacy tags preserved their colors via colorGroupId
        val tags = repo.observeWorkspaceTags(ws).first().associateBy { it.id }
        assertEquals(builtins[0].id, tags[t1]?.colorGroupId)
        assertEquals(customGroups.single().id, tags[t2]?.colorGroupId)
        assertEquals(null, tags[t3]?.colorGroupId)

        // Built-in group cannot be deleted, custom group can be deleted
        repo.deleteColorGroup(builtins[0].id)
        assertEquals(5, repo.observeColorGroups(ws).first().count { it.isBuiltin })

        val customId = customGroups.single().id
        val updatedColor = 0xFF654321.toInt()
        repo.updateColorGroup(customId, "High", updatedColor).getOrThrow()
        assertEquals("High", repo.observeColorGroups(ws).first().first { it.id == customId }.name)
        assertEquals(updatedColor, repo.observeWorkspaceTags(ws).first().first { it.id == t2 }.colorArgb)
        repo.deleteColorGroup(customId)
        assertFalse(repo.observeColorGroups(ws).first().any { it.id == customId })
    }

    @Test
    fun autoTagRulesAreWorkspaceScopedAndRunOnImport() = runTest {
        val wsA = repo.createWorkspace("Work").getOrThrow()
        val wsB = repo.createWorkspace("Personal").getOrThrow()

        repo.saveAutoTagRule(
            AutoTagRuleEntity(
                workspaceId = wsA,
                name = "PDFs",
                isScript = false,
                matchField = "EXT",
                matchPattern = "pdf",
                tagNames = "Document"
            )
        ).getOrThrow()
        repo.saveAutoTagRule(
            AutoTagRuleEntity(
                workspaceId = wsA,
                name = "Invoices",
                isScript = true,
                scriptBody = """name contains "Invoice" -> #Finance"""
            )
        ).getOrThrow()

        val pdf = File(tempFolder.root, "Invoice_2026.pdf").apply { writeText("pdf-data") }
        repo.importFiles(wsA, listOf(pdf))
        repo.importFiles(wsB, listOf(pdf))

        val tagsInA = repo.observeWorkspaceFiles(wsA).first().single().tags.map { it.name }.toSet()
        val tagsInB = repo.observeWorkspaceFiles(wsB).first().single().tags.map { it.name }.toSet()
        assertEquals(setOf("Document", "Finance"), tagsInA)
        assertEquals(emptySet<String>(), tagsInB)
    }

    @Test
    fun watchedFolderSyncImportsNewFilesAndAppliesAutoTagRules() = runTest {
        val ws = repo.createWorkspace("Gallery").getOrThrow()
        repo.saveAutoTagRule(
            AutoTagRuleEntity(
                workspaceId = ws,
                name = "Photos",
                isScript = false,
                matchField = "EXT",
                matchPattern = "jpg, jpeg",
                tagNames = "Photo"
            )
        ).getOrThrow()

        val watchDir = File(tempFolder.root, "Camera").apply { mkdirs() }
        val subDir = File(watchDir, "2026").apply { mkdirs() }
        File(watchDir, "a.jpg").writeText("img1")
        File(subDir, "b.jpg").writeText("img2")

        val folderId = repo.addWatchedFolder(ws, watchDir, recursive = true).getOrThrow()
        // Newly added watched folders start disabled by default (#51)
        assertFalse(repo.observeWatchedFolders(ws).first().single().enabled)
        assertEquals(0, repo.syncWatchedFoldersForWorkspace(ws))

        repo.setWatchedFolderEnabled(folderId, true)
        val firstSync = repo.syncWatchedFoldersForWorkspace(ws)
        assertEquals(2, firstSync)

        val filesAfterFirst = repo.observeWorkspaceFiles(ws).first()
        assertEquals(2, filesAfterFirst.size)
        assertTrue(filesAfterFirst.all { f -> f.tags.any { it.name == "Photo" } })

        // Second sync with no new files should import 0
        assertEquals(0, repo.syncWatchedFoldersForWorkspace(ws))

        // New file added later is picked up on next sync
        File(watchDir, "c.png").writeText("img3")
        assertEquals(1, repo.syncWatchedFoldersForWorkspace(ws))
        assertEquals(3, repo.observeWorkspaceFiles(ws).first().size)
    }

    @Test
    fun removedFileIsNotReimportedByWatchedFolderSyncUntilManuallyReimported() = runTest {
        val ws = repo.createWorkspace("Library").getOrThrow()
        val watchDir = File(tempFolder.root, "Docs").apply { mkdirs() }
        val keepFile = File(watchDir, "keep.txt").apply { writeText("keep") }
        val removeFile = File(watchDir, "remove.txt").apply { writeText("remove") }

        val folderId = repo.addWatchedFolder(ws, watchDir, recursive = true).getOrThrow()
        repo.setWatchedFolderEnabled(folderId, true)
        assertEquals(2, repo.syncWatchedFoldersForWorkspace(ws))

        val removedId = repo.observeWorkspaceFiles(ws).first().first { it.displayName == "remove.txt" }.id
        repo.removeFilesFromWorkspace(ws, listOf(removedId))
        assertEquals(listOf("keep.txt"), repo.observeWorkspaceFiles(ws).first().map { it.displayName })

        // Watched-folder sync must NOT re-add the manually removed file (#52)
        assertEquals(0, repo.syncWatchedFoldersForWorkspace(ws))
        assertEquals(listOf("keep.txt"), repo.observeWorkspaceFiles(ws).first().map { it.displayName })

        // Manual re-import succeeds and clears exclusion
        assertEquals(1, repo.importFiles(ws, listOf(removeFile)))
        assertEquals(setOf("keep.txt", "remove.txt"), repo.observeWorkspaceFiles(ws).first().map { it.displayName }.toSet())
        assertTrue(keepFile.exists())
    }

    @Test
    fun pdfPageIndexIsPersistedAndPreservedAcrossReorder() = runTest {
        val ws = repo.createWorkspace("Books").getOrThrow()
        val pdf = tempFolder.newFile("guide.pdf").apply { writeText("pdf") }
        repo.importFiles(ws, listOf(pdf))
        val fileId = repo.observeWorkspaceFiles(ws).first().single().id

        val t1 = repo.createOrAttachTagToWorkspace(ws, "Chapter 3").getOrThrow()
        val t2 = repo.createOrAttachTagToWorkspace(ws, "Index").getOrThrow()

        repo.setFileTagsInWorkspace(
            workspaceId = ws,
            fileId = fileId,
            orderedTagIds = listOf(t1, t2),
            pageIndicesOverride = mapOf(t1 to 11)
        )

        val afterBind = repo.observeWorkspaceFiles(ws).first().single().tags
        assertEquals(11, afterBind.first { it.id == t1 }.pageIndex)
        assertEquals(null, afterBind.first { it.id == t2 }.pageIndex)

        // Reorder tags without overriding page indices and verify binding is preserved
        repo.setFileTagsInWorkspace(ws, fileId, listOf(t2, t1))
        val afterReorder = repo.observeWorkspaceFiles(ws).first().single().tags
        assertEquals(listOf("Index", "Chapter 3"), afterReorder.map { it.name })
        assertEquals(11, afterReorder.first { it.id == t1 }.pageIndex)

        // Clear page index
        repo.setFileTagPageIndex(ws, fileId, t1, null)
        assertEquals(null, repo.observeWorkspaceFiles(ws).first().single().tags.first { it.id == t1 }.pageIndex)
    }

    @Test
    fun applyAutoTagRulesOnlyAffectsTargetWorkspace() = runTest {
        val wsA = repo.createWorkspace("A").getOrThrow()
        val wsB = repo.createWorkspace("B").getOrThrow()

        val fileA = File(tempFolder.root, "report.pdf").apply { writeText("a") }
        val fileB = File(tempFolder.root, "other.pdf").apply { writeText("b") }
        repo.importFiles(wsA, listOf(fileA))
        repo.importFiles(wsB, listOf(fileB))

        repo.saveAutoTagRule(
            AutoTagRuleEntity(
                workspaceId = wsA,
                name = "PDF",
                isScript = false,
                matchField = "EXT",
                matchPattern = "pdf",
                tagNames = "PDF"
            )
        ).getOrThrow()

        val tagged = repo.applyAutoTagRulesToWorkspace(wsA)
        assertEquals(1, tagged)

        assertEquals(listOf("PDF"), repo.observeWorkspaceFiles(wsA).first().single().tags.map { it.name })
        assertTrue(repo.observeWorkspaceFiles(wsB).first().single().tags.isEmpty())
    }

    @Test
    fun reimportingExistingFileReturnsZeroAndSortOrderIncreasesAfterDelete() = runTest {
        val wsA = repo.createWorkspace("A").getOrThrow()
        val wsB = repo.createWorkspace("B").getOrThrow()
        repo.deleteWorkspace(wsA).getOrThrow()
        val wsC = repo.createWorkspace("C").getOrThrow()
        val entities = db.workspaceDao().getAll()
        assertTrue(entities.first { it.id == wsC }.sortOrder > entities.first { it.id == wsB }.sortOrder)

        val f = tempFolder.newFile("dup.txt").apply { writeText("hello") }
        assertEquals(1, repo.importFiles(wsB, listOf(f)))
        assertEquals(0, repo.importFiles(wsB, listOf(f)))
    }
}
