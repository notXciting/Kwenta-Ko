package com.kwentako.app.logic

import com.kwentako.app.domain.logic.AppLockPolicy
import com.kwentako.app.domain.logic.ChartBuckets
import com.kwentako.app.domain.logic.Granularity
import com.kwentako.app.domain.logic.Notice
import com.kwentako.app.domain.logic.PinHasher
import com.kwentako.app.domain.logic.ProfitStatement
import com.kwentako.app.domain.logic.ReminderInput
import com.kwentako.app.domain.logic.ReminderPlanner
import com.kwentako.app.ui.screens.reports.compactPeso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ProfitStatementTest {
    @Test fun linesAddUp() {
        val p = ProfitStatement(itemRevenue = 55_000_00, costOfGoods = 50_000_00, deliveryFees = 300_00,
            businessExpenses = 2_000_00, transportCostsRecorded = 1_200_00)
        assertEquals(5_000_00L, p.grossProfit)
        assertEquals(1_200_00L, p.transportCosts)
        assertEquals(5_000_00L + 300_00 - 2_000_00 - 1_200_00, p.netProfit)
        assertEquals(9.0909, p.grossMarginPercent!!, 0.001)
    }

    @Test fun transportInItemCostIsNotCountedTwice() {
        val off = ProfitStatement(55_000_00, 50_000_00, 0, 0, transportCostsRecorded = 500_00)
        val on = ProfitStatement(55_000_00, 50_500_00, 0, 0, transportCostsRecorded = 500_00, transportInItemCost = 500_00)
        assertEquals(0L, on.transportCosts)
        assertEquals(off.netProfit, on.netProfit) // same money, shown in a different line
        assertNull(ProfitStatement(0, 0, 0, 0, 0).grossMarginPercent)
    }
}

class ChartBucketsTest {
    private val dec = LocalDate.of(2026, 12, 1)

    @Test fun granularityByLength() {
        assertEquals(Granularity.DAY, ChartBuckets.granularityFor(dec, dec.plusDays(13)))
        assertEquals(Granularity.WEEK, ChartBuckets.granularityFor(dec, dec.plusDays(30)))
        assertEquals(Granularity.MONTH, ChartBuckets.granularityFor(dec, dec.plusMonths(11)))
    }

    @Test fun daysWithoutGapsAndSums() {
        val b = ChartBuckets.build(dec, dec.plusDays(6), mapOf(dec to 100L, dec.plusDays(3) to 50L), mapOf(dec.plusDays(3) to 20L))
        assertEquals(7, b.size)
        assertEquals(listOf(100L, 0, 0, 50, 0, 0, 0), b.map { it.sales })
        assertEquals(20L, b[3].expenses)
    }

    @Test fun weeksAreClippedToTheRange() {
        // 1–31 Dec 2026: Dec 1 is a Tuesday, so the first week starts there, not on Monday Nov 30.
        val b = ChartBuckets.build(dec, dec.plusDays(30), mapOf(dec.plusDays(30) to 7L), emptyMap())
        assertEquals(dec, b.first().start)
        assertEquals(LocalDate.of(2026, 12, 6), b.first().end)
        assertEquals(LocalDate.of(2026, 12, 31), b.last().end)
        assertEquals(7L, b.last().sales)
        assertEquals(b.sumOf { it.sales }, 7L)
    }

    @Test fun monthsForAYear() {
        val b = ChartBuckets.build(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), mapOf(LocalDate.of(2026, 3, 15) to 9L), emptyMap())
        assertEquals(12, b.size)
        assertEquals(9L, b[2].sales)
    }

    @Test fun niceAxisAndCompactLabels() {
        assertEquals(listOf(0L, 2_500_00, 5_000_00, 7_500_00, 10_000_00), ChartBuckets.niceAxis(8_200_00))
        assertEquals(listOf(0L, 5_00, 10_00, 15_00, 20_00), ChartBuckets.niceAxis(17_00))
        assertTrue(ChartBuckets.niceAxis(0).last() > 0)
        assertEquals("₱0", compactPeso(0))
        assertEquals("₱750", compactPeso(750_00))
        assertEquals("₱2.5K", compactPeso(2_500_00))
        assertEquals("₱1.2M", compactPeso(120_000_000))
    }
}

class PinAndLockTest {
    @Test fun hashIsSaltedAndVerifies() {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash("1234", salt)
        assertTrue(PinHasher.verify("1234", salt, hash))
        assertFalse(PinHasher.verify("1235", salt, hash))
        assertNotEquals(hash, PinHasher.hash("1234", PinHasher.newSalt())) // same PIN, different salt
        assertFalse(hash.contains("1234"))
    }

    @Test fun pinFormat() {
        assertTrue(PinHasher.isValidPin("0007"))
        assertFalse(PinHasher.isValidPin("123"))
        assertFalse(PinHasher.isValidPin("12a4"))
    }

    @Test fun relockAndLockout() {
        assertFalse(AppLockPolicy.shouldRelock(null, 100_000))
        assertFalse(AppLockPolicy.shouldRelock(100_000, 120_000))
        assertTrue(AppLockPolicy.shouldRelock(100_000, 130_000))
        assertEquals(0L, AppLockPolicy.waitMs(4, 1_000, 1_000))
        assertEquals(30_000L, AppLockPolicy.waitMs(5, 1_000, 1_000))
        assertEquals(0L, AppLockPolicy.waitMs(5, 1_000, 31_000))
    }
}

class BackupReminderTest {
    private val today = LocalDate.of(2026, 12, 10)

    @Test fun weeklyAfterLastBackupOrSetup() {
        val never = ReminderInput(backupReminder = true, setupDay = today.minusDays(7))
        assertEquals(Notice.BackupDue(7, null), ReminderPlanner.backupDue(never, today))
        assertNull(ReminderPlanner.backupDue(never.copy(setupDay = today.minusDays(6)), today))
        val recent = ReminderInput(backupReminder = true, lastBackup = today.minusDays(3), setupDay = today.minusDays(100))
        assertNull(ReminderPlanner.backupDue(recent, today))
        assertEquals(10L, ReminderPlanner.backupDue(recent.copy(lastBackup = today.minusDays(10)), today)!!.daysSince)
        assertNull(ReminderPlanner.backupDue(recent.copy(backupReminder = false, lastBackup = today.minusDays(30)), today))
    }
}
