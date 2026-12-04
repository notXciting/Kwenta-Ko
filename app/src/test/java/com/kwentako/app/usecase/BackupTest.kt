package com.kwentako.app.usecase

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kwentako.app.data.backup.BackupCheck
import com.kwentako.app.data.backup.BackupManager
import com.kwentako.app.data.local.db.KwentaKoDatabase
import com.kwentako.app.domain.usecase.ExpenseInput
import com.kwentako.app.testutil.TestEnv
import com.kwentako.app.testutil.ok
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executors

/** Backup and restore against a real database file, exactly as on the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BackupTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var db: KwentaKoDatabase
    private lateinit var env: TestEnv

    private fun open(): KwentaKoDatabase =
        Room.databaseBuilder(context, KwentaKoDatabase::class.java, KwentaKoDatabase.NAME)
            .setTransactionExecutor(Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } })
            .allowMainThreadQueries()
            .build()
            .also { it.openHelper.writableDatabase }

    @Before fun setUp() {
        context.deleteDatabase(KwentaKoDatabase.NAME)
        db = open()
        env = TestEnv(db)
    }

    @After fun tearDown() { if (db.isOpen) db.close() }

    private fun manager() = BackupManager(context, db, env.settings, env.clock)

    @Test fun backupThenRestoreBringsBackExactlyTheBackedUpRecords() = runBlocking {
        val rice = with(env) {
            seedDefaults()
            val rice = rice()
            buySacks(rice, supplier(), 10.0, 2_500_00)
            sellSacks(rice, customer(), 2.0, paid = 1_000_00)
            expenses.create(ExpenseInput("Sack repair", 300_00, today, newCategoryName = "Repairs and sacks")).ok()
            rice
        }
        val backup = manager().writeShareableBackup()
        assertEquals("KwentaKo_Backup_${env.today}.db", backup.name)
        assertEquals(env.today.toEpochDay(), env.settings.current().lastBackupEpochDay)

        val check = manager().inspect(backup) as BackupCheck.Valid
        assertEquals(1, check.sales)
        assertEquals(1, check.purchases)
        assertEquals(1, check.expenses)
        assertEquals(13, check.categories) // 12 defaults + the custom one

        // Work continues after the backup…
        env.sellSacks(rice, null, 1.0, paid = 2_750_00)
        assertEquals(2, db.reportDao().salesSums(env.today, env.today).saleCount)

        // …then the owner restores the backup.
        val (staged, stagedCheck) = manager().stage(backup.inputStream())
        assertTrue(stagedCheck is BackupCheck.Valid)
        assertTrue(manager().restore(staged))
        assertTrue(!db.isOpen)

        // The app restarts: open the database again, as a fresh process would.
        db = open()
        val categories = db.expenseCategoryDao().observeAll().first()
        assertTrue(categories.any { it.name == "Repairs and sacks" })
        assertEquals(1, db.reportDao().salesSums(env.today, env.today).saleCount) // the later sale is gone
        assertEquals("Sack repair", db.expenseDao().suggestions("sack").single().name)
        // A safety copy of the replaced data was kept
        assertTrue(File(context.filesDir, "backups").listFiles()!!.any { it.name.startsWith("before-restore-") })
    }

    @Test fun wrongFilesAreRejectedBeforeAnythingIsReplaced() = runBlocking {
        val notADb = File(context.cacheDir, "photo.jpg").apply { writeText("not a database") }
        assertEquals(BackupCheck.Damaged, manager().inspect(notADb))

        val otherApp = File(context.cacheDir, "other.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(otherApp, null).use { it.execSQL("CREATE TABLE notes (id INTEGER)") }
        assertEquals(BackupCheck.NotKwentaKo, manager().inspect(otherApp))

        val newer = manager().writeShareableBackup()
        SQLiteDatabase.openDatabase(newer.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = KwentaKoDatabase.VERSION + 1 }
        assertEquals(BackupCheck.TooNew(KwentaKoDatabase.VERSION + 1), manager().inspect(newer))
        assertTrue(!manager().restore(newer))
        assertTrue(db.isOpen) // nothing was touched
    }
}
