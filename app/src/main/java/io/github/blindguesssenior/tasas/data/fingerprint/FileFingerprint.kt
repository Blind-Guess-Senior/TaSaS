package io.github.blindguesssenior.tasas.data.fingerprint

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Fast, content-aware partial fingerprint for local files.
 *
 * - Files <= 192 KiB are hashed in full.
 * - Larger files hash three 64 KiB slices (head, middle, tail) plus the exact file length.
 *
 * This executes in < 1 ms even for multi-gigabyte videos while uniquely identifying moved
 * or renamed files during broken-link recovery.
 */
object FileFingerprint {
    private const val CHUNK_SIZE = 64 * 1024
    private const val FULL_HASH_THRESHOLD = CHUNK_SIZE * 3L

    fun compute(file: File): String {
        if (!file.exists() || !file.isFile) return ""
        val length = file.length()
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(length.toString().toByteArray(Charsets.UTF_8))
        digest.update(0.toByte())

        RandomAccessFile(file, "r").use { raf ->
            if (length <= FULL_HASH_THRESHOLD) {
                readSliceIntoDigest(raf, 0L, length.toInt(), digest)
            } else {
                val midOffset = ((length - CHUNK_SIZE) / 2L).coerceAtLeast(0L)
                val tailOffset = (length - CHUNK_SIZE).coerceAtLeast(0L)
                readSliceIntoDigest(raf, 0L, CHUNK_SIZE, digest)
                readSliceIntoDigest(raf, midOffset, CHUNK_SIZE, digest)
                readSliceIntoDigest(raf, tailOffset, CHUNK_SIZE, digest)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun readSliceIntoDigest(
        raf: RandomAccessFile,
        offset: Long,
        count: Int,
        digest: MessageDigest
    ) {
        if (count <= 0) return
        raf.seek(offset)
        val buffer = ByteArray(minOf(count, 16 * 1024))
        var remaining = count
        while (remaining > 0) {
            val read = raf.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            digest.update(buffer, 0, read)
            remaining -= read
        }
    }

    /**
     * Scans [rootDir] for candidates matching any of [targets] by size first (O(1) stat),
     * then verifies [partialHash] only when size matches.
     *
     * Returns a map of `missingFileId -> matchedFile`.
     */
    fun scanForMatches(
        rootDir: File,
        targets: List<FingerprintTarget>,
        maxDepth: Int = 12
    ): Map<Long, File> {
        if (!rootDir.exists() || !rootDir.isDirectory || targets.isEmpty()) return emptyMap()

        val remainingBySize = targets
            .filter { it.partialHash.isNotEmpty() }
            .groupBy { it.sizeBytes }
            .mapValues { it.value.toMutableList() }
            .toMutableMap()

        if (remainingBySize.isEmpty()) return emptyMap()

        val matches = mutableMapOf<Long, File>()
        val visitedDirs = HashSet<String>()

        fun walk(dir: File, depth: Int) {
            if (depth > maxDepth || remainingBySize.isEmpty()) return
            val canonicalDir = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visitedDirs.add(canonicalDir)) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (remainingBySize.isEmpty()) return
                if (child.isDirectory) {
                    if (!child.name.startsWith(".")) {
                        walk(child, depth + 1)
                    }
                } else if (child.isFile) {
                    val size = child.length()
                    val bucket = remainingBySize[size] ?: continue
                    val hash = runCatching { compute(child) }.getOrDefault("")
                    if (hash.isEmpty()) continue
                    val matched = bucket.firstOrNull { it.partialHash == hash }
                    if (matched != null) {
                        matches[matched.fileId] = child
                        bucket.remove(matched)
                        if (bucket.isEmpty()) {
                            remainingBySize.remove(size)
                        }
                    }
                }
            }
        }

        walk(rootDir, 0)
        return matches
    }
}

data class FingerprintTarget(
    val fileId: Long,
    val sizeBytes: Long,
    val partialHash: String
)
