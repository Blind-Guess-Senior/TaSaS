package io.github.blindguesssenior.tasas.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.blindguesssenior.tasas.data.repository.ThumbnailCachePolicy
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

object ThumbnailDiskCache {
    private const val MAX_BYTES = 512L * 1024 * 1024
    private const val TOUCH_INTERVAL_MS = 3_600_000L
    internal const val STALE_TEMP_AGE_MS = 5 * 60_000L
    private const val EXTENSION = ".webp"
    private const val TEMP_EXTENSION = ".tmp"

    @Volatile
    var policy: ThumbnailCachePolicy = ThumbnailCachePolicy.ALWAYS

    @Volatile
    private var directory: File? = null

    private val rwLock = ReentrantReadWriteLock()
    private val clearGeneration = AtomicLong(0L)

    internal var encodeBitmap: (Bitmap, OutputStream) -> Boolean = { bitmap, out ->
        bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, out)
    }
    internal var decodeBitmap: (String) -> Bitmap? = { path -> BitmapFactory.decodeFile(path) }

    internal fun resetBitmapCodecs() {
        encodeBitmap = { bitmap, out -> bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, out) }
        decodeBitmap = { path -> BitmapFactory.decodeFile(path) }
    }

    fun init(context: Context) = initForDir(File(context.cacheDir, "tasas_thumbs"))

    internal fun initForDir(dir: File) {
        directory = dir
    }

    fun read(key: String, nowMs: Long = System.currentTimeMillis()): Bitmap? = rwLock.read {
        val dir = directory ?: return@read null
        val currentPolicy = policy
        if (currentPolicy == ThumbnailCachePolicy.DISABLED) return@read null
        val file = fileForKey(dir, key)
        if (!file.isFile) return@read null
        val age = nowMs - file.lastModified()
        if (currentPolicy.ttlMs?.let { age > it } == true) {
            file.delete()
            return@read null
        }
        val bitmap = runCatching { decodeBitmap(file.path) }.getOrNull()
        if (bitmap != null && age > TOUCH_INTERVAL_MS) {
            runCatching { file.setLastModified(nowMs) }
        }
        bitmap
    }

    fun write(key: String, bitmap: Bitmap) {
        val dir = directory ?: return
        val genAtStart = clearGeneration.get()
        if (policy == ThumbnailCachePolicy.DISABLED || bitmap.isRecycled) return
        if (!dir.isDirectory && !dir.mkdirs()) return
        val target = fileForKey(dir, key)
        try {
            val temp = File.createTempFile("thumb-", TEMP_EXTENSION, dir)
            try {
                val compressed = temp.outputStream().use {
                    encodeBitmap(bitmap, it)
                }
                if (compressed) {
                    rwLock.read {
                        if (policy != ThumbnailCachePolicy.DISABLED &&
                            clearGeneration.get() == genAtStart &&
                            temp.isFile
                        ) {
                            if (!temp.renameTo(target) && temp.isFile) {
                                target.delete()
                                temp.renameTo(target)
                            }
                        }
                    }
                }
            } finally {
                temp.delete()
            }
        } catch (_: IOException) {
            // The app cache is optional and may be cleared by Android at any time.
        }
    }

    fun prune(nowMs: Long = System.currentTimeMillis()) {
        val currentPolicy = policy
        if (currentPolicy == ThumbnailCachePolicy.DISABLED) {
            clearDisk()
            return
        }
        rwLock.read {
            val ttlMs = currentPolicy.ttlMs
            val retained = cacheFiles().filter { file ->
                val age = nowMs - file.lastModified()
                when {
                    file.name.endsWith(TEMP_EXTENSION) -> {
                        if (age > STALE_TEMP_AGE_MS) {
                            file.delete()
                        }
                        false
                    }
                    ttlMs != null && age > ttlMs -> !file.delete()
                    else -> true
                }
            }
            var bytes = retained.sumOf { it.length() }
            if (bytes <= MAX_BYTES) return@read
            for (file in retained.sortedBy { it.lastModified() }) {
                val size = file.length()
                if (file.delete()) bytes -= size
                if (bytes <= MAX_BYTES) break
            }
        }
    }

    fun usageBytes(): Long = rwLock.read { cacheFiles().sumOf { it.length() } }

    fun clearDisk() = rwLock.write {
        clearGeneration.incrementAndGet()
        cacheFiles().forEach { it.delete() }
    }

    private fun cacheFiles(): List<File> = directory?.listFiles().orEmpty().filter { it.isFile }

    private fun fileForKey(dir: File, key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val name = hash.joinToString("") { "%02x".format(it) }
        return File(dir, name + EXTENSION)
    }
}
