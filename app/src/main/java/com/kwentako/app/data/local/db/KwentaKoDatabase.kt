package com.kwentako.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.kwentako.app.data.local.dao.CustomerDao
import com.kwentako.app.data.local.dao.ExpenseCategoryDao
import com.kwentako.app.data.local.dao.ExpenseDao
import com.kwentako.app.data.local.dao.ItemDao
import com.kwentako.app.data.local.dao.ListingDao
import com.kwentako.app.data.local.dao.ReportDao
import com.kwentako.app.data.local.dao.PaymentDao
import com.kwentako.app.data.local.dao.PurchaseDao
import com.kwentako.app.data.local.dao.SaleDao
import com.kwentako.app.data.local.dao.StockDao
import com.kwentako.app.data.local.dao.SupplierDao
import com.kwentako.app.data.local.entity.Customer
import com.kwentako.app.data.local.entity.Expense
import com.kwentako.app.data.local.entity.ExpenseCategory
import com.kwentako.app.data.local.entity.Item
import com.kwentako.app.data.local.entity.ItemUnit
import com.kwentako.app.data.local.entity.Payment
import com.kwentako.app.data.local.entity.Purchase
import com.kwentako.app.data.local.entity.PurchaseLine
import com.kwentako.app.data.local.entity.Sale
import com.kwentako.app.data.local.entity.SaleLine
import com.kwentako.app.data.local.entity.StockAdjustment
import com.kwentako.app.data.local.entity.StockMovement
import com.kwentako.app.data.local.entity.Supplier

@Database(
    entities = [
        Item::class, ItemUnit::class, StockAdjustment::class, StockMovement::class,
        Customer::class, Supplier::class,
        Purchase::class, PurchaseLine::class, Sale::class, SaleLine::class, Payment::class,
        ExpenseCategory::class, Expense::class,
    ],
    version = KwentaKoDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class KwentaKoDatabase : RoomDatabase() {
    abstract fun itemDao(): ItemDao
    abstract fun stockDao(): StockDao
    abstract fun customerDao(): CustomerDao
    abstract fun supplierDao(): SupplierDao
    abstract fun saleDao(): SaleDao
    abstract fun purchaseDao(): PurchaseDao
    abstract fun paymentDao(): PaymentDao
    abstract fun expenseCategoryDao(): ExpenseCategoryDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun listingDao(): ListingDao
    abstract fun reportDao(): ReportDao

    companion object {
        const val VERSION = 3
        const val NAME = "kwentako.db"
    }
}
