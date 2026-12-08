package io.github.blindguesssenior.tasas.data.automation

import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import java.io.File

data class AutoTagFileContext(
    val filePath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
) {
    val ext: String = displayName.substringAfterLast('.', "").lowercase()
    val parent: String = File(filePath).parentFile?.name.orEmpty()
}

enum class GuiMatchField(val code: String) {
    EXT("EXT"),
    NAME("NAME"),
    NAME_REGEX("NAME_REGEX"),
    PATH("PATH"),
    PATH_REGEX("PATH_REGEX"),
    MIME("MIME"),
    SIZE_GT("SIZE_GT");

    companion object {
        fun fromCode(code: String): GuiMatchField =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EXT
    }
}

/**
 * Pure-Kotlin auto-tagging engine supporting:
 * 1. Predefined GUI rules (extension, filename, path, MIME prefix, size threshold)
 * 2. Unix-style declarative DSL scripts:
 *    `<condition> -> #tag1 #tag2`
 *
 * Variables: `name`, `ext`, `path`, `parent`, `mime`, `size` (bytes; supports `KB`, `MB`, `GB`)
 * Operators: `&&`, `||`, `!`, `( ... )`, `==`, `!=`, `contains`, `startsWith`, `endsWith`,
 *            `matches` (regex), `in ["a", "b"]`, `>`, `>=`, `<`, `<=`
 */
object AutoTagEngine {

    fun evaluateRules(file: AutoTagFileContext, rules: List<AutoTagRuleEntity>): List<String> {
        val result = linkedSetOf<String>()
        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.isScript) {
                result.addAll(evaluateScript(file, rule.scriptBody))
            } else {
                val matchGroups = matchGuiRule(file, rule)
                if (matchGroups != null) {
                    result.addAll(expandTagTemplates(parseTagList(rule.tagNames), matchGroups))
                }
            }
        }
        return result.toList()
    }

    fun evaluateScript(file: AutoTagFileContext, script: String): List<String> {
        val tags = linkedSetOf<String>()
        script.lineSequence().forEach { rawLine ->
            val line = stripComment(rawLine).trim()
            if (line.isEmpty()) return@forEach
            val arrowIdx = line.indexOf("->")
            if (arrowIdx < 0) return@forEach
            val exprText = line.substring(0, arrowIdx).trim()
            val rhsText = line.substring(arrowIdx + 2).trim()
            if (exprText.isEmpty() || rhsText.isEmpty()) return@forEach
            var captures: List<String> = emptyList()
            val matched = runCatching {
                val parser = DslParser(tokenize(exprText), file)
                val ok = parser.parseOr()
                captures = parser.lastCaptures
                ok
            }.getOrDefault(false)
            if (matched) {
                tags.addAll(expandTagTemplates(parseTagList(rhsText), captures))
            }
        }
        return tags.toList()
    }

    fun validateRegex(pattern: String): String? {
        if (pattern.isBlank()) return "Empty pattern"
        return runCatching {
            Regex(pattern, RegexOption.IGNORE_CASE)
            null
        }.getOrElse { it.message?.lineSequence()?.firstOrNull() ?: "Invalid regex" }
    }

    /**
     * Validates script syntax. Returns `null` if valid, or a concise error message with line number.
     */
    fun validateScript(script: String): String? {
        val dummy = AutoTagFileContext("/tmp/sample.pdf", "sample.pdf", "application/pdf", 1024L)
        script.lines().forEachIndexed { idx, rawLine ->
            val line = stripComment(rawLine).trim()
            if (line.isEmpty()) return@forEachIndexed
            val arrowIdx = line.indexOf("->")
            if (arrowIdx < 0) return "Line ${idx + 1}: missing '->'"
            val exprText = line.substring(0, arrowIdx).trim()
            val rhsText = line.substring(arrowIdx + 2).trim()
            if (exprText.isEmpty()) return "Line ${idx + 1}: empty condition"
            if (parseTagList(rhsText).isEmpty()) return "Line ${idx + 1}: no target tags after '->'"
            val err = runCatching {
                val parser = DslParser(tokenize(exprText), dummy)
                parser.parseOr()
                parser.expectEnd()
                null
            }.getOrElse { it.message ?: "syntax error" }
            if (err != null) return "Line ${idx + 1}: $err"
        }
        return null
    }

    fun parseSizeBytes(raw: String): Long? {
        val s = raw.trim().uppercase()
        if (s.isEmpty()) return null
        val match = Regex("^(\\d+(?:\\.\\d+)?)\\s*(B|KB|K|MB|M|GB|G)?$").matchEntire(s) ?: return null
        val num = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2]
        val mult = when (unit) {
            "KB", "K" -> 1024.0
            "MB", "M" -> 1024.0 * 1024.0
            "GB", "G" -> 1024.0 * 1024.0 * 1024.0
            else -> 1.0
        }
        return (num * mult).toLong()
    }

    fun parseTagList(raw: String): List<String> {
        return raw.split(Regex("[,\\s]+"))
            .map { it.trim().removePrefix("#") }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun expandTagTemplates(templates: List<String>, captures: List<String>): List<String> {
        val placeholderRegex = Regex("\\$(\\d+)")
        return templates.mapNotNull { template ->
            val expanded = if (captures.isNotEmpty() && template.contains('$')) {
                placeholderRegex.replace(template) { m ->
                    val idx = m.groupValues[1].toIntOrNull() ?: return@replace m.value
                    captures.getOrNull(idx)?.trim().orEmpty()
                }
            } else {
                template
            }
            expanded.trim().takeIf { it.isNotEmpty() }
        }.distinct()
    }

    /**
     * Returns capture groups (empty list for non-regex match) when matched, or `null` when not matched.
     */
    private fun matchGuiRule(file: AutoTagFileContext, rule: AutoTagRuleEntity): List<String>? {
        val pattern = rule.matchPattern.trim()
        if (pattern.isEmpty()) return null
        return when (GuiMatchField.fromCode(rule.matchField)) {
            GuiMatchField.EXT -> {
                val exts = pattern.split(Regex("[,\\s]+"))
                    .map { it.trim().removePrefix(".").lowercase() }
                    .filter { it.isNotEmpty() }
                if (file.ext in exts) emptyList() else null
            }

            GuiMatchField.NAME -> {
                if (pattern.length >= 2 && pattern.startsWith("/") && pattern.endsWith("/")) {
                    runCatching {
                        Regex(pattern.substring(1, pattern.length - 1), RegexOption.IGNORE_CASE)
                            .find(file.displayName)?.groupValues
                    }.getOrNull()
                } else {
                    if (file.displayName.contains(pattern, ignoreCase = true)) emptyList() else null
                }
            }

            GuiMatchField.NAME_REGEX -> runCatching {
                Regex(pattern, RegexOption.IGNORE_CASE).find(file.displayName)?.groupValues
            }.getOrNull()

            GuiMatchField.PATH -> {
                if (file.filePath.contains(pattern, ignoreCase = true)) emptyList() else null
            }

            GuiMatchField.PATH_REGEX -> runCatching {
                Regex(pattern, RegexOption.IGNORE_CASE).find(file.filePath)?.groupValues
            }.getOrNull()

            GuiMatchField.MIME -> {
                if (file.mimeType.startsWith(pattern, ignoreCase = true)) emptyList() else null
            }

            GuiMatchField.SIZE_GT -> {
                val threshold = parseSizeBytes(pattern) ?: return null
                if (file.sizeBytes > threshold) emptyList() else null
            }
        }
    }

    private fun stripComment(line: String): String {
        var inQuotes = false
        var inRegex = false
        for (i in 0 until line.length - 1) {
            val ch = line[i]
            if (!inRegex && ch == '"') inQuotes = !inQuotes
            if (!inQuotes && ch == '/' && line[i + 1] == '/' && !inRegex) {
                return line.substring(0, i)
            }
            if (!inQuotes && ch == '/' && (i == 0 || line[i - 1] != '\\')) {
                inRegex = !inRegex
            }
        }
        return line
    }

    // --- Minimal Tokenizer & Recursive-Descent Parser ---

    private sealed interface Token {
        data class Ident(val value: String) : Token
        data class Str(val value: String) : Token
        data class Num(val value: Long) : Token
        data class Op(val value: String) : Token
        data object LParen : Token
        data object RParen : Token
        data object LBracket : Token
        data object RBracket : Token
        data object Comma : Token
    }

    private fun tokenize(input: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                c.isWhitespace() -> i++
                c == '(' -> { tokens.add(Token.LParen); i++ }
                c == ')' -> { tokens.add(Token.RParen); i++ }
                c == '[' -> { tokens.add(Token.LBracket); i++ }
                c == ']' -> { tokens.add(Token.RBracket); i++ }
                c == ',' -> { tokens.add(Token.Comma); i++ }
                c == '"' || c == '\'' -> {
                    val quote = c
                    i++
                    val sb = StringBuilder()
                    while (i < input.length && input[i] != quote) {
                        if (input[i] == '\\' && i + 1 < input.length) {
                            i++
                        }
                        sb.append(input[i])
                        i++
                    }
                    require(i < input.length) { "unterminated string" }
                    i++
                    tokens.add(Token.Str(sb.toString()))
                }
                c == '/' -> {
                    i++
                    val sb = StringBuilder()
                    while (i < input.length && input[i] != '/') {
                        if (input[i] == '\\' && i + 1 < input.length) {
                            if (input[i + 1] == '/') {
                                sb.append('/')
                                i += 2
                                continue
                            } else {
                                sb.append('\\')
                                sb.append(input[i + 1])
                                i += 2
                                continue
                            }
                        }
                        sb.append(input[i])
                        i++
                    }
                    require(i < input.length) { "unterminated regex literal" }
                    i++
                    tokens.add(Token.Str(sb.toString()))
                }
                i + 1 < input.length && input.substring(i, i + 2) in setOf("&&", "||", "==", "!=", ">=", "<=", "~=") -> {
                    tokens.add(Token.Op(input.substring(i, i + 2)))
                    i += 2
                }
                c in setOf('!', '>', '<') -> {
                    tokens.add(Token.Op(c.toString()))
                    i++
                }
                c.isDigit() -> {
                    val start = i
                    while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '.')) i++
                    val raw = input.substring(start, i)
                    val parsed = parseSizeBytes(raw) ?: error("invalid number '$raw'")
                    tokens.add(Token.Num(parsed))
                }
                c.isLetter() || c == '_' -> {
                    val start = i
                    while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_')) i++
                    tokens.add(Token.Ident(input.substring(start, i)))
                }
                else -> error("unexpected character '$c'")
            }
        }
        return tokens
    }

    private class DslParser(
        private val tokens: List<Token>,
        private val file: AutoTagFileContext
    ) {
        private var pos = 0
        var lastCaptures: List<String> = emptyList()
            private set

        fun expectEnd() {
            require(pos == tokens.size) { "unexpected token '${tokens[pos]}'" }
        }

        fun parseOr(): Boolean {
            var left = parseAnd()
            while (matchOp("||")) {
                val right = parseAnd()
                left = left || right
            }
            return left
        }

        private fun parseAnd(): Boolean {
            var left = parseUnary()
            while (matchOp("&&")) {
                val right = parseUnary()
                left = left && right
            }
            return left
        }

        private fun parseUnary(): Boolean {
            if (matchOp("!")) {
                return !parseUnary()
            }
            if (peek() is Token.LParen) {
                pos++
                val inner = parseOr()
                require(peek() is Token.RParen) { "expected ')'" }
                pos++
                return inner
            }
            return parseComparison()
        }

        private fun parseComparison(): Boolean {
            val fieldTok = next() as? Token.Ident ?: error("expected field name")
            val field = fieldTok.value.lowercase()
            if (field == "true") return true
            if (field == "false") return false

            val opTok = next()
            val op = when (opTok) {
                is Token.Op -> opTok.value
                is Token.Ident -> opTok.value.lowercase()
                else -> error("expected operator after '$field'")
            }

            if (field == "size") {
                val rhs = (next() as? Token.Num)?.value ?: error("expected size/number after '$op'")
                return when (op) {
                    "==" -> file.sizeBytes == rhs
                    "!=" -> file.sizeBytes != rhs
                    ">" -> file.sizeBytes > rhs
                    ">=" -> file.sizeBytes >= rhs
                    "<" -> file.sizeBytes < rhs
                    "<=" -> file.sizeBytes <= rhs
                    else -> error("unsupported operator '$op' for size")
                }
            }

            val lhs = when (field) {
                "name" -> file.displayName
                "ext" -> file.ext
                "path" -> file.filePath
                "parent" -> file.parent
                "mime" -> file.mimeType
                else -> error("unknown field '$field'")
            }

            if (op == "in") {
                require(next() is Token.LBracket) { "expected '[' after 'in'" }
                val items = mutableListOf<String>()
                if (peek() !is Token.RBracket) {
                    while (true) {
                        val itemVal = when (val tok = next()) {
                            is Token.Str -> tok.value
                            is Token.Ident -> tok.value
                            else -> error("expected string in list")
                        }
                        items.add(itemVal)
                        if (peek() is Token.Comma) {
                            pos++
                        } else {
                            break
                        }
                    }
                }
                require(next() is Token.RBracket) { "expected ']'" }
                return items.any { lhs.equals(it, ignoreCase = true) }
            }

            val rhs = (next() as? Token.Str)?.value ?: error("expected string or /regex/ after '$op'")
            return when (op) {
                "==" -> lhs.equals(rhs, ignoreCase = true)
                "!=" -> !lhs.equals(rhs, ignoreCase = true)
                "contains" -> lhs.contains(rhs, ignoreCase = true)
                "startswith" -> lhs.startsWith(rhs, ignoreCase = true)
                "endswith" -> lhs.endsWith(rhs, ignoreCase = true)
                "matches", "~=" -> {
                    val m = Regex(rhs, RegexOption.IGNORE_CASE).find(lhs)
                    if (m != null) {
                        lastCaptures = m.groupValues
                        true
                    } else {
                        false
                    }
                }
                else -> error("unsupported operator '$op'")
            }
        }

        private fun peek(): Token? = tokens.getOrNull(pos)
        private fun next(): Token = tokens.getOrNull(pos++) ?: error("unexpected end of expression")
        private fun matchOp(symbol: String): Boolean {
            val tok = peek()
            if (tok is Token.Op && tok.value == symbol) {
                pos++
                return true
            }
            return false
        }
    }
}
