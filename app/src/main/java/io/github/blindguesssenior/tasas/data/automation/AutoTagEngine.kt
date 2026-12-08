package io.github.blindguesssenior.tasas.data.automation

import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import java.io.File
import java.util.Locale

data class AutoTagFileContext(
    val filePath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
) {
    val ext: String = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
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
 *            `matches` / `~=` (regex), `in ["a", "b"]`, `>`, `>=`, `<`, `<=`
 */
object AutoTagEngine {

    private const val BYTES_PER_MB = 1024.0 * 1024.0
    private val PLACEHOLDER_REGEX = Regex("\\$(\\d+)")
    private val SIZE_REGEX = Regex("^(\\d+(?:\\.\\d+)?)\\s*(B|KB|K|MB|M|GB|G)?$")
    private val TAG_SPLIT_REGEX = Regex("[,\\s]+")

    /**
     * Pre-compiled batch of enabled rules so regexes and DSL scripts are parsed once
     * rather than per file during bulk imports / workspace-wide application.
     */
    class CompiledRules internal constructor(
        private val evaluators: List<(AutoTagFileContext) -> List<String>>
    ) {
        fun evaluate(file: AutoTagFileContext): List<String> {
            if (evaluators.isEmpty()) return emptyList()
            val result = linkedSetOf<String>()
            for (eval in evaluators) {
                result.addAll(eval(file))
            }
            return result.toList()
        }
    }

    fun compileRules(rules: List<AutoTagRuleEntity>): CompiledRules {
        val evaluators = mutableListOf<(AutoTagFileContext) -> List<String>>()
        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.isScript) {
                val compiledLines = compileScriptLines(rule.scriptBody)
                if (compiledLines.isNotEmpty()) {
                    evaluators.add { file -> evaluateCompiledScript(file, compiledLines) }
                }
            } else {
                compileGuiRule(rule)?.let { evaluators.add(it) }
            }
        }
        return CompiledRules(evaluators)
    }

    fun evaluateRules(file: AutoTagFileContext, rules: List<AutoTagRuleEntity>): List<String> {
        return compileRules(rules).evaluate(file)
    }

    fun evaluateScript(file: AutoTagFileContext, script: String): List<String> {
        return evaluateCompiledScript(file, compileScriptLines(script))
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
        script.lines().forEachIndexed { idx, rawLine ->
            val line = stripComment(rawLine).trim()
            if (line.isEmpty()) return@forEachIndexed
            val arrowIdx = findArrowIndex(line)
            if (arrowIdx < 0) return "Line ${idx + 1}: missing '->'"
            val exprText = line.substring(0, arrowIdx).trim()
            val rhsText = line.substring(arrowIdx + 2).trim()
            if (exprText.isEmpty()) return "Line ${idx + 1}: empty condition"
            if (parseTagList(rhsText).isEmpty()) return "Line ${idx + 1}: no target tags after '->'"
            val err = runCatching {
                val parser = DslParser(tokenize(exprText))
                parser.parseOr()
                parser.expectEnd()
                null
            }.getOrElse { it.message ?: "syntax error" }
            if (err != null) return "Line ${idx + 1}: $err"
        }
        return null
    }

    /**
     * Parses a size literal such as `"50MB"`, `"512KB"`, `"1.5 GB"`, or `"1024"`.
     * When [defaultToMb] is true (used by the GUI "Size over (MB)" field), unitless numbers
     * like `"50"` are interpreted as megabytes; explicit units like `"500KB"` or `"100MB"`
     * are still honored.
     */
    fun parseSizeBytes(raw: String, defaultToMb: Boolean = false): Long? {
        val s = raw.trim().uppercase(Locale.ROOT)
        if (s.isEmpty()) return null
        val match = SIZE_REGEX.matchEntire(s) ?: return null
        val num = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2]
        val mult = when (unit) {
            "B" -> 1.0
            "KB", "K" -> 1024.0
            "MB", "M" -> BYTES_PER_MB
            "GB", "G" -> 1024.0 * BYTES_PER_MB
            else -> if (defaultToMb) BYTES_PER_MB else 1.0
        }
        return (num * mult).toLong()
    }

    fun parseTagList(raw: String): List<String> {
        return raw.split(TAG_SPLIT_REGEX)
            .map { it.trim().removePrefix("#") }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun expandTagTemplates(templates: List<String>, captures: List<String>): List<String> {
        return templates.mapNotNull { template ->
            val expanded = if (captures.isNotEmpty() && template.contains('$')) {
                PLACEHOLDER_REGEX.replace(template) { m ->
                    val idx = m.groupValues[1].toIntOrNull() ?: return@replace m.value
                    captures.getOrNull(idx)?.trim().orEmpty()
                }
            } else {
                template
            }
            expanded.trim().takeIf { it.isNotEmpty() }
        }.distinct()
    }

    private fun compileGuiRule(rule: AutoTagRuleEntity): ((AutoTagFileContext) -> List<String>)? {
        val pattern = rule.matchPattern.trim()
        if (pattern.isEmpty()) return null
        val templates = parseTagList(rule.tagNames)
        if (templates.isEmpty()) return null

        return when (GuiMatchField.fromCode(rule.matchField)) {
            GuiMatchField.EXT -> {
                val exts = pattern.split(TAG_SPLIT_REGEX)
                    .map { it.trim().removePrefix(".").lowercase(Locale.ROOT) }
                    .filter { it.isNotEmpty() }
                    .toSet()
                if (exts.isEmpty()) null else { file ->
                    if (file.ext in exts) templates else emptyList()
                }
            }

            GuiMatchField.NAME -> {
                if (pattern.length >= 2 && pattern.startsWith("/") && pattern.endsWith("/")) {
                    val regex = runCatching {
                        Regex(pattern.substring(1, pattern.length - 1), RegexOption.IGNORE_CASE)
                    }.getOrNull() ?: return null
                    { file ->
                        val m = regex.find(file.displayName)
                        if (m != null) expandTagTemplates(templates, m.groupValues) else emptyList()
                    }
                } else {
                    { file ->
                        if (file.displayName.contains(pattern, ignoreCase = true)) templates else emptyList()
                    }
                }
            }

            GuiMatchField.NAME_REGEX -> {
                val regex = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull() ?: return null
                { file ->
                    val m = regex.find(file.displayName)
                    if (m != null) expandTagTemplates(templates, m.groupValues) else emptyList()
                }
            }

            GuiMatchField.PATH -> { file ->
                if (file.filePath.contains(pattern, ignoreCase = true)) templates else emptyList()
            }

            GuiMatchField.PATH_REGEX -> {
                val regex = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull() ?: return null
                { file ->
                    val m = regex.find(file.filePath)
                    if (m != null) expandTagTemplates(templates, m.groupValues) else emptyList()
                }
            }

            GuiMatchField.MIME -> { file ->
                if (file.mimeType.startsWith(pattern, ignoreCase = true)) templates else emptyList()
            }

            GuiMatchField.SIZE_GT -> {
                val threshold = parseSizeBytes(pattern, defaultToMb = true) ?: return null
                { file ->
                    if (file.sizeBytes > threshold) templates else emptyList()
                }
            }
        }
    }

    private data class CompiledScriptLine(
        val expr: Expr,
        val tagTemplates: List<String>
    )

    private fun compileScriptLines(script: String): List<CompiledScriptLine> {
        val compiled = mutableListOf<CompiledScriptLine>()
        script.lineSequence().forEach { rawLine ->
            val line = stripComment(rawLine).trim()
            if (line.isEmpty()) return@forEach
            val arrowIdx = findArrowIndex(line)
            if (arrowIdx < 0) return@forEach
            val exprText = line.substring(0, arrowIdx).trim()
            val rhsText = line.substring(arrowIdx + 2).trim()
            val templates = parseTagList(rhsText)
            if (exprText.isEmpty() || templates.isEmpty()) return@forEach
            val expr = runCatching {
                val parser = DslParser(tokenize(exprText))
                val parsed = parser.parseOr()
                parser.expectEnd()
                parsed
            }.getOrNull() ?: return@forEach
            compiled.add(CompiledScriptLine(expr, templates))
        }
        return compiled
    }

    private fun evaluateCompiledScript(
        file: AutoTagFileContext,
        lines: List<CompiledScriptLine>
    ): List<String> {
        if (lines.isEmpty()) return emptyList()
        val tags = linkedSetOf<String>()
        for (line in lines) {
            val result = evalExpr(line.expr, file)
            if (result.matched) {
                tags.addAll(expandTagTemplates(line.tagTemplates, result.captures))
            }
        }
        return tags.toList()
    }

    /**
     * Strips trailing `//` comments while respecting double quotes, single quotes,
     * escaped characters, and `/regex/` literals.
     */
    private fun stripComment(line: String): String {
        var quoteChar: Char? = null
        var inRegex = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (quoteChar != null) {
                if (ch == '\\' && i + 1 < line.length) {
                    i += 2
                    continue
                }
                if (ch == quoteChar) {
                    quoteChar = null
                }
                i++
                continue
            }
            if (inRegex) {
                if (ch == '\\' && i + 1 < line.length) {
                    i += 2
                    continue
                }
                if (ch == '/') {
                    inRegex = false
                }
                i++
                continue
            }
            when {
                ch == '"' || ch == '\'' -> {
                    quoteChar = ch
                    i++
                }
                ch == '/' && i + 1 < line.length && line[i + 1] == '/' -> {
                    return line.substring(0, i)
                }
                ch == '/' -> {
                    inRegex = true
                    i++
                }
                else -> i++
            }
        }
        return line
    }

    /**
     * Finds the first `->` separator outside string and `/regex/` literals.
     */
    private fun findArrowIndex(line: String): Int {
        var quoteChar: Char? = null
        var inRegex = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (quoteChar != null) {
                if (ch == '\\' && i + 1 < line.length) {
                    i += 2
                    continue
                }
                if (ch == quoteChar) quoteChar = null
                i++
                continue
            }
            if (inRegex) {
                if (ch == '\\' && i + 1 < line.length) {
                    i += 2
                    continue
                }
                if (ch == '/') inRegex = false
                i++
                continue
            }
            when {
                ch == '"' || ch == '\'' -> {
                    quoteChar = ch
                    i++
                }
                ch == '/' -> {
                    inRegex = true
                    i++
                }
                ch == '-' && i + 1 < line.length && line[i + 1] == '>' -> {
                    return i
                }
                else -> i++
            }
        }
        return -1
    }

    // --- AST & Short-Circuiting Evaluator ---

    private data class EvalResult(
        val matched: Boolean,
        val captures: List<String> = emptyList()
    )

    private sealed interface Expr {
        data class BoolLit(val value: Boolean) : Expr
        data class Not(val inner: Expr) : Expr
        data class And(val left: Expr, val right: Expr) : Expr
        data class Or(val left: Expr, val right: Expr) : Expr
        data class SizeCmp(val op: String, val rhs: Long) : Expr
        data class StrIn(val field: String, val items: List<String>) : Expr
        data class StrCmp(val field: String, val op: String, val rhs: String) : Expr
        data class RegexMatch(val field: String, val regex: Regex) : Expr
    }

    private fun evalExpr(expr: Expr, file: AutoTagFileContext): EvalResult {
        return when (expr) {
            is Expr.BoolLit -> EvalResult(expr.value)
            is Expr.Not -> {
                val inner = evalExpr(expr.inner, file)
                // Negated subexpressions do not export capture groups
                EvalResult(!inner.matched)
            }
            is Expr.And -> {
                val left = evalExpr(expr.left, file)
                if (!left.matched) return EvalResult(false)
                val right = evalExpr(expr.right, file)
                if (!right.matched) return EvalResult(false)
                EvalResult(true, right.captures.ifEmpty { left.captures })
            }
            is Expr.Or -> {
                val left = evalExpr(expr.left, file)
                if (left.matched) return left
                evalExpr(expr.right, file)
            }
            is Expr.SizeCmp -> {
                val ok = when (expr.op) {
                    "==" -> file.sizeBytes == expr.rhs
                    "!=" -> file.sizeBytes != expr.rhs
                    ">" -> file.sizeBytes > expr.rhs
                    ">=" -> file.sizeBytes >= expr.rhs
                    "<" -> file.sizeBytes < expr.rhs
                    "<=" -> file.sizeBytes <= expr.rhs
                    else -> false
                }
                EvalResult(ok)
            }
            is Expr.StrIn -> {
                val lhs = readField(expr.field, file)
                EvalResult(expr.items.any { lhs.equals(it, ignoreCase = true) })
            }
            is Expr.StrCmp -> {
                val lhs = readField(expr.field, file)
                val ok = when (expr.op) {
                    "==" -> lhs.equals(expr.rhs, ignoreCase = true)
                    "!=" -> !lhs.equals(expr.rhs, ignoreCase = true)
                    "contains" -> lhs.contains(expr.rhs, ignoreCase = true)
                    "startswith" -> lhs.startsWith(expr.rhs, ignoreCase = true)
                    "endswith" -> lhs.endsWith(expr.rhs, ignoreCase = true)
                    else -> false
                }
                EvalResult(ok)
            }
            is Expr.RegexMatch -> {
                val lhs = readField(expr.field, file)
                val m = expr.regex.find(lhs)
                if (m != null) EvalResult(true, m.groupValues) else EvalResult(false)
            }
        }
    }

    private fun readField(field: String, file: AutoTagFileContext): String = when (field) {
        "name" -> file.displayName
        "ext" -> file.ext
        "path" -> file.filePath
        "parent" -> file.parent
        "mime" -> file.mimeType
        else -> ""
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
                    while (i < input.length && (input[i].isDigit() || input[i] == '.')) i++
                    val numEnd = i
                    // Allow attached unit (50MB) or whitespace-separated unit (50 MB)
                    var unitStart = i
                    while (unitStart < input.length && input[unitStart].isWhitespace()) unitStart++
                    var unitEnd = unitStart
                    while (unitEnd < input.length && input[unitEnd].isLetter()) unitEnd++
                    val candidateUnit = input.substring(unitStart, unitEnd).uppercase(Locale.ROOT)
                    val raw = if (candidateUnit in setOf("B", "K", "KB", "M", "MB", "G", "GB")) {
                        i = unitEnd
                        input.substring(start, numEnd) + candidateUnit
                    } else {
                        if (numEnd < input.length && input[numEnd].isLetter()) {
                            while (i < input.length && input[i].isLetterOrDigit()) i++
                            input.substring(start, i)
                        } else {
                            input.substring(start, numEnd)
                        }
                    }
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
        private val tokens: List<Token>
    ) {
        private var pos = 0

        fun expectEnd() {
            require(pos == tokens.size) { "unexpected token '${tokens[pos]}'" }
        }

        fun parseOr(): Expr {
            var left = parseAnd()
            while (matchOp("||")) {
                val right = parseAnd()
                left = Expr.Or(left, right)
            }
            return left
        }

        private fun parseAnd(): Expr {
            var left = parseUnary()
            while (matchOp("&&")) {
                val right = parseUnary()
                left = Expr.And(left, right)
            }
            return left
        }

        private fun parseUnary(): Expr {
            if (matchOp("!")) {
                return Expr.Not(parseUnary())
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

        private fun parseComparison(): Expr {
            val fieldTok = next() as? Token.Ident ?: error("expected field name")
            val field = fieldTok.value.lowercase(Locale.ROOT)
            if (field == "true") return Expr.BoolLit(true)
            if (field == "false") return Expr.BoolLit(false)

            val opTok = next()
            val op = when (opTok) {
                is Token.Op -> opTok.value
                is Token.Ident -> opTok.value.lowercase(Locale.ROOT)
                else -> error("expected operator after '$field'")
            }

            if (field == "size") {
                val rhs = (next() as? Token.Num)?.value ?: error("expected size/number after '$op'")
                require(op in setOf("==", "!=", ">", ">=", "<", "<=")) {
                    "unsupported operator '$op' for size"
                }
                return Expr.SizeCmp(op, rhs)
            }

            require(field in setOf("name", "ext", "path", "parent", "mime")) {
                "unknown field '$field'"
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
                return Expr.StrIn(field, items)
            }

            val rhs = (next() as? Token.Str)?.value ?: error("expected string or /regex/ after '$op'")
            return when (op) {
                "==", "!=", "contains", "startswith", "endswith" -> Expr.StrCmp(field, op, rhs)
                "matches", "~=" -> {
                    val compiled = runCatching { Regex(rhs, RegexOption.IGNORE_CASE) }
                        .getOrElse { error("invalid regex: ${it.message?.lineSequence()?.firstOrNull() ?: rhs}") }
                    Expr.RegexMatch(field, compiled)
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
