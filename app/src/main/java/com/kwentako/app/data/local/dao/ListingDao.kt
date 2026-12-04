package com.kwentako.app.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import com.kwentako.app.data.local.entity.PurchaseLine
import com.kwentako.app.data.local.entity.PurchaseStatus
import com.kwentako.app.data.local.entity.SaleLine
import com.kwentako.app.data.local.entity.SaleStatus
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** A sale as shown in lists: with the customer's name. */
data class SaleRow(
    val id: Long,
    val date: LocalDate,
    val customerId: Long?,
    val customerName: String?,
    val totalAmount: Long,
    val amountPaid: Long,
    val status: SaleStatus,
    val dueDate: LocalDate?,
    val deliveryFeeCharged: Long,
    val notes: String?,
    val deletedAt: Long?,
) {
    val balance: Long get() = (totalAmount - amountPaid).coerceAtLeast(0)
}

/** A purchase as shown in lists: with the supplier's name. */
data class PurchaseRow(
    val id: Long,
    val date: LocalDate,
    val supplierId: Long,
    val supplierName: String,
    val totalAmount: Long,
    val amountPaid: Long,
    val status: PurchaseStatus,
    val dueDate: LocalDate?,
    val notes: String?,
    val allocatedTransportCost: Long,
    val deletedAt: Long?,
) {
    val balance: Long get() = (totalAmount - amountPaid).coerceAtLeast(0)
}

data class SaleLineDetail(@Embedded val line: SaleLine, val itemName: String, val unitName: String)

data class PurchaseLineDetail(@Embedded val line: PurchaseLine, val itemName: String, val unitName: String)

/** Read-only queries shaped for screens (names joined in, filters applied in SQL). */
@Dao
interface ListingDao {

    @Query(
        """
        SELECT s.id, s.date, s.customerId, c.name AS customerName, s.totalAmount, s.amountPaid, s.status,
               s.dueDate, s.deliveryFeeCharged, s.notes, s.deletedAt
        FROM sales s LEFT JOIN customers c ON c.id = s.customerId
        WHERE s.deletedAt IS NULL AND s.date BETWEEN :from AND :to
          AND (:customerId IS NULL OR s.customerId = :customerId)
          AND (:status IS NULL OR s.status = :status)
          AND (:itemId IS NULL OR s.id IN (SELECT saleId FROM sale_lines WHERE itemId = :itemId))
          AND (:query = '' OR c.name LIKE '%' || :query || '%')
        ORDER BY s.date DESC, s.id DESC
        """
    )
    fun sales(from: LocalDate, to: LocalDate, customerId: Long?, status: SaleStatus?, itemId: Long?, query: String): Flow<List<SaleRow>>

    @Query(
        """
        SELECT p.id, p.date, p.supplierId, s.name AS supplierName, p.totalAmount, p.amountPaid, p.status,
               p.dueDate, p.notes, p.allocatedTransportCost, p.deletedAt
        FROM purchases p JOIN suppliers s ON s.id = p.supplierId
        WHERE p.deletedAt IS NULL AND p.date BETWEEN :from AND :to
          AND (:supplierId IS NULL OR p.supplierId = :supplierId)
          AND (:status IS NULL OR p.status = :status)
          AND (:itemId IS NULL OR p.id IN (SELECT purchaseId FROM purchase_lines WHERE itemId = :itemId))
          AND (:query = '' OR s.name LIKE '%' || :query || '%')
        ORDER BY p.date DESC, p.id DESC
        """
    )
    fun purchases(from: LocalDate, to: LocalDate, supplierId: Long?, status: PurchaseStatus?, itemId: Long?, query: String): Flow<List<PurchaseRow>>

    @Query(
        """
        SELECT s.id, s.date, s.customerId, c.name AS customerName, s.totalAmount, s.amountPaid, s.status,
               s.dueDate, s.deliveryFeeCharged, s.notes, s.deletedAt
        FROM sales s LEFT JOIN customers c ON c.id = s.customerId WHERE s.id = :id
        """
    )
    fun sale(id: Long): Flow<SaleRow?>

    @Query(
        """
        SELECT p.id, p.date, p.supplierId, s.name AS supplierName, p.totalAmount, p.amountPaid, p.status,
               p.dueDate, p.notes, p.allocatedTransportCost, p.deletedAt
        FROM purchases p JOIN suppliers s ON s.id = p.supplierId WHERE p.id = :id
        """
    )
    fun purchase(id: Long): Flow<PurchaseRow?>

    @Query(
        """
        SELECT l.*, i.name AS itemName, u.unitName AS unitName
        FROM sale_lines l JOIN items i ON i.id = l.itemId JOIN item_units u ON u.id = l.unitId
        WHERE l.saleId = :saleId ORDER BY l.id
        """
    )
    fun saleLines(saleId: Long): Flow<List<SaleLineDetail>>

    @Query(
        """
        SELECT l.*, i.name AS itemName, u.unitName AS unitName
        FROM purchase_lines l JOIN items i ON i.id = l.itemId JOIN item_units u ON u.id = l.unitId
        WHERE l.purchaseId = :purchaseId ORDER BY l.id
        """
    )
    fun purchaseLines(purchaseId: Long): Flow<List<PurchaseLineDetail>>

    /** Open (unpaid/partial) sales of a customer, oldest first. */
    @Query(
        """
        SELECT s.id, s.date, s.customerId, c.name AS customerName, s.totalAmount, s.amountPaid, s.status,
               s.dueDate, s.deliveryFeeCharged, s.notes, s.deletedAt
        FROM sales s LEFT JOIN customers c ON c.id = s.customerId
        WHERE s.deletedAt IS NULL AND s.customerId = :customerId AND s.totalAmount > s.amountPaid
        ORDER BY s.date, s.id
        """
    )
    fun openSalesOf(customerId: Long): Flow<List<SaleRow>>

    @Query(
        """
        SELECT p.id, p.date, p.supplierId, s.name AS supplierName, p.totalAmount, p.amountPaid, p.status,
               p.dueDate, p.notes, p.allocatedTransportCost, p.deletedAt
        FROM purchases p JOIN suppliers s ON s.id = p.supplierId
        WHERE p.deletedAt IS NULL AND p.supplierId = :supplierId AND p.totalAmount > p.amountPaid
        ORDER BY p.date, p.id
        """
    )
    fun openPurchasesOf(supplierId: Long): Flow<List<PurchaseRow>>

    /** Unpaid customer sales that have a due date (for reminders). */
    @Query(
        """
        SELECT s.id, s.date, s.customerId, c.name AS customerName, s.totalAmount, s.amountPaid, s.status,
               s.dueDate, s.deliveryFeeCharged, s.notes, s.deletedAt
        FROM sales s JOIN customers c ON c.id = s.customerId
        WHERE s.deletedAt IS NULL AND s.totalAmount > s.amountPaid AND s.dueDate IS NOT NULL
        """
    )
    suspend fun openSalesWithDueDate(): List<SaleRow>

    /** Unpaid purchases that have a due date (for reminders). */
    @Query(
        """
        SELECT p.id, p.date, p.supplierId, s.name AS supplierName, p.totalAmount, p.amountPaid, p.status,
               p.dueDate, p.notes, p.allocatedTransportCost, p.deletedAt
        FROM purchases p JOIN suppliers s ON s.id = p.supplierId
        WHERE p.deletedAt IS NULL AND p.totalAmount > p.amountPaid AND p.dueDate IS NOT NULL
        """
    )
    suspend fun openPurchasesWithDueDate(): List<PurchaseRow>

    @Query("SELECT COALESCE(SUM(totalAmount), 0) FROM sales WHERE deletedAt IS NULL AND date BETWEEN :from AND :to")
    fun salesTotal(from: LocalDate, to: LocalDate): Flow<Long>

    /** Gross profit on goods = line totals − cost of goods (delivery fees excluded). */
    @Query(
        """
        SELECT COALESCE(SUM(l.lineTotal - l.costAtSale), 0) FROM sale_lines l
        JOIN sales s ON s.id = l.saleId WHERE s.deletedAt IS NULL AND s.date BETWEEN :from AND :to
        """
    )
    fun grossProfit(from: LocalDate, to: LocalDate): Flow<Long>

    @Query("SELECT COALESCE(SUM(totalAmount - amountPaid), 0) FROM sales WHERE deletedAt IS NULL")
    fun totalToReceive(): Flow<Long>

    @Query("SELECT COALESCE(SUM(totalAmount - amountPaid), 0) FROM purchases WHERE deletedAt IS NULL")
    fun totalToPay(): Flow<Long>
}
