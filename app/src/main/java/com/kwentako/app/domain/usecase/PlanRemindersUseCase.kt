package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.dao.ExpenseDao
import com.kwentako.app.data.local.dao.ItemDao
import com.kwentako.app.data.local.dao.ListingDao
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.domain.logic.DueBalance
import com.kwentako.app.domain.logic.LowStockItem
import com.kwentako.app.domain.logic.Notice
import com.kwentako.app.domain.logic.RecurringSeries
import com.kwentako.app.domain.logic.ReminderInput
import com.kwentako.app.domain.logic.ReminderPlanner
import java.time.LocalDate
import javax.inject.Inject

/** Loads everything the daily check needs from the database and asks [ReminderPlanner] what to show. */
class PlanRemindersUseCase @Inject constructor(
    private val listing: ListingDao,
    private val itemDao: ItemDao,
    private val expenseDao: ExpenseDao,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(today: LocalDate): List<Notice> {
        val s = settings.current()
        val input = ReminderInput(
            customerDues = listing.openSalesWithDueDate().map { DueBalance(it.customerId!!, it.customerName.orEmpty(), it.balance, it.dueDate!!) },
            supplierDues = listing.openPurchasesWithDueDate().map { DueBalance(it.supplierId, it.supplierName, it.balance, it.dueDate!!) },
            lowStock = itemDao.getLowStock().map { LowStockItem(it.id, it.name, it.currentStock, it.baseUnit) },
            recurring = expenseDao.getRecurring()
                .distinctBy { it.name.trim().lowercase() }
                .map { RecurringSeries(expenseDao.getByName(it.name)) },
            backupReminder = s.weeklyBackupReminder,
            lastBackup = s.lastBackupEpochDay?.let(LocalDate::ofEpochDay),
            setupDay = s.setupEpochDay?.let(LocalDate::ofEpochDay),
        )
        return ReminderPlanner.plan(input, today)
    }
}
