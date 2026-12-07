package io.github.blindguesssenior.tasas.data.fingerprint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileFingerprintTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun smallFileProducesDeterministicHashAndDetectsChange() {
        val file = tempFolder.newFile("note.txt")
        file.writeText("hello tasas")
        val h1 = FileFingerprint.compute(file)
        val h2 = FileFingerprint.compute(file)
        assertTrue(h1.isNotEmpty())
        assertEquals(h1, h2)

        file.writeText("hello tasas!")
        val h3 = FileFingerprint.compute(file)
        assertNotEquals(h1, h3)
    }

    @Test
    fun largeFileUsesPartialSlicesAndRecoversMovedFile() {
        val dir = tempFolder.newFolder("scan_root")
        val sub = File(dir, "nested").apply { mkdirs() }
        val original = File(dir, "video.bin")
        val bytes = ByteArray(300 * 1024) { idx -> (idx % 251).toByte() }
        original.writeBytes(bytes)

        val originalHash = FileFingerprint.compute(original)
        val originalSize = original.length()

        // Simulate external rename + move into nested folder
        val moved = File(sub, "renamed_video.bin")
        assertTrue(original.renameTo(moved))

        val matches = FileFingerprint.scanForMatches(
            rootDir = dir,
            targets = listOf(FingerprintTarget(fileId = 42L, sizeBytes = originalSize, partialHash = originalHash))
        )

        assertEquals(1, matches.size)
        assertEquals(moved.canonicalPath, matches[42L]?.canonicalPath)
    }
}
