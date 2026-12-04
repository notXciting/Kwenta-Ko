package com.kwentako.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.kwentako.app.data.local.entity.Expense
import com.kwentako.app.data.local.entity.ExpenseCategory
import com.kwentako.app.data.local.relation.CategoryTotal
import com.kwentako.app.data.local.relation.ExpenseNameSuggestion
import com.kwentako.app.data.local.relation.ExpenseNameTotal
import com.kwentako.app.data.local.relation.ExpenseTotals
import com.kwentako.app.data.local.relation.ExpenseWithCategory
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface ExpenseCategoryDao {
    @Insert suspend fun insert(category: ExpenseCategory): Long
    @Update suspend fun update(category: ExpenseCategory)
    @Delete suspend fun delete(category: ExpenseCategory)

    @Query("SELECT * FROM expense_categories WHERE id = :id")
    suspend fun getById(id: Long): ExpenseCategory?

    @Query("SELECT * FROM expense_categories WHERE systemKey = :key")
    suspend fun getBySystemKey(key: String): ExpenseCategory?

    @Query("SELECT * FROM expense_categories WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): ExpenseCategory?

    @Query("SELECT COUNT(*) FROM expense_categories")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM expense_categories")
    suspend fun maxSortOrder(): Int

    /** Categories shown in pickers (archived ones are hidden). */
    @Query("SELECT * FROM expense_categories WHERE isArchived = 0 ORDER BY sortOrder, name")
    fun observeActive(): Flow<List<ExpenseCategory>>

    @Query("SELECT * FROM expense_categories WHERE isArchived = 0 ORDER BY sortOrder, name")
    suspend fun getActive(): List<ExpenseCategory>

    @Query("SELECT * FROM expense_categories ORDER BY isArchived, sortOrder, name")
    fun observeAll(): Flow<List<ExpenseCategory>>

    /** Counts every expense, including soft-deleted ones (they can still be restored). */
    @Query("SELECT COUNT(*) FROM expenses WHERE categoryId = :categoryId")
    suspend fun countExpenses(categoryId: Long): Int
}

@Dao
interface ExpenseDao {
    @Insert suspend fun insert(expense: Expense): Long
    @Update suspend fun update(expense: Expense)

    @Query("SELECT * FROM expenses WHERE id = :id")
    suspend fun getById(id: Long): Expense?

    /** Pickup costs of a purchase: live expenses linked to it. */
    @Query("SELECT COALESCE(SUM(amount), 0) FROM expenses WHERE deletedAt IS NULL AND purchaseId = :purchaseId")
    suspend fun sumForPurchase(purchaseId: Long): Long

    /** Delivery costs of a sale: live expenses linked to it. */
    @Query("SELECT COALESCE(SUM(amount), 0) FROM expenses WHERE deletedAt IS NULL AND saleId = :saleId")
    suspend fun sumForSale(saleId: Long): Long

    @Query(
        """
        SELECT e.*, c.name AS categoryName, c.isArchived AS categoryArchived
        FROM expenses e JOIN expense_categories c ON c.id = e.categoryId
        WHERE e.deletedAt IS NULL AND ((:saleId IS NOT NULL AND e.saleId = :saleId) OR (:purchaseId IS NOT NULL AND e.purchaseId = :purchaseId))
        ORDER BY e.date, e.id
        """
    )
    fun observeLinked(saleId: Long?, purchaseId: Long?): Flow<List<ExpenseWithCategory>>

    @Query(
        """
        SELECT e.*, c.name AS categoryName, c.isArchived AS categoryArchived
        FROM expenses e JOIN expense_categories c ON c.id = e.categoryId
        WHERE e.deletedAt IS NULL AND e.date BETWEEN :from AND :to
          AND (:categoryId IS NULL OR e.categoryId = :categoryId)
          AND (:linkedOnly = 0 OR e.saleId IS NOT NULL OR e.purchaseId IS NOT NULL)
          AND e.name LIKE '%' || :query || '%'
        ORDER BY e.date DESC, e.id DESC
        """
    )
    fun observeFiltered(
        from: LocalDate,
        to: LocalDate,
        categoryId: Long? = null,
        linkedOnly: Boolean = false,
        query: String = "",
    ): Flow<List<ExpenseWithCategory>>

    /** Totals per category, including archived categories so past reports stay intact. */
    @Query(
        """
        SELECT c.id AS categoryId, c.name AS categoryName, c.isArchived AS isArchived,
               SUM(e.amount) AS total, COUNT(e.id) AS count
        FROM expenses e JOIN expense_categories c ON c.id = e.categoryId
        WHERE e.deletedAt IS NULL AND e.date BETWEEN :from AND :to
        GROUP BY c.id
        ORDER BY total DESC
        """
    )
    suspend fun categoryTotals(from: LocalDate, to: LocalDate): List<CategoryTotal>

    @Query(
        """
        SELECT c.id AS categoryId, c.name AS categoryName, c.isArchived AS isArchived,
               SUM(e.amount) AS total, COUNT(e.id) AS count
        FROM expenses e JOIN expense_categories c ON c.id = e.categoryId
        WHERE e.deletedAt IS NULL AND e.date BETWEEN :from AND :to
        GROUP BY c.id
        ORDER BY total DESC
        """
    )
    fun observeCategoryTotals(from: LocalDate, to: LocalDate): Flow<List<CategoryTotal>>

    /** Drill-down: the named expenses inside one category. */
    @Query(
        """
        SELECT name, SUM(amount) AS total, COUNT(id) AS count
        FROM expenses
        WHERE deletedAt IS NULL AND categoryId = :categoryId AND date BETWEEN :from AND :to
        GROUP BY name COLLATE NOCASE
        ORDER BY total DESC
        """
    )
    suspend fun namesInCategory(categoryId: Long, from: LocalDate, to: LocalDate): List<ExpenseNameTotal>

    /** Total expenses and the part spent on deliveries and pickups (linked to a sale or purchase). */
    @Query(
        """
        SELECT COALESCE(SUM(amount), 0) AS total,
               COALESCE(SUM(CASE WHEN saleId IS NOT NULL OR purchaseId IS NOT NULL THEN amount ELSE 0 END), 0) AS transportPart
        FROM expenses WHERE deletedAt IS NULL AND date BETWEEN :from AND :to
        """
    )
    suspend fun totals(from: LocalDate, to: LocalDate): ExpenseTotals

    @Query(
        """
        SELECT COALESCE(SUM(amount), 0) AS total,
               COALESCE(SUM(CASE WHEN saleId IS NOT NULL OR purchaseId IS NOT NULL THEN amount ELSE 0 END), 0) AS transportPart
        FROM expenses WHERE deletedAt IS NULL AND date BETWEEN :from AND :to
        """
    )
    fun observeTotals(from: LocalDate, to: LocalDate): Flow<ExpenseTotals>

    /**
     * Name suggestions for the Add Expense screen: one row per distinct name (case-insensitive),
     * carrying the category and amount of its most recent use.
     */
    @Query(
        """
        SELECT e.name AS name, e.categoryId AS categoryId, e.amount AS amount, e.date AS lastDate
        FROM expenses e
        WHERE e.deletedAt IS NULL AND e.name LIKE :prefix || '%'
          AND e.id = (
            SELECT e2.id FROM expenses e2
            WHERE e2.deletedAt IS NULL AND e2.name = e.name COLLATE NOCASE
            ORDER BY e2.date DESC, e2.id DESC LIMIT 1
          )
        ORDER BY e.date DESC, e.id DESC
        LIMIT :limit
        """
    )
    suspend fun suggestions(prefix: String, limit: Int = 8): List<ExpenseNameSuggestion>

    @Query("SELECT * FROM expenses WHERE deletedAt IS NULL AND isRecurring = 1 ORDER BY date DESC")
    suspend fun getRecurring(): List<Expense>

    /** Every live expense with this name (any case), newest first: the history of a recurring series. */
    @Query("SELECT * FROM expenses WHERE deletedAt IS NULL AND name = :name COLLATE NOCASE ORDER BY date DESC, id DESC")
    suspend fun getByName(name: String): List<Expense>
}
