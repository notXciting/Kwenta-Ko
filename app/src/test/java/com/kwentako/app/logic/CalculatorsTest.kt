package com.kwentako.app.logic

import com.kwentako.app.data.local.entity.PurchaseStatus
import com.kwentako.app.data.local.entity.RecurringInterval
import com.kwentako.app.data.local.entity.SaleStatus
import com.kwentako.app.data.local.entity.TransportAllocationMethod
import com.kwentako.app.domain.logic.AllocationLine
import com.kwentako.app.domain.logic.DeliveryCostCalculator
import com.kwentako.app.domain.logic.PaymentStatusCalculator
import com.kwentako.app.domain.logic.RecurrenceCalculator
import com.kwentako.app.domain.logic.StockValue
import com.kwentako.app.domain.logic.TransportCostAllocator
import com.kwentako.app.domain.logic.WeightedAverageCost
import com.kwentako.app.util.Money
import com.kwentako.app.util.Quantity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PaymentStatusCalculatorTest {
    @Test fun saleStatus() {
        assertEquals(SaleStatus.UTANG, PaymentStatusCalculator.forSale(5_000_00, 0))
        assertEquals(SaleStatus.PARTIAL, PaymentStatusCalculator.forSale(5_000_00, 1_000_00))
        assertEquals(SaleStatus.PAID, PaymentStatusCalculator.forSale(5_000_00, 5_000_00))
        assertEquals(SaleStatus.PAID, PaymentStatusCalculator.forSale(0, 0))
    }

    @Test fun purchaseStatusAndBalance() {
        assertEquals(PurchaseStatus.UNPAID, PaymentStatusCalculator.forPurchase(100, 0))
        assertEquals(PurchaseStatus.PARTIAL, PaymentStatusCalculator.forPurchase(100, 40))
        assertEquals(PurchaseStatus.PAID, PaymentStatusCalculator.forPurchase(100, 100))
        assertEquals(60, PaymentStatusCalculator.balance(100, 40))
        assertEquals(0, PaymentStatusCalculator.balance(100, 150))
    }
}

class WeightedAverageCostTest {
    @Test fun receiveBlendsCosts() {
        // 500 kg at ₱50/kg, then 500 kg at ₱60/kg → ₱55/kg
        val first = WeightedAverageCost.receive(StockValue(0.0, 0.0), 500.0, 25_000_00)
        assertEquals(5000.0, first.averageCost, 0.0001)
        val second = WeightedAverageCost.receive(first, 500.0, 30_000_00)
        assertEquals(1000.0, second.stock, 0.0)
        assertEquals(5500.0, second.averageCost, 0.0001)
    }

    @Test fun reverseReceiveRestoresPreviousAverage() {
        val a = WeightedAverageCost.receive(StockValue(0.0, 0.0), 500.0, 25_000_00)
        val b = WeightedAverageCost.receive(a, 500.0, 30_000_00)
        val back = WeightedAverageCost.reverseReceive(b, 500.0, 30_000_00)
        assertEquals(500.0, back.stock, 0.0)
        assertEquals(5000.0, back.averageCost, 0.0001)
    }

    @Test fun receiveIntoNegativeStockUsesIncomingCost() {
        val r = WeightedAverageCost.receive(StockValue(-20.0, 4000.0), 50.0, 2_500_00)
        assertEquals(30.0, r.stock, 0.0)
        assertEquals(5000.0, r.averageCost, 0.0001)
    }

    @Test fun addValueSpreadsOverStock() {
        val r = WeightedAverageCost.addValue(StockValue(500.0, 5000.0), 500_00)
        assertEquals(5100.0, r.averageCost, 0.0001)
        assertEquals(StockValue(0.0, 10.0), WeightedAverageCost.addValue(StockValue(0.0, 10.0), 500))
    }

    @Test fun costOfRounds() = assertEquals(275_000L, WeightedAverageCost.costOf(50.0, 5500.0))
}

class TransportCostAllocatorTest {
    @Test fun byValueSumsExactly() {
        val parts = TransportCostAllocator.allocate(
            listOf(AllocationLine(1_000, 10.0), AllocationLine(2_000, 10.0), AllocationLine(0, 5.0)), 1_000, TransportAllocationMethod.BY_VALUE,
        )
        assertEquals(listOf(333L, 667L, 0L), parts)
        assertEquals(1_000L, parts.sum())
    }

    @Test fun byQuantity() {
        val parts = TransportCostAllocator.allocate(
            listOf(AllocationLine(1_000, 100.0), AllocationLine(9_000, 300.0)), 400_00, TransportAllocationMethod.BY_QUANTITY,
        )
        assertEquals(listOf(100_00L, 300_00L), parts)
    }

    @Test fun zeroWeightsSplitEvenly() {
        assertEquals(listOf(50L, 50L), TransportCostAllocator.allocate(listOf(AllocationLine(0, 0.0), AllocationLine(0, 0.0)), 100, TransportAllocationMethod.BY_VALUE))
    }
}



class RecurrenceCalculatorTest {
    @Test fun weeklyAndMonthly() {
        assertEquals(LocalDate.of(2026, 12, 8), RecurrenceCalculator.next(LocalDate.of(2026, 12, 1), RecurringInterval.WEEKLY))
        assertEquals(LocalDate.of(2027, 1, 5), RecurrenceCalculator.next(LocalDate.of(2026, 12, 5), RecurringInterval.MONTHLY))
    }

    @Test fun monthlyAnchoredOn31stReturnsTo31st() {
        val anchor = LocalDate.of(2027, 1, 31)
        val feb = RecurrenceCalculator.nextDueAfterLastRecorded(anchor, RecurringInterval.MONTHLY, anchor)
        assertEquals(LocalDate.of(2027, 2, 28), feb)
        assertEquals(LocalDate.of(2027, 3, 31), RecurrenceCalculator.nextDueAfterLastRecorded(anchor, RecurringInterval.MONTHLY, feb))
    }

    @Test fun skipsMissedPeriods() {
        val anchor = LocalDate.of(2026, 1, 10)
        assertEquals(LocalDate.of(2026, 12, 10), RecurrenceCalculator.nextDueAfterLastRecorded(anchor, RecurringInterval.MONTHLY, LocalDate.of(2026, 11, 20)))
    }

    @Test fun dueReminderDates() {
        assertEquals(
            listOf(LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 15)),
            RecurrenceCalculator.dueReminderDates(LocalDate.of(2026, 12, 15)),
        )
    }
}


class DeliveryCostCalculatorTest {
    @Test fun netDeliveryCost() {
        assertEquals(250_00L, DeliveryCostCalculator.netDeliveryCost(250_00, 0))
        assertEquals(150_00L, DeliveryCostCalculator.netDeliveryCost(250_00, 100_00))
        assertEquals(-50_00L, DeliveryCostCalculator.netDeliveryCost(250_00, 300_00))
    }

}


class MoneyAndQuantityTest {
    @Test fun formatAndParse() {
        assertEquals("₱12,345.50", Money.format(1_234_550))
        assertEquals("-₱3.05", Money.format(-305))
        assertEquals(125_050L, Money.parse("1,250.5"))
        assertEquals(30_000L, Money.parse("₱ 300"))
        assertNull(Money.parse("abc"))
    }

    @Test fun splitStock() {
        assertEquals(Pair(2L, 25.0), Quantity.split(125.0, 50.0))
        assertEquals(Pair(-1L, -5.0), Quantity.split(-55.0, 50.0))
        assertEquals(0.3, Quantity.round(0.1 + 0.2), 0.0)
    }
}
