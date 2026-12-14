package io.github.blindguesssenior.tasas.data.repository

import androidx.room.withTransaction
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.automation.AutoTagEngine
import io.github.blindguesssenior.tasas.data.automation.AutoTagFileContext
import io.github.blindguesssenior.tasas.data.automation.GuiMatchField
import io.github.blindguesssenior.tasas.data.local.DatabaseCoordinator
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import io.github.blindguesssenior.tasas.data.local.entity.WatchedFolderEntity
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import kotlinx.coroutines.flow.Flow
import java.io.File

internal class AutomationStore(
    private val coordinator: DatabaseCoordinator,
    private val files: FileLibraryStore
) {
    fun observeWatchedFolders(workspaceId: Long): Flow<List<WatchedFolderEntity>> =
        coordinator.observe { it.automationDao().observeWatchedFolders(workspaceId) }

    fun observeWatchedFolderCount(workspaceId: Long): Flow<Int> =
        coordinator.observe { it.automationDao().observeWatchedFolderCount(workspaceId) }

    suspend fun addWatchedFolder(
        workspaceId: Long,
        dir: File,
        recursive: Boolean = true,
        enabled: Boolean = false,
        watchMode: WatchedFolderMode = WatchedFolderMode.FILES
    ): Result<Long> =
        coordinator.withSharedAccess { db ->
            runCatching {
                if (!dir.exists() || !dir.isDirectory) {
                    throw LocalizedMessageException(R.string.err_invalid_folder)
                }
                val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
                db.automationDao().insertWatchedFolder(
                    WatchedFolderEntity(
                        workspaceId = workspaceId,
                        folderPath = canonical,
                        recursive = recursive,
                        enabled = enabled,
                        watchMode = watchMode.name
                    )
                )
            }
        }

    suspend fun setWatchedFolderEnabled(id: Long, enabled: Boolean) = coordinator.withSharedAccess { db ->
        db.automationDao().setWatchedFolderEnabled(id, enabled)
    }

    suspend fun setWatchedFolderRecursive(id: Long, recursive: Boolean) = coordinator.withSharedAccess { db ->
        db.automationDao().setWatchedFolderRecursive(id, recursive)
    }

    suspend fun setWatchedFolderMode(id: Long, mode: WatchedFolderMode) = coordinator.withSharedAccess { db ->
        db.automationDao().setWatchedFolderMode(id, mode.name)
    }

    suspend fun deleteWatchedFolder(id: Long) = coordinator.withSharedAccess { db ->
        db.automationDao().deleteWatchedFolder(id)
    }

    suspend fun syncWatchedFolder(folder: WatchedFolderEntity): Int =
        coordinator.withSharedAccess { db -> syncWatchedFolder(db, folder) }

    private suspend fun syncWatchedFolder(db: TaSaSDatabase, folder: WatchedFolderEntity): Int {
        val dir = File(folder.folderPath)
        if (!dir.isDirectory) return 0

        val watchDirectories = WatchedFolderMode.fromCode(folder.watchMode) == WatchedFolderMode.FOLDERS
        val candidates = if (watchDirectories) {
            dir.listFiles().orEmpty().filter { !it.name.startsWith(".") && it.isDirectory }
        } else {
            collectWatchedFiles(dir, folder.recursive)
        }

        val existingPaths = db.fileDao().getFilePathsInWorkspace(folder.workspaceId).toHashSet()
        val excludedPaths = db.fileDao().getExcludedPathsInWorkspace(folder.workspaceId).toHashSet()
        val newEntries = candidates.filter { entry ->
            val path = runCatching { entry.canonicalPath }.getOrDefault(entry.absolutePath)
            path !in existingPaths && path !in excludedPaths
        }
        val count = files.importFiles(db, folder.workspaceId, newEntries, importFoldersAsUnits = watchDirectories)
        db.automationDao().updateLastSyncedAt(folder.id, System.currentTimeMillis())
        return count
    }

    private fun collectWatchedFiles(dir: File, recursive: Boolean): List<File> {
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
                    } else if (child.isDirectory && recursive) {
                        collect(child, depth + 1)
                    }
                }
        }
        collect(dir, 0)

        return candidates
    }

    suspend fun syncWatchedFoldersForWorkspace(workspaceId: Long): Int =
        coordinator.withSharedAccess { db ->
            db.automationDao().getAllEnabledWatchedFolders()
                .filter { it.workspaceId == workspaceId }
                .sumOf { syncWatchedFolder(db, it) }
        }

    suspend fun syncAllEnabledWatchedFolders(): Int = coordinator.withSharedAccess { db ->
        db.automationDao().getAllEnabledWatchedFolders().sumOf { syncWatchedFolder(db, it) }
    }

    fun observeAutoTagRules(workspaceId: Long): Flow<List<AutoTagRuleEntity>> =
        coordinator.observe { it.automationDao().observeAutoTagRules(workspaceId) }

    fun observeAutoTagRuleCount(workspaceId: Long): Flow<Int> =
        coordinator.observe { it.automationDao().observeAutoTagRuleCount(workspaceId) }

    suspend fun saveAutoTagRule(rule: AutoTagRuleEntity): Result<Unit> = coordinator.withSharedAccess { db ->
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
                    GuiMatchField.NAME_REGEX, GuiMatchField.PATH_REGEX -> validateRegex(pattern)
                    GuiMatchField.NAME -> {
                        if (pattern.length >= 2 && pattern.startsWith("/") && pattern.endsWith("/")) {
                            validateRegex(pattern.substring(1, pattern.lastIndex))
                        }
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
                db.automationDao().insertRule(cleaned)
            } else {
                db.automationDao().updateRule(cleaned)
            }
            Unit
        }
    }

    private fun validateRegex(pattern: String) {
        val error = AutoTagEngine.validateRegex(pattern)
        require(error == null) { error ?: "Invalid regex" }
    }

    suspend fun setAutoTagRuleEnabled(id: Long, enabled: Boolean) = coordinator.withSharedAccess { db ->
        db.automationDao().setRuleEnabled(id, enabled)
    }

    suspend fun deleteAutoTagRule(id: Long) = coordinator.withSharedAccess { db ->
        db.automationDao().deleteRule(id)
    }

    /**
     * Retroactively runs all enabled auto-tag rules on existing files in [workspaceId].
     * Returns the number of files that received at least one matching tag.
     */
    suspend fun applyAutoTagRulesToWorkspace(workspaceId: Long): Int = coordinator.withSharedAccess { db ->
        val rules = db.automationDao().getEnabledAutoTagRules(workspaceId)
        if (rules.isEmpty()) return@withSharedAccess 0

        val compiledRules = AutoTagEngine.compileRules(rules)
        val fileDao = db.fileDao()
        db.withTransaction {
            val workspaceTags = files.loadWorkspaceTags(db, workspaceId)
            val maxTagOrders = fileDao.getMaxTagSortOrders(workspaceId).associate { it.fileId to it.maxSortOrder }
            var taggedFiles = 0
            for (file in fileDao.getFilesInWorkspace(workspaceId)) {
                val ctx = AutoTagFileContext(
                    filePath = file.filePath,
                    displayName = file.displayName,
                    mimeType = file.mimeType,
                    sizeBytes = file.sizeBytes
                )
                val matched = compiledRules.evaluate(ctx)
                if (matched.isNotEmpty()) {
                    val nextOrder = (maxTagOrders[file.id] ?: -1) + 1
                    files.applyTagNamesInTransaction(db, workspaceId, file.id, matched, workspaceTags, nextOrder)
                    taggedFiles++
                }
            }
            taggedFiles
        }
    }
}
