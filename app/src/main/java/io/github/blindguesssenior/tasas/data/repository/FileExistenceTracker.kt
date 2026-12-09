package io.github.blindguesssenior.tasas.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class FileExistenceTracker {
    private val cache = ConcurrentHashMap<String, Boolean>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun isMissing(path: String): Boolean = !cache.computeIfAbsent(path) { File(it).exists() }

    suspend fun refreshAll(paths: Collection<String> = emptyList()) = withContext(Dispatchers.IO) {
        var changed = false
        for (path in paths.ifEmpty { cache.keys.toList() }) {
            cache.compute(path) { _, previous ->
                val exists = File(path).exists()
                if (previous != null && previous != exists) changed = true
                exists
            }
        }
        if (changed) _version.update { it + 1 }
    }

    fun putKnownExisting(path: String) {
        if (cache.put(path, true) == false) _version.update { it + 1 }
    }

    fun invalidate(path: String) {
        if (cache.remove(path) != null) _version.update { it + 1 }
    }

    fun clear() = cache.clear()
}
