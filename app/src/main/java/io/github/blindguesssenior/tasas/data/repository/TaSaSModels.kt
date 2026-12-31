package io.github.blindguesssenior.tasas.data.repository

enum class FilterMode { AND, OR }

enum class ViewMode { LIST, GRID }

enum class SortOrder {
    NAME_ASC,
    ADDED_DESC,
    MODIFIED_DESC,
    SIZE_DESC
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class FileTapAction { OPEN_FILE, EDIT_TAGS }

enum class TagSortOrder {
    NAME_ASC,
    COLOR,
    SELECTION_FREQ_DESC,
    CREATED_DESC,
    UPDATED_DESC
}

enum class WatchedFolderMode {
    FILES, FOLDERS;

    companion object {
        fun fromCode(code: String): WatchedFolderMode =
            entries.firstOrNull { it.name.equals(code, ignoreCase = true) } ?: FILES
    }
}

enum class ThumbnailCachePolicy(val ttlMs: Long?) {
    ALWAYS(null),
    DAYS_30(30L * 86_400_000L),
    DAYS_7(7L * 86_400_000L),
    DISABLED(0L)
}

data class ColorGroupItem(
    val id: Long,
    val workspaceId: Long = 0L,
    val name: String,
    val colorArgb: Int,
    val dynamicSlot: Int,
    val isBuiltin: Boolean = false,
    val sortOrder: Int = 0
)

data class WorkspaceItem(
    val id: Long,
    val name: String,
    val fileCount: Int,
    val createdAt: Long
)

data class TagItem(
    val id: Long,
    val name: String,
    val colorArgb: Int,
    val fileCount: Int = 0,
    val timestampMs: Long? = null,
    val pageIndex: Int? = null,
    val colorGroupId: Long? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val workspaceId: Long = 0L,
    val childPath: String? = null,
    val selectionCount: Int = 0
)

data class FileItem(
    val id: Long,
    val filePath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val partialHash: String,
    val lastModified: Long,
    val addedAt: Long,
    val tags: List<TagItem>,
    val isMissing: Boolean,
    val isDirectory: Boolean = false
)

data class GlobalSearchHit(
    val workspaceId: Long,
    val workspaceName: String,
    val file: FileItem
)

data class UserPreferences(
    val activeWorkspaceId: Long? = null,
    val viewMode: ViewMode = ViewMode.LIST,
    val sortOrder: SortOrder = SortOrder.ADDED_DESC,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val fileTapAction: FileTapAction = FileTapAction.EDIT_TAGS,
    val alwaysAskOpenWith: Boolean = false,
    val keepAndroidOpenDismissed: Boolean = false,
    val tagSortOrder: TagSortOrder = TagSortOrder.NAME_ASC,
    val tagGroupByColor: Boolean = false,
    val collapsedTagGroupIds: Set<Long> = emptySet(),
    val wallpaperTagColors: Boolean = false,
    val showColorGroupNames: Boolean = false,
    val tagBarExpanded: Boolean = false,
    val startupWorkspaceId: Long? = null,
    val thumbnailCachePolicy: ThumbnailCachePolicy = ThumbnailCachePolicy.ALWAYS
)

object TagColorPalette {
    const val NO_COLOR: Int = 0

    /**
     * The 5 built-in default color groups (and the only 5 groups that pull dynamic
     * wallpaper colors when [UserPreferences.wallpaperTagColors] is enabled).
     */
    val defaultGroupColors: List<Int> = listOf(
        0xFF2E7D32.toInt(), // Forest Green
        0xFF1565C0.toInt(), // Ocean Blue
        0xFFC62828.toInt(), // Crimson
        0xFFEF6C00.toInt(), // Amber Orange
        0xFF6A1B9A.toInt()  // Deep Purple
    )

    val colors: List<Int> = defaultGroupColors + listOf(
        0xFF00838F.toInt(), // Teal
        0xFFAD1457.toInt(), // Magenta
        0xFF4E342E.toInt(), // Warm Brown
        0xFF37474F.toInt(), // Slate Blue-Grey
        0xFF558B2F.toInt(), // Olive
        0xFF283593.toInt(), // Indigo
        0xFFF9A825.toInt()  // Gold
    )
}
