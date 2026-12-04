package com.kwentako.app.worker

import android.content.Context
import com.kwentako.app.R
import com.kwentako.app.domain.logic.DueWhen
import com.kwentako.app.domain.logic.Notice
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.formatQty
import com.kwentako.app.ui.navigation.PartyKind
import com.kwentako.app.ui.navigation.Routes
import com.kwentako.app.util.Money
import java.time.LocalDate

/** What a notification says and which screen it opens. */
data class NoticeContent(val title: String, val body: String, val route: String, val actionLabel: String? = null)

/** Turns a [Notice] into translatable text. */
object NoticeText {
    fun of(context: Context, notice: Notice): NoticeContent = with(context) {
        when (notice) {
            is Notice.CustomerDue -> NoticeContent(
                getString(R.string.notice_customer_title, notice.name, Money.format(notice.amount)),
                dueBody(notice.due, notice.dueDate),
                Routes.party(PartyKind.CUSTOMER, notice.customerId),
            )
            is Notice.SupplierDue -> NoticeContent(
                getString(R.string.notice_supplier_title, notice.name, Money.format(notice.amount)),
                dueBody(notice.due, notice.dueDate),
                Routes.party(PartyKind.SUPPLIER, notice.supplierId),
            )
            is Notice.LowStock -> NoticeContent(
                resources.getQuantityString(R.plurals.notice_low_stock_title, notice.items.size, notice.items.size),
                notice.items.joinToString(", ") { getString(R.string.notice_low_stock_item, it.name, formatQty(it.stock), it.unit) },
                if (notice.items.size == 1) Routes.item(notice.items.single().itemId) else Routes.ITEMS,
            )
            is Notice.RecurringExpenseDue -> NoticeContent(
                when (notice.due) {
                    DueWhen.TOMORROW -> getString(R.string.notice_recurring_tomorrow, notice.name)
                    DueWhen.TODAY -> getString(R.string.notice_recurring_today, notice.name)
                    DueWhen.OVERDUE -> getString(R.string.notice_recurring_overdue, notice.name, notice.dueDate.display())
                },
                getString(R.string.notice_recurring_body, Money.format(notice.amount)),
                Routes.expenseEditor(copyFrom = notice.templateId),
                actionLabel = getString(R.string.notice_add_it),
            )
            is Notice.BackupDue -> NoticeContent(
                getString(R.string.notice_backup_title),
                if (notice.lastBackup == null) getString(R.string.notice_backup_never)
                else resources.getQuantityString(R.plurals.notice_backup_days, notice.daysSince.toInt(), notice.daysSince),
                Routes.BACKUP,
            )
            Notice.AutoBackupFailed -> NoticeContent(getString(R.string.notice_auto_backup_failed_title), getString(R.string.notice_auto_backup_failed_body), Routes.BACKUP)
            Notice.EndOfDay -> NoticeContent(getString(R.string.notice_end_of_day_title), getString(R.string.notice_end_of_day_body), Routes.HOME)
        }
    }

    private fun Context.dueBody(due: DueWhen, date: LocalDate) = when (due) {
        DueWhen.TOMORROW -> getString(R.string.notice_due_tomorrow)
        DueWhen.TODAY -> getString(R.string.notice_due_today)
        DueWhen.OVERDUE -> getString(R.string.notice_overdue_since, date.display())
    }

}
