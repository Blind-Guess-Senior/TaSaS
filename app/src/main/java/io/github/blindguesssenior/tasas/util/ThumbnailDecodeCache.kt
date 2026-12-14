package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File

internal fun thumbnailLastModified(file: File, lastModified: Long): Long =
    if (lastModified > 0L) lastModified else file.lastModified()

internal class ThumbnailDecodeCache(maxSizeKiB: Int) {
    private val bitmaps = object : LruCache<String, Bitmap>(maxSizeKiB) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }
    private val failures = LinkedHashSet<String>()
    private val cacheLock = Any()
    private var generation = 0L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val decodePermits = Semaphore(3)
    private val inFlightMutex = Mutex()
    private val inFlight = HashMap<String, Deferred<Bitmap?>>()

    fun get(key: String): Bitmap? = bitmaps.get(key)

    fun put(key: String, bitmap: Bitmap) {
        synchronized(cacheLock) {
            failures.remove(key)
            bitmaps.put(key, bitmap)
        }
        scope.launch { ThumbnailDiskCache.write(key, bitmap) }
    }

    fun clear() = synchronized(cacheLock) {
        generation++
        bitmaps.evictAll()
        failures.clear()
    }

    suspend fun getOrDecode(key: String, useCache: Boolean = true, decode: suspend () -> Bitmap?): Bitmap? {
        val deferred = inFlightMutex.withLock {
            val currentGeneration = synchronized(cacheLock) {
                if (useCache) {
                    bitmaps.get(key)?.let { return it }
                    if (key in failures) return null
                }
                generation
            }
            val requestKey = "$currentGeneration@$useCache@$key"
            inFlight[requestKey] ?: scope.async(start = CoroutineStart.LAZY) {
                try {
                    val cachedOnDisk = if (useCache) ThumbnailDiskCache.read(key) else null
                    val bitmap = cachedOnDisk ?: decodePermits.withPermit {
                        try {
                            decode()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (useCache) {
                        synchronized(cacheLock) {
                            // An older decode must not repopulate RAM after a clear.
                            if (currentGeneration == generation && bitmaps.get(key) == null) {
                                if (bitmap != null) {
                                    bitmaps.put(key, bitmap)
                                } else {
                                    failures.add(key)
                                    if (failures.size > MAX_FAILURES) failures.remove(failures.first())
                                }
                            }
                        }
                        if (cachedOnDisk == null && bitmap != null) ThumbnailDiskCache.write(key, bitmap)
                    }
                    bitmap
                } finally {
                    inFlightMutex.withLock { inFlight.remove(requestKey) }
                }
            }.also { request ->
                // Scrolling one caller offscreen must not cancel other callers' shared decode.
                inFlight[requestKey] = request
                request.start()
            }
        }
        return deferred.await()
    }

    private companion object {
        const val MAX_FAILURES = 256
    }
}
