package com.kwentako.app.usecase

import android.app.Application
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.kwentako.app.data.local.db.KwentaKoDatabase
import com.kwentako.app.data.local.db.Migrations
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1 → v2 removed vehicles. Phones that already have the app must keep every record: expenses
 * (including gas that came from vehicles, with its sale/purchase link) and get the new Gas category.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MigrationTest {
    private val db = "migration-test.db"

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), KwentaKoDatabase::class.java)

    @Test fun vehicleDataIsRemovedButEveryExpenseIsKept() {
        helper.createDatabase(db, 1).apply {
            execSQL("INSERT INTO expense_categories (id, name, icon, isDefault, isArchived, sortOrder, systemKey) VALUES (1, 'Transport', NULL, 1, 0, 0, 'TRANSPORT'), (2, 'Rent', NULL, 1, 0, 1, 'RENT')")
            execSQL("INSERT INTO vehicles (id, name, plateNumber, type, fuelType, currentOdometer, isActive, notes, createdAt) VALUES (1, 'Family Car', NULL, 'CAR', 'GASOLINE', 1000.0, 1, NULL, 0)")
            execSQL("INSERT INTO trips (id, vehicleId, date, type, supplierId, customerId, purchaseId, saleId, startOdometer, endOdometer, distanceKm, driverName, notes, createdAt, deletedAt) VALUES (1, 1, 20000, 'PICKUP_FROM_SUPPLIER', NULL, NULL, 7, NULL, NULL, NULL, 12.0, NULL, NULL, 0, NULL)")
            execSQL("INSERT INTO vehicle_expenses (id, vehicleId, tripId, fuelLogId, date, category, customName, amount, note, receiptPhotoUri, createdAt, deletedAt) VALUES (1, 1, 1, NULL, 20000, 'FUEL', NULL, 50000, NULL, NULL, 0, NULL)")
            // The gas mirror expense (linked to purchase 7 through its trip) and a plain rent expense
            execSQL("INSERT INTO expenses (id, categoryId, name, amount, date, note, paymentMethod, receiptPhotoUri, vehicleId, vehicleExpenseId, tripId, purchaseId, saleId, isRecurring, recurringInterval, createdAt, deletedAt) VALUES (10, 1, 'Fuel', 50000, 20000, NULL, NULL, NULL, 1, 1, 1, 7, NULL, 0, NULL, 0, NULL)")
            execSQL("INSERT INTO expenses (id, categoryId, name, amount, date, note, paymentMethod, receiptPhotoUri, vehicleId, vehicleExpenseId, tripId, purchaseId, saleId, isRecurring, recurringInterval, createdAt, deletedAt) VALUES (11, 2, 'December rent', 500000, 20001, 'paid cash', 'CASH', NULL, NULL, NULL, NULL, NULL, NULL, 1, 'MONTHLY', 0, NULL)")
            close()
        }

        // Room checks the result matches the v2 schema exactly (columns, indexes, foreign keys).
        val migrated = helper.runMigrationsAndValidate(db, 2, true, Migrations.MIGRATION_1_2)

        val tables = migrated.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
        listOf("vehicles", "trips", "fuel_logs", "vehicle_expenses", "maintenance_reminders").forEach { assertFalse(it, it in tables) }

        migrated.query("SELECT id, name, amount, purchaseId, saleId, paymentMethod, isRecurring, recurringInterval, note FROM expenses ORDER BY id").use { c ->
            c.moveToNext()
            assertEquals(10L, c.getLong(0)); assertEquals("Fuel", c.getString(1)); assertEquals(50000L, c.getLong(2)); assertEquals(7L, c.getLong(3))
            c.moveToNext()
            assertEquals("December rent", c.getString(1)); assertEquals("CASH", c.getString(5)); assertEquals(1, c.getInt(6))
            assertEquals("MONTHLY", c.getString(7)); assertEquals("paid cash", c.getString(8))
            assertFalse(c.moveToNext())
        }
        migrated.query("SELECT name, sortOrder FROM expense_categories WHERE systemKey = 'GAS'").use { c ->
            c.moveToFirst(); assertEquals("Gas", c.getString(0)); assertEquals(2, c.getInt(1))
        }
        migrated.close()

        // And the real database opens on top of it with every migration registered.
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), KwentaKoDatabase::class.java, db)
            .addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        val totals = runBlocking { room.expenseDao().totals(java.time.LocalDate.ofEpochDay(19000), java.time.LocalDate.ofEpochDay(21000)) }
        assertEquals(550000L, totals.total)
        assertEquals(50000L, totals.transportPart) // the gas, still linked to its purchase
        room.close()
    }

    @Test fun existingGasCategoryIsReused() {
        helper.createDatabase(db, 1).apply {
            execSQL("INSERT INTO expense_categories (id, name, icon, isDefault, isArchived, sortOrder, systemKey) VALUES (1, 'gas', NULL, 0, 1, 0, NULL)")
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 2, true, Migrations.MIGRATION_1_2)
        migrated.query("SELECT id, systemKey, isArchived FROM expense_categories").use { c ->
            c.moveToFirst()
            assertEquals(1L, c.getLong(0)); assertEquals("GAS", c.getString(1)); assertEquals(0, c.getInt(2))
            assertFalse(c.moveToNext()) // no duplicate added
        }
        migrated.close()
    }

    @Test fun gasAndTransportMoveToTheTop() {
        helper.createDatabase(db, 2).apply {
            execSQL(
                "INSERT INTO expense_categories (id, name, icon, isDefault, isArchived, sortOrder, systemKey) VALUES " +
                    "(1, 'Rent', NULL, 1, 0, 0, 'RENT'), (2, 'Transport', NULL, 1, 0, 1, 'TRANSPORT'), " +
                    "(3, 'Sacks', NULL, 0, 0, 2, NULL), (4, 'Gas', NULL, 1, 0, 3, 'GAS')"
            )
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 3, true, Migrations.MIGRATION_2_3)
        migrated.query("SELECT name FROM expense_categories ORDER BY sortOrder").use { c ->
            val names = buildList { while (c.moveToNext()) add(c.getString(0)) }
            assertEquals(listOf("Gas", "Transport", "Rent", "Sacks"), names)
        }
        migrated.close()
    }
}
