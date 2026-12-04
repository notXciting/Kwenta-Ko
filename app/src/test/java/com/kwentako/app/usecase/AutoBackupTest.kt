package com.kwentako.app.usecase

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kwentako.app.data.backup.AutoBackup
import com.kwentako.app.data.backup.BackupCheck
import com.kwentako.app.data.backup.BackupFolder
import com.kwentako.app.data.backup.BackupManager
import com.kwentako.app.data.local.db.KwentaKoDatabase
import com.kwentako.app.data.repository.AutoBackupFrequency
import com.kwentako.app.data.repository.AppSettings
import com.kwentako.app.domain.logic.Notice
import com.kwentako.app.domain.logic.NoticeChannel
import com.kwentako.app.testutil.TestEnv
import com.kwentako.app.worker.AutoBackupScheduler
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate
import java.util.concurrent.Executors

/** A plain directory standing in for the folder picked with Android's folder picker. */
private class DirFolder(val dir: File, var failWrites: Boolean = false) : BackupFolder {
    override val displayName get() = dir.name
    override fun names() = dir.list()?.toList().orEmpty()
    override fun size(name: String) = File(dir, name).length()
    override fun create(name: String): OutputStream {
        if (failWrites) return object : OutputStream() {
            override fun write(b: Int) = throw IOException("SD card removed")
        }.also { File(dir, name).writeText("partial") }
        return File(dir, name).outputStream()
    }
    override fun open(name: String) = File(dir, name).inputStream()
    override fun delete(name: String) { File(dir, name).delete() }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AutoBackupTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var db: KwentaKoDatabase
    private lateinit var env: TestEnv
    private lateinit var folder: DirFolder
    private var folderAvailable = true

    @Before fun setUp() {
        context.deleteDatabase(KwentaKoDatabase.NAME)
        db = Room.databaseBuilder(context, KwentaKoDatabase::class.java, KwentaKoDatabase.NAME)
            .setTransactionExecutor(Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } })
            .allowMainThreadQueries().build().also { it.openHelper.writableDatabase }
        env = TestEnv(db)
        folder = DirFolder(File(context.cacheDir, "KwentaKo Backups").apply { deleteRecursively(); mkdirs() })
    }

    @After fun tearDown() { if (db.isOpen) db.close() }

    private fun autoBackup() = AutoBackup(
        BackupManager(context, db, env.settings, env.clock), env.settings,
        { uri -> if (folderAvailable && uri == "content://tree/backups") folder else null }, env.clock,
    )

    private suspend fun chooseFolder(keep: Int = 7) =
        env.settings.update { it.copy(autoBackupEnabled = true, autoBackupFolder = "content://tree/backups", autoBackupKeep = keep) }

    @Test fun noFolderMeansNothingIsWritten() = runBlocking {
        assertEquals(AutoBackup.Result.NoFolder, autoBackup().runNow())
        assertTrue(autoBackup().saved().isEmpty())
        assertNull(autoBackup().folderName())
    }

    @Test fun savesADatedRestorableBackupIntoTheFolder() = runBlocking {
        with(env) { seedDefaults(); val rice = rice(); buySacks(rice, supplier(), 10.0, 2_500_00); sellSacks(rice, customer(), 2.0) }
        chooseFolder()
        File(folder.dir, "my notes.txt").writeText("not ours") // other files are never touched

        val result = autoBackup().runNow()

        assertEquals(AutoBackup.Result.Saved("KwentaKo_AutoBackup_2026-12-01.db"), result)
        assertEquals("KwentaKo Backups", autoBackup().folderName())
        val saved = autoBackup().saved().single()
        assertEquals(LocalDate.of(2026, 12, 1), saved.date)
        assertTrue(saved.sizeBytes > 0)
        assertTrue(File(folder.dir, "my notes.txt").exists())
        // It also counts as a backup for the weekly reminder, and is recorded as the last automatic one.
        val s = env.settings.current()
        assertEquals(env.today.toEpochDay(), s.lastBackupEpochDay)
        assertTrue(s.lastAutoBackupMillis != null)
        assertFalse(s.autoBackupFailed)
        // The file is a real backup that the restore check accepts.
        val (staged, check) = BackupManager(context, db, env.settings, env.clock).stage(autoBackup().open(saved))
        assertEquals(1, (check as BackupCheck.Valid).sales)
        staged.delete()
        Unit
    }

    @Test fun keepsOnlyTheNewestBackupsAndReplacesTheSameDay() = runBlocking {
        env.seedDefaults()
        chooseFolder(keep = 3)
        repeat(5) { day ->
            env.clock.today = LocalDate.of(2026, 12, 1).plusDays(day.toLong())
            autoBackup().runNow()
        }
        autoBackup().runNow() // second backup on the same day replaces it
        assertEquals(
            listOf("2026-12-05", "2026-12-04", "2026-12-03"),
            autoBackup().saved().map { it.date.toString() },
        )
    }

    @Test fun aMissingFolderOrFailedWriteIsReportedAndLeavesNoBrokenFile() = runBlocking {
        env.seedDefaults()
        chooseFolder()
        folderAvailable = false
        assertEquals(AutoBackup.Result.Failed, autoBackup().runNow())
        assertTrue(env.settings.current().autoBackupFailed)

        folderAvailable = true
        folder.failWrites = true
        assertEquals(AutoBackup.Result.Failed, autoBackup().runNow())
        assertTrue(folder.names().isEmpty()) // the half-written file was removed

        folder.failWrites = false
        assertTrue(autoBackup().runNow() is AutoBackup.Result.Saved)
        assertFalse(env.settings.current().autoBackupFailed)
    }

    @Test fun onlyOurOwnFileNamesAreRecognised() {
        assertEquals(LocalDate.of(2026, 1, 31), AutoBackup.dateOf("KwentaKo_AutoBackup_2026-01-31.db"))
        assertNull(AutoBackup.dateOf("KwentaKo_Backup_2026-01-31.db"))
        assertNull(AutoBackup.dateOf("KwentaKo_AutoBackup_2026-01-31.db.txt"))
        assertNull(AutoBackup.dateOf("KwentaKo_AutoBackup_latest.db"))
    }

    @Test fun failureNoticeOpensTheBackupScreen() {
        assertEquals(NoticeChannel.BACKUP, Notice.AutoBackupFailed.channel)
        assertEquals(AutoBackupFrequency.WEEKLY.days, 7L)
        assertEquals(21, AutoBackupScheduler.BACKUP_HOUR)
        assertFalse(AppSettings().autoBackupEnabled) // off until the owner picks a folder
    }
}
