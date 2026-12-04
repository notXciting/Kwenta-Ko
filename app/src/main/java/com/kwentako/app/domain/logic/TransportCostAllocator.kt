package com.kwentako.app.domain.logic

import com.kwentako.app.data.local.entity.TransportAllocationMethod

/** One purchase line as seen by the allocator. */
data class AllocationLine(val value: Long, val baseQuantity: Double)

object TransportCostAllocator {
    /**
     * Spreads [amount] centavos over [lines] proportionally to line value or base quantity.
     * Uses the largest-remainder method so the parts always add up to exactly [amount].
     * Falls back to equal shares when all weights are zero.
     */
    fun allocate(lines: List<AllocationLine>, amount: Long, method: TransportAllocationMethod): List<Long> {
        if (lines.isEmpty()) return emptyList()
        if (amount == 0L) return List(lines.size) { 0L }
        val weights = lines.map {
            when (method) {
                TransportAllocationMethod.BY_VALUE -> it.value.toDouble()
                TransportAllocationMethod.BY_QUANTITY -> it.baseQuantity
            }.coerceAtLeast(0.0)
        }.let { w -> if (w.sum() <= 0.0) List(w.size) { 1.0 } else w }
        val totalWeight = weights.sum()
        val exact = weights.map { amount * it / totalWeight }
        val floors = exact.map { kotlin.math.floor(it).toLong() }.toMutableList()
        var leftover = amount - floors.sum()
        val order = exact.indices.sortedByDescending { exact[it] - floors[it] }
        var i = 0
        while (leftover > 0) {
            floors[order[i % order.size]]++
            leftover--
            i++
        }
        return floors
    }
}
