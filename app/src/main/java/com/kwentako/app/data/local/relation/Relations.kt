package com.kwentako.app.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import com.kwentako.app.data.local.entity.Expense
import com.kwentako.app.data.local.entity.Item
import com.kwentako.app.data.local.entity.ItemUnit
import com.kwentako.app.data.local.entity.Purchase
import com.kwentako.app.data.local.entity.PurchaseLine
import com.kwentako.app.data.local.entity.Sale
import com.kwentako.app.data.local.entity.SaleLine
import java.time.LocalDate

data class ItemWithUnits(
    @Embedded val item: Item,
    @Relation(parentColumn = "id", entityColumn = "itemId") val units: List<ItemUnit>,
)

data class SaleWithLines(
    @Embedded val sale: Sale,
    @Relation(parentColumn = "id", entityColumn = "saleId") val lines: List<SaleLine>,
)

data class PurchaseWithLines(
    @Embedded val purchase: Purchase,
    @Relation(parentColumn = "id", entityColumn = "purchaseId") val lines: List<PurchaseLine>,
)


/** Balance summary for one customer (money to receive). */
data class CustomerBalance(
    val customerId: Long,
    val name: String,
    val phone: String?,
    val totalBought: Long,
    val totalPaid: Long,
    val outstanding: Long,
    val earliestDueDate: LocalDate?,
    val oldestUnpaidDate: LocalDate?,
)

/** Balance summary for one supplier (money to pay). */
data class SupplierBalance(
    val supplierId: Long,
    val name: String,
    val phone: String?,
    val totalPurchased: Long,
    val totalPaid: Long,
    val outstanding: Long,
    val earliestDueDate: LocalDate?,
    val oldestUnpaidDate: LocalDate?,
)

data class ExpenseWithCategory(
    @Embedded val expense: Expense,
    val categoryName: String,
    val categoryArchived: Boolean,
)

data class CategoryTotal(
    val categoryId: Long,
    val categoryName: String,
    val isArchived: Boolean,
    val total: Long,
    val count: Int,
)

/** Used for drill-down: individual expense names inside one category. */
data class ExpenseNameTotal(val name: String, val total: Long, val count: Int)

/** Autocomplete entry: the most recent use of a typed expense name. */
data class ExpenseNameSuggestion(
    val name: String,
    val categoryId: Long,
    val amount: Long,
    val lastDate: LocalDate,
)

/** All expenses, and the part spent on deliveries/pickups (linked to a sale or purchase). */
data class ExpenseTotals(val total: Long, val transportPart: Long) {
    val otherPart: Long get() = total - transportPart
}


/** A row of an item's buying-price history. */
data class PriceHistoryEntry(
    val date: LocalDate,
    val purchaseId: Long,
    val supplierName: String,
    val unitName: String,
    val unitCost: Long,
    val quantity: Double,
)
