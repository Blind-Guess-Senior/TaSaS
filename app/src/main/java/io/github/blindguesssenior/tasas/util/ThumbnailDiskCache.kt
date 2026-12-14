package io.github.blindguesssenior.tasas.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.blindguesssenior.tasas.data.repository.ThumbnailCachePolicy
import java.io.File
import java.io.IOException
import java.security.MessageDigest

object ThumbnailDiskCache {
    private const val MAX_BYTES = 512L * 1024 * 1024
    private const val TOUCH_INTERVAL_MS = 3_600_000L
    private const val EXTENSION = ".webp"
    private const val TEMP_EXTENSION = ".tmp"

    @Volatile
    var policy: ThumbnailCachePolicy = ThumbnailCachePolicy.ALWAYS

    private val lock = Any()
    private var directory: File? = null

    fun init(context: Context) = initForDir(File(context.cacheDir, "tasas_thumbs"))

    internal fun initForDir(dir: File) {
        synchronized(lock) {
            directory = dir
        }
    }

    fun read(key: String, nowMs: Long = System.currentTimeMillis()): Bitmap? = synchronized(lock) {
        val dir = directory ?: return null
        val currentPolicy = policy
        if (currentPolicy == ThumbnailCachePolicy.DISABLED) return null
        val file = fileForKey(dir, key)
        if (!file.isFile) return null
        val age = nowMs - file.lastModified()
        if (currentPolicy.ttlMs?.let { age > it } == true) {
            file.delete()
            return null
        }
        val bitmap = BitmapFactory.decodeFile(file.path)
        if (bitmap != null && age > TOUCH_INTERVAL_MS) file.setLastModified(nowMs)
        bitmap
    }

    fun write(key: String, bitmap: Bitmap) {
        synchronized(lock) {
            val dir = directory ?: return
            if (policy == ThumbnailCachePolicy.DISABLED || bitmap.isRecycled) return
            if (!dir.isDirectory && !dir.mkdirs()) return
            val target = fileForKey(dir, key)
            try {
                val temp = File.createTempFile("thumb-", TEMP_EXTENSION, dir)
                try {
                    val compressed = temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, it) }
                    if (compressed && policy != ThumbnailCachePolicy.DISABLED) temp.renameTo(target)
                } finally {
                    temp.delete()
                }
            } catch (_: IOException) {
                // The app cache is optional and may be cleared by Android at any time.
            }
        }
    }

    fun prune(nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val currentPolicy = policy
            if (currentPolicy == ThumbnailCachePolicy.DISABLED) {
                clearDisk()
                return
            }
            val ttlMs = currentPolicy.ttlMs
            val retained = cacheFiles().filter { file ->
                if (file.name.endsWith(TEMP_EXTENSION) ||
                    (ttlMs != null && nowMs - file.lastModified() > ttlMs)
                ) {
                    !file.delete()
                } else {
                    true
                }
            }
            var bytes = retained.sumOf { it.length() }
            if (bytes <= MAX_BYTES) return
            for (file in retained.sortedBy { it.lastModified() }) {
                val size = file.length()
                if (file.delete()) bytes -= size
                if (bytes <= MAX_BYTES) break
            }
        }
    }

    fun usageBytes(): Long = synchronized(lock) { cacheFiles().sumOf { it.length() } }

    fun clearDisk() {
        synchronized(lock) {
            cacheFiles().forEach { it.delete() }
        }
    }

    private fun cacheFiles(): List<File> = directory?.listFiles().orEmpty().filter { it.isFile }

    private fun fileForKey(dir: File, key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val name = hash.joinToString("") { "%02x".format(it) }
        return File(dir, name + EXTENSION)
    }
}
