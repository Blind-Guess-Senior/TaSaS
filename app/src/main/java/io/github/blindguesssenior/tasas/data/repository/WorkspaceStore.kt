package io.github.blindguesssenior.tasas.data.repository

import androidx.room.withTransaction
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.local.DatabaseCoordinator
import io.github.blindguesssenior.tasas.data.local.entity.WorkspaceEntity
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class WorkspaceStore(
    private val coordinator: DatabaseCoordinator,
    private val tags: TagAndColorStore
) {
    fun observeWorkspaces(): Flow<List<WorkspaceItem>> =
        coordinator.observe { it.workspaceDao().observeAllWithFileCount() }.map { workspaces ->
            workspaces.map { WorkspaceItem(it.id, it.name, it.fileCount, it.createdAt) }
        }

    suspend fun ensureDefaultWorkspace(): Long = coordinator.withSharedAccess { db ->
        db.withTransaction {
            val workspaceDao = db.workspaceDao()
            val existing = workspaceDao.getAll()
            if (existing.isEmpty()) {
                val id = workspaceDao.insert(WorkspaceEntity(name = "Default", sortOrder = 0))
                tags.ensureDefaultColorGroupsInTransaction(db, id)
                id
            } else {
                for (workspace in existing) tags.ensureDefaultColorGroupsInTransaction(db, workspace.id)
                existing.first().id
            }
        }
    }

    suspend fun createWorkspace(name: String): Result<Long> = coordinator.withSharedAccess { db ->
        runCatching {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) throw LocalizedMessageException(R.string.err_workspace_name_empty)
            db.withTransaction {
                val workspaceDao = db.workspaceDao()
                val nextOrder = (workspaceDao.getMaxSortOrder() ?: -1) + 1
                val id = workspaceDao.insert(WorkspaceEntity(name = trimmed, sortOrder = nextOrder))
                tags.ensureDefaultColorGroupsInTransaction(db, id)
                id
            }
        }
    }

    suspend fun renameWorkspace(id: Long, newName: String): Result<Unit> = coordinator.withSharedAccess { db ->
        runCatching {
            val trimmed = newName.trim()
            if (trimmed.isEmpty()) throw LocalizedMessageException(R.string.err_workspace_name_empty)
            db.workspaceDao().rename(id, trimmed)
        }
    }

    suspend fun deleteWorkspace(id: Long): Result<Unit> = coordinator.withSharedAccess { db ->
        runCatching {
            db.withTransaction {
                val workspaceDao = db.workspaceDao()
                if (workspaceDao.count() <= 1) {
                    throw LocalizedMessageException(R.string.err_workspace_keep_one)
                }
                workspaceDao.deleteById(id)
                db.fileDao().deleteOrphanFiles()
            }
        }
    }
}
