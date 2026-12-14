package io.github.blindguesssenior.tasas.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.blindguesssenior.tasas.AppContainer
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity
import io.github.blindguesssenior.tasas.data.local.entity.WatchedFolderEntity
import io.github.blindguesssenior.tasas.data.repository.WatchedFolderMode
import io.github.blindguesssenior.tasas.util.localizedMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

@OptIn(ExperimentalCoroutinesApi::class)
class AutomationViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.repository
    private val whileSubscribed = SharingStarted.WhileSubscribed(5_000)
    private val activeWorkspaceFlow = container.observeActiveWorkspace()
        .distinctUntilChanged()
        .shareIn(viewModelScope, whileSubscribed, replay = 1)
    private val activeWorkspaceIdFlow = activeWorkspaceFlow.map { it?.id }.distinctUntilChanged()

    val activeWorkspaceName = activeWorkspaceFlow.map { it?.name.orEmpty() }
        .stateIn(viewModelScope, whileSubscribed, "")

    val watchedFolders: StateFlow<List<WatchedFolderEntity>> = activeWorkspaceIdFlow
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repo.observeWatchedFolders(id) }
        .stateIn(viewModelScope, whileSubscribed, emptyList())

    val autoTagRules: StateFlow<List<AutoTagRuleEntity>> = activeWorkspaceIdFlow
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repo.observeAutoTagRules(id) }
        .stateIn(viewModelScope, whileSubscribed, emptyList())

    private val busyCount = MutableStateFlow(0)
    val isBusy = busyCount.map { it > 0 }.stateIn(viewModelScope, whileSubscribed, false)

    private val snackbarChannel = Channel<String>(Channel.BUFFERED)
    val snackbarMessages = snackbarChannel.receiveAsFlow()

    fun setWatchedFolderEnabled(id: Long, enabled: Boolean) = launchGuarded {
        repo.setWatchedFolderEnabled(id, enabled)
    }

    fun setWatchedFolderRecursive(id: Long, recursive: Boolean) = launchGuarded {
        repo.setWatchedFolderRecursive(id, recursive)
    }

    fun setWatchedFolderMode(id: Long, mode: WatchedFolderMode) = launchGuarded {
        repo.setWatchedFolderMode(id, mode)
    }

    fun deleteWatchedFolder(id: Long) = launchGuarded {
        repo.deleteWatchedFolder(id)
        showMessage(R.string.msg_watched_folder_removed)
    }

    fun syncWatchedFolders() = launchGuarded(busy = true) {
        container.watchedFolderSyncMutex.withLock {
            val workspaceId = container.observeActiveWorkspace().first()?.id ?: return@withLock
            repo.refreshFileExistence()
            val count = repo.syncWatchedFoldersForWorkspace(workspaceId)
            if (count > 0) showMessage(R.string.msg_sync_imported_count, count)
            else showMessage(R.string.msg_sync_up_to_date)
        }
    }

    fun saveAutoTagRule(rule: AutoTagRuleEntity) = launchGuarded {
        val workspaceId = container.observeActiveWorkspace().first()?.id ?: return@launchGuarded
        if (rule.id != 0L && rule.workspaceId != workspaceId) return@launchGuarded
        repo.saveAutoTagRule(rule.copy(workspaceId = workspaceId)).getOrThrow()
        showMessage(R.string.msg_rule_saved)
    }

    fun setAutoTagRuleEnabled(id: Long, enabled: Boolean) = launchGuarded {
        repo.setAutoTagRuleEnabled(id, enabled)
    }

    fun deleteAutoTagRule(id: Long) = launchGuarded {
        repo.deleteAutoTagRule(id)
        showMessage(R.string.msg_rule_deleted)
    }

    fun applyAutoTagRulesToActiveWorkspace() = launchGuarded(busy = true) {
        val workspaceId = container.observeActiveWorkspace().first()?.id ?: return@launchGuarded
        val count = repo.applyAutoTagRulesToWorkspace(workspaceId)
        if (count > 0) showMessage(R.string.msg_rules_applied_count, count)
        else showMessage(R.string.msg_rules_applied_none)
    }

    private fun showMessage(resId: Int, vararg args: Any) {
        snackbarChannel.trySend(container.appContext.getString(resId, *args))
    }

    private fun launchGuarded(busy: Boolean = false, block: suspend () -> Unit) {
        viewModelScope.launch {
            if (busy) busyCount.update { it + 1 }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                snackbarChannel.trySend(e.localizedMessage(container.appContext))
            } finally {
                if (busy) busyCount.update { it - 1 }
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AutomationViewModel(container) as T
    }
}
