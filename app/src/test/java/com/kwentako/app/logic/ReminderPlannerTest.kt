package com.kwentako.app.logic

import com.kwentako.app.data.local.entity.Expense
import com.kwentako.app.data.local.entity.RecurringInterval
import com.kwentako.app.domain.logic.DueBalance
import com.kwentako.app.domain.logic.DueWhen
import com.kwentako.app.domain.logic.LowStockItem
import com.kwentako.app.domain.logic.Notice
import com.kwentako.app.domain.logic.RecurringSeries
import com.kwentako.app.domain.logic.ReminderInput
import com.kwentako.app.domain.logic.ReminderPlanner
import com.kwentako.app.domain.logic.ReminderTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderPlannerTest {
    private val today = LocalDate.of(2026, 12, 10)

    @Test fun dueWhen() {
        assertEquals(DueWhen.TOMORROW, ReminderPlanner.dueWhen(today.plusDays(1), today))
        assertEquals(DueWhen.TODAY, ReminderPlanner.dueWhen(today, today))
        assertEquals(DueWhen.OVERDUE, ReminderPlanner.dueWhen(today.minusDays(3), today))
        assertNull(ReminderPlanner.dueWhen(today.plusDays(2), today))
    }

    @Test fun oneReminderPerCustomerWithTheirDueTotal() {
        val dues = listOf(
            DueBalance(1, "Aling Maria", 1_000_00, today), // due today
            DueBalance(1, "Aling Maria", 1_500_00, today.minusDays(2)), // overdue
            DueBalance(1, "Aling Maria", 9_000_00, today.plusDays(5)), // not yet: excluded
            DueBalance(2, "Mang Ben", 500_00, today.plusDays(1)), // tomorrow
            DueBalance(3, "Ka Lito", 700_00, today.plusDays(2)), // not yet
        )
        val notices = ReminderPlanner.plan(ReminderInput(customerDues = dues), today).filterIsInstance<Notice.CustomerDue>()
        assertEquals(2, notices.size)
        val maria = notices.first()
        assertEquals("Aling Maria", maria.name)
        assertEquals(2_500_00L, maria.amount)
        assertEquals(DueWhen.OVERDUE, maria.due) // earliest due date wins
        assertEquals(today.minusDays(2), maria.dueDate)
        assertEquals(DueWhen.TOMORROW, notices[1].due)
    }

    private fun rent(id: Long, date: LocalDate, recurring: Boolean = true, interval: RecurringInterval = RecurringInterval.MONTHLY) =
        Expense(id = id, categoryId = 1, name = "Rent", amount = 5_000_00, date = date, isRecurring = recurring,
            recurringInterval = if (recurring) interval else null, createdAt = 0)

    @Test fun recurringRentDueOnItsDayAfterTheLastEntry() {
        val series = RecurringSeries(listOf(rent(2, LocalDate.of(2026, 11, 10)), rent(1, LocalDate.of(2026, 10, 10))))
        assertNull(ReminderPlanner.recurringDue(series, LocalDate.of(2026, 12, 8))) // too early
        assertEquals(DueWhen.TOMORROW, ReminderPlanner.recurringDue(series, LocalDate.of(2026, 12, 9))!!.due)
        val due = ReminderPlanner.recurringDue(series, today)!!
        assertEquals(DueWhen.TODAY, due.due)
        assertEquals(2L, due.templateId) // pre-fill from the latest entry
        assertEquals(DueWhen.OVERDUE, ReminderPlanner.recurringDue(series, LocalDate.of(2026, 12, 20))!!.due)
    }

    @Test fun recordingTheEntryStopsTheReminderAndTurningRepeatOffEndsTheSeries() {
        val recorded = RecurringSeries(listOf(rent(3, today), rent(2, LocalDate.of(2026, 11, 10))))
        assertNull(ReminderPlanner.recurringDue(recorded, today))
        val stopped = RecurringSeries(listOf(rent(3, LocalDate.of(2026, 11, 10), recurring = false), rent(2, LocalDate.of(2026, 10, 10))))
        assertNull(ReminderPlanner.recurringDue(stopped, today))
    }

    @Test fun weeklySeries() {
        val series = RecurringSeries(listOf(rent(1, today.minusWeeks(1), interval = RecurringInterval.WEEKLY)))
        assertEquals(DueWhen.TODAY, ReminderPlanner.recurringDue(series, today)!!.due)
    }

    @Test fun lowStockSummary() {
        val input = ReminderInput(lowStock = listOf(LowStockItem(1, "Dinorado", 45.0, "kg"), LowStockItem(2, "Sugar", 3.0, "kg")))
        val notices = ReminderPlanner.plan(input, today)
        assertEquals(2, (notices.single() as Notice.LowStock).items.size)
    }

    @Test fun nothingToSay() = assertTrue(ReminderPlanner.plan(ReminderInput(), today).isEmpty())
}

class ReminderTimeTest {
    private val manila = ZoneId.of("Asia/Manila")

    @Test fun laterTodayOrTomorrow() {
        val morning = ZonedDateTime.of(2026, 12, 10, 6, 30, 0, 0, manila)
        assertEquals(Duration.ofMinutes(90), ReminderTime.delayUntilNext(morning, 8, 0))
        val evening = ZonedDateTime.of(2026, 12, 10, 20, 0, 0, 0, manila)
        assertEquals(Duration.ofHours(12), ReminderTime.delayUntilNext(evening, 8, 0))
        val exactly = ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, manila)
        assertEquals(Duration.ofDays(1), ReminderTime.delayUntilNext(exactly, 8, 0))
    }

    @Test fun daylightSavingChangeIsRespected() {
        // New York springs forward on 8 March 2026: 20:00 → next 08:00 is only 11 real hours away.
        val ny = ZonedDateTime.of(2026, 3, 7, 20, 0, 0, 0, ZoneId.of("America/New_York"))
        assertEquals(Duration.ofHours(11), ReminderTime.delayUntilNext(ny, 8, 0))
    }
}
