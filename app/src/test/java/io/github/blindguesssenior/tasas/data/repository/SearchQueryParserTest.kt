package io.github.blindguesssenior.tasas.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryParserTest {

    private fun fakeFile(name: String, vararg tags: String) = FileItem(
        id = 1L,
        filePath = "/tmp/$name",
        displayName = name,
        mimeType = "text/plain",
        sizeBytes = 100L,
        partialHash = "abc",
        lastModified = 0L,
        addedAt = 0L,
        tags = tags.mapIndexed { idx, t -> TagItem(idx.toLong() + 1, t, 0) },
        isMissing = false
    )

    @Test
    fun hashPrefixMatchesTagsOnlyIgnoringFilename() {
        val filenameOnlyMatch = fakeFile("todo_list.txt", "Archive")
        val tagMatch = fakeFile("notes.txt", "TODO")

        val parsed = SearchQueryParser.parse("#todo")
        assertFalse(SearchQueryParser.matches(filenameOnlyMatch, parsed))
        assertTrue(SearchQueryParser.matches(tagMatch, parsed))
        assertEquals("todo", parsed.activeHashPrefix)
    }

    @Test
    fun compoundHashTagAndGeneralTermWorksTogether() {
        val f1 = fakeFile("q4_report.pdf", "TODO", "Finance")
        val f2 = fakeFile("q4_report.pdf", "Finance")
        val f3 = fakeFile("other.pdf", "TODO")

        val parsed = SearchQueryParser.parse("#todo report")
        assertTrue(SearchQueryParser.matches(f1, parsed))
        assertFalse(SearchQueryParser.matches(f2, parsed))
        assertFalse(SearchQueryParser.matches(f3, parsed))
        assertNull(parsed.activeHashPrefix)
    }

    @Test
    fun stripTrailingHashTokenPreservesEarlierTerms() {
        assertEquals("report", SearchQueryParser.stripTrailingHashToken("report #to"))
        assertEquals("", SearchQueryParser.stripTrailingHashToken("#to"))
    }
}
