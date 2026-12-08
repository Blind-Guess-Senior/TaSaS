package io.github.blindguesssenior.tasas.data.automation

import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AutoTagEngineTest {

    @Test
    fun guiRulesMatchExtNameAndSize() {
        val video = AutoTagFileContext(
            filePath = "/storage/emulated/0/Movies/vacation_2026.mkv",
            displayName = "vacation_2026.mkv",
            mimeType = "video/x-matroska",
            sizeBytes = 150L * 1024 * 1024
        )
        val rules = listOf(
            AutoTagRuleEntity(name = "Videos", matchField = "EXT", matchPattern = "mp4, mkv", tagNames = "Video"),
            AutoTagRuleEntity(name = "Year", matchField = "NAME", matchPattern = "/202[56]/", tagNames = "2026"),
            AutoTagRuleEntity(name = "Big", matchField = "SIZE_GT", matchPattern = "100MB", tagNames = "Large"),
            AutoTagRuleEntity(name = "Disabled", matchField = "EXT", matchPattern = "mkv", tagNames = "Nope", enabled = false)
        )

        assertEquals(listOf("Video", "2026", "Large"), AutoTagEngine.evaluateRules(video, rules))
    }

    @Test
    fun dslScriptSupportsBooleanOpsListsRegexAndSizeLiterals() {
        val script = """
            // Tag large videos
            ext in ["mp4", "mkv"] && size > 50MB -> #Video #Large
            parent contains "Screenshots" || name startsWith "IMG_" -> #Photo
            name matches "invoice_\\d+" && !ext == "tmp" -> #Finance
        """.trimIndent()

        assertNull(AutoTagEngine.validateScript(script))

        val f1 = AutoTagFileContext("/sdcard/Movies/clip.mkv", "clip.mkv", "video/x-matroska", 80L * 1024 * 1024)
        assertEquals(listOf("Video", "Large"), AutoTagEngine.evaluateScript(f1, script))

        val f2 = AutoTagFileContext("/sdcard/Pictures/Screenshots/shot.png", "shot.png", "image/png", 500_000L)
        assertEquals(listOf("Photo"), AutoTagEngine.evaluateScript(f2, script))

        val f3 = AutoTagFileContext("/sdcard/Download/invoice_042.pdf", "invoice_042.pdf", "application/pdf", 12_000L)
        assertEquals(listOf("Finance"), AutoTagEngine.evaluateScript(f3, script))
    }

    @Test
    fun regexRulesAndCaptureGroupExpansionWork() {
        val clip = AutoTagFileContext(
            filePath = "/storage/emulated/0/Videos/2026/[StudioX] episode_01.mp4",
            displayName = "[StudioX] episode_01.mp4",
            mimeType = "video/mp4",
            sizeBytes = 20L * 1024 * 1024
        )
        val guiRules = listOf(
            AutoTagRuleEntity(
                name = "Extract studio",
                matchField = "NAME_REGEX",
                matchPattern = """^\[([^\]]+)\]""",
                tagNames = "$1, Animated"
            ),
            AutoTagRuleEntity(
                name = "Year from path",
                matchField = "PATH_REGEX",
                matchPattern = """/(202\d)/""",
                tagNames = "Y$1"
            )
        )
        assertEquals(listOf("StudioX", "Animated", "Y2026"), AutoTagEngine.evaluateRules(clip, guiRules))

        val dsl = """
            ext in [mp4, mkv] && name ~= /^\[([^\]]+)\]/ -> #$1 #Clip
        """.trimIndent()
        assertNull(AutoTagEngine.validateScript(dsl))
        assertEquals(listOf("StudioX", "Clip"), AutoTagEngine.evaluateScript(clip, dsl))

        assertNull(AutoTagEngine.validateRegex("""^\[([^\]]+)\]"""))
        assertNotNull(AutoTagEngine.validateRegex("[unclosed"))
    }

    @Test
    fun dslValidatorDetectsSyntaxErrors() {
        assertNotNull(AutoTagEngine.validateScript("ext == \"pdf\""))
        assertNotNull(AutoTagEngine.validateScript("unknown == \"x\" -> #Bad"))
        assertNotNull(AutoTagEngine.validateScript("ext == \"pdf\" -> "))
    }
}
