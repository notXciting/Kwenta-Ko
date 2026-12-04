package com.kwentako.app.usecase

import com.kwentako.app.data.local.entity.DefaultCategory
import com.kwentako.app.data.local.entity.TransportAllocationMethod
import com.kwentako.app.domain.logic.DeliveryCostCalculator
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.domain.usecase.ExpenseInput
import com.kwentako.app.testutil.DbTest
import com.kwentako.app.testutil.errors
import com.kwentako.app.testutil.ok
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gas and other delivery/pickup costs are plain expenses, optionally linked to a sale or purchase. */
class DeliveryPickupTest : DbTest() {

    private suspend fun gasId() = db.expenseCategoryDao().getBySystemKey(DefaultCategory.GAS.name)!!.id

    @Test fun gasIsADefaultCategory() = test {
        seedDefaults()
        assertEquals("Gas", db.expenseCategoryDao().getBySystemKey(DefaultCategory.GAS.name)!!.name)
        // Gas and Transport are the first choices in the category picker.
        assertEquals(listOf("Gas", "Transport", "Rent"), db.expenseCategoryDao().getActive().take(3).map { it.name })
    }

    @Test fun deliveryCostIsLinkedToTheSaleAndCountedOnce() = test {
        seedDefaults()
        val rice = rice()
        buySacks(rice, supplier(), 10.0, 2_500_00)
        val sale = sellSacks(rice, customer(), 2.0, fee = 100_00)
        expenses.create(ExpenseInput("Gas", 250_00, today, categoryId = gasId(), saleId = sale)).ok()
        val rent = db.expenseCategoryDao().getBySystemKey(DefaultCategory.RENT.name)!!.id
        expenses.create(ExpenseInput("Rent", 5_000_00, today, categoryId = rent)).ok()

        val linked = db.expenseDao().observeLinked(saleId = sale, purchaseId = null).first()
        assertEquals(listOf("Gas"), linked.map { it.expense.name })
        assertEquals(250_00L, db.expenseDao().sumForSale(sale))
        assertEquals(150_00L, DeliveryCostCalculator.netDeliveryCost(db.expenseDao().sumForSale(sale), 100_00))
        db.expenseDao().totals(today, today).let {
            assertEquals(5_250_00L, it.total) // counted once
            assertEquals(250_00L, it.transportPart)
            assertEquals(5_000_00L, it.otherPart)
        }
        // "Deliveries & pickups" filter on the expense list
        assertEquals(listOf("Gas"), db.expenseDao().observeFiltered(today, today, linkedOnly = true).first().map { it.expense.name })
    }

    @Test fun linkToAMissingSaleIsRefused() = test {
        seedDefaults()
        assertEquals(listOf(ValidationError.NotFound), expenses.create(ExpenseInput("Gas", 100, today, categoryId = gasId(), saleId = 999)).errors())
    }

    @Test fun pickupCostOffKeepsItemCost() = test {
        seedDefaults()
        val rice = rice()
        val p = buySacks(rice, supplier(), 10.0, 2_500_00)
        expenses.create(ExpenseInput("Gas", 500_00, today, categoryId = gasId(), purchaseId = p)).ok()
        assertEquals(5000.0, item(rice.itemId).averageCost, 0.0001)
        assertEquals(0L, purchase(p).allocatedTransportCost)
        assertEquals(500_00L, db.expenseDao().sumForPurchase(p))
    }

    @Test fun pickupCostOnAddsToWeightedAverageCost() = test {
        seedDefaults()
        settings.update { it.copy(includeTransportInItemCost = true, transportAllocation = TransportAllocationMethod.BY_VALUE) }
        val rice = rice()
        val p = buySacks(rice, supplier(), 10.0, 2_500_00) // 500 kg at ₱50
        val gas = expenses.create(ExpenseInput("Gas", 300_00, today, categoryId = gasId(), purchaseId = p)).ok()
        val labor = db.expenseCategoryDao().getBySystemKey(DefaultCategory.LABOR.name)!!.id
        expenses.create(ExpenseInput("Helper", 200_00, today, categoryId = labor, purchaseId = p)).ok()
        assertEquals(5100.0, item(rice.itemId).averageCost, 0.0001) // ₱500 over 500 kg = +₱1/kg
        assertEquals(500_00L, purchase(p).allocatedTransportCost)

        // A sale now carries the pickup cost in its cost of goods
        val saleId = sellSacks(rice, null, 1.0)
        assertEquals(50 * 5100L, db.saleDao().getLines(saleId).single().costAtSale)
        sales.delete(saleId).ok()

        // Editing the amount re-allocates only the difference
        expenses.edit(gas, ExpenseInput("Gas", 400_00, today, categoryId = gasId(), purchaseId = p)).ok()
        assertEquals(5120.0, item(rice.itemId).averageCost, 0.0001)

        // Unlinking it from the purchase takes it out again
        expenses.edit(gas, ExpenseInput("Gas", 400_00, today, categoryId = gasId())).ok()
        assertEquals(5040.0, item(rice.itemId).averageCost, 0.0001)

        // Deleting the other pickup cost and undoing it
        val helper = db.expenseDao().observeLinked(null, p).first().single().expense.id
        expenses.delete(helper).ok()
        assertEquals(5000.0, item(rice.itemId).averageCost, 0.0001)
        expenses.restore(helper).ok()
        assertEquals(5040.0, item(rice.itemId).averageCost, 0.0001)

        // Turning the setting OFF removes it; deleting the purchase leaves the item empty
        settings.update { it.copy(includeTransportInItemCost = false) }
        transport.reapplyAll()
        assertEquals(5000.0, item(rice.itemId).averageCost, 0.0001)
        purchases.delete(p).ok()
        assertEquals(0.0, item(rice.itemId).currentStock, 0.0)
        assertLedgerMatches(rice.itemId)
    }

    @Test fun movingAPickupCostToAnotherPurchase() = test {
        seedDefaults()
        settings.update { it.copy(includeTransportInItemCost = true) }
        val rice = rice()
        val supplier = supplier()
        val a = buySacks(rice, supplier, 10.0, 2_500_00)
        val b = buySacks(rice, supplier, 10.0, 2_500_00)
        val gas = expenses.create(ExpenseInput("Gas", 1_000_00, today, categoryId = gasId(), purchaseId = a)).ok()
        assertEquals(1_000_00L, purchase(a).allocatedTransportCost)
        expenses.edit(gas, ExpenseInput("Gas", 1_000_00, today, categoryId = gasId(), purchaseId = b)).ok()
        assertEquals(0L, purchase(a).allocatedTransportCost)
        assertEquals(1_000_00L, purchase(b).allocatedTransportCost)
        assertTrue(item(rice.itemId).averageCost > 5000.0)
    }
}
