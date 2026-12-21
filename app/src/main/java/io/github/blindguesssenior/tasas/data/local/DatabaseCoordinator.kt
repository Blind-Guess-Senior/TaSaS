package io.github.blindguesssenior.tasas.data.local

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList

class DatabaseCoordinator(
    private val dbFactory: () -> TaSaSDatabase,
    initialDb: TaSaSDatabase = dbFactory()
) {
    @Volatile
    private var database: TaSaSDatabase = initialDb

    inner class ExclusiveDatabaseAccess internal constructor() {
        val database: TaSaSDatabase
            get() = this@DatabaseCoordinator.database

        fun replaceDatabase(): TaSaSDatabase {
            val next = dbFactory()
            this@DatabaseCoordinator.database = next
            replacementListeners.forEach { it() }
            _generation.update { it + 1 }
            return next
        }
    }

    private val _generation = MutableStateFlow(0)
    val generation: StateFlow<Int> = _generation.asStateFlow()

    private val access = Mutex()
    private val readersLock = Any()
    private var activeReaders = 0
    private var readersDone = CompletableDeferred(Unit)
    private val observers = MutableStateFlow<Job?>(SupervisorJob())
    private val replacementListeners = CopyOnWriteArrayList<() -> Unit>()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> observe(block: (TaSaSDatabase) -> Flow<T>): Flow<T> = generation.flatMapLatest {
        observers.flatMapLatest { session ->
            if (session == null) emptyFlow() else channelFlow {
                val db = database
                val observer = async(session) { block(db).collect { send(it) } }
                try {
                    observer.await()
                } finally {
                    observer.cancel()
                }
            }
        }
    }

    suspend fun <T> withSharedAccess(block: suspend (TaSaSDatabase) -> T): T =
        withContext(Dispatchers.IO) {
            access.withLock {
                synchronized(readersLock) {
                    if (activeReaders++ == 0) readersDone = CompletableDeferred()
                }
            }
            try {
                block(database)
            } finally {
                val drained = synchronized(readersLock) {
                    if (--activeReaders == 0) readersDone else null
                }
                drained?.complete(Unit)
            }
        }

    suspend fun <T> withExclusiveAccess(block: suspend ExclusiveDatabaseAccess.() -> T): T = access.withLock {
        // Hold admission closed while active operations finish and Room collectors detach.
        synchronized(readersLock) { readersDone }.await()
        val session = observers.value
        observers.value = null
        try {
            withContext(NonCancellable) { session?.cancelAndJoin() }
            currentCoroutineContext().ensureActive()
            ExclusiveDatabaseAccess().block()
        } finally {
            observers.value = SupervisorJob()
        }
    }

    internal fun onDatabaseReplaced(listener: () -> Unit) {
        replacementListeners.add(listener)
    }

    fun close() {
        database.close()
    }
}
