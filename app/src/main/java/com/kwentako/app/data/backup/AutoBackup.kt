package com.kwentako.app.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.util.AppClock
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** One automatic backup file in the backup folder. */
data class SavedBackup(val name: String, val date: LocalDate?, val sizeBytes: Long)

/** The folder the owner chose for automatic backups (phone storage, SD card, a Drive folder…). */
interface BackupFolder {
    /** The folder's name as the phone shows it, e.g. "KwentaKo Backups". */
    val displayName: String?
    /** Names of all files in the folder. */
    fun names(): List<String>
    fun size(name: String): Long
    /** Creates (or replaces) [name] and returns a stream to write it. */
    fun create(name: String): OutputStream
    fun open(name: String): InputStream
    fun delete(name: String)
}

/** Opens the folder saved in settings; null when it is gone or the app may no longer use it. */
fun interface BackupFolderOpener {
    fun open(folder: String): BackupFolder?
}

/** A folder picked through Android's folder picker (Storage Access Framework). */
class SafBackupFolderOpener @Inject constructor(@ApplicationContext private val context: Context) : BackupFolderOpener {
    override fun open(folder: String): BackupFolder? {
        val uri = Uri.parse(folder)
        val permitted = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        val dir = DocumentFile.fromTreeUri(context, uri)?.takeIf { permitted && it.isDirectory && it.canWrite() } ?: return null
        return object : BackupFolder {
            override val displayName get() = dir.name
            private fun file(name: String) = dir.findFile(name)
            override fun names() = dir.listFiles().mapNotNull { it.name }
            override fun size(name: String) = file(name)?.length() ?: 0
            override fun create(name: String): OutputStream {
                file(name)?.delete()
                val doc = dir.createFile("application/octet-stream", name) ?: throw IOException("Cannot create $name")
                return context.contentResolver.openOutputStream(doc.uri, "w") ?: throw IOException("Cannot write $name")
            }
            override fun open(name: String): InputStream {
                val doc = file(name) ?: throw IOException("$name not found")
                return context.contentResolver.openInputStream(doc.uri) ?: throw IOException("Cannot read $name")
            }
            override fun delete(name: String) { file(name)?.delete() }
        }
    }

    /** Keeps access to [uri] after the phone restarts, and lets go of the previous folder. */
    fun remember(uri: Uri, previous: String?) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(uri, flags)
        previous?.let(Uri::parse)?.takeIf { it != uri }?.let { old ->
            runCatching { context.contentResolver.releasePersistableUriPermission(old, flags) }
        }
    }
}

/**
 * Automatic backups: a dated copy of the records saved into the owner's chosen folder, keeping only
 * the newest [com.kwentako.app.data.repository.AppSettings.autoBackupKeep] of them. Files are named
 * `KwentaKo_AutoBackup_2026-12-04.db`, so a second backup on the same day replaces the first, and
 * other files in the folder are never touched.
 */
@Singleton
class AutoBackup @Inject constructor(
    private val backup: BackupManager,
    private val settings: SettingsRepository,
    private val opener: BackupFolderOpener,
    private val clock: AppClock,
) {
    sealed interface Result {
        data class Saved(val name: String) : Result
        /** No folder chosen yet. */
        data object NoFolder : Result
        /** The folder could not be reached or written. */
        data object Failed : Result
    }

    suspend fun folderName(): String? = withContext(Dispatchers.IO) {
        settings.current().autoBackupFolder?.let { runCatching { opener.open(it)?.displayName }.getOrNull() }
    }

    /** Saves a backup into the folder now and removes the oldest ones beyond the number to keep. */
    suspend fun runNow(): Result = withContext(Dispatchers.IO) {
        val s = settings.current()
        val folderUri = s.autoBackupFolder ?: return@withContext Result.NoFolder
        val name = fileName(clock.today())
        val folder = runCatching { opener.open(folderUri) }.getOrNull()
        val ok = folder != null && try {
            folder.create(name).use { backup.writeBackup(it) }
            prune(folder, s.autoBackupKeep)
            true
        } catch (_: Exception) {
            runCatching { folder.delete(name) } // never leave a half-written backup behind
            false
        }
        settings.update {
            if (ok) it.copy(lastAutoBackupMillis = clock.nowMillis(), autoBackupFailed = false) else it.copy(autoBackupFailed = true)
        }
        if (ok) Result.Saved(name) else Result.Failed
    }

    /** The automatic backups in the folder, newest first (empty when there is no folder). */
    suspend fun saved(): List<SavedBackup> = withContext(Dispatchers.IO) {
        val folder = settings.current().autoBackupFolder?.let { runCatching { opener.open(it) }.getOrNull() } ?: return@withContext emptyList()
        runCatching { ours(folder).map { SavedBackup(it, dateOf(it), folder.size(it)) } }.getOrDefault(emptyList())
    }

    /** Opens a saved backup for restoring. */
    suspend fun open(saved: SavedBackup): InputStream = withContext(Dispatchers.IO) {
        val folder = settings.current().autoBackupFolder?.let(opener::open) ?: throw IOException("No backup folder")
        folder.open(saved.name)
    }

    private fun ours(folder: BackupFolder) = folder.names().filter { dateOf(it) != null }.sortedDescending()

    private fun prune(folder: BackupFolder, keep: Int) {
        ours(folder).drop(keep.coerceAtLeast(1)).forEach(folder::delete)
    }

    companion object {
        private const val PREFIX = "KwentaKo_AutoBackup_"
        private const val EXT = ".db"
        fun fileName(day: LocalDate) = "$PREFIX$day$EXT"
        fun dateOf(name: String): LocalDate? =
            if (name.startsWith(PREFIX) && name.endsWith(EXT)) runCatching { LocalDate.parse(name.removePrefix(PREFIX).removeSuffix(EXT)) }.getOrNull()
            else null
    }
}
