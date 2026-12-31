package io.github.blindguesssenior.tasas.data.repository

data class ParsedSearchQuery(
    val tagOnlyTerms: List<String>,
    val fileTerms: List<String>,
    val activeHashPrefix: String?
)

/**
 * Parses a search query separating filename search from `#tag` chip filtering:
 * - `report` -> matches file display names only (tags are ignored)
 * - `#todo` -> filters the visible tag chips only (does not filter files directly)
 * - `#todo report` -> filters file names by `report` while filtering visible tag chips by `todo`
 * - trailing `#` or `#to` -> exposes [activeHashPrefix] so picking a chip strips the trailing token
 */
object SearchQueryParser {
    fun parse(raw: String): ParsedSearchQuery {
        val trimmedStart = raw.trimStart()
        val trailingHashPrefix = extractTrailingHashPrefix(raw)

        val tokens = trimmedStart
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }

        val tagTerms = mutableListOf<String>()
        val fileTerms = mutableListOf<String>()

        for (token in tokens) {
            if (token.startsWith("#")) {
                val term = token.drop(1)
                if (term.isNotEmpty()) {
                    tagTerms.add(term)
                }
            } else {
                fileTerms.add(token)
            }
        }

        return ParsedSearchQuery(
            tagOnlyTerms = tagTerms,
            fileTerms = fileTerms,
            activeHashPrefix = trailingHashPrefix
        )
    }

    /**
     * Matches file results against non-`#` filename terms only.
     * `#` tokens intentionally affect only the tag chip bar, not file matching.
     */
    fun matches(file: FileItem, parsed: ParsedSearchQuery): Boolean {
        return parsed.fileTerms.all { term ->
            file.displayName.contains(term, ignoreCase = true)
        }
    }

    /**
     * Matches tag chips in the search tag bar against `#` terms.
     */
    fun matchesTag(tagName: String, parsed: ParsedSearchQuery): Boolean {
        return parsed.tagOnlyTerms.all { term ->
            tagName.contains(term, ignoreCase = true)
        }
    }

    /**
     * Strips the trailing `#...` token after the user picks an autocomplete tag chip.
     */
    fun stripTrailingHashToken(raw: String): String {
        val trimmedEnd = raw.trimEnd()
        val idx = trimmedEnd.lastIndexOf('#')
        if (idx < 0) return raw
        val before = trimmedEnd.substring(0, idx)
        val after = trimmedEnd.substring(idx)
        return if (!after.contains(' ')) before.trimEnd() else raw
    }

    private fun extractTrailingHashPrefix(raw: String): String? {
        if (raw.endsWith(' ')) return null
        val lastToken = raw.substringAfterLast(' ', raw)
        return if (lastToken.startsWith('#')) lastToken.drop(1) else null
    }
}
