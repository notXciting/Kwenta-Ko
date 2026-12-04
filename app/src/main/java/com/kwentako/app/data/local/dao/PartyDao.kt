package com.kwentako.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.kwentako.app.data.local.entity.Customer
import com.kwentako.app.data.local.entity.Supplier
import com.kwentako.app.data.local.relation.CustomerBalance
import com.kwentako.app.data.local.relation.SupplierBalance
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerDao {
    @Insert suspend fun insert(customer: Customer): Long
    @Update suspend fun update(customer: Customer)
    @Delete suspend fun delete(customer: Customer)

    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun getById(id: Long): Customer?

    @Query("SELECT * FROM customers WHERE isArchived = 0 AND (name LIKE '%' || :query || '%' OR phone LIKE '%' || :query || '%') ORDER BY name")
    fun observeActive(query: String = ""): Flow<List<Customer>>

    @Query("SELECT COUNT(*) FROM sales WHERE customerId = :customerId")
    suspend fun countSales(customerId: Long): Int

    @Query(
        """
        SELECT c.id AS customerId, c.name AS name, c.phone AS phone,
               COALESCE(SUM(s.totalAmount), 0) AS totalBought,
               COALESCE(SUM(s.amountPaid), 0) AS totalPaid,
               COALESCE(SUM(s.totalAmount - s.amountPaid), 0) AS outstanding,
               MIN(CASE WHEN s.totalAmount > s.amountPaid THEN s.dueDate END) AS earliestDueDate,
               MIN(CASE WHEN s.totalAmount > s.amountPaid THEN s.date END) AS oldestUnpaidDate
        FROM customers c
        LEFT JOIN sales s ON s.customerId = c.id AND s.deletedAt IS NULL
        WHERE c.isArchived = 0 OR c.id IN (SELECT customerId FROM sales WHERE deletedAt IS NULL AND totalAmount > amountPaid)
        GROUP BY c.id
        ORDER BY outstanding DESC, c.name
        """
    )
    fun observeBalances(): Flow<List<CustomerBalance>>
}

@Dao
interface SupplierDao {
    @Insert suspend fun insert(supplier: Supplier): Long
    @Update suspend fun update(supplier: Supplier)
    @Delete suspend fun delete(supplier: Supplier)

    @Query("SELECT * FROM suppliers WHERE id = :id")
    suspend fun getById(id: Long): Supplier?

    @Query("SELECT * FROM suppliers WHERE isArchived = 0 AND (name LIKE '%' || :query || '%' OR phone LIKE '%' || :query || '%') ORDER BY name")
    fun observeActive(query: String = ""): Flow<List<Supplier>>

    @Query("SELECT COUNT(*) FROM purchases WHERE supplierId = :supplierId")
    suspend fun countPurchases(supplierId: Long): Int

    @Query(
        """
        SELECT s.id AS supplierId, s.name AS name, s.phone AS phone,
               COALESCE(SUM(p.totalAmount), 0) AS totalPurchased,
               COALESCE(SUM(p.amountPaid), 0) AS totalPaid,
               COALESCE(SUM(p.totalAmount - p.amountPaid), 0) AS outstanding,
               MIN(CASE WHEN p.totalAmount > p.amountPaid THEN p.dueDate END) AS earliestDueDate,
               MIN(CASE WHEN p.totalAmount > p.amountPaid THEN p.date END) AS oldestUnpaidDate
        FROM suppliers s
        LEFT JOIN purchases p ON p.supplierId = s.id AND p.deletedAt IS NULL
        WHERE s.isArchived = 0 OR s.id IN (SELECT supplierId FROM purchases WHERE deletedAt IS NULL AND totalAmount > amountPaid)
        GROUP BY s.id
        ORDER BY outstanding DESC, s.name
        """
    )
    fun observeBalances(): Flow<List<SupplierBalance>>
}
