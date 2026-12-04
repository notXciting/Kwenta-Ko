package com.kwentako.app.domain.logic

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * The profit lines, kept clearly separate:
 *
 *   Item sales − cost of goods                         = Gross profit
 *   + delivery fees charged to customers
 *   − business expenses (not vehicle)
 *   − delivery & pickup costs (expenses linked to a sale or purchase)
 *                                                      = Net profit
 *
 * When "Include transport cost in item cost" is ON, pickup costs are already inside cost of goods
 * (they were added to the items' average cost), so [transportInItemCost] is taken out of the transport
 * line to avoid counting it twice. All amounts in centavos.
 */
data class ProfitStatement(
    val itemRevenue: Long,
    val costOfGoods: Long,
    val deliveryFees: Long,
    val businessExpenses: Long,
    val transportCostsRecorded: Long,
    val transportInItemCost: Long = 0,
) {
    val grossProfit: Long get() = itemRevenue - costOfGoods
    val transportCosts: Long get() = (transportCostsRecorded - transportInItemCost).coerceAtLeast(0)
    val netProfit: Long get() = grossProfit + deliveryFees - businessExpenses - transportCosts

    /** Gross margin in percent of item sales, or null without sales. */
    val grossMarginPercent: Double? get() = if (itemRevenue > 0) grossProfit * 100.0 / itemRevenue else null
}

enum class Granularity { DAY, WEEK, MONTH }

/** One column pair of the sales-vs-expenses chart. [start]..[end] is the period it covers. */
data class ChartBucket(val start: LocalDate, val end: LocalDate, val sales: Long, val expenses: Long)

object ChartBuckets {
    /** Days for short ranges, weeks (Mon–Sun) up to ~3 months, months beyond. */
    fun granularityFor(from: LocalDate, to: LocalDate): Granularity {
        val days = ChronoUnit.DAYS.between(from, to) + 1
        return when {
            days <= 14 -> Granularity.DAY
            days <= 98 -> Granularity.WEEK
            else -> Granularity.MONTH
        }
    }

    /**
     * Groups daily totals into buckets covering [from]..[to] without gaps (empty periods show as
     * zero), each bucket clipped to the range.
     */
    fun build(from: LocalDate, to: LocalDate, salesByDay: Map<LocalDate, Long>, expensesByDay: Map<LocalDate, Long>): List<ChartBucket> {
        if (to.isBefore(from)) return emptyList()
        val granularity = granularityFor(from, to)
        val buckets = mutableListOf<ChartBucket>()
        var start = when (granularity) {
            Granularity.DAY -> from
            Granularity.WEEK -> from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            Granularity.MONTH -> from.withDayOfMonth(1)
        }
        while (!start.isAfter(to)) {
            val next = when (granularity) {
                Granularity.DAY -> start.plusDays(1)
                Granularity.WEEK -> start.plusWeeks(1)
                Granularity.MONTH -> start.plusMonths(1)
            }
            val s = maxOf(start, from)
            val e = minOf(next.minusDays(1), to)
            fun sum(map: Map<LocalDate, Long>) = map.entries.sumOf { (d, v) -> if (!d.isBefore(s) && !d.isAfter(e)) v else 0L }
            buckets += ChartBucket(s, e, sum(salesByDay), sum(expensesByDay))
            start = next
        }
        return buckets
    }

    /** A "nice" top for the y-axis (1, 2, 2.5 or 5 × 10ⁿ) at or above [max], and its 4 tick steps. */
    fun niceAxis(max: Long): List<Long> {
        if (max <= 0) return listOf(0, 25_00, 50_00, 75_00, 100_00)
        val rough = max / 4.0
        var magnitude = 1L
        while (magnitude * 10 <= rough) magnitude *= 10
        val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { (it * magnitude).toLong() }.first { it * 4 >= max }
        return (0..4).map { it * step }
    }
}
