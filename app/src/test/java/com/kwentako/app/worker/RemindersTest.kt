package com.kwentako.app.worker

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.kwentako.app.MainActivity
import com.kwentako.app.data.local.entity.RecurringInterval
import com.kwentako.app.domain.logic.DueWhen
import com.kwentako.app.domain.logic.Notice
import com.kwentako.app.domain.logic.ReminderTime
import com.kwentako.app.domain.usecase.ExpenseInput
import com.kwentako.app.domain.usecase.PlanRemindersUseCase
import com.kwentako.app.domain.usecase.SaleInput
import com.kwentako.app.domain.usecase.LineInput
import com.kwentako.app.testutil.DbTest
import com.kwentako.app.testutil.ok
import com.kwentako.app.ui.components.PaymentReminderMessage
import com.kwentako.app.ui.navigation.PartyKind
import com.kwentako.app.ui.navigation.Routes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class RemindersTest : DbTest() {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val plan get() = PlanRemindersUseCase(db.listingDao(), db.itemDao(), db.expenseDao(), env.settings)
    private lateinit var notifier: Notifier

    @Before fun setUpNotifications() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier = Notifier(context).also { it.createChannels() }
    }

    /** A sale to Aling Maria of 2 sacks (₱5,500) with nothing paid, due on [due]. */
    private suspend fun utang(due: LocalDate): Long {
        val rice = env.rice()
        env.buySacks(rice, env.supplier(), 10.0, 2_500_00)
        return env.sales.create(SaleInput(env.customer(), env.today, listOf(LineInput(rice.itemId, rice.sackId, 2.0, 2_750_00)), dueDate = due), 0).ok()
    }

    @Test fun planFromDatabase() = test {
        seedDefaults()
        val sale = utang(due = today.plusDays(1))
        val rent = db.expenseCategoryDao().findByName("Rent")!!.id
        expenses.create(ExpenseInput("Rent", 5_000_00, today.minusMonths(1), categoryId = rent, isRecurring = true, recurringInterval = RecurringInterval.MONTHLY)).ok()

        val notices = plan(today)
        val due = notices.filterIsInstance<Notice.CustomerDue>().single()
        assertEquals(5_500_00L, due.amount)
        assertEquals(DueWhen.TOMORROW, due.due)
        assertEquals(DueWhen.TODAY, notices.filterIsInstance<Notice.RecurringExpenseDue>().single().due)
        assertTrue(notices.none { it is Notice.LowStock }) // 400 kg left, warning level is 100 kg

        // Paying it off removes the customer reminder.
        payments.receiveForSale(sale, 5_500_00, today).ok()
        val after = plan(today)
        assertTrue(after.none { it is Notice.CustomerDue })
    }

    @Test fun notificationTextChannelAndTapTarget() = test {
        val sale = utang(due = today)
        val customerId = sale(sale).customerId!!
        notifier.showDailyCheck(plan(today))

        val posted = shadowOf(manager).allNotifications
        val n = posted.single { it.channelId == "kwentako_payments" }
        assertEquals("Aling Maria owes ₱5,500.00", n.extras.getString("android.title"))
        assertEquals("Due today", n.extras.getCharSequence("android.text").toString())
        val tap = shadowOf(n.contentIntent).savedIntent
        assertEquals(Routes.party(PartyKind.CUSTOMER, customerId), tap.getStringExtra(MainActivity.EXTRA_ROUTE))
    }

    @Test fun staleRemindersAreRemovedAndRepeatsDoNotDuplicate() = test {
        val sale = utang(due = today)
        notifier.showDailyCheck(plan(today))
        notifier.showDailyCheck(plan(today))
        assertEquals(1, manager.activeNotifications.count { it.tag?.startsWith("customer-") == true })
        payments.receiveForSale(sale, 5_500_00, today).ok()
        notifier.showDailyCheck(plan(today))
        assertEquals(0, manager.activeNotifications.count { it.tag?.startsWith("customer-") == true })
    }

    @Test fun nothingIsShownWithoutPermission() = test {
        shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        utang(due = today)
        notifier.showDailyCheck(plan(today))
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun recurringNoticeOffersToAddACopy() = test {
        seedDefaults()
        val rent = db.expenseCategoryDao().findByName("Rent")!!.id
        val id = expenses.create(ExpenseInput("Rent", 5_000_00, today.minusMonths(1), categoryId = rent, isRecurring = true, recurringInterval = RecurringInterval.MONTHLY)).ok()
        val notice = plan(today).filterIsInstance<Notice.RecurringExpenseDue>().single()
        val text = NoticeText.of(context, notice)
        assertEquals("Rent is due today. Add it?", text.title)
        assertEquals(Routes.expenseEditor(copyFrom = id), text.route)
        assertEquals("Add it", text.actionLabel)
    }

    @Test fun dailyWorkerPostsAndRespectsTheSwitch() = test {
        utang(due = today)
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                DailyCheckWorker(appContext, workerParameters, plan, notifier, settings, clock)
        }
        settings.update { it.copy(remindersEnabled = false) }
        val off = TestListenableWorkerBuilder<DailyCheckWorker>(context).setWorkerFactory(factory).build()
        assertEquals(ListenableWorker.Result.success(), off.doWork())
        assertEquals(0, shadowOf(manager).allNotifications.size)

        settings.update { it.copy(remindersEnabled = true) }
        val on = TestListenableWorkerBuilder<DailyCheckWorker>(context).setWorkerFactory(factory).build()
        assertEquals(ListenableWorker.Result.success(), on.doWork())
        assertEquals(1, shadowOf(manager).allNotifications.size)
    }

    @Test fun schedulerFollowsSettings() = test {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val wm = WorkManager.getInstance(context)
        val scheduler = ReminderScheduler(context, settings)
        val now = ZonedDateTime.of(2026, 12, 10, 6, 0, 0, 0, ZoneId.of("Asia/Manila"))

        scheduler.schedule(settings.current().copy(reminderHour = 8, reminderMinute = 0, endOfDayReminder = false), replace = false, now = now)
        val daily = wm.getWorkInfosForUniqueWork(ReminderScheduler.DAILY_WORK).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, daily.state)
        assertEquals(ReminderTime.delayUntilNext(now, 8, 0).toMillis(), daily.initialDelayMillis)
        assertTrue(wm.getWorkInfosForUniqueWork(ReminderScheduler.END_OF_DAY_WORK).get().none { it.state == WorkInfo.State.ENQUEUED })

        scheduler.schedule(settings.current().copy(endOfDayReminder = true), replace = true, now = now)
        assertEquals(WorkInfo.State.ENQUEUED, wm.getWorkInfosForUniqueWork(ReminderScheduler.END_OF_DAY_WORK).get().single { !it.state.isFinished }.state)

        scheduler.schedule(settings.current().copy(remindersEnabled = false), replace = true, now = now)
        assertTrue(wm.getWorkInfosForUniqueWork(ReminderScheduler.DAILY_WORK).get().all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test fun politeReminderMessage() {
        val msg = PaymentReminderMessage.build(context, "Aling Nena Rice Store", "Maria", 2_500_00, LocalDate.of(2026, 12, 15))
        assertTrue(msg, msg.startsWith("Hi Maria! This is a friendly reminder from Aling Nena Rice Store. Your balance is ₱2,500.00, due on"))
        val noName = PaymentReminderMessage.build(context, " ", "Maria", 100, null)
        assertEquals("Hi Maria! This is a friendly reminder from our store. Your balance is ₱1.00. Thank you very much!", noName)
    }
}
