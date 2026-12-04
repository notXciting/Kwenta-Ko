package com.kwentako.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import java.time.LocalDate

data class SalesSums(val salesTotal: Long, val deliveryFees: Long, val saleCount: Int)
data class LineSums(val itemRevenue: Long, val costOfGoods: Long)
data class DayAmount(val date: LocalDate, val amount: Long)

data class ItemSales(
    val itemId: Long,
    val name: String,
    val baseUnit: String,
    val baseQuantity: Double,
    val revenue: Long,
    val profit: Long,
)

data class CustomerSales(val customerId: Long, val name: String, val bought: Long, val outstanding: Long, val saleCount: Int)

/** Delivery or pickup cost for one customer or supplier: expenses linked to their sales/purchases. */
data class RouteCost(val partyId: Long, val name: String, val cost: Long, val count: Int)

/** Aggregates for the Reports screen and exports. All ranges are inclusive dates. */
@Dao
interface ReportDao {
    @Query(
        """
        SELECT COALESCE(SUM(totalAmount), 0) AS salesTotal, COALESCE(SUM(deliveryFeeCharged), 0) AS deliveryFees, COUNT(id) AS saleCount
        FROM sales WHERE deletedAt IS NULL AND date BETWEEN :from AND :to
        """
    )
    suspend fun salesSums(from: LocalDate, to: LocalDate): SalesSums

    @Query(
        """
        SELECT COALESCE(SUM(l.lineTotal), 0) AS itemRevenue, COALESCE(SUM(l.costAtSale), 0) AS costOfGoods
        FROM sale_lines l JOIN sales s ON s.id = l.saleId
        WHERE s.deletedAt IS NULL AND s.date BETWEEN :from AND :to
        """
    )
    suspend fun lineSums(from: LocalDate, to: LocalDate): LineSums

    @Query("SELECT COALESCE(SUM(totalAmount), 0) FROM purchases WHERE deletedAt IS NULL AND date BETWEEN :from AND :to")
    suspend fun purchasesTotal(from: LocalDate, to: LocalDate): Long

    /** Pickup costs folded into item cost (only non-zero when "Include transport cost in item cost" is ON). */
    @Query("SELECT COALESCE(SUM(allocatedTransportCost), 0) FROM purchases WHERE deletedAt IS NULL AND date BETWEEN :from AND :to")
    suspend fun transportInItemCost(from: LocalDate, to: LocalDate): Long

    @Query("SELECT date, SUM(totalAmount) AS amount FROM sales WHERE deletedAt IS NULL AND date BETWEEN :from AND :to GROUP BY date ORDER BY date")
    suspend fun salesByDay(from: LocalDate, to: LocalDate): List<DayAmount>

    @Query("SELECT date, SUM(amount) AS amount FROM expenses WHERE deletedAt IS NULL AND date BETWEEN :from AND :to GROUP BY date ORDER BY date")
    suspend fun expensesByDay(from: LocalDate, to: LocalDate): List<DayAmount>

    @Query(
        """
        SELECT i.id AS itemId, i.name AS name, i.baseUnit AS baseUnit,
               SUM(l.quantity * l.conversionToBaseUnit) AS baseQuantity,
               SUM(l.lineTotal) AS revenue, SUM(l.lineTotal - l.costAtSale) AS profit
        FROM sale_lines l JOIN sales s ON s.id = l.saleId JOIN items i ON i.id = l.itemId
        WHERE s.deletedAt IS NULL AND s.date BETWEEN :from AND :to
        GROUP BY i.id ORDER BY revenue DESC LIMIT :limit
        """
    )
    suspend fun bestSellers(from: LocalDate, to: LocalDate, limit: Int = 10): List<ItemSales>

    @Query(
        """
        SELECT c.id AS customerId, c.name AS name, SUM(s.totalAmount) AS bought,
               SUM(s.totalAmount - s.amountPaid) AS outstanding, COUNT(s.id) AS saleCount
        FROM sales s JOIN customers c ON c.id = s.customerId
        WHERE s.deletedAt IS NULL AND s.date BETWEEN :from AND :to
        GROUP BY c.id ORDER BY bought DESC LIMIT :limit
        """
    )
    suspend fun topCustomers(from: LocalDate, to: LocalDate, limit: Int = 10): List<CustomerSales>

    /** Pickup costs per supplier (expenses linked to their purchases): which routes cost the most. */
    @Query(
        """
        SELECT s.id AS partyId, s.name AS name, SUM(e.amount) AS cost, COUNT(DISTINCT p.id) AS count
        FROM expenses e JOIN purchases p ON p.id = e.purchaseId JOIN suppliers s ON s.id = p.supplierId
        WHERE e.deletedAt IS NULL AND p.deletedAt IS NULL AND e.date BETWEEN :from AND :to
        GROUP BY s.id ORDER BY cost DESC
        """
    )
    suspend fun pickupCostBySupplier(from: LocalDate, to: LocalDate): List<RouteCost>

    /** Delivery costs per customer (expenses linked to their sales). */
    @Query(
        """
        SELECT c.id AS partyId, c.name AS name, SUM(e.amount) AS cost, COUNT(DISTINCT sa.id) AS count
        FROM expenses e JOIN sales sa ON sa.id = e.saleId JOIN customers c ON c.id = sa.customerId
        WHERE e.deletedAt IS NULL AND sa.deletedAt IS NULL AND e.date BETWEEN :from AND :to
        GROUP BY c.id ORDER BY cost DESC
        """
    )
    suspend fun deliveryCostByCustomer(from: LocalDate, to: LocalDate): List<RouteCost>

    /** Earliest record date, to start an "All time" report at the first real data. */
    @Query(
        """
        SELECT MIN(d) FROM (
          SELECT MIN(date) AS d FROM sales WHERE deletedAt IS NULL
          UNION ALL SELECT MIN(date) FROM purchases WHERE deletedAt IS NULL
          UNION ALL SELECT MIN(date) FROM expenses WHERE deletedAt IS NULL
        )
        """
    )
    suspend fun firstRecordDate(): LocalDate?
}
