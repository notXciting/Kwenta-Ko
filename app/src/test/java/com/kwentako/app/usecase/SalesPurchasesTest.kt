package com.kwentako.app.usecase

import com.kwentako.app.data.local.entity.AdjustmentReason
import com.kwentako.app.data.local.entity.PaymentType
import com.kwentako.app.data.local.entity.PurchaseStatus
import com.kwentako.app.data.local.entity.SaleStatus
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.SaveWarning
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.domain.usecase.LineInput
import com.kwentako.app.domain.usecase.PurchaseInput
import com.kwentako.app.domain.usecase.SaleInput
import com.kwentako.app.domain.usecase.warnings
import com.kwentako.app.testutil.DbTest
import com.kwentako.app.testutil.errors
import com.kwentako.app.testutil.ok
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StockTest : DbTest() {

    @Test fun purchaseAddsStock_saleSubtractsStock() = test {
        val rice = rice()
        val supplier = supplier()
        buySacks(rice, supplier, sacks = 10.0, costPerSack = 2_500_00)
        assertEquals(500.0, item(rice.itemId).currentStock, 0.0)

        // 2 sacks + 5 kilos, and decimals: 2.5 kilos
        sales.create(
            SaleInput(
                customerId = null, date = today,
                lines = listOf(
                    LineInput(rice.itemId, rice.sackId, 2.0, 2_750_00),
                    LineInput(rice.itemId, rice.kiloId, 5.0, 56_00),
                    LineInput(rice.itemId, rice.kiloId, 2.5, 56_00),
                ),
            ),
            amountPaidNow = 0,
        ).ok()
        assertEquals(500.0 - 100.0 - 5.0 - 2.5, item(rice.itemId).currentStock, 0.0001)
        assertLedgerMatches(rice.itemId)
    }

    @Test fun overSellingWarnsButDoesNotBlock() = test {
        val rice = rice()
        buySacks(rice, supplier(), sacks = 1.0, costPerSack = 2_500_00)
        val result = sales.create(SaleInput(null, today, listOf(LineInput(rice.itemId, rice.sackId, 2.0, 2_750_00))), 0)
        assertTrue(result is SaveResult.Success)
        val warning = result.warnings.single() as SaveWarning.NegativeStock
        assertEquals(-50.0, warning.resultingStock, 0.0)
        assertEquals(-50.0, item(rice.itemId).currentStock, 0.0)
    }

    @Test fun invalidLinesAreRejected() = test {
        val rice = rice()
        val other = items.create(
            com.kwentako.app.domain.usecase.ItemInput("Sugar", "kg", listOf(com.kwentako.app.domain.usecase.UnitInput(unitName = "Kilo", conversionToBaseUnit = 1.0)))
        ).ok()
        val otherUnit = db.itemDao().getUnits(other).single().id
        val errors = sales.create(
            SaleInput(null, today, listOf(LineInput(rice.itemId, rice.sackId, 0.0, -1), LineInput(rice.itemId, otherUnit, 1.0, 100))), 0,
        ).errors()
        assertTrue(errors.contains(ValidationError.MustBePositive(com.kwentako.app.domain.model.Field.QUANTITY)))
        assertTrue(errors.contains(ValidationError.MustNotBeNegative(com.kwentako.app.domain.model.Field.PRICE)))
        assertTrue(errors.contains(ValidationError.UnitDoesNotMatchItem))
        assertEquals(listOf(ValidationError.Required(com.kwentako.app.domain.model.Field.LINES)), sales.create(SaleInput(null, today, emptyList()), 0).errors())
        assertEquals(0.0, item(rice.itemId).currentStock, 0.0)
    }

    @Test fun stockAdjustmentKeepsAverageCost() = test {
        val rice = rice()
        buySacks(rice, supplier(), 2.0, 2_500_00)
        val result = adjustStock(rice.itemId, -3.5, AdjustmentReason.SPILLAGE, today, "Spilled")
        result.ok()
        assertEquals(96.5, item(rice.itemId).currentStock, 0.0)
        assertEquals(5000.0, item(rice.itemId).averageCost, 0.0001)
        assertTrue(adjustStock(rice.itemId, -200.0, AdjustmentReason.DAMAGED, today).warnings.isNotEmpty())
        assertLedgerMatches(rice.itemId)
    }
}

class WeightedAverageCostIntegrationTest : DbTest() {

    @Test fun averageCostAndCostAtSale() = test {
        val rice = rice()
        val supplier = supplier()
        buySacks(rice, supplier, 10.0, 2_500_00) // ₱50/kg
        val second = buySacks(rice, supplier, 10.0, 3_000_00) // ₱60/kg
        assertEquals(5500.0, item(rice.itemId).averageCost, 0.0001)

        val saleId = sellSacks(rice, null, 1.0)
        val line = db.saleDao().getLines(saleId).single()
        assertEquals(50 * 5500L, line.costAtSale)
        assertEquals(2_750_00L, line.lineTotal)
        assertEquals(5500.0, item(rice.itemId).averageCost, 0.0001) // sales never change average

        // Undo the sale, then delete the pricier purchase → back to ₱50/kg
        sales.delete(saleId).ok()
        purchases.delete(second).ok()
        assertEquals(500.0, item(rice.itemId).currentStock, 0.0)
        assertEquals(5000.0, item(rice.itemId).averageCost, 0.0001)
    }
}

class PaymentsTest : DbTest() {

    @Test fun partialAndLaterPaymentsUpdateBalanceAndStatus() = test {
        val rice = rice()
        val customer = customer()
        buySacks(rice, supplier(), 10.0, 2_500_00)
        val saleId = sellSacks(rice, customer, 2.0, paid = 1_000_00) // total ₱5,500
        assertEquals(SaleStatus.PARTIAL, sale(saleId).status)

        payments.receiveForSale(saleId, 2_000_00, today).ok()
        assertEquals(3_000_00L, sale(saleId).amountPaid)
        assertEquals(SaleStatus.PARTIAL, sale(saleId).status)

        assertEquals(listOf(ValidationError.Overpayment(2_500_00)), payments.receiveForSale(saleId, 3_000_00, today).errors())

        payments.receiveForSale(saleId, 2_500_00, today).ok()
        assertEquals(SaleStatus.PAID, sale(saleId).status)
        assertEquals(listOf(ValidationError.NothingToPay), payments.receiveForSale(saleId, 1, today).errors())

        val history = db.paymentDao().getForReference(PaymentType.RECEIVED_FROM_CUSTOMER, saleId)
        assertEquals(listOf(1_000_00L, 2_000_00L, 2_500_00L), history.map { it.amount })
    }

    @Test fun utangAndOverpaymentAtCreation() = test {
        val rice = rice()
        buySacks(rice, supplier(), 10.0, 2_500_00)
        val utang = sellSacks(rice, customer(), 1.0, paid = 0)
        assertEquals(SaleStatus.UTANG, sale(utang).status)
        val tooMuch = sales.create(SaleInput(null, today, listOf(LineInput(rice.itemId, rice.sackId, 1.0, 2_750_00))), 3_000_00)
        assertEquals(listOf(ValidationError.Overpayment(2_750_00)), tooMuch.errors())
    }

    @Test fun receivePaymentAppliesToOldestSaleFirst() = test {
        val rice = rice()
        val customer = customer()
        buySacks(rice, supplier(), 10.0, 2_500_00)
        val older = sellSacks(rice, customer, 1.0, pricePerSack = 1_000_00, date = today.minusDays(5))
        val newer = sellSacks(rice, customer, 1.0, pricePerSack = 2_000_00, date = today.minusDays(1))

        assertEquals(listOf(ValidationError.Overpayment(3_000_00)), payments.receiveFromCustomer(customer, 3_000_01, today).errors())
        val ids = payments.receiveFromCustomer(customer, 1_500_00, today).ok()
        assertEquals(2, ids.size)
        assertEquals(SaleStatus.PAID, sale(older).status)
        assertEquals(SaleStatus.PARTIAL, sale(newer).status)
        assertEquals(500_00L, sale(newer).amountPaid)

        val balance = db.customerDao().observeBalances().first().single { it.customerId == customer }
        assertEquals(3_000_00L, balance.totalBought)
        assertEquals(1_500_00L, balance.totalPaid)
        assertEquals(1_500_00L, balance.outstanding)
    }

    @Test fun supplierPaymentsAndStatus() = test {
        val rice = rice()
        val supplier = supplier()
        val p = buySacks(rice, supplier, 4.0, 2_500_00) // ₱10,000
        assertEquals(PurchaseStatus.UNPAID, purchase(p).status)
        payments.payToSupplier(supplier, 4_000_00, today).ok()
        assertEquals(PurchaseStatus.PARTIAL, purchase(p).status)
        payments.payForPurchase(p, 6_000_00, today).ok()
        assertEquals(PurchaseStatus.PAID, purchase(p).status)
        val balance = db.supplierDao().observeBalances().first().single()
        assertEquals(0L, balance.outstanding)
        assertEquals(10_000_00L, balance.totalPaid)
    }

    @Test fun deleteAndRestorePayment() = test {
        val rice = rice()
        buySacks(rice, supplier(), 10.0, 2_500_00)
        val saleId = sellSacks(rice, customer(), 1.0, paid = 0)
        val paymentId = payments.receiveForSale(saleId, 2_750_00, today).ok()
        assertEquals(SaleStatus.PAID, sale(saleId).status)
        payments.deletePayment(paymentId).ok()
        assertEquals(SaleStatus.UTANG, sale(saleId).status)
        assertEquals(0L, sale(saleId).amountPaid)
        payments.restorePayment(paymentId).ok()
        assertEquals(SaleStatus.PAID, sale(saleId).status)
    }
}

class EditDeleteReversalTest : DbTest() {

    @Test fun editSaleReversesOldLinesAndAppliesNew() = test {
        val rice = rice()
        val customer = customer()
        buySacks(rice, supplier(), 10.0, 2_500_00)
        val saleId = sellSacks(rice, customer, 2.0, paid = 2_000_00)
        assertEquals(400.0, item(rice.itemId).currentStock, 0.0)

        sales.edit(saleId, SaleInput(customer, today, listOf(LineInput(rice.itemId, rice.sackId, 3.0, 2_750_00)))).ok()
        assertEquals(350.0, item(rice.itemId).currentStock, 0.0)
        assertEquals(8_250_00L, sale(saleId).totalAmount)
        assertEquals(2_000_00L, sale(saleId).amountPaid) // payments kept
        assertEquals(SaleStatus.PARTIAL, sale(saleId).status)

        // New total below what was already paid is refused, nothing changes
        val refused = sales.edit(saleId, SaleInput(customer, today, listOf(LineInput(rice.itemId, rice.kiloId, 1.0, 56_00))))
        assertEquals(listOf(ValidationError.PaymentsExceedTotal(2_000_00, 56_00)), refused.errors())
        assertEquals(350.0, item(rice.itemId).currentStock, 0.0)
        assertLedgerMatches(rice.itemId)
    }

    @Test fun deleteAndRestoreSale() = test {
        val rice = rice()
        val customer = customer()
        buySacks(rice, supplier(), 10.0, 2_500_00)
        val saleId = sellSacks(rice, customer, 2.0, paid = 1_000_00)
        val laterPayment = payments.receiveForSale(saleId, 500_00, today).ok()
        payments.deletePayment(laterPayment).ok() // deleted separately before the sale

        sales.delete(saleId).ok()
        assertEquals(500.0, item(rice.itemId).currentStock, 0.0)
        assertNotNull(sale(saleId).deletedAt)
        assertEquals(0L, db.paymentDao().sumForReference(PaymentType.RECEIVED_FROM_CUSTOMER, saleId))
        assertEquals(0L, db.customerDao().observeBalances().first().single().outstanding)

        sales.restore(saleId).ok()
        assertEquals(400.0, item(rice.itemId).currentStock, 0.0)
        // Only the payment deleted together with the sale comes back
        assertEquals(1_000_00L, sale(saleId).amountPaid)
        assertEquals(4_500_00L, db.customerDao().observeBalances().first().single().outstanding)
        assertLedgerMatches(rice.itemId)
    }

    @Test fun editAndDeletePurchaseReverseStockCostAndPayments() = test {
        val rice = rice()
        val supplier = supplier()
        val p = buySacks(rice, supplier, 10.0, 2_500_00, paid = 5_000_00)
        purchases.edit(p, PurchaseInput(supplier, today, listOf(LineInput(rice.itemId, rice.sackId, 8.0, 2_600_00)))).ok()
        assertEquals(400.0, item(rice.itemId).currentStock, 0.0)
        assertEquals(5200.0, item(rice.itemId).averageCost, 0.0001)
        assertEquals(20_800_00L, purchase(p).totalAmount)
        assertEquals(PurchaseStatus.PARTIAL, purchase(p).status)

        purchases.delete(p).ok()
        assertEquals(0.0, item(rice.itemId).currentStock, 0.0)
        assertEquals(0L, db.supplierDao().observeBalances().first().single().outstanding)

        purchases.restore(p).ok()
        assertEquals(400.0, item(rice.itemId).currentStock, 0.0)
        assertEquals(5200.0, item(rice.itemId).averageCost, 0.0001)
        assertEquals(5_000_00L, purchase(p).amountPaid)
        assertLedgerMatches(rice.itemId)
    }

    @Test fun deletingPurchaseAfterSellingWarns() = test {
        val rice = rice()
        val p = buySacks(rice, supplier(), 1.0, 2_500_00)
        sellSacks(rice, null, 1.0)
        val result = purchases.delete(p)
        assertTrue(result.warnings.single() is SaveWarning.NegativeStock)
        assertEquals(-50.0, item(rice.itemId).currentStock, 0.0)
    }
}
