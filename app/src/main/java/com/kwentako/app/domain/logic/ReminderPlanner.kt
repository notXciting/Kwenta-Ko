package com.kwentako.app.domain.logic

import com.kwentako.app.data.local.entity.Expense
import com.kwentako.app.data.local.entity.RecurringInterval
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** Which notification channel a notice belongs to. */
enum class NoticeChannel { PAYMENTS, STOCK, EXPENSES, BACKUP }

/** When a balance is due relative to today. Reminders go out 1 day before, on the day, and while overdue. */
enum class DueWhen { TOMORROW, TODAY, OVERDUE }

/** Something the owner should be reminded about. [key] is stable so a repeat replaces, not duplicates. */
sealed interface Notice {
    val key: String
    val channel: NoticeChannel

    data class CustomerDue(val customerId: Long, val name: String, val amount: Long, val dueDate: LocalDate, val due: DueWhen) : Notice {
        override val key get() = "customer-$customerId"
        override val channel get() = NoticeChannel.PAYMENTS
    }

    data class SupplierDue(val supplierId: Long, val name: String, val amount: Long, val dueDate: LocalDate, val due: DueWhen) : Notice {
        override val key get() = "supplier-$supplierId"
        override val channel get() = NoticeChannel.PAYMENTS
    }

    data class LowStock(val items: List<LowStockItem>) : Notice {
        override val key get() = "low-stock"
        override val channel get() = NoticeChannel.STOCK
    }


    /** A recurring expense whose next entry is due. [templateId] is the latest entry, used to pre-fill a copy. */
    data class RecurringExpenseDue(val templateId: Long, val name: String, val amount: Long, val dueDate: LocalDate, val due: DueWhen) : Notice {
        override val key get() = "recurring-${name.lowercase()}"
        override val channel get() = NoticeChannel.EXPENSES
    }

    /** No backup for a week or more ([lastBackup] null = never backed up). */
    data class BackupDue(val daysSince: Long, val lastBackup: LocalDate?) : Notice {
        override val key get() = "backup"
        override val channel get() = NoticeChannel.BACKUP
    }

    /** The automatic backup could not be saved into its folder. */
    data object AutoBackupFailed : Notice {
        override val key get() = "auto-backup-failed"
        override val channel get() = NoticeChannel.BACKUP
    }

    data object EndOfDay : Notice {
        override val key get() = "end-of-day"
        override val channel get() = NoticeChannel.EXPENSES
    }
}

data class LowStockItem(val itemId: Long, val name: String, val stock: Double, val unit: String)

/** An unpaid sale or purchase with a due date. */
data class DueBalance(val partyId: Long, val partyName: String, val balance: Long, val dueDate: LocalDate)


/** A recurring expense series: all live entries with the same name, newest first. */
data class RecurringSeries(val entries: List<Expense>)

/** Everything the daily check looks at. */
data class ReminderInput(
    val customerDues: List<DueBalance> = emptyList(),
    val supplierDues: List<DueBalance> = emptyList(),
    val lowStock: List<LowStockItem> = emptyList(),
    val recurring: List<RecurringSeries> = emptyList(),
    val backupReminder: Boolean = false,
    val lastBackup: LocalDate? = null,
    val setupDay: LocalDate? = null,
)

/** Decides which reminders to show. Pure: no Android, no database. */
object ReminderPlanner {

    /** TOMORROW / TODAY / OVERDUE, or null when the due date is further away. */
    fun dueWhen(dueDate: LocalDate, today: LocalDate): DueWhen? = when {
        dueDate.isBefore(today) -> DueWhen.OVERDUE
        dueDate == today -> DueWhen.TODAY
        dueDate == today.plusDays(1) -> DueWhen.TOMORROW
        else -> null
    }

    /**
     * One reminder per person: the total of their balances that are due by tomorrow, labelled by the
     * earliest of those due dates ("Aling Maria owes ₱2,500 – due today").
     */
    fun groupDues(dues: List<DueBalance>, today: LocalDate): List<Triple<DueBalance, Long, DueWhen>> =
        dues.filter { dueWhen(it.dueDate, today) != null && it.balance > 0 }
            .groupBy { it.partyId }
            .map { (_, list) ->
                val earliest = list.minBy { it.dueDate }
                Triple(earliest, list.sumOf { it.balance }, dueWhen(earliest.dueDate, today)!!)
            }
            .sortedBy { it.first.dueDate }

    /**
     * Next due date of a recurring series: anchored on its first entry, the first occurrence after the
     * latest entry. Returns null when nothing is due yet (more than a day away) or the series is not
     * recurring anymore. Nothing is ever created automatically; the owner confirms by saving.
     */
    fun recurringDue(series: RecurringSeries, today: LocalDate): Notice.RecurringExpenseDue? {
        val latest = series.entries.maxWithOrNull(compareBy<Expense> { it.date }.thenBy { it.id }) ?: return null
        val interval: RecurringInterval = latest.recurringInterval?.takeIf { latest.isRecurring } ?: return null
        val anchor = series.entries.filter { it.isRecurring }.minOf { it.date }
        val next = RecurrenceCalculator.nextDueAfterLastRecorded(anchor, interval, latest.date)
        val due = dueWhen(next, today) ?: return null
        return Notice.RecurringExpenseDue(latest.id, latest.name, latest.amount, next, due)
    }

    /** All reminders for the daily check, most urgent kinds first. */
    fun plan(input: ReminderInput, today: LocalDate): List<Notice> = buildList {
        groupDues(input.customerDues, today).forEach { (d, amount, due) -> add(Notice.CustomerDue(d.partyId, d.partyName, amount, d.dueDate, due)) }
        groupDues(input.supplierDues, today).forEach { (d, amount, due) -> add(Notice.SupplierDue(d.partyId, d.partyName, amount, d.dueDate, due)) }
        input.recurring.mapNotNull { recurringDue(it, today) }.sortedBy { it.dueDate }.forEach(::add)
        if (input.lowStock.isNotEmpty()) add(Notice.LowStock(input.lowStock))
        backupDue(input, today)?.let(::add)
    }

    /** Weekly backup reminder: 7+ days since the last backup (or since setup, if never backed up). */
    fun backupDue(input: ReminderInput, today: LocalDate): Notice.BackupDue? {
        if (!input.backupReminder) return null
        val anchor = input.lastBackup ?: input.setupDay ?: return null
        val days = java.time.temporal.ChronoUnit.DAYS.between(anchor, today)
        return if (days >= BACKUP_EVERY_DAYS) Notice.BackupDue(days, input.lastBackup) else null
    }

    const val BACKUP_EVERY_DAYS = 7L
}

/** When the daily reminder runs. */
object ReminderTime {
    /**
     * Time from [now] until the next [hour]:[minute] in [now]'s zone (today if still ahead, else
     * tomorrow). Uses the zone's rules, so a DST change in between is handled.
     */
    fun delayUntilNext(now: ZonedDateTime, hour: Int, minute: Int): Duration {
        var next = now.with(LocalTime.of(hour, minute)).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }
}
