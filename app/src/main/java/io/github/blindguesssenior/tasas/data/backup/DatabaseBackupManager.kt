package io.github.blindguesssenior.tasas.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.local.DatabaseCoordinator
import io.github.blindguesssenior.tasas.data.local.TaSaSDatabase
import io.github.blindguesssenior.tasas.util.LocalizedMessageException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Atomic SQLite snapshot backup & verified restore.
 *
 * Uses SQLite's native `VACUUM INTO` so backups are consistent single-file `.db` snapshots
 * even while WAL mode is active.
 */
class DatabaseBackupManager private constructor(
    private val context: Context,
    private val databaseProvider: () -> TaSaSDatabase,
    private val onDatabaseReplaced: () -> Unit,
    private val coordinator: DatabaseCoordinator?
) {
    constructor(
        context: Context,
        databaseProvider: () -> TaSaSDatabase,
        onDatabaseReplaced: () -> Unit
    ) : this(context, databaseProvider, onDatabaseReplaced, null)

    constructor(context: Context, coordinator: DatabaseCoordinator) :
        this(context, { coordinator.database }, coordinator::replaceDatabase, coordinator)

    private val lock = Mutex()

    private suspend fun <T> withBackupAccess(block: suspend () -> T): T =
        withContext(Dispatchers.IO) {
            if (coordinator != null) coordinator.withExclusiveAccess(block) else lock.withLock { block() }
        }

    // Core tables common to all supported schema versions (v1..v3).
    private val requiredTables = setOf(
        "workspaces",
        "managed_files",
        "workspace_files",
        "tags",
        "workspace_file_tags"
    )

    suspend fun exportBackup(destinationUri: Uri): Result<Unit> =
        withBackupAccess {
            runCatching {
                val ts = System.currentTimeMillis()
                val tempFile = File(context.cacheDir, "tasas_backup_$ts.db")
                val verifyFile = File(context.cacheDir, "tasas_backup_verify_$ts.db")
                try {
                    if (tempFile.exists()) tempFile.delete()
                    if (verifyFile.exists()) verifyFile.delete()
                    val db = databaseProvider().openHelper.writableDatabase
                    db.execSQL("VACUUM INTO ?", arrayOf(tempFile.absolutePath))

                    validateSqliteBackup(tempFile)

                    context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                        tempFile.inputStream().use { input ->
                            input.copyTo(out)
                        }
                        out.flush()
                    } ?: throw LocalizedMessageException(R.string.err_backup_export_open_failed)

                    context.contentResolver.openInputStream(destinationUri)?.use { input ->
                        verifyFile.outputStream().use { out ->
                            input.copyTo(out)
                        }
                    } ?: throw LocalizedMessageException(R.string.err_backup_export_verify_failed)

                    if (verifyFile.length() != tempFile.length()) {
                        throw LocalizedMessageException(R.string.err_backup_export_verify_failed)
                    }
                    validateSqliteBackup(verifyFile)
                    Unit
                } finally {
                    tempFile.delete()
                    verifyFile.delete()
                }
            }
        }

    suspend fun restoreBackup(sourceUri: Uri): Result<Unit> =
        withBackupAccess {
            runCatching {
                val ts = System.currentTimeMillis()
                val tempFile = File(context.cacheDir, "tasas_restore_$ts.db")
                val rollbackFile = File(context.cacheDir, "tasas_rollback_$ts.db")
                try {
                    context.contentResolver.openInputStream(sourceUri)?.use { input ->
                        tempFile.outputStream().use { out ->
                            input.copyTo(out)
                        }
                    } ?: throw LocalizedMessageException(R.string.err_backup_read_failed)

                    validateSqliteBackup(tempFile)

                    val dbFile = context.getDatabasePath(TaSaSDatabase.DB_NAME)
                    val walFile = File("${dbFile.absolutePath}-wal")
                    val shmFile = File("${dbFile.absolutePath}-shm")

                    // Snapshot current database via VACUUM INTO before closing so rollback is complete even in WAL mode.
                    val currentDb = databaseProvider()
                    currentDb.openHelper.writableDatabase
                        .execSQL("VACUUM INTO ?", arrayOf(rollbackFile.absolutePath))
                    currentDb.close()

                    try {
                        dbFile.parentFile?.mkdirs()
                        walFile.delete()
                        shmFile.delete()
                        tempFile.copyTo(dbFile, overwrite = true)

                        onDatabaseReplaced()
                        // Force Room to open, run any pending migrations, and validate schema immediately.
                        databaseProvider().openHelper.writableDatabase
                    } catch (e: Throwable) {
                        runCatching { databaseProvider().close() }
                        runCatching {
                            walFile.delete()
                            shmFile.delete()
                            rollbackFile.copyTo(dbFile, overwrite = true)
                            onDatabaseReplaced()
                        }.onFailure { e.addSuppressed(it) }
                        throw e
                    }
                    Unit
                } finally {
                    tempFile.delete()
                    rollbackFile.delete()
                }
            }
        }

    internal fun validateSqliteBackup(file: File) {
        if (!file.exists() || file.length() < 100) {
            throw LocalizedMessageException(R.string.err_backup_invalid_file)
        }

        val header = ByteArray(16)
        val bytesRead = file.inputStream().use { it.read(header) }
        val headerStr = if (bytesRead == 16) String(header, Charsets.US_ASCII) else ""
        if (headerStr != "SQLite format 3\u0000") {
            throw LocalizedMessageException(R.string.err_backup_invalid_header)
        }

        val sqliteDb = SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        try {
            sqliteDb.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                if (!cursor.moveToFirst() || !cursor.getString(0).equals("ok", ignoreCase = true)) {
                    throw LocalizedMessageException(R.string.err_backup_integrity_failed)
                }
            }

            val version = sqliteDb.version
            if (version !in 1..TaSaSDatabase.SCHEMA_VERSION) {
                throw LocalizedMessageException(
                    R.string.err_backup_unsupported_version,
                    version,
                    TaSaSDatabase.SCHEMA_VERSION
                )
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
            if (missing.isNotEmpty()) {
                throw LocalizedMessageException(
                    R.string.err_backup_missing_tables,
                    missing.sorted().joinToString(", ")
                )
            }
        } finally {
            sqliteDb.close()
        }
    }
}
