package io.github.blindguesssenior.tasas.data.repository

import androidx.room.withTransaction
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.local.DatabaseCoordinator
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.data.local.dao.TagWithCount
import io.github.blindguesssenior.tasas.data.local.entity.ColorGroupEntity
import io.github.blindguesssenior.tasas.data.local.entity.TagEntity
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class TagAndColorStore(private val coordinator: DatabaseCoordinator) {
    fun observeColorGroups(workspaceId: Long): Flow<List<ColorGroupItem>> =
        coordinator.observe { it.colorGroupDao().observeByWorkspace(workspaceId) }.map { list ->
            list.map { it.toColorGroupItem() }
        }

    fun observeAllColorGroups(): Flow<List<ColorGroupItem>> =
        coordinator.observe { it.colorGroupDao().observeAll() }.map { list ->
            list.map { it.toColorGroupItem() }
        }

    private fun ColorGroupEntity.toColorGroupItem() = ColorGroupItem(
        id = id,
        workspaceId = workspaceId,
        name = name,
        colorArgb = colorArgb,
        dynamicSlot = dynamicSlot,
        isBuiltin = isBuiltin,
        sortOrder = sortOrder
    )

    suspend fun ensureDefaultColorGroupsForAllWorkspaces() = coordinator.withSharedAccess { db ->
        db.withTransaction {
            for (workspace in db.workspaceDao().getAll()) {
                ensureDefaultColorGroupsInTransaction(db, workspace.id)
            }
        }
    }

    suspend fun ensureDefaultColorGroupsForWorkspace(workspaceId: Long) = coordinator.withSharedAccess { db ->
        db.withTransaction { ensureDefaultColorGroupsInTransaction(db, workspaceId) }
    }

    /** Seeds built-in groups and links legacy colored tags to a matching group. */
    suspend fun ensureDefaultColorGroupsInTransaction(db: TaSaSDatabase, workspaceId: Long) {
        val colorGroupDao = db.colorGroupDao()
        val tagDao = db.tagDao()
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

    suspend fun createColorGroup(
        workspaceId: Long,
        name: String,
        colorArgb: Int
    ): Result<Long> = coordinator.withSharedAccess { db ->
        runCatching {
            val trimmed = name.trim()
            db.withTransaction {
                val colorGroupDao = db.colorGroupDao()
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
    }

    suspend fun updateColorGroup(
        id: Long,
        name: String,
        colorArgb: Int
    ): Result<Unit> = coordinator.withSharedAccess { db ->
        runCatching {
            db.withTransaction {
                val colorGroupDao = db.colorGroupDao()
                val existing = colorGroupDao.getById(id)
                    ?: throw LocalizedMessageException(R.string.err_color_group_not_found)
                colorGroupDao.update(
                    id = id,
                    name = name.trim(),
                    colorArgb = colorArgb,
                    dynamicSlot = existing.dynamicSlot
                )
                db.tagDao().updateColorArgbForGroup(id, colorArgb)
            }
        }
    }

    suspend fun deleteColorGroup(id: Long) = coordinator.withSharedAccess { db ->
        db.withTransaction {
            val colorGroupDao = db.colorGroupDao()
            val existing = colorGroupDao.getById(id) ?: return@withTransaction
            if (existing.isBuiltin) return@withTransaction
            db.tagDao().updateColorArgbForGroup(id, TagColorPalette.NO_COLOR)
            colorGroupDao.deleteById(id)
        }
    }

    fun observeWorkspaceTags(workspaceId: Long): Flow<List<TagItem>> =
        coordinator.observe { it.tagDao().observeWorkspaceTagsWithCount(workspaceId) }
            .map { tags -> tags.map { it.toTagItem() } }

    fun observeAllTags(): Flow<List<TagItem>> =
        coordinator.observe { it.tagDao().observeAllTagsWithCount() }
            .map { tags -> tags.map { it.toTagItem() } }

    private fun TagWithCount.toTagItem() = TagItem(
        id = id,
        name = name,
        colorArgb = colorArgb,
        fileCount = fileCount,
        colorGroupId = colorGroupId,
        createdAt = createdAt,
        updatedAt = updatedAt,
        workspaceId = workspaceId,
        selectionCount = selectionCount
    )

    suspend fun incrementTagSelectionCounts(tagIds: Collection<Long>) {
        val ids = tagIds.distinct()
        if (ids.isEmpty()) return
        coordinator.withSharedAccess { db ->
            db.tagDao().incrementSelectionCounts(ids)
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
    ): Result<Long> = coordinator.withSharedAccess { db ->
        runCatching {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) throw LocalizedMessageException(R.string.err_tag_name_empty)
            val now = System.currentTimeMillis()
            db.withTransaction {
                validateColorGroup(db, workspaceId, colorGroupId)
                val tagDao = db.tagDao()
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
    ): Result<Unit> = coordinator.withSharedAccess { db ->
        runCatching {
            val trimmed = newName.trim()
            if (trimmed.isEmpty()) throw LocalizedMessageException(R.string.err_tag_name_empty)
            db.withTransaction {
                val tagDao = db.tagDao()
                val tag = tagDao.getById(tagId) ?: return@withTransaction
                validateColorGroup(db, tag.workspaceId, colorGroupId)
                tagDao.updateTag(
                    id = tagId,
                    name = trimmed,
                    colorArgb = colorArgb,
                    colorGroupId = colorGroupId
                )
            }
        }
    }

    private suspend fun validateColorGroup(db: TaSaSDatabase, workspaceId: Long, groupId: Long?) {
        if (groupId != null && db.colorGroupDao().getById(groupId)?.workspaceId != workspaceId) {
            throw LocalizedMessageException(R.string.err_color_group_not_found)
        }
    }

    suspend fun removeTagFromWorkspace(workspaceId: Long, tagId: Long) =
        coordinator.withSharedAccess { db ->
            db.withTransaction {
                val tagDao = db.tagDao()
                tagDao.deleteWorkspaceFileTagsForTag(workspaceId, tagId)
                tagDao.deleteTagInWorkspace(workspaceId, tagId)
            }
        }
}
