package io.github.blindguesssenior.tasas.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.SortOrder
import io.github.blindguesssenior.tasas.data.repository.TagSortOrder
import io.github.blindguesssenior.tasas.data.repository.ThemeMode
import io.github.blindguesssenior.tasas.data.repository.ThumbnailCachePolicy
import io.github.blindguesssenior.tasas.data.repository.UserPreferences
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "tasas_prefs")

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ACTIVE_WORKSPACE_ID = longPreferencesKey("active_workspace_id")
        val STARTUP_WORKSPACE_ID = longPreferencesKey("startup_workspace_id")
        val THUMBNAIL_CACHE_POLICY = stringPreferencesKey("thumbnail_cache_policy")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val FILE_TAP_ACTION = stringPreferencesKey("file_tap_action")
        val ALWAYS_ASK_OPEN_WITH = booleanPreferencesKey("always_ask_open_with")
        val KEEP_ANDROID_OPEN_DISMISSED = booleanPreferencesKey("keep_android_open_dismissed")
        val TAG_SORT_ORDER = stringPreferencesKey("tag_sort_order")
        val TAG_GROUP_BY_COLOR = booleanPreferencesKey("tag_group_by_color")
        val COLLAPSED_TAG_GROUP_IDS = stringSetPreferencesKey("collapsed_tag_group_ids")
        val WALLPAPER_TAG_COLORS = booleanPreferencesKey("wallpaper_tag_colors")
        val SHOW_COLOR_GROUP_NAMES = booleanPreferencesKey("show_color_group_names")
        val TAG_BAR_EXPANDED = booleanPreferencesKey("tag_bar_expanded")
    }

    private val defaults = UserPreferences()

    val preferences: Flow<UserPreferences> = context.dataStore.data.map(::fromPreferences)

    internal fun fromPreferences(prefs: Preferences): UserPreferences = UserPreferences(
        activeWorkspaceId = prefs[Keys.ACTIVE_WORKSPACE_ID] ?: defaults.activeWorkspaceId,
        viewMode = prefs[Keys.VIEW_MODE]
            ?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() }
            ?: defaults.viewMode,
        sortOrder = prefs[Keys.SORT_ORDER]
            ?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() }
            ?: defaults.sortOrder,
        themeMode = prefs[Keys.THEME_MODE]
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: defaults.themeMode,
        dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: defaults.dynamicColor,
        fileTapAction = prefs[Keys.FILE_TAP_ACTION]
            ?.let { runCatching { FileTapAction.valueOf(it) }.getOrNull() }
            ?: defaults.fileTapAction,
        alwaysAskOpenWith = prefs[Keys.ALWAYS_ASK_OPEN_WITH] ?: defaults.alwaysAskOpenWith,
        keepAndroidOpenDismissed = prefs[Keys.KEEP_ANDROID_OPEN_DISMISSED] ?: defaults.keepAndroidOpenDismissed,
        tagSortOrder = prefs[Keys.TAG_SORT_ORDER]
            ?.let { runCatching { TagSortOrder.valueOf(it) }.getOrNull() }
            ?: defaults.tagSortOrder,
        tagGroupByColor = prefs[Keys.TAG_GROUP_BY_COLOR] ?: defaults.tagGroupByColor,
        collapsedTagGroupIds = prefs[Keys.COLLAPSED_TAG_GROUP_IDS]
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            ?: defaults.collapsedTagGroupIds,
        wallpaperTagColors = prefs[Keys.WALLPAPER_TAG_COLORS] ?: defaults.wallpaperTagColors,
        showColorGroupNames = prefs[Keys.SHOW_COLOR_GROUP_NAMES] ?: defaults.showColorGroupNames,
        tagBarExpanded = prefs[Keys.TAG_BAR_EXPANDED] ?: defaults.tagBarExpanded,
        startupWorkspaceId = prefs[Keys.STARTUP_WORKSPACE_ID] ?: defaults.startupWorkspaceId,
        thumbnailCachePolicy = ThumbnailCachePolicy.entries
            .firstOrNull { it.name == prefs[Keys.THUMBNAIL_CACHE_POLICY] }
            ?: defaults.thumbnailCachePolicy
    )

    suspend fun setActiveWorkspaceId(workspaceId: Long) {
        context.dataStore.edit { it[Keys.ACTIVE_WORKSPACE_ID] = workspaceId }
    }

    suspend fun setStartupWorkspaceId(workspaceId: Long?) {
        context.dataStore.edit {
            if (workspaceId == null) {
                it.remove(Keys.STARTUP_WORKSPACE_ID)
            } else {
                it[Keys.STARTUP_WORKSPACE_ID] = workspaceId
            }
        }
    }

    suspend fun setThumbnailCachePolicy(policy: ThumbnailCachePolicy) {
        context.dataStore.edit { it[Keys.THUMBNAIL_CACHE_POLICY] = policy.name }
    }

    suspend fun setViewMode(viewMode: ViewMode) {
        context.dataStore.edit { it[Keys.VIEW_MODE] = viewMode.name }
    }

    suspend fun setSortOrder(sortOrder: SortOrder) {
        context.dataStore.edit { it[Keys.SORT_ORDER] = sortOrder.name }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = themeMode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setFileTapAction(action: FileTapAction) {
        context.dataStore.edit { it[Keys.FILE_TAP_ACTION] = action.name }
    }

    suspend fun setAlwaysAskOpenWith(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ALWAYS_ASK_OPEN_WITH] = enabled }
    }

    suspend fun dismissKeepAndroidOpen() {
        context.dataStore.edit { it[Keys.KEEP_ANDROID_OPEN_DISMISSED] = true }
    }

    suspend fun setTagSortOrder(order: TagSortOrder) {
        context.dataStore.edit { it[Keys.TAG_SORT_ORDER] = order.name }
    }

    suspend fun setTagGroupByColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TAG_GROUP_BY_COLOR] = enabled }
    }

    suspend fun setCollapsedTagGroupIds(groupIds: Set<Long>) {
        context.dataStore.edit {
            if (groupIds.isEmpty()) {
                it.remove(Keys.COLLAPSED_TAG_GROUP_IDS)
            } else {
                it[Keys.COLLAPSED_TAG_GROUP_IDS] = groupIds.mapTo(HashSet()) { id -> id.toString() }
            }
        }
    }

    suspend fun setWallpaperTagColors(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.WALLPAPER_TAG_COLORS] = enabled
            if (enabled) {
                it[Keys.SHOW_COLOR_GROUP_NAMES] = true
            }
        }
    }

    suspend fun setShowColorGroupNames(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_COLOR_GROUP_NAMES] = enabled }
    }

    suspend fun setTagBarExpanded(expanded: Boolean) {
        context.dataStore.edit { it[Keys.TAG_BAR_EXPANDED] = expanded }
    }
}
