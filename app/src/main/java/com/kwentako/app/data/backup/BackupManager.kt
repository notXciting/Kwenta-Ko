package com.kwentako.app.data.backup

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import com.kwentako.app.MainActivity
import com.kwentako.app.data.export.FileSharing
import com.kwentako.app.data.local.db.KwentaKoDatabase
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.util.AppClock
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** What a chosen backup file contains, checked before anything is replaced. */
sealed interface BackupCheck {
    data class Valid(val version: Int, val items: Int, val sales: Int, val purchases: Int, val expenses: Int, val categories: Int) : BackupCheck
    /** Not a KwentaKo database (wrong file picked). */
    data object NotKwentaKo : BackupCheck
    /** Made by a newer version of the app; update the app first. */
    data class TooNew(val version: Int) : BackupCheck
    /** The file is damaged (integrity check failed or unreadable). */
    data object Damaged : BackupCheck
}

/**
 * Backup = a consistent copy of kwentako.db (all records, including custom expense categories and
 * expense names). Restore replaces the database file after checking the backup, keeps a safety copy
 * of the current data, and then the app must restart.
 *
 * Not included: settings such as the business name and PIN (they stay as set on this phone), and
 * receipt photos.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: KwentaKoDatabase,
    private val settings: SettingsRepository,
    private val clock: AppClock,
) {
    private val dbFile: File get() = context.getDatabasePath(KwentaKoDatabase.NAME)

    fun suggestedName(): String = FileSharing.backupName(clock.today())

    /** Writes the backup to [out] (e.g. a file the owner picked) and remembers the date. */
    suspend fun writeBackup(out: OutputStream) = withContext(Dispatchers.IO) {
        checkpoint()
        dbFile.inputStream().use { it.copyTo(out) }
        out.flush()
        settings.update { it.copy(lastBackupEpochDay = clock.today().toEpochDay()) }
    }

    /** Writes the backup into the share folder (for Google Drive, Messenger, Gmail…). */
    suspend fun writeShareableBackup(): File = withContext(Dispatchers.IO) {
        FileSharing.exportFile(context, suggestedName()).also { f -> f.outputStream().use { writeBackup(it) } }
    }

    /** Copies [source] to a temporary file and checks it. The returned file is used by [restore]. */
    suspend fun stage(source: InputStream): Pair<File, BackupCheck> = withContext(Dispatchers.IO) {
        val temp = File(context.cacheDir, "restore-candidate.db").apply { delete() }
        source.use { input -> temp.outputStream().use { input.copyTo(it) } }
        temp to inspect(temp)
    }

    /** Opens [file] read-only and checks that it is an undamaged KwentaKo database this app can read. */
    fun inspect(file: File): BackupCheck = try {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { sqlite ->
            fun scalar(sql: String) = sqlite.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            if (scalar("PRAGMA integrity_check") != "ok") return BackupCheck.Damaged
            val tables = sqlite.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(0)) }
            }
            if (!tables.containsAll(REQUIRED_TABLES)) return BackupCheck.NotKwentaKo
            val version = scalar("PRAGMA user_version")?.toIntOrNull() ?: 0
            if (version > KwentaKoDatabase.VERSION) return BackupCheck.TooNew(version)
            fun count(table: String, where: String = "") = scalar("SELECT COUNT(*) FROM $table $where")?.toIntOrNull() ?: 0
            BackupCheck.Valid(
                version = version,
                items = count("items"),
                sales = count("sales", "WHERE deletedAt IS NULL"),
                purchases = count("purchases", "WHERE deletedAt IS NULL"),
                expenses = count("expenses", "WHERE deletedAt IS NULL"),
                categories = count("expense_categories"),
            )
        }
    } catch (_: Exception) {
        BackupCheck.Damaged
    }

    /**
     * Replaces the current data with [staged] (from [stage], already checked as Valid).
     * A safety copy of the current data is kept in files/backups first. After this returns true the
     * database is closed: call [restartApp].
     */
    suspend fun restore(staged: File): Boolean = withContext(Dispatchers.IO) {
        if (inspect(staged) !is BackupCheck.Valid) return@withContext false
        checkpoint()
        val safety = File(context.filesDir, "backups").apply { mkdirs() }.resolve("before-restore-${clock.nowMillis()}.db")
        dbFile.copyTo(safety, overwrite = true)
        db.close()
        listOf("", "-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
        staged.copyTo(dbFile, overwrite = true)
        staged.delete()
        true
    }

    /** Starts the app fresh so everything reopens the restored database. */
    fun restartApp() {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }

    /** Moves everything from the write-ahead log into the main file so a plain copy is complete. */
    private fun checkpoint() {
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
    }

    companion object {
        val REQUIRED_TABLES = setOf("items", "item_units", "sales", "purchases", "payments", "expenses", "expense_categories")
    }
}
