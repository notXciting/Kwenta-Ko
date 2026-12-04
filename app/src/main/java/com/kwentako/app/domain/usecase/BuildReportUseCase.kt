package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.dao.CustomerSales
import com.kwentako.app.data.local.dao.ExpenseDao
import com.kwentako.app.data.local.dao.ItemSales
import com.kwentako.app.data.local.dao.ReportDao
import com.kwentako.app.data.local.dao.RouteCost
import com.kwentako.app.data.local.relation.CategoryTotal
import com.kwentako.app.data.local.relation.ExpenseNameTotal
import com.kwentako.app.domain.logic.ChartBucket
import com.kwentako.app.domain.logic.ChartBuckets
import com.kwentako.app.domain.logic.ProfitStatement
import java.time.LocalDate
import javax.inject.Inject

/** One expense category with the named expenses inside it (for drill-down and exports). */
data class CategoryWithNames(val total: CategoryTotal, val names: List<ExpenseNameTotal>)

/** Everything shown on the Reports screen and written to PDF/CSV. Money in centavos. */
data class Report(
    val from: LocalDate,
    val to: LocalDate,
    val salesTotal: Long,
    val saleCount: Int,
    val purchasesTotal: Long,
    val profit: ProfitStatement,
    val expenseCategories: List<CategoryWithNames>,
    val chart: List<ChartBucket>,
    val bestSellers: List<ItemSales>,
    val topCustomers: List<CustomerSales>,
    /** Pickup costs (expenses linked to purchases) per supplier. */
    val pickupBySupplier: List<RouteCost>,
    /** Delivery costs (expenses linked to sales) per customer. */
    val deliveryByCustomer: List<RouteCost>,
) {
    val totalExpenses: Long get() = expenseCategories.sumOf { it.total.total }
    val transportCostTotal: Long get() = pickupBySupplier.sumOf { it.cost } + deliveryByCustomer.sumOf { it.cost }
}

/** Builds a [Report] for an inclusive date range. */
class BuildReportUseCase @Inject constructor(
    private val reportDao: ReportDao,
    private val expenseDao: ExpenseDao,
) {
    /** The first day with any record, so "All time" starts at real data rather than year 2000. */
    suspend fun firstRecordDate(): LocalDate? = reportDao.firstRecordDate()

    suspend operator fun invoke(from: LocalDate, to: LocalDate): Report {
        val sales = reportDao.salesSums(from, to)
        val lines = reportDao.lineSums(from, to)
        val expenseTotals = expenseDao.totals(from, to)
        return Report(
            from = from, to = to,
            salesTotal = sales.salesTotal, saleCount = sales.saleCount,
            purchasesTotal = reportDao.purchasesTotal(from, to),
            profit = ProfitStatement(
                itemRevenue = lines.itemRevenue, costOfGoods = lines.costOfGoods, deliveryFees = sales.deliveryFees,
                businessExpenses = expenseTotals.otherPart, transportCostsRecorded = expenseTotals.transportPart,
                transportInItemCost = reportDao.transportInItemCost(from, to),
            ),
            expenseCategories = expenseDao.categoryTotals(from, to).map { CategoryWithNames(it, expenseDao.namesInCategory(it.categoryId, from, to)) },
            chart = ChartBuckets.build(
                from, to,
                reportDao.salesByDay(from, to).associate { it.date to it.amount },
                reportDao.expensesByDay(from, to).associate { it.date to it.amount },
            ),
            bestSellers = reportDao.bestSellers(from, to),
            topCustomers = reportDao.topCustomers(from, to),
            pickupBySupplier = reportDao.pickupCostBySupplier(from, to),
            deliveryByCustomer = reportDao.deliveryCostByCustomer(from, to),
        )
    }
}
