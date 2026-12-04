package com.kwentako.app.data.local.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * All schema migrations, registered in DatabaseModule.
 *
 * How to change the schema:
 * 1. Bump [KwentaKoDatabase.VERSION].
 * 2. Build once; Room exports `app/schemas/com.kwentako.app.data.local.db.KwentaKoDatabase/<n>.json`.
 * 3. Add a `Migration(n - 1, n)` below with the SQL, and add it to [ALL].
 * 4. Add a test using `MigrationTestHelper` (schemas are on the test asset path).
 *
 * The app never uses destructive migration: the owner's records must survive every update.
 */
object Migrations {

    /**
     * v1 → v2: vehicles, trips, fuel logs and maintenance were removed.
     *
     * - Every expense is kept, including costs that came from vehicles (gas, tolls…), with their
     *   link to the sale or purchase their trip was for. Only the vehicle/trip columns go.
     * - The five vehicle tables are dropped.
     * - A default "Gas" category is added (or an existing one named Gas is used).
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `expenses_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `categoryId` INTEGER NOT NULL, " +
                    "`name` TEXT NOT NULL COLLATE NOCASE, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `note` TEXT, `paymentMethod` TEXT, " +
                    "`receiptPhotoUri` TEXT, `purchaseId` INTEGER, `saleId` INTEGER, `isRecurring` INTEGER NOT NULL, `recurringInterval` TEXT, " +
                    "`createdAt` INTEGER NOT NULL, `deletedAt` INTEGER, " +
                    "FOREIGN KEY(`categoryId`) REFERENCES `expense_categories`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )"
            )
            val columns = "`id`, `categoryId`, `name`, `amount`, `date`, `note`, `paymentMethod`, `receiptPhotoUri`, " +
                "`purchaseId`, `saleId`, `isRecurring`, `recurringInterval`, `createdAt`, `deletedAt`"
            db.execSQL("INSERT INTO `expenses_new` ($columns) SELECT $columns FROM `expenses`")
            db.execSQL("DROP TABLE `expenses`")
            db.execSQL("ALTER TABLE `expenses_new` RENAME TO `expenses`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_categoryId` ON `expenses` (`categoryId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_date` ON `expenses` (`date`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_purchaseId` ON `expenses` (`purchaseId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_saleId` ON `expenses` (`saleId`)")

            // Children before parents (they reference vehicles).
            listOf("maintenance_reminders", "vehicle_expenses", "fuel_logs", "trips", "vehicles")
                .forEach { db.execSQL("DROP TABLE IF EXISTS `$it`") }

            // "Gas" default category: reuse one the owner already made, else add it at the end.
            db.execSQL(
                "UPDATE `expense_categories` SET `systemKey` = 'GAS', `isArchived` = 0 " +
                    "WHERE `name` = 'Gas' COLLATE NOCASE AND `systemKey` IS NULL " +
                    "AND NOT EXISTS (SELECT 1 FROM `expense_categories` WHERE `systemKey` = 'GAS')"
            )
            db.execSQL(
                "INSERT OR IGNORE INTO `expense_categories` (`name`, `icon`, `isDefault`, `isArchived`, `sortOrder`, `systemKey`) " +
                    "SELECT 'Gas', NULL, 1, 0, COALESCE(MAX(`sortOrder`), -1) + 1, 'GAS' FROM `expense_categories` " +
                    "WHERE NOT EXISTS (SELECT 1 FROM `expense_categories` WHERE `systemKey` = 'GAS')"
            )
        }
    }

    /**
     * v2 → v3 (no table changes): Gas and Transport, the costs entered most often, move to the top of
     * the expense category list. Every other category keeps its order below them.
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "UPDATE `expense_categories` SET `sortOrder` = `sortOrder` + 2 " +
                    "WHERE `systemKey` IS NULL OR `systemKey` NOT IN ('GAS', 'TRANSPORT')"
            )
            db.execSQL("UPDATE `expense_categories` SET `sortOrder` = 0 WHERE `systemKey` = 'GAS'")
            db.execSQL("UPDATE `expense_categories` SET `sortOrder` = 1 WHERE `systemKey` = 'TRANSPORT'")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
}
