package io.github.blindguesssenior.tasas.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Atomic SQLite snapshot backup & verified restore.
 *
 * Uses SQLite's native `VACUUM INTO` so backups are consistent single-file `.db` snapshots
 * even while WAL mode is active.
 */
class DatabaseBackupManager(
    private val context: Context,
    private val databaseProvider: () -> TaSaSDatabase,
    private val onDatabaseReplaced: () -> Unit
) {
    private val requiredTables = setOf(
        "workspaces",
        "managed_files",
        "workspace_files",
        "tags",
        "workspace_tags",
        "workspace_file_tags"
    )

    suspend fun exportBackup(destinationUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tempFile = File(context.cacheDir, "tasas_backup_${System.currentTimeMillis()}.db")
            try {
                if (tempFile.exists()) tempFile.delete()
                val db = databaseProvider().openHelper.writableDatabase
                db.execSQL("VACUUM INTO ?", arrayOf(tempFile.absolutePath))

                context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    tempFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: error("无法打开目标导出位置")
                Unit
            } finally {
                tempFile.delete()
            }
        }
    }

    suspend fun restoreBackup(sourceUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tempFile = File(context.cacheDir, "tasas_restore_${System.currentTimeMillis()}.db")
            try {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    tempFile.outputStream().use { out ->
                        input.copyTo(out)
                    }
                } ?: error("无法读取备份文件")

                validateSqliteBackup(tempFile)

                val currentDb = databaseProvider()
                currentDb.close()

                val dbFile = context.getDatabasePath(TaSaSDatabase.DB_NAME)
                val walFile = File("${dbFile.absolutePath}-wal")
                val shmFile = File("${dbFile.absolutePath}-shm")

                walFile.delete()
                shmFile.delete()

                tempFile.copyTo(dbFile, overwrite = true)
                onDatabaseReplaced()
            } finally {
                tempFile.delete()
            }
        }
    }

    private fun validateSqliteBackup(file: File) {
        require(file.exists() && file.length() >= 100) { "无效的 SQLite 备份文件" }

        val header = ByteArray(16)
        file.inputStream().use { it.read(header) }
        val headerStr = String(header, Charsets.US_ASCII)
        require(headerStr == "SQLite format 3\u0000") { "文件头不是有效的 SQLite 3 数据库" }

        val sqliteDb = SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        try {
            sqliteDb.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                require(cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)) {
                    "SQLite 完整性校验失败"
                }
            }

            val existingTables = mutableSetOf<String>()
            sqliteDb.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table'",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    existingTables.add(cursor.getString(0))
                }
            }
            val missing = requiredTables - existingTables
            require(missing.isEmpty()) {
                "备份文件结构不兼容（缺少表: ${missing.joinToString(", ")}）"
            }
        } finally {
            sqliteDb.close()
        }
    }
}
