package com.kwentako.app.domain.logic

import com.kwentako.app.data.local.entity.RecurringInterval
import java.time.LocalDate

object RecurrenceCalculator {
    /**
     * The first occurrence strictly after [lastDate].
     * Monthly keeps the day of month where possible (Jan 31 → Feb 28/29 → Mar 31 when anchored, see [nthOccurrence]).
     */
    fun next(lastDate: LocalDate, interval: RecurringInterval): LocalDate = when (interval) {
        RecurringInterval.WEEKLY -> lastDate.plusWeeks(1)
        RecurringInterval.MONTHLY -> lastDate.plusMonths(1)
    }

    /** The n-th occurrence of a series starting at [anchor] (n = 0 is the anchor itself). */
    fun nthOccurrence(anchor: LocalDate, interval: RecurringInterval, n: Long): LocalDate = when (interval) {
        RecurringInterval.WEEKLY -> anchor.plusWeeks(n)
        RecurringInterval.MONTHLY -> anchor.plusMonths(n)
    }

    /**
     * The next due date of a recurring expense last recorded on [lastRecorded]:
     * the first occurrence of the series after [lastRecorded], computed from the anchor so a
     * series that started on the 31st returns to the 31st after a short month.
     */
    fun nextDueAfterLastRecorded(anchor: LocalDate, interval: RecurringInterval, lastRecorded: LocalDate): LocalDate {
        var n = 1L
        while (true) {
            val d = nthOccurrence(anchor, interval, n)
            if (d.isAfter(lastRecorded)) return d
            n++
        }
    }

    /** Due-date reminders for a sale/purchase: one day before and on the due date. */
    fun dueReminderDates(dueDate: LocalDate): List<LocalDate> = listOf(dueDate.minusDays(1), dueDate)
}
