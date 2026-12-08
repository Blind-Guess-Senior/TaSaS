package io.github.blindguesssenior.tasas.data.repository

import androidx.room.withTransaction
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.automation.AutoTagEngine
import io.github.blindguesssenior.tasas.data.automation.AutoTagFileContext
import io.github.blindguesssenior.tasas.data.automation.GuiMatchField
import io.github.blindguesssenior.tasas.data.fingerprint.FileFingerprint
import io.github.blindguesssenior.tasas.data.fingerprint.FingerprintTarget
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import io.github.blindguesssenior.tasas.data.local.entity.ColorGroupEntity
import io.github.blindguesssenior.tasas.data.local.entity.ManagedFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.TagEntity
import io.github.blindguesssenior.tasas.data.local.entity.WatchedFolderEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileTagEntity
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class TaSaSRepository(
    private val dbProvider: () -> TaSaSDatabase
) {
    private val db: TaSaSDatabase get() = dbProvider()
    private val workspaceDao get() = db.workspaceDao()
    private val tagDao get() = db.tagDao()
    private val fileDao get() = db.fileDao()
    private val colorGroupDao get() = db.colorGroupDao()
    private val automationDao get() = db.automationDao()

    // --- Workspaces ---

    fun observeWorkspaces(): Flow<List<WorkspaceItem>> =
        workspaceDao.observeAllWithFileCount().map { list ->
            list.map {
                WorkspaceItem(
                    id = it.id,
                    name = it.name,
                    fileCount = it.fileCount,
                    createdAt = it.createdAt
                )
            }
        }

    suspend fun ensureDefaultWorkspace(): Long = withContext(Dispatchers.IO) {
        val existing = workspaceDao.getAll()
        val id = if (existing.isNotEmpty()) {
            existing.first().id
        } else {
            workspaceDao.insert(WorkspaceEntity(name = "Default", sortOrder = 0))
        }
        ensureDefaultColorGroupsForAllWorkspaces()
        id
    }

    suspend fun createWorkspace(name: String): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) throw LocalizedMessageException(R.string.err_workspace_name_empty)
            val nextOrder = (workspaceDao.getMaxSortOrder() ?: -1) + 1
            val newId = workspaceDao.insert(WorkspaceEntity(name = trimmed, sortOrder = nextOrder))
            ensureDefaultColorGroupsForWorkspace(newId)
            newId
        }
    }

    suspend fun renameWorkspace(id: Long, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = newName.trim()
            if (trimmed.isEmpty()) throw LocalizedMessageException(R.string.err_workspace_name_empty)
            workspaceDao.rename(id, trimmed)
        }
    }

    suspend fun deleteWorkspace(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (workspaceDao.count() <= 1) throw LocalizedMessageException(R.string.err_workspace_keep_one)
            db.withTransaction {
                workspaceDao.deleteById(id)
                fileDao.deleteOrphanFiles()
            }
        }
    }

    // --- Color Groups (strictly workspace-scoped) ---

    fun observeColorGroups(workspaceId: Long): Flow<List<ColorGroupItem>> =
        colorGroupDao.observeByWorkspace(workspaceId).map { list ->
            list.map {
                ColorGroupItem(
                    id = it.id,
                    workspaceId = it.workspaceId,
                    name = it.name,
                    colorArgb = it.colorArgb,
                    dynamicSlot = it.dynamicSlot,
                    isBuiltin = it.isBuiltin,
                    sortOrder = it.sortOrder
                )
            }
        }

    fun observeAllColorGroups(): Flow<List<ColorGroupItem>> =
        colorGroupDao.observeAll().map { list ->
            list.map {
                ColorGroupItem(
                    id = it.id,
                    workspaceId = it.workspaceId,
                    name = it.name,
                    colorArgb = it.colorArgb,
                    dynamicSlot = it.dynamicSlot,
                    isBuiltin = it.isBuiltin,
                    sortOrder = it.sortOrder
                )
            }
        }

    suspend fun ensureDefaultColorGroupsForAllWorkspaces() = withContext(Dispatchers.IO) {
        for (ws in workspaceDao.getAll()) {
            ensureDefaultColorGroupsForWorkspace(ws.id)
        }
    }

    /**
     * Ensures the 5 built-in default color groups exist (slots 0..4) for [workspaceId]
     * and migrates any legacy colored tags (`color_group_id IS NULL AND color_argb != 0`)
     * into matching built-in or custom groups so zero existing tag colors are ever lost.
     */
    suspend fun ensureDefaultColorGroupsForWorkspace(workspaceId: Long) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val existing = colorGroupDao.getByWorkspace(workspaceId)
            val builtinSlots = existing.filter { it.isBuiltin }.map { it.dynamicSlot }.toSet()

            TagColorPalette.defaultGroupColors.forEachIndexed { slot, argb ->
                if (slot !in builtinSlots) {
                    colorGroupDao.insert(
                        ColorGroupEntity(
                            workspaceId = workspaceId,
                            name = "",
                            colorArgb = argb,
                            dynamicSlot = slot,
                            isBuiltin = true,
                            sortOrder = slot
                        )
                    )
                }
            }

            // Migrate any legacy colored tags in this workspace that don't yet have a color_group_id
            val unassignedColors = tagDao.getDistinctUnassignedColors(workspaceId)
            if (unassignedColors.isNotEmpty()) {
                val allGroups = colorGroupDao.getByWorkspace(workspaceId)
                val groupByColor = allGroups
                    .filter { it.colorArgb != TagColorPalette.NO_COLOR }
                    .associateBy({ it.colorArgb }, { it.id })
                    .toMutableMap()
                var nextOrder = (allGroups.maxOfOrNull { it.sortOrder } ?: 4) + 1

                for (argb in unassignedColors) {
                    val targetGroupId = groupByColor[argb] ?: run {
                        val createdId = colorGroupDao.insert(
                            ColorGroupEntity(
                                workspaceId = workspaceId,
                                name = "",
                                colorArgb = argb,
                                dynamicSlot = -1,
                                isBuiltin = false,
                                sortOrder = nextOrder++
                            )
                        )
                        groupByColor[argb] = createdId
                        createdId
                    }
                    tagDao.linkUnassignedTagsByColor(workspaceId, argb, targetGroupId)
                }
            }
        }
    }

    suspend fun createColorGroup(
        workspaceId: Long,
        name: String,
        colorArgb: Int
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = name.trim()
            val nextOrder = (colorGroupDao.getByWorkspace(workspaceId).maxOfOrNull { it.sortOrder } ?: 4) + 1
            colorGroupDao.insert(
                ColorGroupEntity(
                    workspaceId = workspaceId,
                    name = trimmed,
                    colorArgb = colorArgb,
                    dynamicSlot = -1,
                    isBuiltin = false,
                    sortOrder = nextOrder
                )
            )
        }
    }

    suspend fun updateColorGroup(
        id: Long,
        name: String,
        colorArgb: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val existing = colorGroupDao.getById(id)
                ?: throw LocalizedMessageException(R.string.err_color_group_not_found)
            val trimmed = name.trim()
            colorGroupDao.update(
                id = id,
                name = trimmed,
                colorArgb = colorArgb,
                dynamicSlot = existing.dynamicSlot
            )
        }
    }

    suspend fun deleteColorGroup(id: Long) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val existing = colorGroupDao.getById(id) ?: return@withTransaction
            if (existing.isBuiltin) return@withTransaction
            tagDao.clearColorArgbForGroup(id)
            colorGroupDao.deleteById(id)
        }
    }

    // --- Tags (strictly workspace-scoped) ---

    fun observeWorkspaceTags(workspaceId: Long): Flow<List<TagItem>> =
        tagDao.observeWorkspaceTagsWithCount(workspaceId).map { list ->
            list.map {
                TagItem(
                    id = it.id,
                    name = it.name,
                    colorArgb = it.colorArgb,
                    fileCount = it.fileCount,
                    colorGroupId = it.colorGroupId,
                    createdAt = it.createdAt,
                    updatedAt = it.updatedAt,
                    workspaceId = it.workspaceId
                )
            }
        }

    fun observeAllTags(): Flow<List<TagItem>> =
        tagDao.observeAllTagsWithCount().map { list ->
            list.map {
                TagItem(
                    id = it.id,
                    name = it.name,
                    colorArgb = it.colorArgb,
                    fileCount = it.fileCount,
                    colorGroupId = it.colorGroupId,
                    createdAt = it.createdAt,
                    updatedAt = it.updatedAt,
                    workspaceId = it.workspaceId
                )
            }
        }

    /**
     * Creates a tag or reuses an existing tag with the same name strictly inside [workspaceId].
     */
    suspend fun createOrAttachTagToWorkspace(
        workspaceId: Long,
        name: String,
        colorArgb: Int? = null,
        colorGroupId: Long? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) throw LocalizedMessageException(R.string.err_tag_name_empty)
            val now = System.currentTimeMillis()
            db.withTransaction {
                val existing = tagDao.findByNameInWorkspace(workspaceId, trimmed)
                existing?.id ?: tagDao.insertTag(
                    TagEntity(
                        workspaceId = workspaceId,
                        name = trimmed,
                        colorArgb = colorArgb ?: TagColorPalette.NO_COLOR,
                        createdAt = now,
                        updatedAt = now,
                        colorGroupId = colorGroupId
                    )
                )
            }
        }
    }

    suspend fun updateTag(
        tagId: Long,
        newName: String,
        colorArgb: Int,
        colorGroupId: Long? = null
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val trimmed = newName.trim()
                if (trimmed.isEmpty()) throw LocalizedMessageException(R.string.err_tag_name_empty)
                tagDao.updateTag(
                    id = tagId,
                    name = trimmed,
                    colorArgb = colorArgb,
                    colorGroupId = colorGroupId,
                    updatedAt = System.currentTimeMillis()
                )
            }
        }

    suspend fun removeTagFromWorkspace(workspaceId: Long, tagId: Long) =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                tagDao.deleteWorkspaceFileTagsForTag(workspaceId, tagId)
                tagDao.deleteTagInWorkspace(workspaceId, tagId)
            }
        }

    // --- Files ---

    fun observeWorkspaceFiles(workspaceId: Long): Flow<List<FileItem>> =
        combine(
            fileDao.observeWorkspaceFiles(workspaceId),
            fileDao.observeWorkspaceFileTags(workspaceId)
        ) { files, tagRows ->
            val tagsByFile = tagRows.groupBy(
                keySelector = { it.fileId },
                valueTransform = {
                    TagItem(
                        id = it.tagId,
                        name = it.tagName,
                        colorArgb = it.colorArgb,
                        timestampMs = it.timestampMs,
                        colorGroupId = it.colorGroupId
                    )
                }
            )
            files.map { row ->
                FileItem(
                    id = row.id,
                    filePath = row.filePath,
                    displayName = row.displayName,
                    mimeType = row.mimeType,
                    sizeBytes = row.sizeBytes,
                    partialHash = row.partialHash,
                    lastModified = row.lastModified,
                    addedAt = row.workspaceAddedAt,
                    tags = tagsByFile[row.id].orEmpty(),
                    isMissing = !File(row.filePath).exists()
                )
            }
        }.flowOn(Dispatchers.IO)

    fun observeAllWorkspaceFiles(): Flow<List<GlobalSearchHit>> =
        combine(
            fileDao.observeAllWorkspaceFiles(),
            fileDao.observeAllFileTags()
        ) { rows, tagRows ->
            val tagsByWorkspaceFile = tagRows.groupBy(
                keySelector = { it.workspaceId to it.fileId },
                valueTransform = {
                    TagItem(
                        id = it.tagId,
                        name = it.tagName,
                        colorArgb = it.colorArgb,
                        timestampMs = it.timestampMs,
                        colorGroupId = it.colorGroupId
                    )
                }
            )
            rows.map { row ->
                GlobalSearchHit(
                    workspaceId = row.workspaceId,
                    workspaceName = row.workspaceName,
                    file = FileItem(
                        id = row.id,
                        filePath = row.filePath,
                        displayName = row.displayName,
                        mimeType = row.mimeType,
                        sizeBytes = row.sizeBytes,
                        partialHash = row.partialHash,
                        lastModified = row.lastModified,
                        addedAt = row.workspaceAddedAt,
                        tags = tagsByWorkspaceFile[row.workspaceId to row.id].orEmpty(),
                        isMissing = !File(row.filePath).exists()
                    )
                )
            }
        }.flowOn(Dispatchers.IO)

    suspend fun importFiles(workspaceId: Long, files: List<File>): Int =
        withContext(Dispatchers.IO) {
            val collected = linkedMapOf<String, File>()
            val visitedDirs = HashSet<String>()

            fun collect(entry: File, depth: Int = 0) {
                if (!entry.exists() || depth > 16) return
                if (entry.isDirectory) {
                    val canonicalDir = runCatching { entry.canonicalPath }.getOrDefault(entry.absolutePath)
                    if (!visitedDirs.add(canonicalDir)) return
                    entry.listFiles().orEmpty()
                        .filter { !it.name.startsWith(".") }
                        .forEach { collect(it, depth + 1) }
                } else if (entry.isFile) {
                    val canonical = runCatching { entry.canonicalPath }.getOrDefault(entry.absolutePath)
                    collected.putIfAbsent(canonical, entry)
                }
            }

            files.forEach { collect(it) }
            val validFiles = collected.values.toList()
            if (validFiles.isEmpty()) return@withContext 0

            var importedCount = 0

            val prepared = validFiles.map { file ->
                val canonicalPath = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                val size = file.length()
                val modified = file.lastModified()
                val mime = MimeUtils.detectMimeType(file)
                val hash = runCatching { FileFingerprint.compute(file) }.getOrDefault("")
                ManagedFileEntity(
                    filePath = canonicalPath,
                    displayName = file.name,
                    mimeType = mime,
                    sizeBytes = size,
                    partialHash = hash,
                    lastModified = modified
                )
            }

            val enabledRules = automationDao.getEnabledAutoTagRules(workspaceId)
            val compiledRules = if (enabledRules.isNotEmpty()) {
                AutoTagEngine.compileRules(enabledRules)
            } else {
                null
            }

            db.withTransaction {
                for (candidate in prepared) {
                    val existing = fileDao.findByPath(candidate.filePath)
                    val fileId = if (existing != null) {
                        if (existing.sizeBytes != candidate.sizeBytes ||
                            existing.lastModified != candidate.lastModified ||
                            existing.partialHash.isEmpty()
                        ) {
                            fileDao.updateFileMetadata(
                                fileId = existing.id,
                                newPath = candidate.filePath,
                                displayName = candidate.displayName,
                                mimeType = candidate.mimeType,
                                sizeBytes = candidate.sizeBytes,
                                partialHash = candidate.partialHash,
                                lastModified = candidate.lastModified
                            )
                        }
                        existing.id
                    } else {
                        fileDao.insertFile(candidate)
                    }
                    val insertedRow = fileDao.insertWorkspaceFile(
                        WorkspaceFileEntity(workspaceId = workspaceId, fileId = fileId)
                    )
                    if (insertedRow != -1L) {
                        if (compiledRules != null) {
                            val ctx = AutoTagFileContext(
                                filePath = candidate.filePath,
                                displayName = candidate.displayName,
                                mimeType = candidate.mimeType,
                                sizeBytes = candidate.sizeBytes
                            )
                            val matchedTagNames = compiledRules.evaluate(ctx)
                            applyTagNamesInTransaction(workspaceId, fileId, matchedTagNames)
                        }
                        importedCount++
                    }
                }
            }
            importedCount
        }

    private suspend fun applyTagNamesInTransaction(
        workspaceId: Long,
        fileId: Long,
        tagNames: List<String>
    ) {
        if (tagNames.isEmpty()) return
        var nextOrder = (fileDao.getMaxTagSortOrder(workspaceId, fileId) ?: -1) + 1
        val now = System.currentTimeMillis()
        for (rawName in tagNames) {
            val name = rawName.trim()
            if (name.isEmpty()) continue
            val existingTag = tagDao.findByNameInWorkspace(workspaceId, name)
            val tagId = existingTag?.id ?: tagDao.insertTag(
                TagEntity(
                    workspaceId = workspaceId,
                    name = name,
                    colorArgb = TagColorPalette.NO_COLOR,
                    createdAt = now,
                    updatedAt = now
                )
            )
            fileDao.insertWorkspaceFileTag(
                WorkspaceFileTagEntity(
                    workspaceId = workspaceId,
                    fileId = fileId,
                    tagId = tagId,
                    sortOrder = nextOrder++
                )
            )
        }
    }

    // --- Automation: Watched Folders & Auto-Tag Rules ---

    fun observeWatchedFolders(workspaceId: Long): Flow<List<WatchedFolderEntity>> =
        automationDao.observeWatchedFolders(workspaceId)

    suspend fun addWatchedFolder(workspaceId: Long, dir: File, recursive: Boolean = true): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!dir.exists() || !dir.isDirectory) {
                    throw LocalizedMessageException(R.string.err_invalid_folder)
                }
                val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
                automationDao.insertWatchedFolder(
                    WatchedFolderEntity(
                        workspaceId = workspaceId,
                        folderPath = canonical,
                        recursive = recursive
                    )
                )
            }
        }

    suspend fun setWatchedFolderEnabled(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        automationDao.setWatchedFolderEnabled(id, enabled)
    }

    suspend fun setWatchedFolderRecursive(id: Long, recursive: Boolean) = withContext(Dispatchers.IO) {
        automationDao.setWatchedFolderRecursive(id, recursive)
    }

    suspend fun deleteWatchedFolder(id: Long) = withContext(Dispatchers.IO) {
        automationDao.deleteWatchedFolder(id)
    }

    suspend fun syncWatchedFolder(folder: WatchedFolderEntity): Int = withContext(Dispatchers.IO) {
        val dir = File(folder.folderPath)
        if (!dir.exists() || !dir.isDirectory) return@withContext 0

        val candidates = mutableListOf<File>()
        val visitedDirs = HashSet<String>()
        fun collect(current: File, depth: Int) {
            if (depth > 16) return
            val canonicalDir = runCatching { current.canonicalPath }.getOrDefault(current.absolutePath)
            if (!visitedDirs.add(canonicalDir)) return
            current.listFiles().orEmpty()
                .filter { !it.name.startsWith(".") }
                .forEach { child ->
                    if (child.isFile) {
                        candidates.add(child)
                    } else if (child.isDirectory && folder.recursive) {
                        collect(child, depth + 1)
                    }
                }
        }
        collect(dir, 0)

        // Only import files not yet present in this workspace
        val existingPaths = fileDao.getFilePathsInWorkspace(folder.workspaceId).toHashSet()
        val newFiles = candidates.filter { file ->
            val p = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            p !in existingPaths
        }
        val count = if (newFiles.isNotEmpty()) importFiles(folder.workspaceId, newFiles) else 0
        automationDao.updateLastSyncedAt(folder.id, System.currentTimeMillis())
        count
    }

    suspend fun syncWatchedFoldersForWorkspace(workspaceId: Long): Int = withContext(Dispatchers.IO) {
        var total = 0
        for (folder in automationDao.getAllEnabledWatchedFolders()) {
            if (folder.workspaceId == workspaceId) {
                total += syncWatchedFolder(folder)
            }
        }
        total
    }

    suspend fun syncAllEnabledWatchedFolders(): Int = withContext(Dispatchers.IO) {
        var total = 0
        for (folder in automationDao.getAllEnabledWatchedFolders()) {
            total += syncWatchedFolder(folder)
        }
        total
    }

    fun observeAutoTagRules(workspaceId: Long): Flow<List<AutoTagRuleEntity>> =
        automationDao.observeAutoTagRules(workspaceId)

    suspend fun saveAutoTagRule(rule: AutoTagRuleEntity): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (rule.name.trim().isEmpty()) {
                throw LocalizedMessageException(R.string.err_rule_name_empty)
            }
            if (rule.isScript) {
                val err = AutoTagEngine.validateScript(rule.scriptBody)
                require(err == null) { err ?: "Invalid script" }
            } else {
                val field = GuiMatchField.fromCode(rule.matchField)
                val pattern = rule.matchPattern.trim()
                when (field) {
                    GuiMatchField.NAME_REGEX, GuiMatchField.PATH_REGEX -> {
                        val err = AutoTagEngine.validateRegex(pattern)
                        require(err == null) { err ?: "Invalid regex" }
                    }
                    GuiMatchField.SIZE_GT -> {
                        if (AutoTagEngine.parseSizeBytes(pattern, defaultToMb = true) == null) {
                            throw LocalizedMessageException(R.string.auto_tag_invalid_size)
                        }
                    }
                    else -> Unit
                }
            }
            val cleaned = rule.copy(name = rule.name.trim())
            if (cleaned.id == 0L) {
                automationDao.insertRule(cleaned)
            } else {
                automationDao.updateRule(cleaned)
            }
            Unit
        }
    }

    suspend fun setAutoTagRuleEnabled(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        automationDao.setRuleEnabled(id, enabled)
    }

    suspend fun deleteAutoTagRule(id: Long) = withContext(Dispatchers.IO) {
        automationDao.deleteRule(id)
    }

    /**
     * Retroactively runs all enabled auto-tag rules on existing files in [workspaceId].
     * Returns the number of files that received at least one matching tag.
     */
    suspend fun applyAutoTagRulesToWorkspace(workspaceId: Long): Int = withContext(Dispatchers.IO) {
        val rules = automationDao.getEnabledAutoTagRules(workspaceId)
        if (rules.isEmpty()) return@withContext 0

        val compiledRules = AutoTagEngine.compileRules(rules)
        val workspaceFiles = fileDao.getFilesInWorkspace(workspaceId)
        var taggedFiles = 0
        db.withTransaction {
            for (file in workspaceFiles) {
                val ctx = AutoTagFileContext(
                    filePath = file.filePath,
                    displayName = file.displayName,
                    mimeType = file.mimeType,
                    sizeBytes = file.sizeBytes
                )
                val matched = compiledRules.evaluate(ctx)
                if (matched.isNotEmpty()) {
                    applyTagNamesInTransaction(workspaceId, file.id, matched)
                    taggedFiles++
                }
            }
        }
        taggedFiles
    }

    suspend fun addFilesToWorkspace(targetWorkspaceId: Long, fileIds: Collection<Long>) =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                for (fileId in fileIds) {
                    fileDao.insertWorkspaceFile(
                        WorkspaceFileEntity(workspaceId = targetWorkspaceId, fileId = fileId)
                    )
                }
            }
        }

    suspend fun removeFilesFromWorkspace(workspaceId: Long, fileIds: Collection<Long>) =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                for (fileId in fileIds) {
                    fileDao.deleteAllTagsForFileInWorkspace(workspaceId, fileId)
                    fileDao.deleteWorkspaceFile(workspaceId, fileId)
                }
                fileDao.deleteOrphanFiles()
            }
        }

    // --- Tagging files ---

    suspend fun setFileTagsInWorkspace(
        workspaceId: Long,
        fileId: Long,
        orderedTagIds: List<Long>,
        timestampsOverride: Map<Long, Long?>? = null
    ) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val existingTimestamps = fileDao.getFileTagsForFileInWorkspace(workspaceId, fileId)
                .associate { it.tagId to it.timestampMs }
            fileDao.deleteAllTagsForFileInWorkspace(workspaceId, fileId)
            orderedTagIds.distinct().forEachIndexed { index, tagId ->
                val ts = if (timestampsOverride != null && timestampsOverride.containsKey(tagId)) {
                    timestampsOverride[tagId]
                } else {
                    existingTimestamps[tagId]
                }
                fileDao.insertWorkspaceFileTag(
                    WorkspaceFileTagEntity(
                        workspaceId = workspaceId,
                        fileId = fileId,
                        tagId = tagId,
                        sortOrder = index,
                        timestampMs = ts
                    )
                )
            }
        }
    }

    suspend fun batchApplyTagChanges(
        workspaceId: Long,
        fileIds: Collection<Long>,
        tagsToAdd: Collection<Long>,
        tagsToRemove: Collection<Long>
    ) = withContext(Dispatchers.IO) {
        if (fileIds.isEmpty() || (tagsToAdd.isEmpty() && tagsToRemove.isEmpty())) return@withContext
        db.withTransaction {
            for (fileId in fileIds) {
                if (tagsToAdd.isNotEmpty()) {
                    var nextOrder = (fileDao.getMaxTagSortOrder(workspaceId, fileId) ?: -1) + 1
                    for (tagId in tagsToAdd) {
                        fileDao.insertWorkspaceFileTag(
                            WorkspaceFileTagEntity(
                                workspaceId = workspaceId,
                                fileId = fileId,
                                tagId = tagId,
                                sortOrder = nextOrder++
                            )
                        )
                    }
                }
                for (tagId in tagsToRemove) {
                    fileDao.deleteWorkspaceFileTag(workspaceId, fileId, tagId)
                }
            }
        }
    }

    suspend fun setFileTagTimestamp(
        workspaceId: Long,
        fileId: Long,
        tagId: Long,
        timestampMs: Long?
    ) = withContext(Dispatchers.IO) {
        fileDao.updateFileTagTimestamp(workspaceId, fileId, tagId, timestampMs)
    }

    // --- Broken-link recovery ---

    suspend fun relinkFile(fileId: Long, newFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!newFile.exists() || !newFile.isFile) {
                throw LocalizedMessageException(R.string.err_relink_file_missing)
            }
            val canonicalPath = runCatching { newFile.canonicalPath }.getOrDefault(newFile.absolutePath)
            val conflict = fileDao.findByPath(canonicalPath)
            if (conflict != null && conflict.id != fileId) {
                throw LocalizedMessageException(R.string.err_relink_path_conflict)
            }

            val hash = runCatching { FileFingerprint.compute(newFile) }.getOrDefault("")
            fileDao.updateFileMetadata(
                fileId = fileId,
                newPath = canonicalPath,
                displayName = newFile.name,
                mimeType = MimeUtils.detectMimeType(newFile),
                sizeBytes = newFile.length(),
                partialHash = hash,
                lastModified = newFile.lastModified()
            )
        }
    }

    /**
     * Scans [rootDir] to automatically recover all missing files matching by
     * `(sizeBytes, partialHash)`. Returns the number of recovered files.
     */
    suspend fun recoverMissingFilesInDirectory(rootDir: File): Int = withContext(Dispatchers.IO) {
        val allFiles = fileDao.getAllFiles()
        val missingTargets = allFiles
            .filter { !File(it.filePath).exists() && it.partialHash.isNotEmpty() }
            .map { FingerprintTarget(it.id, it.sizeBytes, it.partialHash) }

        if (missingTargets.isEmpty()) return@withContext 0

        val matches = FileFingerprint.scanForMatches(rootDir, missingTargets)
        if (matches.isEmpty()) return@withContext 0

        var recovered = 0
        db.withTransaction {
            for ((fileId, foundFile) in matches) {
                val canonicalPath = runCatching { foundFile.canonicalPath }
                    .getOrDefault(foundFile.absolutePath)
                val conflict = fileDao.findByPath(canonicalPath)
                if (conflict != null && conflict.id != fileId) continue

                fileDao.updateFileMetadata(
                    fileId = fileId,
                    newPath = canonicalPath,
                    displayName = foundFile.name,
                    mimeType = MimeUtils.detectMimeType(foundFile),
                    sizeBytes = foundFile.length(),
                    partialHash = FileFingerprint.compute(foundFile),
                    lastModified = foundFile.lastModified()
                )
                recovered++
            }
        }
        recovered
    }
}
