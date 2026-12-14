package io.github.blindguesssenior.tasas.data.repository

import androidx.room.withTransaction
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.automation.AutoTagEngine
import io.github.blindguesssenior.tasas.data.automation.AutoTagFileContext
import io.github.blindguesssenior.tasas.data.fingerprint.FileFingerprint
import io.github.blindguesssenior.tasas.data.fingerprint.FingerprintTarget
import io.github.blindguesssenior.tasas.data.local.DatabaseCoordinator
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.local.dao.FileTagRow
import io.github.blindguesssenior.tasas.data.local.entity.ManagedFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.TagEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceExcludedPathEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileEntity
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceFileTagEntity
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import io.github.blindguesssenior.tasas.util.MimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.io.File

internal class FileLibraryStore(
    private val coordinator: DatabaseCoordinator,
    private val existenceTracker: FileExistenceTracker
) {
    fun observeWorkspaceFiles(workspaceId: Long): Flow<List<FileItem>> = coordinator.observe { db ->
        val fileDao = db.fileDao()
        combine(
            fileDao.observeWorkspaceFiles(workspaceId),
            fileDao.observeWorkspaceFileTags(workspaceId),
            existenceTracker.version
        ) { files, tagRows, _ ->
            val tagsByFile = tagRows.groupBy(
                keySelector = { it.fileId },
                valueTransform = { it.toTagItem() }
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
                    isMissing = existenceTracker.isMissing(row.filePath),
                    isDirectory = row.isDirectory
                )
            }
        }
    }.flowOn(Dispatchers.IO)

    fun observeAllWorkspaceFiles(): Flow<List<GlobalSearchHit>> = coordinator.observe { db ->
        val fileDao = db.fileDao()
        combine(
            fileDao.observeAllWorkspaceFiles(),
            fileDao.observeAllFileTags(),
            existenceTracker.version
        ) { rows, tagRows, _ ->
            val tagsByWorkspaceFile = tagRows.groupBy(
                keySelector = { it.workspaceId to it.fileId },
                valueTransform = { it.toTagItem() }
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
                        isMissing = existenceTracker.isMissing(row.filePath),
                        isDirectory = row.isDirectory
                    )
                )
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun FileTagRow.toTagItem() = TagItem(
        id = tagId,
        name = tagName,
        colorArgb = colorArgb,
        timestampMs = timestampMs,
        pageIndex = pageIndex,
        colorGroupId = colorGroupId,
        childPath = childPath
    )

    suspend fun refreshFileExistence() = coordinator.withSharedAccess { existenceTracker.refreshAll() }

    suspend fun importFiles(workspaceId: Long, files: List<File>, importFoldersAsUnits: Boolean = false): Int =
        coordinator.withSharedAccess { db -> importFiles(db, workspaceId, files, importFoldersAsUnits) }

    // Also called by watched-folder sync, which already holds shared access.
    suspend fun importFiles(
        db: TaSaSDatabase,
        workspaceId: Long,
        files: List<File>,
        importFoldersAsUnits: Boolean = false
    ): Int {
        val collected = linkedMapOf<String, Pair<File, Boolean>>()
        val visitedDirs = HashSet<String>()

        fun collect(entry: File, depth: Int = 0) {
            if (depth > 16) return
            val isDirectory = entry.isDirectory
            if (!isDirectory && !entry.isFile) return
            val path = runCatching { entry.canonicalPath }.getOrDefault(entry.absolutePath)
            if (isDirectory && !importFoldersAsUnits) {
                if (!visitedDirs.add(path)) return
                entry.listFiles().orEmpty()
                    .filter { !it.name.startsWith(".") }
                    .forEach { collect(it, depth + 1) }
            } else {
                collected.putIfAbsent(path, entry to isDirectory)
            }
        }

        files.forEach { collect(it) }
        if (collected.isEmpty()) return 0

        val prepared = collected.map { (path, entry) ->
            val (file, isDirectory) = entry
            prepareMetadata(file, path, isDirectory = isDirectory)
        }
        val fileDao = db.fileDao()
        val enabledRules = db.automationDao().getEnabledAutoTagRules(workspaceId)
        val compiledRules = enabledRules.takeIf { it.isNotEmpty() }?.let(AutoTagEngine::compileRules)
        var importedCount = 0

        db.withTransaction {
            val workspaceTags = if (compiledRules != null) loadWorkspaceTags(db, workspaceId) else mutableMapOf()
            val maxTagOrders = if (compiledRules != null) {
                fileDao.getMaxTagSortOrders(workspaceId).associate { it.fileId to it.maxSortOrder }
            } else {
                emptyMap()
            }
            for (candidate in prepared) {
                val existing = fileDao.findByPath(candidate.filePath)
                val fileId = if (existing != null) {
                    if (existing.isDirectory != candidate.isDirectory ||
                        existing.sizeBytes != candidate.sizeBytes ||
                        existing.lastModified != candidate.lastModified ||
                        (!existing.isDirectory && existing.partialHash.isEmpty())
                    ) {
                        fileDao.updateFileMetadata(
                            fileId = existing.id,
                            newPath = candidate.filePath,
                            displayName = candidate.displayName,
                            mimeType = candidate.mimeType,
                            sizeBytes = candidate.sizeBytes,
                            partialHash = candidate.partialHash,
                            lastModified = candidate.lastModified,
                            isDirectory = candidate.isDirectory
                        )
                    }
                    existing.id
                } else {
                    fileDao.insertFile(candidate)
                }
                val insertedRow = fileDao.insertWorkspaceFile(
                    WorkspaceFileEntity(workspaceId = workspaceId, fileId = fileId)
                )
                fileDao.deleteExcludedPath(workspaceId, candidate.filePath)
                if (insertedRow != -1L) {
                    if (compiledRules != null) {
                        val ctx = AutoTagFileContext(
                            filePath = candidate.filePath,
                            displayName = candidate.displayName,
                            mimeType = candidate.mimeType,
                            sizeBytes = candidate.sizeBytes
                        )
                        val matchedTagNames = compiledRules.evaluate(ctx)
                        val nextOrder = (maxTagOrders[fileId] ?: -1) + 1
                        applyTagNamesInTransaction(
                            db, workspaceId, fileId, matchedTagNames, workspaceTags, nextOrder
                        )
                    }
                    importedCount++
                }
            }
        }
        prepared.forEach { existenceTracker.putKnownExisting(it.filePath) }
        return importedCount
    }

    suspend fun loadWorkspaceTags(db: TaSaSDatabase, workspaceId: Long): MutableMap<String, TagEntity> =
        db.tagDao().getByWorkspace(workspaceId).associateByTo(mutableMapOf()) { tagNameKey(it.name) }

    // SQLite NOCASE only folds ASCII letters.
    private fun tagNameKey(name: String): String = buildString(name.length) {
        for (char in name) append(if (char in 'A'..'Z') char.lowercaseChar() else char)
    }

    suspend fun applyTagNamesInTransaction(
        db: TaSaSDatabase,
        workspaceId: Long,
        fileId: Long,
        tagNames: List<String>,
        workspaceTags: MutableMap<String, TagEntity>,
        firstSortOrder: Int
    ) {
        if (tagNames.isEmpty()) return
        val tagDao = db.tagDao()
        val fileDao = db.fileDao()
        var nextSortOrder = firstSortOrder
        val now = System.currentTimeMillis()
        for (rawName in tagNames) {
            val name = rawName.trim()
            if (name.isEmpty()) continue
            val tag = workspaceTags.getOrPut(tagNameKey(name)) {
                val newTag = TagEntity(
                    workspaceId = workspaceId,
                    name = name,
                    colorArgb = TagColorPalette.NO_COLOR,
                    createdAt = now,
                    updatedAt = now
                )
                newTag.copy(id = tagDao.insertTag(newTag))
            }
            fileDao.insertWorkspaceFileTag(
                WorkspaceFileTagEntity(
                    workspaceId = workspaceId,
                    fileId = fileId,
                    tagId = tag.id,
                    sortOrder = nextSortOrder++
                )
            )
        }
    }

    suspend fun addFilesToWorkspace(targetWorkspaceId: Long, fileIds: Collection<Long>) =
        coordinator.withSharedAccess { db ->
            val fileDao = db.fileDao()
            db.withTransaction {
                for (fileId in fileIds) {
                    fileDao.insertWorkspaceFile(
                        WorkspaceFileEntity(workspaceId = targetWorkspaceId, fileId = fileId)
                    )
                    fileDao.getById(fileId)?.filePath?.let { path ->
                        fileDao.deleteExcludedPath(targetWorkspaceId, path)
                    }
                }
            }
        }

    suspend fun removeFilesFromWorkspace(workspaceId: Long, fileIds: Collection<Long>) =
        coordinator.withSharedAccess { db ->
            val fileDao = db.fileDao()
            db.withTransaction {
                for (fileId in fileIds) {
                    fileDao.getById(fileId)?.filePath?.let { path ->
                        fileDao.insertExcludedPath(
                            WorkspaceExcludedPathEntity(
                                workspaceId = workspaceId,
                                filePath = path
                            )
                        )
                    }
                    fileDao.deleteAllTagsForFileInWorkspace(workspaceId, fileId)
                    fileDao.deleteWorkspaceFile(workspaceId, fileId)
                }
                fileDao.deleteOrphanFiles()
            }
        }

    suspend fun setFileTagsInWorkspace(
        workspaceId: Long,
        fileId: Long,
        orderedTagIds: List<Long>,
        timestampsOverride: Map<Long, Long?>? = null,
        pageIndicesOverride: Map<Long, Int?>? = null,
        childPathsOverride: Map<Long, String?>? = null
    ) = coordinator.withSharedAccess { db ->
        val fileDao = db.fileDao()
        db.withTransaction {
            val existingRows = fileDao.getFileTagsForFileInWorkspace(workspaceId, fileId).associateBy { it.tagId }
            fileDao.deleteAllTagsForFileInWorkspace(workspaceId, fileId)
            orderedTagIds.distinct().forEachIndexed { index, tagId ->
                val ts = if (timestampsOverride != null && timestampsOverride.containsKey(tagId)) {
                    timestampsOverride[tagId]
                } else {
                    existingRows[tagId]?.timestampMs
                }
                val pageIdx = if (pageIndicesOverride != null && pageIndicesOverride.containsKey(tagId)) {
                    pageIndicesOverride[tagId]
                } else {
                    existingRows[tagId]?.pageIndex
                }
                val childPath = if (childPathsOverride != null && childPathsOverride.containsKey(tagId)) {
                    childPathsOverride[tagId]
                } else {
                    existingRows[tagId]?.childPath
                }
                fileDao.insertWorkspaceFileTag(
                    WorkspaceFileTagEntity(
                        workspaceId = workspaceId,
                        fileId = fileId,
                        tagId = tagId,
                        sortOrder = index,
                        timestampMs = ts,
                        pageIndex = pageIdx,
                        childPath = childPath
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
    ) = coordinator.withSharedAccess { db ->
        val fileDao = db.fileDao()
        if (fileIds.isEmpty() || (tagsToAdd.isEmpty() && tagsToRemove.isEmpty())) return@withSharedAccess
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
    ) = coordinator.withSharedAccess { db ->
        val fileDao = db.fileDao()
        fileDao.updateFileTagTimestamp(workspaceId, fileId, tagId, timestampMs)
    }

    suspend fun setFileTagPageIndex(
        workspaceId: Long,
        fileId: Long,
        tagId: Long,
        pageIndex: Int?
    ) = coordinator.withSharedAccess { db ->
        val fileDao = db.fileDao()
        fileDao.updateFileTagPageIndex(workspaceId, fileId, tagId, pageIndex)
    }

    suspend fun setFileTagChildPath(
        workspaceId: Long,
        fileId: Long,
        tagId: Long,
        childPath: String?
    ) = coordinator.withSharedAccess { db ->
        db.fileDao().updateFileTagChildPath(workspaceId, fileId, tagId, childPath)
    }

    suspend fun relinkFile(fileId: Long, newFile: File): Result<Unit> = coordinator.withSharedAccess { db ->
        runCatching {
            val fileDao = db.fileDao()
            val isDirectory = fileDao.getById(fileId)?.isDirectory ?: false
            if (isDirectory) {
                if (!newFile.isDirectory) throw LocalizedMessageException(R.string.err_invalid_folder)
            } else if (!newFile.isFile) {
                throw LocalizedMessageException(R.string.err_relink_file_missing)
            }
            val path = runCatching { newFile.canonicalPath }.getOrDefault(newFile.absolutePath)
            val replacement = prepareMetadata(newFile, path, isDirectory = isDirectory)
            db.withTransaction {
                val conflict = fileDao.findByPath(path)
                if (conflict != null && conflict.id != fileId) {
                    throw LocalizedMessageException(R.string.err_relink_path_conflict)
                }
                fileDao.updateFileMetadata(
                    fileId, path, replacement.displayName, replacement.mimeType,
                    replacement.sizeBytes, replacement.partialHash, replacement.lastModified, replacement.isDirectory
                )
            }
            existenceTracker.putKnownExisting(path)
        }
    }

    /** Recovers missing files whose size and partial fingerprint match a file under [rootDir]. */
    suspend fun recoverMissingFilesInDirectory(rootDir: File): Int = coordinator.withSharedAccess { db ->
        val fileDao = db.fileDao()
        val missingFiles = fileDao.getAllFiles()
            .filter { !it.isDirectory && it.partialHash.isNotEmpty() && !File(it.filePath).exists() }
            .associateBy { it.id }
        if (missingFiles.isEmpty()) return@withSharedAccess 0

        val targets = missingFiles.values.map { FingerprintTarget(it.id, it.sizeBytes, it.partialHash) }
        val matches = FileFingerprint.scanForMatches(rootDir, targets)
        if (matches.isEmpty()) return@withSharedAccess 0

        val prepared = matches.map { (fileId, file) ->
            val original = missingFiles.getValue(fileId)
            val path = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            original to prepareMetadata(file, path, original.partialHash)
        }
        val recoveredPaths = db.withTransaction {
            buildList {
                for ((original, replacement) in prepared) {
                    if (fileDao.getById(original.id) != original) continue
                    val conflict = fileDao.findByPath(replacement.filePath)
                    if (conflict != null && conflict.id != original.id) continue
                    fileDao.updateFileMetadata(
                        original.id, replacement.filePath, replacement.displayName, replacement.mimeType,
                        replacement.sizeBytes, replacement.partialHash, replacement.lastModified, replacement.isDirectory
                    )
                    add(replacement.filePath)
                }
            }
        }
        recoveredPaths.forEach(existenceTracker::putKnownExisting)
        recoveredPaths.size
    }

    private fun prepareMetadata(
        file: File,
        path: String,
        partialHash: String? = null,
        isDirectory: Boolean = false
    ) = ManagedFileEntity(
        filePath = path,
        displayName = file.name,
        mimeType = if (isDirectory) MimeUtils.MIME_DIRECTORY else MimeUtils.detectMimeType(file),
        sizeBytes = if (isDirectory) 0L else file.length(),
        partialHash = if (isDirectory) "" else partialHash
            ?: runCatching { FileFingerprint.compute(file) }.getOrDefault(""),
        lastModified = file.lastModified(),
        isDirectory = isDirectory
    )
}
