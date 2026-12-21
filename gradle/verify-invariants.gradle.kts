import java.io.File
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

tasks.register("verifyRepoInvariants") {
    group = "verification"
    description = "Verifies TaSaS architectural, offline, video stack, i18n, modal UI, manifest query, schema, file-size, and test hygiene invariants."
    dependsOn(":app:processDebugMainManifest")

    doLast {
        val violations = mutableListOf<String>()
        val today = LocalDate.now()

        val allowRegex = Regex(
            """guardrail-allow\(([a-z0-9-]+)\):\s*(.+?)\s*\(expires\s+(\d{4}-\d{2}-\d{2}),\s*approved by\s+([^)]+)\)"""
        )

        fun collectAllows(file: File, lines: List<String>): Map<Int, Set<String>> {
            val allowedByLine = mutableMapOf<Int, MutableSet<String>>()
            lines.forEachIndexed { idx, line ->
                if (!line.contains("guardrail-allow")) return@forEachIndexed
                val match = allowRegex.find(line)
                if (match == null) {
                    violations += "[guardrail-allow] ${file.relativeTo(rootDir)}:${idx + 1}: malformed exception comment. Expected: // guardrail-allow(<rule>): <reason> (expires YYYY-MM-DD, approved by <name>)"
                    return@forEachIndexed
                }
                val rule = match.groupValues[1]
                val expiry = runCatching { LocalDate.parse(match.groupValues[3]) }.getOrNull()
                if (expiry == null || expiry.isBefore(today)) {
                    violations += "[guardrail-allow] ${file.relativeTo(rootDir)}:${idx + 1}: exception for '$rule' expired on ${match.groupValues[3]}."
                    return@forEachIndexed
                }
                allowedByLine.getOrPut(idx + 1) { mutableSetOf() }.add(rule)
                allowedByLine.getOrPut(idx + 2) { mutableSetOf() }.add(rule)
            }
            return allowedByLine
        }

        fun isAllowed(allows: Map<Int, Set<String>>, lineNumber: Int, rule: String): Boolean =
            allows[lineNumber]?.contains(rule) == true

        fun stripCommentsPreserveLines(source: String): List<String> {
            val out = StringBuilder(source.length)
            var i = 0
            var inLineComment = false
            var inBlockComment = false
            var inString = false
            var inTripleString = false
            var inChar = false
            while (i < source.length) {
                val c = source[i]
                val next = source.getOrNull(i + 1)
                when {
                    inLineComment -> {
                        if (c == '\n') {
                            inLineComment = false
                            out.append('\n')
                        }
                    }
                    inBlockComment -> {
                        if (c == '*' && next == '/') {
                            inBlockComment = false
                            i++
                        } else if (c == '\n') {
                            out.append('\n')
                        }
                    }
                    inTripleString -> {
                        out.append(c)
                        if (c == '"' && source.startsWith("\"\"\"", i)) {
                            out.append("\"\"")
                            i += 2
                            inTripleString = false
                        }
                    }
                    inString -> {
                        out.append(c)
                        if (c == '\\' && next != null) {
                            out.append(next)
                            i++
                        } else if (c == '"') {
                            inString = false
                        }
                    }
                    inChar -> {
                        out.append(c)
                        if (c == '\\' && next != null) {
                            out.append(next)
                            i++
                        } else if (c == '\'') {
                            inChar = false
                        }
                    }
                    c == '/' && next == '/' -> {
                        inLineComment = true
                        i++
                    }
                    c == '/' && next == '*' -> {
                        inBlockComment = true
                        i++
                    }
                    c == '"' && source.startsWith("\"\"\"", i) -> {
                        inTripleString = true
                        out.append("\"\"\"")
                        i += 2
                    }
                    c == '"' -> {
                        inString = true
                        out.append(c)
                    }
                    c == '\'' -> {
                        inChar = true
                        out.append(c)
                    }
                    else -> out.append(c)
                }
                i++
            }
            return out.toString().lines()
        }

        // 1. Offline-only merged manifest
        val mergedManifest = file("app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml")
        if (!mergedManifest.exists()) {
            violations += "[offline-manifest] Missing merged manifest at ${mergedManifest.relativeTo(rootDir)}."
        } else {
            val allowedPermissions = setOf(
                "android.permission.MANAGE_EXTERNAL_STORAGE",
                "io.github.blindguesssenior.tasas.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
            )
            val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder().parse(mergedManifest)
            val nodes = doc.getElementsByTagName("uses-permission")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as Element
                val name = el.getAttributeNS("http://schemas.android.com/apk/res/android", "name")
                    .ifEmpty { el.getAttribute("android:name") }
                if (name !in allowedPermissions) {
                    violations += "[offline-manifest] Unexpected permission '$name' in merged manifest. Remove the dependency or add tools:node=\"remove\" in app/src/main/AndroidManifest.xml."
                }
            }
        }

        // 2. i18n 1:1 key & format-specifier parity
        val enStringsFile = file("app/src/main/res/values/strings.xml")
        val zhStringsFile = file("app/src/main/res/values-zh-rCN/strings.xml")
        val placeholderRegex = Regex("""%(?:\d+\$)?[sdfl]|%%""")
        fun loadStrings(xmlFile: File): Map<String, String> {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
            val result = linkedMapOf<String, String>()
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as Element
                val name = el.getAttribute("name")
                if (name.isNotEmpty()) result[name] = el.textContent ?: ""
            }
            return result
        }
        val enStrings = loadStrings(enStringsFile)
        val zhStrings = loadStrings(zhStringsFile)
        val onlyEn = (enStrings.keys - zhStrings.keys).sorted()
        val onlyZh = (zhStrings.keys - enStrings.keys).sorted()
        if (onlyEn.isNotEmpty()) {
            violations += "[i18n-parity] Keys present in values/strings.xml but missing in values-zh-rCN/strings.xml: $onlyEn"
        }
        if (onlyZh.isNotEmpty()) {
            violations += "[i18n-parity] Keys present in values-zh-rCN/strings.xml but missing in values/strings.xml: $onlyZh"
        }
        for (key in (enStrings.keys intersect zhStrings.keys).sorted()) {
            val enFmt = placeholderRegex.findAll(enStrings[key].orEmpty()).map { it.value }.filter { it != "%%" }.sorted().toList()
            val zhFmt = placeholderRegex.findAll(zhStrings[key].orEmpty()).map { it.value }.filter { it != "%%" }.sorted().toList()
            if (enFmt != zhFmt) {
                violations += "[i18n-parity] Format specifier mismatch for '$key': en=$enFmt vs zh-rCN=$zhFmt."
            }
        }

        // 3, 8 & 10. Scan Kotlin sources for hardcoded CJK strings, file-size ceilings, and video stack invariants
        val mainJavaDir = file("app/src/main/java")
        val ktFiles = mainJavaDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }.toList()
        val cjkRegex = Regex("""[\u4E00-\u9FFF]""")
        val legacyMediaRegex = Regex("""\bandroid\.media\.MediaPlayer\b|\bMediaPlayer\s*\(|\bandroid\.view\.TextureView\b|\bTextureView\s*\(""")
        val networkDataSourceRegex = Regex("""\b(?:Default)?HttpDataSource\b|\bDefaultDataSource\b""")
        val defaultMaxLines = 650
        val legacyMaxLines = mapOf(
            "app/src/main/java/io/github/blindguesssenior/tasas/ui/components/TagManagerSheet.kt" to 733,
            "app/src/main/java/io/github/blindguesssenior/tasas/data/automation/AutoTagEngine.kt" to 669,
            "app/src/main/java/io/github/blindguesssenior/tasas/ui/components/VideoFramePlayerController.kt" to 652
        )

        for (kt in ktFiles) {
            val relPath = kt.relativeTo(rootDir).invariantSeparatorsPath
            val rawText = kt.readText()
            val rawLines = rawText.lines()
            val allows = collectAllows(kt, rawLines)
            val strippedLines = stripCommentsPreserveLines(rawText)

            strippedLines.forEachIndexed { idx, line ->
                val lineNo = idx + 1
                if (cjkRegex.containsMatchIn(line) && !isAllowed(allows, lineNo, "no-cjk-string")) {
                    violations += "[no-cjk-string] $relPath:$lineNo: hardcoded CJK text in Kotlin source. Move user-facing text to app/src/main/res/values/strings.xml (and values-zh-rCN/strings.xml) and use stringResource or LocalizedMessageException."
                }
                if (legacyMediaRegex.containsMatchIn(line) && !isAllowed(allows, lineNo, "video-stack")) {
                    violations += "[video-stack] $relPath:$lineNo: legacy MediaPlayer/TextureView is forbidden (Android 16 TextureView crash & NuPlayer seek race). Use VideoFramePlayerController (Media3 ExoPlayer + SurfaceView + PixelCopy) or VideoFrameSession."
                }
                if (networkDataSourceRegex.containsMatchIn(line) && !isAllowed(allows, lineNo, "video-stack")) {
                    violations += "[video-stack] $relPath:$lineNo: network/general Media3 DataSource is forbidden in offline-only TaSaS. Use FileDataSource.Factory."
                }
            }

            val lineCount = if (rawLines.isNotEmpty() && rawLines.last().isEmpty()) rawLines.size - 1 else rawLines.size
            val limit = legacyMaxLines[relPath] ?: defaultMaxLines
            if (lineCount > limit && !isAllowed(allows, 1, "file-size")) {
                violations += "[file-size] $relPath has $lineCount lines (limit: $limit). Split by cohesive feature/widget."
            }
        }

        // 4. No raw File.exists() inside coordinator.observe { ... } Room Flow mappers
        val repoDir = file("app/src/main/java/io/github/blindguesssenior/tasas/data/repository")
        for (kt in repoDir.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "FileExistenceTracker.kt" }) {
            val relPath = kt.relativeTo(rootDir).invariantSeparatorsPath
            val rawText = kt.readText()
            val rawLines = rawText.lines()
            val allows = collectAllows(kt, rawLines)
            val strippedLines = stripCommentsPreserveLines(rawText)
            var inObserve = false
            var braceDepth = 0
            strippedLines.forEachIndexed { idx, line ->
                val lineNo = idx + 1
                if (!inObserve && line.contains("coordinator.observe")) {
                    inObserve = true
                    braceDepth = 0
                }
                if (inObserve) {
                    braceDepth += line.count { it == '{' }
                    if (line.contains(".exists()") && !isAllowed(allows, lineNo, "no-raw-exists-in-flow")) {
                        violations += "[no-raw-exists-in-flow] $relPath:$lineNo: raw .exists() inside coordinator.observe Room Flow mapper. Use FileExistenceTracker instead."
                    }
                    braceDepth -= line.count { it == '}' }
                    if (braceDepth <= 0 && line.contains('}')) {
                        inObserve = false
                        braceDepth = 0
                    }
                }
            }
        }

        // 5. No raw ListItem( inside modal sheets/dialogs
        val rawListItemRegex = Regex("""\bListItem\s*\(""")
        val componentsDir = file("app/src/main/java/io/github/blindguesssenior/tasas/ui/components")
        for (kt in componentsDir.walkTopDown().filter {
            it.isFile && it.extension == "kt" && it.name != "ModalListItem.kt" &&
                (it.name.endsWith("Sheet.kt") || it.name.endsWith("Sheets.kt") ||
                    it.name.endsWith("Dialog.kt") || it.name.endsWith("Dialogs.kt"))
        }) {
            val relPath = kt.relativeTo(rootDir).invariantSeparatorsPath
            val rawText = kt.readText()
            val allows = collectAllows(kt, rawText.lines())
            stripCommentsPreserveLines(rawText).forEachIndexed { idx, line ->
                val lineNo = idx + 1
                if (rawListItemRegex.containsMatchIn(line) && !isAllowed(allows, lineNo, "modal-list-item")) {
                    violations += "[modal-list-item] $relPath:$lineNo: use ModalListItem (ui/components/ModalListItem.kt) instead of raw ListItem inside sheets/dialogs."
                }
            }
        }

        val screensDir = file("app/src/main/java/io/github/blindguesssenior/tasas/ui/screens")
        for (kt in screensDir.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            val relPath = kt.relativeTo(rootDir).invariantSeparatorsPath
            val rawText = kt.readText()
            val allows = collectAllows(kt, rawText.lines())
            val strippedLines = stripCommentsPreserveLines(rawText)
            var inDialog = false
            var depth = 0
            strippedLines.forEachIndexed { idx, line ->
                val lineNo = idx + 1
                if (!inDialog && (line.contains("AlertDialog(") || line.contains("fun SettingsChoiceDialog("))) {
                    inDialog = true
                    depth = 0
                }
                if (inDialog) {
                    depth += line.count { it == '{' }
                    if (rawListItemRegex.containsMatchIn(line) && !isAllowed(allows, lineNo, "modal-list-item")) {
                        violations += "[modal-list-item] $relPath:$lineNo: use ModalListItem (ui/components/ModalListItem.kt) instead of raw ListItem inside AlertDialog/choice dialog."
                    }
                    depth -= line.count { it == '}' }
                    if (depth <= 0 && line.contains('}')) {
                        inDialog = false
                        depth = 0
                    }
                }
            }
        }

        // 6. Manifest <queries> covers every FileActions folder-open probe
        val manifestFile = file("app/src/main/AndroidManifest.xml")
        val manifestDoc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(manifestFile)
        val declaredQueries = mutableSetOf<Pair<String, String>>()
        val queriesNodes = manifestDoc.getElementsByTagName("queries")
        for (q in 0 until queriesNodes.length) {
            val qEl = queriesNodes.item(q) as Element
            val intents = qEl.getElementsByTagName("intent")
            for (i in 0 until intents.length) {
                val intentEl = intents.item(i) as Element
                val dataNodes = intentEl.getElementsByTagName("data")
                for (d in 0 until dataNodes.length) {
                    val dataEl = dataNodes.item(d) as Element
                    val scheme = dataEl.getAttributeNS("http://schemas.android.com/apk/res/android", "scheme")
                        .ifEmpty { dataEl.getAttribute("android:scheme") }
                    val mime = dataEl.getAttributeNS("http://schemas.android.com/apk/res/android", "mimeType")
                        .ifEmpty { dataEl.getAttribute("android:mimeType") }
                    if (scheme.isNotEmpty() && mime.isNotEmpty()) {
                        declaredQueries += scheme to mime
                    }
                }
            }
        }

        val requiredFolderProbes = linkedSetOf(
            "content" to "vnd.android.document/directory",
            "content" to "vnd.android.document/root",
            "content" to "resource/folder",
            "content" to "inode/directory",
            "content" to "tasas/wildcard-probe",
            "file" to "resource/folder",
            "file" to "inode/directory",
            "file" to "tasas/wildcard-probe"
        )
        val fileActionsFile = file("app/src/main/java/io/github/blindguesssenior/tasas/util/FileActions.kt")
        val fileActionsText = fileActionsFile.readText()
        val extraMimeRegex = Regex(""""((?:resource|inode|vnd\.android\.document)/[^"]+)"""")
        val fnStart = fileActionsText.indexOf("fun resolveFolderOpenTargets")
        if (fnStart >= 0) {
            val fnSlice = fileActionsText.substring(fnStart, fileActionsText.indexOf("fun openFolderExternally", fnStart).takeIf { it > fnStart } ?: fileActionsText.length)
            for (match in extraMimeRegex.findAll(fnSlice)) {
                val mime = match.groupValues[1]
                requiredFolderProbes += "content" to mime
                requiredFolderProbes += "file" to mime
            }
        }
        val missingQueries = requiredFolderProbes.filter { it !in declaredQueries }
        if (missingQueries.isNotEmpty()) {
            violations += "[manifest-queries] Missing <queries> entries in app/src/main/AndroidManifest.xml for FileActions.kt folder probes: $missingQueries"
        }

        // 7. Room schema JSON completeness
        val dbFile = file("app/src/main/java/io/github/blindguesssenior/tasas/data/local/TaSaSDatabase.kt")
        val schemaVersionMatch = Regex("""const\s+val\s+SCHEMA_VERSION\s*=\s*(\d+)""").find(dbFile.readText())
        if (schemaVersionMatch == null) {
            violations += "[room-schemas] Could not parse SCHEMA_VERSION from TaSaSDatabase.kt."
        } else {
            val schemaVersion = schemaVersionMatch.groupValues[1].toInt()
            val schemaDir = file("app/schemas/io.github.blindguesssenior.tasas.data.local.TaSaSDatabase")
            for (v in 1..schemaVersion) {
                val json = File(schemaDir, "$v.json")
                if (!json.exists()) {
                    violations += "[room-schemas] Missing exported Room schema file: ${json.relativeTo(rootDir)} (SCHEMA_VERSION = $schemaVersion)."
                }
            }
        }

        // 9. Unit test hygiene: single Robolectric sandbox, no @GraphicsMode, total LOC budget
        val testJavaDir = file("app/src/test/java")
        val testFiles = testJavaDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }.toList()
        val unifiedRoboConfigRegex = Regex("""@Config\(\s*sdk\s*=\s*\[34\]\s*,\s*application\s*=\s*Application::class\s*\)""")
        val totalTestLocLimit = 1300
        var totalTestLines = 0
        for (tf in testFiles) {
            val relPath = tf.relativeTo(rootDir).invariantSeparatorsPath
            val rawText = tf.readText()
            val rawLines = rawText.lines()
            val allows = collectAllows(tf, rawLines)
            val strippedLines = stripCommentsPreserveLines(rawText)
            val logicalLines = if (rawLines.isNotEmpty() && rawLines.last().isEmpty()) rawLines.size - 1 else rawLines.size
            totalTestLines += logicalLines

            strippedLines.forEachIndexed { idx, line ->
                val lineNo = idx + 1
                if (line.contains("@GraphicsMode") && !isAllowed(allows, lineNo, "test-hygiene")) {
                    violations += "[test-hygiene] $relPath:$lineNo: @GraphicsMode spawns a slow Native Skia Robolectric sandbox. Use ThumbnailDiskCache.encodeBitmap/decodeBitmap hooks or pure-Kotlin helpers in VideoFramePixelOps.kt instead."
                }
            }
            val usesRobolectric = strippedLines.any { it.contains("RobolectricTestRunner") }
            val hasUnifiedConfig = strippedLines.any { unifiedRoboConfigRegex.containsMatchIn(it) }
            if (usesRobolectric && !hasUnifiedConfig && !isAllowed(allows, 1, "test-hygiene")) {
                violations += "[test-hygiene] $relPath: Robolectric tests must use @Config(sdk = [34], application = Application::class) so all tests share one lightweight sandbox without booting TaSaSApplication."
            }
        }
        if (totalTestLines > totalTestLocLimit) {
            violations += "[test-hygiene] Total unit test code is $totalTestLines lines (limit: $totalTestLocLimit). Extend existing behavioral invariant tests in CoreDomainTest, VideoFramePipelineTest, TaSaSRepositoryTest, DatabaseLifecycleTest, ViewModelStateTest, or SystemIntegrationTest instead of adding fragmented micro-tests."
        }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Repository invariant check failed (${violations.size}):\n" +
                    violations.joinToString(separator = "\n") { "  - $it" }
            )
        }
        logger.lifecycle("All TaSaS repository invariants passed.")
    }
}

project(":app") {
    afterEvaluate {
        tasks.named("check") {
            dependsOn(rootProject.tasks.named("verifyRepoInvariants"))
        }
    }
}
