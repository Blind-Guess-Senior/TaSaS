package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

internal fun thumbnailLastModified(file: File, lastModified: Long): Long =
    if (lastModified > 0L) lastModified else file.lastModified()

internal class ThumbnailDecodeCache(
    maxSizeKiB: Int,
    decodeConcurrency: Int = 3,
    private val failureTtlMs: Long = 5 * 60_000L,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val awaitTurn: suspend () -> Unit = {}
) {
    private class InFlight(val deferred: Deferred<Bitmap?>) {
        var waiters: Int = 0
    }

    private val bitmaps = object : LruCache<String, Bitmap>(maxSizeKiB) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }
    private val failures = LinkedHashMap<String, Long>()
    private val cacheLock = Any()
    private var generation = 0L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val decodePermits = Semaphore(decodeConcurrency)
    private val inFlightMutex = Mutex()
    private val inFlight = HashMap<String, InFlight>()

    fun get(key: String): Bitmap? = bitmaps.get(key)

    suspend fun getCachedOnly(key: String): Bitmap? {
        val currentGeneration = synchronized(cacheLock) {
            bitmaps.get(key)?.let { return it }
            generation
        }
        val cachedOnDisk = withContext(Dispatchers.IO) {
            ThumbnailDiskCache.read(key)
        } ?: return null
        synchronized(cacheLock) {
            if (currentGeneration == generation && bitmaps.get(key) == null) {
                bitmaps.put(key, cachedOnDisk)
            }
        }
        return cachedOnDisk
    }

    fun put(key: String, bitmap: Bitmap) {
        val genAtPut = synchronized(cacheLock) {
            failures.remove(key)
            bitmaps.put(key, bitmap)
            generation
        }
        scope.launch {
            if (synchronized(cacheLock) { generation == genAtPut }) {
                ThumbnailDiskCache.write(key, bitmap)
            }
        }
    }

    fun clear() = synchronized(cacheLock) {
        generation++
        bitmaps.evictAll()
        failures.clear()
    }

    suspend fun getOrDecode(key: String, useCache: Boolean = true, decode: suspend () -> Bitmap?): Bitmap? {
        val (requestKey, entry) = inFlightMutex.withLock {
            val currentGeneration = synchronized(cacheLock) {
                if (useCache) {
                    bitmaps.get(key)?.let { return it }
                    if (isRecentFailureLocked(key)) return null
                }
                generation
            }
            val reqKey = "$currentGeneration@$useCache@$key"
            val active = inFlight[reqKey]?.takeUnless { it.deferred.isCancelled } ?: InFlight(
                scope.async(start = CoroutineStart.LAZY) {
                    decodeAndStore(key, useCache, currentGeneration, decode)
                }
            ).also { created ->
                inFlight[reqKey] = created
                created.deferred.start()
            }
            active.waiters++
            reqKey to active
        }
        return try {
            entry.deferred.await()
        } finally {
            withContext(NonCancellable) {
                inFlightMutex.withLock {
                    entry.waiters--
                    if (entry.waiters == 0) {
                        if (!entry.deferred.isCompleted) entry.deferred.cancel()
                        if (inFlight[requestKey] === entry) inFlight.remove(requestKey)
                    }
                }
            }
        }
    }

    private suspend fun decodeAndStore(
        key: String,
        useCache: Boolean,
        generationAtStart: Long,
        decode: suspend () -> Bitmap?
    ): Bitmap? {
        if (useCache) {
            ThumbnailDiskCache.read(key)?.let { cachedOnDisk ->
                synchronized(cacheLock) {
                    if (generationAtStart == generation && bitmaps.get(key) == null) {
                        bitmaps.put(key, cachedOnDisk)
                    }
                }
                return cachedOnDisk
            }
        }
        awaitTurn()
        val bitmap = decodePermits.withPermit {
            try {
                decode()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        if (useCache) {
            val shouldPersist = synchronized(cacheLock) {
                // An older decode must not repopulate RAM or disk after a clear.
                val stillCurrent = generationAtStart == generation
                if (stillCurrent && bitmaps.get(key) == null) {
                    if (bitmap != null) {
                        bitmaps.put(key, bitmap)
                    } else {
                        recordFailureLocked(key)
                    }
                }
                stillCurrent && bitmap != null
            }
            if (shouldPersist && bitmap != null) ThumbnailDiskCache.write(key, bitmap)
        }
        return bitmap
    }

    private fun isRecentFailureLocked(key: String): Boolean {
        val expiresAt = failures[key] ?: return false
        if (nowMs() >= expiresAt) {
            failures.remove(key)
            return false
        }
        return true
    }

    private fun recordFailureLocked(key: String) {
        failures.remove(key)
        failures[key] = nowMs() + failureTtlMs
        while (failures.size > MAX_FAILURES) {
            failures.remove(failures.keys.first())
        }
    }

    private companion object {
        const val MAX_FAILURES = 256
    }
}
