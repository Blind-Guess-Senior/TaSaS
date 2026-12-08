package io.github.blindguesssenior.tasas.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        repo = TaSaSRepository(dbProvider = { db })
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun workspaceTagsAreIsolatedWhileSharingGlobalTagIdentity() = runTest {
        val wsA = repo.createWorkspace("Work").getOrThrow()
        val wsB = repo.createWorkspace("Study").getOrThrow()

        val workOnlyId = repo.createOrAttachTagToWorkspace(wsA, "Q4").getOrThrow()
        val todoInA = repo.createOrAttachTagToWorkspace(wsA, "TODO").getOrThrow()
        val todoInB = repo.createOrAttachTagToWorkspace(wsB, "todo").getOrThrow()

        // Same global Tag ID across workspaces (case-insensitive)
        assertEquals(todoInA, todoInB)

        // Strict per-workspace visibility (no tag pollution)
        val tagsA = repo.observeWorkspaceTags(wsA).first().map { it.id }.toSet()
        val tagsB = repo.observeWorkspaceTags(wsB).first().map { it.id }.toSet()

        assertEquals(setOf(workOnlyId, todoInA), tagsA)
        assertEquals(setOf(todoInB), tagsB)
        assertFalse(workOnlyId in tagsB)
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
    fun sqlAndOrUntaggedQueriesWorkCorrectly() = runTest {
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

        val andIds = db.fileDao().getFileIdsMatchingAllTags(ws, listOf(t1, t2), 2)
        val orIds = db.fileDao().getFileIdsMatchingAnyTag(ws, listOf(t1, t2))
        val untaggedIds = db.fileDao().getUntaggedFileIds(ws)

        assertEquals(listOf(filesByName["a.txt"]!!.id), andIds)
        assertEquals(setOf(filesByName["a.txt"]!!.id, filesByName["b.txt"]!!.id), orIds.toSet())
        assertEquals(listOf(filesByName["c.txt"]!!.id), untaggedIds)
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

        assertTrue(repo.observeWorkspaceFiles(ws).first().single().isMissing)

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
    fun colorGroupRequiresNameAndAttachesToTags() = runTest {
        val ws = repo.createWorkspace("Colors").getOrThrow()
        assertTrue(repo.createColorGroup("   ", 0, 0).isFailure)

        val groupId = repo.createColorGroup("Priority", 0xFFC62828.toInt(), dynamicSlot = 0).getOrThrow()
        val tagId = repo.createOrAttachTagToWorkspace(ws, "Urgent", colorGroupId = groupId).getOrThrow()

        val tags = repo.observeWorkspaceTags(ws).first()
        assertEquals(groupId, tags.first { it.id == tagId }.colorGroupId)

        val groups = repo.observeColorGroups().first()
        assertEquals(1, groups.size)
        assertEquals("Priority", groups.single().name)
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

        repo.addWatchedFolder(ws, watchDir, recursive = true).getOrThrow()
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
}
