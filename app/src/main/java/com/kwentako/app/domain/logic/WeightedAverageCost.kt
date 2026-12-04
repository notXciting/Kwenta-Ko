package com.kwentako.app.domain.logic

import com.kwentako.app.util.Quantity

/** Stock level and average cost (centavos per base unit) of one item. */
data class StockValue(val stock: Double, val averageCost: Double)

/**
 * Weighted average cost (WAC) bookkeeping.
 *
 * Average cost changes only when goods come in at a different price (purchases, transport
 * allocation) or when a purchase is reversed. Sales and adjustments move stock at the current
 * average, so they never change it.
 */
object WeightedAverageCost {

    /**
     * Receive [quantity] base units worth [totalValue] centavos.
     * If current stock is zero or negative (oversold), the new average is simply the incoming unit cost.
     */
    fun receive(current: StockValue, quantity: Double, totalValue: Long): StockValue {
        require(quantity > 0) { "quantity must be positive" }
        val newStock = Quantity.round(current.stock + quantity)
        val newAvg = if (current.stock <= 0.0) {
            totalValue / quantity
        } else {
            (current.stock * current.averageCost + totalValue) / (current.stock + quantity)
        }
        return StockValue(newStock, newAvg.coerceAtLeast(0.0))
    }

    /**
     * Undo a previous [receive] of [quantity] base units worth [totalValue] (used when a purchase is
     * edited or deleted). If nothing would remain in stock the average is kept, since there is no
     * stock left to value.
     */
    fun reverseReceive(current: StockValue, quantity: Double, totalValue: Long): StockValue {
        val remaining = Quantity.round(current.stock - quantity)
        if (remaining <= 0.0) return StockValue(remaining, current.averageCost)
        val newAvg = (current.stock * current.averageCost - totalValue) / remaining
        return StockValue(remaining, newAvg.coerceAtLeast(0.0))
    }

    /**
     * Add (or remove, if negative) extra cost such as pickup transport to the stock on hand
     * without changing quantity. Ignored when there is no stock to absorb it.
     */
    fun addValue(current: StockValue, value: Long): StockValue {
        if (current.stock <= 0.0 || value == 0L) return current
        val newAvg = current.averageCost + value / current.stock
        return current.copy(averageCost = newAvg.coerceAtLeast(0.0))
    }

    /** Cost of goods (centavos) for [quantity] base units at [averageCost]. */
    fun costOf(quantity: Double, averageCost: Double): Long = Math.round(quantity * averageCost)
}
