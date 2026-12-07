package io.github.blindguesssenior.tasas.data.repository

data class ParsedSearchQuery(
    val tagOnlyTerms: List<String>,
    val generalTerms: List<String>,
    val activeHashPrefix: String?
)

/**
 * Parses a search query supporting `#tag` syntax:
 * - `#todo` -> matches tags only (filenames are ignored for this token)
 * - `report` -> matches either filename or tag name
 * - `#todo report` -> compound search requiring both
 * - trailing `#` or `#to` -> exposes [activeHashPrefix] for tag autocomplete
 */
object SearchQueryParser {
    fun parse(raw: String): ParsedSearchQuery {
        val trimmedStart = raw.trimStart()
        val trailingHashPrefix = extractTrailingHashPrefix(raw)

        val tokens = trimmedStart
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }

        val tagTerms = mutableListOf<String>()
        val generalTerms = mutableListOf<String>()

        for (token in tokens) {
            if (token.startsWith("#")) {
                val term = token.drop(1)
                if (term.isNotEmpty()) {
                    tagTerms.add(term)
                }
            } else {
                generalTerms.add(token)
            }
        }

        return ParsedSearchQuery(
            tagOnlyTerms = tagTerms,
            generalTerms = generalTerms,
            activeHashPrefix = trailingHashPrefix
        )
    }

    fun matches(file: FileItem, parsed: ParsedSearchQuery): Boolean {
        val tagNames = file.tags.map { it.name }

        val matchesHashTags = parsed.tagOnlyTerms.all { term ->
            tagNames.any { it.contains(term, ignoreCase = true) }
        }
        if (!matchesHashTags) return false

        return parsed.generalTerms.all { term ->
            file.displayName.contains(term, ignoreCase = true) ||
                tagNames.any { it.contains(term, ignoreCase = true) }
        }
    }

    /**
     * Strips the trailing `#...` token after the user picks an autocomplete tag chip.
     */
    fun stripTrailingHashToken(raw: String): String {
        val idx = raw.lastIndexOf('#')
        if (idx < 0) return raw
        val before = raw.substring(0, idx)
        val after = raw.substring(idx)
        return if (!after.contains(' ')) before.trimEnd() else raw
    }

    private fun extractTrailingHashPrefix(raw: String): String? {
        if (raw.endsWith(' ')) return null
        val lastToken = raw.substringAfterLast(' ', raw)
        return if (lastToken.startsWith('#')) lastToken.drop(1) else null
    }
}
