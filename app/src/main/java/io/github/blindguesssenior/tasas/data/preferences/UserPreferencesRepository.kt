package io.github.blindguesssenior.tasas.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.blindguesssenior.tasas.data.repository.FileTapAction
import io.github.blindguesssenior.tasas.data.repository.SortOrder
import io.github.blindguesssenior.tasas.data.repository.ThemeMode
import io.github.blindguesssenior.tasas.data.repository.UserPreferences
import io.github.blindguesssenior.tasas.data.repository.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "tasas_prefs")

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ACTIVE_WORKSPACE_ID = longPreferencesKey("active_workspace_id")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val FILE_TAP_ACTION = stringPreferencesKey("file_tap_action")
        val ALWAYS_ASK_OPEN_WITH = booleanPreferencesKey("always_ask_open_with")
        val KEEP_ANDROID_OPEN_DISMISSED = booleanPreferencesKey("keep_android_open_dismissed")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            activeWorkspaceId = prefs[Keys.ACTIVE_WORKSPACE_ID],
            viewMode = prefs[Keys.VIEW_MODE]
                ?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() }
                ?: ViewMode.LIST,
            sortOrder = prefs[Keys.SORT_ORDER]
                ?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() }
                ?: SortOrder.ADDED_DESC,
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            fileTapAction = prefs[Keys.FILE_TAP_ACTION]
                ?.let { runCatching { FileTapAction.valueOf(it) }.getOrNull() }
                ?: FileTapAction.OPEN_FILE,
            alwaysAskOpenWith = prefs[Keys.ALWAYS_ASK_OPEN_WITH] ?: false,
            keepAndroidOpenDismissed = prefs[Keys.KEEP_ANDROID_OPEN_DISMISSED] ?: false
        )
    }

    suspend fun setActiveWorkspaceId(workspaceId: Long) {
        context.dataStore.edit { it[Keys.ACTIVE_WORKSPACE_ID] = workspaceId }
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
}
