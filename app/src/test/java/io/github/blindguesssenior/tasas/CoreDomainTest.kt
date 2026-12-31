package io.github.blindguesssenior.tasas

import io.github.blindguesssenior.tasas.data.automation.AutoTagEngine
import io.github.blindguesssenior.tasas.data.automation.AutoTagFileContext
import io.github.blindguesssenior.tasas.data.fingerprint.FileFingerprint
import io.github.blindguesssenior.tasas.data.fingerprint.FingerprintTarget
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import io.github.blindguesssenior.tasas.data.repository.*
import io.github.blindguesssenior.tasas.ui.components.resolveActiveFolderChildPath
import io.github.blindguesssenior.tasas.ui.components.resolveActivePdfPageIndex
import io.github.blindguesssenior.tasas.ui.components.resolveActiveVideoFrameMs
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CoreDomainTest {
    @get:Rule val tempFolder = TemporaryFolder()

    @Test fun autoTagEngineEvaluatesGuiRulesDslRegexCaptureAndValidatesSyntax() {
        val video = AutoTagFileContext("/storage/emulated/0/Movies/2026/[StudioX] vacation_01.mkv", "[StudioX] vacation_01.mkv", "video/x-matroska", 150L * 1024 * 1024)
        val guiRules = listOf(
            AutoTagRuleEntity(name = "Videos", matchField = "EXT", matchPattern = "mp4, mkv", tagNames = "Video"),
            AutoTagRuleEntity(name = "Year", matchField = "NAME", matchPattern = "/01/", tagNames = "Ep1"),
            AutoTagRuleEntity(name = "Big", matchField = "SIZE_GT", matchPattern = "50", tagNames = "Large"),
            AutoTagRuleEntity(name = "Kb", matchField = "SIZE_GT", matchPattern = "1KB", tagNames = "NotTiny"),
            AutoTagRuleEntity(name = "Off", matchField = "EXT", matchPattern = "mkv", tagNames = "Nope", enabled = false),
            AutoTagRuleEntity(name = "Studio", matchField = "NAME_REGEX", matchPattern = """^\[([^\]]+)\]""", tagNames = "$1, Animated"),
            AutoTagRuleEntity(name = "PathYear", matchField = "PATH_REGEX", matchPattern = """/(202\d)/""", tagNames = "Y$1")
        )
        assertEquals(listOf("Video", "Ep1", "Large", "NotTiny", "StudioX", "Animated", "Y2026"), AutoTagEngine.evaluateRules(video, guiRules))
        assertEquals(emptyList<String>(), AutoTagEngine.evaluateRules(AutoTagFileContext("/tmp/tiny.bin", "tiny.bin", "application/octet-stream", 500L), guiRules))

        val script = """
            // Leading comment
            ext in ["mp4", "mkv"] && size > 50 MB -> #Video #Large // trailing comment
            parent contains "Screenshots" || name startsWith "IMG_" -> #Photo
            name matches "invoice_\\d+" && !ext == "tmp" -> #Finance
            name ~= /^\[([^\]]+)\]/ -> #$1 #Clip
            path contains '/DCIM/Camera' && name contains "a->b" -> #Arrow
            !(name ~= /(clip)/) || ext == "mp4" -> #NoLeak-$1
        """.trimIndent()
        assertNull(AutoTagEngine.validateScript(script))
        assertEquals(listOf("Video", "Large", "StudioX", "Clip", "NoLeak-\$1"), AutoTagEngine.evaluateScript(video, script))
        assertEquals(listOf("Photo", "NoLeak-\$1"), AutoTagEngine.evaluateScript(AutoTagFileContext("/sdcard/Pictures/Screenshots/shot.png", "shot.png", "image/png", 500_000L), script))
        assertEquals(listOf("Finance", "NoLeak-\$1"), AutoTagEngine.evaluateScript(AutoTagFileContext("/sdcard/Download/invoice_042.pdf", "invoice_042.pdf", "application/pdf", 12_000L), script))
        assertEquals(listOf("Arrow", "NoLeak-\$1"), AutoTagEngine.evaluateScript(AutoTagFileContext("/storage/emulated/0/DCIM/Camera/a->b_clip.mp4", "a->b_clip.mp4", "video/mp4", 25L * 1024 * 1024), script))

        assertNull(AutoTagEngine.validateRegex("""^\[([^\]]+)\]"""))
        assertNotNull(AutoTagEngine.validateRegex("[unclosed"))
        listOf("ext == \"pdf\"", "unknown == \"x\" -> #Bad", "ext == \"pdf\" -> ", "name ~= /[unclosed/ -> #Bad")
            .forEach { assertNotNull("Expected error for: $it", AutoTagEngine.validateScript(it)) }
    }

    @Test fun searchQueryParserTagBindingResolversAndMimeFormatting() {
        val hashOnly = SearchQueryParser.parse("#todo")
        assertEquals("todo", hashOnly.activeHashPrefix)
        assertEquals(listOf("todo"), hashOnly.tagOnlyTerms)
        assertTrue(hashOnly.fileTerms.isEmpty())
        assertTrue(SearchQueryParser.matches(fakeFile("todo_list.txt", "Archive"), hashOnly))
        assertTrue(SearchQueryParser.matches(fakeFile("notes.txt", "Archive"), hashOnly))
        assertTrue(SearchQueryParser.matchesTag("TODO", hashOnly))
        assertFalse(SearchQueryParser.matchesTag("Archive", hashOnly))

        val fileOnly = SearchQueryParser.parse("todo")
        assertTrue(SearchQueryParser.matches(fakeFile("todo_list.txt", "Archive"), fileOnly))
        assertFalse(SearchQueryParser.matches(fakeFile("notes.txt", "TODO"), fileOnly))
        assertTrue(SearchQueryParser.matchesTag("Archive", fileOnly))

        val compound = SearchQueryParser.parse("#todo report")
        assertNull(compound.activeHashPrefix)
        assertTrue(SearchQueryParser.matches(fakeFile("q4_report.pdf", "Finance"), compound))
        assertFalse(SearchQueryParser.matches(fakeFile("other.pdf", "TODO"), compound))
        assertTrue(SearchQueryParser.matchesTag("TODO", compound))
        assertFalse(SearchQueryParser.matchesTag("Finance", compound))
        assertEquals("report", SearchQueryParser.stripTrailingHashToken("report #to"))
        assertEquals("report", SearchQueryParser.stripTrailingHashToken("report #to "))
        assertEquals("", SearchQueryParser.stripTrailingHashToken("#to"))
        assertEquals("#to report", SearchQueryParser.stripTrailingHashToken("#to report"))
        assertTrue(SearchQueryParser.matches(fakeFile("Any.TXT"), SearchQueryParser.parse("   ")))

        val tags = listOf(
            TagItem(1L, "Intro", 0, timestampMs = 5_000L, pageIndex = 1, childPath = "a.txt"),
            TagItem(2L, "Focus", 0, timestampMs = 42_000L, pageIndex = 7, childPath = "dir/b.pdf")
        )
        assertEquals(5_000L, resolveActiveVideoFrameMs(tags) { true })
        assertEquals(42_000L, resolveActiveVideoFrameMs(tags) { it.id == 2L })
        assertEquals(1, resolveActivePdfPageIndex(tags) { true })
        assertEquals(7, resolveActivePdfPageIndex(tags) { it.name == "Focus" })
        assertEquals("a.txt", resolveActiveFolderChildPath(tags) { true })
        assertEquals("dir/b.pdf", resolveActiveFolderChildPath(tags) { it.id == 2L })
        assertNull(resolveActiveVideoFrameMs(tags) { false })

        assertEquals("512 B", MimeUtils.formatFileSize(512L))
        assertEquals("1.5 KB", MimeUtils.formatFileSize(1536L))
        assertEquals("2.0 MB", MimeUtils.formatFileSize(2L * 1024 * 1024))
        assertEquals("1.50 GB", MimeUtils.formatFileSize(1_610_612_736L))
        assertEquals("00:05", MimeUtils.formatTimestamp(5_900L))
        assertEquals("1:02:03", MimeUtils.formatTimestamp(3_723_000L))
        assertEquals("00:00", MimeUtils.formatTimestamp(-500L))
    }

    @Test fun tagSortingOrdersNamesColorGroupsHueTimestampsAndBucketKeys() {
        val red = 0xFFFF0000.toInt()
        val green = 0xFF00FF00.toInt()
        val blue = 0xFF0000FF.toInt()
        val groups = mapOf(
            2L to ColorGroupItem(id = 2, name = "Blue", colorArgb = blue, dynamicSlot = 0, sortOrder = 0),
            1L to ColorGroupItem(id = 1, name = "Red", colorArgb = red, dynamicSlot = 1, sortOrder = 1)
        )
        assertEquals(
            listOf("Alpha", "beta", "zebra"),
            TagSorting.sortTags(listOf(tag(1, "zebra"), tag(2, "beta"), tag(3, "Alpha")), TagSortOrder.NAME_ASC, emptyMap()).map { it.name }
        )
        val colorTags = listOf(
            tag(1, "aardvark"), tag(2, "alpha blue", blue), tag(3, "Z red", red),
            tag(4, "B in first group", groupId = 2), tag(5, "A in second group", groupId = 1),
            tag(6, "c green", green), tag(7, "a in first group", red, 2), tag(8, "b red", red), tag(9, "Bob")
        )
        assertEquals(
            listOf("a in first group", "B in first group", "A in second group", "b red", "Z red", "c green", "alpha blue", "aardvark", "Bob"),
            TagSorting.sortTags(colorTags, TagSortOrder.COLOR, groups).map { it.name }
        )
        val timed = listOf(
            tag(1, "zulu").copy(createdAt = 30, updatedAt = 10),
            tag(2, "Beta").copy(createdAt = 10, updatedAt = 40),
            tag(3, "alpha").copy(createdAt = 30, updatedAt = 40)
        )
        assertEquals(listOf("alpha", "zulu", "Beta"), TagSorting.sortTags(timed, TagSortOrder.CREATED_DESC, emptyMap()).map { it.name })
        assertEquals(listOf("alpha", "Beta", "zulu"), TagSorting.sortTags(timed, TagSortOrder.UPDATED_DESC, emptyMap()).map { it.name })
        val freq = listOf(
            tag(1, "zulu").copy(selectionCount = 3),
            tag(2, "Beta").copy(selectionCount = 1),
            tag(3, "alpha").copy(selectionCount = 3),
            tag(4, "gamma").copy(selectionCount = 5)
        )
        assertEquals(
            listOf("gamma", "alpha", "zulu", "Beta"),
            TagSorting.sortTags(freq, TagSortOrder.SELECTION_FREQ_DESC, emptyMap()).map { it.name }
        )
        assertEquals("group:2", TagSorting.colorBucketKey(tag(1, "G", red, 2), groups))
        assertEquals("argb:$red", TagSorting.colorBucketKey(tag(2, "D", red), groups))
        assertEquals("argb:$red", TagSorting.colorBucketKey(tag(3, "U", red, 99), groups))
        assertNull(TagSorting.colorBucketKey(tag(4, "None"), groups))
        assertNull(TagSorting.colorBucketKey(tag(5, "Empty", groupId = 99), groups))
    }

    @Test fun fileFingerprintAndExistenceTrackerRecoverMovedFilesAndTrackMutations() = runTest {
        val small = tempFolder.newFile("note.txt").apply { writeText("hello tasas") }
        val h1 = FileFingerprint.compute(small)
        assertTrue(h1.isNotEmpty() && h1 == FileFingerprint.compute(small))
        small.writeText("hello tasas!")
        assertNotEquals(h1, FileFingerprint.compute(small))

        val dir = tempFolder.newFolder("scan_root")
        val original = File(dir, "video.bin").apply { writeBytes(ByteArray(300 * 1024) { (it % 251).toByte() }) }
        val originalHash = FileFingerprint.compute(original)
        val originalSize = original.length()
        val moved = File(File(dir, "nested").apply { mkdirs() }, "renamed_video.bin")
        assertTrue(original.renameTo(moved))
        val matches = FileFingerprint.scanForMatches(dir, listOf(FingerprintTarget(42L, originalSize, originalHash)))
        assertEquals(mapOf(42L to moved.canonicalPath), matches.mapValues { it.value.canonicalPath })

        val tracker = FileExistenceTracker()
        val tracked = tempFolder.newFile("tracked.dat").apply { writeText("x") }
        assertFalse(tracker.isMissing(tracked.path))
        val v0 = tracker.version.value
        assertTrue(tracked.delete())
        assertFalse(tracker.isMissing(tracked.path))
        tracker.refreshAll()
        assertTrue(tracker.isMissing(tracked.path) && tracker.version.value > v0)
        val v1 = tracker.version.value
        tracked.writeText("recreated")
        tracker.putKnownExisting(tracked.path)
        assertTrue(!tracker.isMissing(tracked.path) && tracker.version.value > v1)
        val v2 = tracker.version.value
        tracker.invalidate(tracked.path)
        assertTrue(tracker.version.value > v2 && !tracker.isMissing(tracked.path))
    }

    private fun fakeFile(name: String, vararg tags: String) = FileItem(
        1L, "/tmp/$name", name, "text/plain", 100L, "abc", 0L, 0L,
        tags.mapIndexed { i, t -> TagItem(i + 1L, t, 0) }, isMissing = false
    )

    private fun tag(id: Long, name: String, color: Int = TagColorPalette.NO_COLOR, groupId: Long? = null) =
        TagItem(id = id, name = name, colorArgb = color, colorGroupId = groupId)
}
