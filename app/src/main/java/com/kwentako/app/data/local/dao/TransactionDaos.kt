package com.kwentako.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.kwentako.app.data.local.entity.Payment
import com.kwentako.app.data.local.entity.PaymentType
import com.kwentako.app.data.local.entity.Purchase
import com.kwentako.app.data.local.entity.PurchaseLine
import com.kwentako.app.data.local.entity.Sale
import com.kwentako.app.data.local.entity.SaleLine
import com.kwentako.app.data.local.relation.PriceHistoryEntry
import com.kwentako.app.data.local.relation.PurchaseWithLines
import com.kwentako.app.data.local.relation.SaleWithLines
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface SaleDao {
    @Insert suspend fun insert(sale: Sale): Long
    @Update suspend fun update(sale: Sale)
    @Insert suspend fun insertLine(line: SaleLine): Long

    @Query("SELECT * FROM sales WHERE id = :id")
    suspend fun getById(id: Long): Sale?

    @Query("SELECT * FROM sale_lines WHERE saleId = :saleId ORDER BY id")
    suspend fun getLines(saleId: Long): List<SaleLine>

    @Query("DELETE FROM sale_lines WHERE saleId = :saleId")
    suspend fun deleteLines(saleId: Long)

    @Transaction
    @Query("SELECT * FROM sales WHERE id = :id")
    fun observeWithLines(id: Long): Flow<SaleWithLines?>

    @Transaction
    @Query(
        """
        SELECT * FROM sales WHERE deletedAt IS NULL AND date BETWEEN :from AND :to
          AND (:customerId IS NULL OR customerId = :customerId)
          AND (:itemId IS NULL OR id IN (SELECT saleId FROM sale_lines WHERE itemId = :itemId))
        ORDER BY date DESC, id DESC
        """
    )
    fun observeInRange(from: LocalDate, to: LocalDate, customerId: Long? = null, itemId: Long? = null): Flow<List<SaleWithLines>>

    @Query("SELECT * FROM sales WHERE deletedAt IS NULL AND customerId = :customerId ORDER BY date DESC, id DESC")
    fun observeForCustomer(customerId: Long): Flow<List<Sale>>

    /** Unpaid or partially paid sales of a customer, oldest first (for payment allocation). */
    @Query("SELECT * FROM sales WHERE deletedAt IS NULL AND customerId = :customerId AND totalAmount > amountPaid ORDER BY date, id")
    suspend fun getOpenForCustomer(customerId: Long): List<Sale>

    @Query("SELECT * FROM sales WHERE deletedAt IS NULL AND totalAmount > amountPaid ORDER BY COALESCE(dueDate, date), id")
    fun observeOpen(): Flow<List<Sale>>
}

@Dao
interface PurchaseDao {
    @Insert suspend fun insert(purchase: Purchase): Long
    @Update suspend fun update(purchase: Purchase)
    @Insert suspend fun insertLine(line: PurchaseLine): Long
    @Update suspend fun updateLine(line: PurchaseLine)

    @Query("SELECT * FROM purchases WHERE id = :id")
    suspend fun getById(id: Long): Purchase?

    @Query("SELECT * FROM purchase_lines WHERE purchaseId = :purchaseId ORDER BY id")
    suspend fun getLines(purchaseId: Long): List<PurchaseLine>

    @Query("DELETE FROM purchase_lines WHERE purchaseId = :purchaseId")
    suspend fun deleteLines(purchaseId: Long)

    @Query("SELECT id FROM purchases")
    suspend fun getAllIds(): List<Long>

    @Transaction
    @Query("SELECT * FROM purchases WHERE id = :id")
    fun observeWithLines(id: Long): Flow<PurchaseWithLines?>

    @Transaction
    @Query(
        """
        SELECT * FROM purchases WHERE deletedAt IS NULL AND date BETWEEN :from AND :to
          AND (:supplierId IS NULL OR supplierId = :supplierId)
          AND (:itemId IS NULL OR id IN (SELECT purchaseId FROM purchase_lines WHERE itemId = :itemId))
        ORDER BY date DESC, id DESC
        """
    )
    fun observeInRange(from: LocalDate, to: LocalDate, supplierId: Long? = null, itemId: Long? = null): Flow<List<PurchaseWithLines>>

    @Query("SELECT * FROM purchases WHERE deletedAt IS NULL AND supplierId = :supplierId ORDER BY date DESC, id DESC")
    fun observeForSupplier(supplierId: Long): Flow<List<Purchase>>

    /** Unpaid or partially paid purchases from a supplier, oldest first. */
    @Query("SELECT * FROM purchases WHERE deletedAt IS NULL AND supplierId = :supplierId AND totalAmount > amountPaid ORDER BY date, id")
    suspend fun getOpenForSupplier(supplierId: Long): List<Purchase>

    @Query("SELECT * FROM purchases WHERE deletedAt IS NULL AND totalAmount > amountPaid ORDER BY COALESCE(dueDate, date), id")
    fun observeOpen(): Flow<List<Purchase>>

    /** Buying price history for an item, newest first. */
    @Query(
        """
        SELECT p.date AS date, p.id AS purchaseId, s.name AS supplierName, u.unitName AS unitName,
               l.unitCost AS unitCost, l.quantity AS quantity
        FROM purchase_lines l
        JOIN purchases p ON p.id = l.purchaseId
        JOIN suppliers s ON s.id = p.supplierId
        JOIN item_units u ON u.id = l.unitId
        WHERE l.itemId = :itemId AND p.deletedAt IS NULL
        ORDER BY p.date DESC, p.id DESC
        """
    )
    fun observePriceHistory(itemId: Long): Flow<List<PriceHistoryEntry>>
}

@Dao
interface PaymentDao {
    @Insert suspend fun insert(payment: Payment): Long
    @Update suspend fun update(payment: Payment)

    @Query("SELECT * FROM payments WHERE id = :id")
    suspend fun getById(id: Long): Payment?

    @Query("SELECT COALESCE(SUM(amount), 0) FROM payments WHERE type = :type AND referenceId = :referenceId AND deletedAt IS NULL")
    suspend fun sumForReference(type: PaymentType, referenceId: Long): Long

    @Query("SELECT * FROM payments WHERE type = :type AND referenceId = :referenceId AND deletedAt IS NULL ORDER BY date, id")
    suspend fun getForReference(type: PaymentType, referenceId: Long): List<Payment>

    @Query("SELECT * FROM payments WHERE type = :type AND referenceId = :referenceId AND deletedAt IS NULL ORDER BY date DESC, id DESC")
    fun observeForReference(type: PaymentType, referenceId: Long): Flow<List<Payment>>

    @Query("SELECT * FROM payments WHERE type = :type AND partyId = :partyId AND deletedAt IS NULL ORDER BY date DESC, id DESC")
    fun observeForParty(type: PaymentType, partyId: Long): Flow<List<Payment>>

    @Query("UPDATE payments SET deletedAt = :deletedAt WHERE type = :type AND referenceId = :referenceId AND deletedAt IS NULL")
    suspend fun softDeleteForReference(type: PaymentType, referenceId: Long, deletedAt: Long)

    /** Restores only the payments removed together with the transaction (same timestamp). */
    @Query("UPDATE payments SET deletedAt = NULL WHERE type = :type AND referenceId = :referenceId AND deletedAt = :deletedAt")
    suspend fun restoreForReference(type: PaymentType, referenceId: Long, deletedAt: Long)

    @Query("UPDATE payments SET partyId = :partyId WHERE type = :type AND referenceId = :referenceId")
    suspend fun updatePartyForReference(type: PaymentType, referenceId: Long, partyId: Long?)
}
