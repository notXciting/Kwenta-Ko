package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.dao.PurchaseDao
import com.kwentako.app.data.local.dao.ExpenseDao
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.domain.logic.AllocationLine
import com.kwentako.app.domain.logic.TransportCostAllocator
import javax.inject.Inject

/**
 * Keeps "Include transport cost in item cost" in effect.
 *
 * When the setting is ON, the pickup costs (expenses linked to a purchase) are spread over its lines
 * (by value or quantity) and added to the items' weighted average cost, so later sales carry it
 * in their cost of goods. When OFF, nothing is allocated and transport stays a separate expense.
 *
 * Allocation is idempotent: it stores what was applied per line and only applies the difference,
 * so it is safe to call after any change to pickup expenses, the purchase, or the setting.
 */
class ApplyTransportCostUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val purchaseDao: PurchaseDao,
    private val expenseDao: ExpenseDao,
    private val stock: StockLedger,
    private val settings: SettingsRepository,
) {
    /** Re-allocates the linked transport cost of one purchase. */
    suspend fun reapply(purchaseId: Long) {
        tx.run {
            val purchase = purchaseDao.getById(purchaseId) ?: return@run
            val lines = purchaseDao.getLines(purchaseId)
            val s = settings.current()
            val target = if (purchase.deletedAt == null && s.includeTransportInItemCost && lines.isNotEmpty()) {
                expenseDao.sumForPurchase(purchaseId)
            } else 0L
            val shares = TransportCostAllocator.allocate(
                lines.map { AllocationLine(it.lineTotal, it.quantity * it.conversionToBaseUnit) }, target, s.transportAllocation,
            )
            lines.forEachIndexed { i, line ->
                val delta = shares[i] - line.allocatedTransportCost
                if (delta != 0L) {
                    stock.revalue(line.itemId, delta)
                    purchaseDao.updateLine(line.copy(allocatedTransportCost = shares[i]))
                }
            }
            if (purchase.allocatedTransportCost != target) purchaseDao.update(purchase.copy(allocatedTransportCost = target))
        }
    }

    /** Re-allocates every purchase; call after the setting or allocation method changes. */
    suspend fun reapplyAll() {
        tx.run { purchaseDao.getAllIds().forEach { reapply(it) } }
    }
}
