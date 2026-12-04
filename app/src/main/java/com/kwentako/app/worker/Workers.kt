package com.kwentako.app.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import com.kwentako.app.data.backup.AutoBackup
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kwentako.app.data.repository.AppSettings
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.domain.logic.Notice
import com.kwentako.app.domain.logic.ReminderTime
import com.kwentako.app.domain.usecase.PlanRemindersUseCase
import com.kwentako.app.util.AppClock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Daily check at the owner's chosen time: due/overdue balances (customers and suppliers, from one
 * day before the due date), recurring expenses, maintenance and low stock.
 */
@HiltWorker
class DailyCheckWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val planReminders: PlanRemindersUseCase,
    private val notifier: Notifier,
    private val settings: SettingsRepository,
    private val clock: AppClock,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!settings.current().remindersEnabled || !notifier.canPost()) return Result.success()
        notifier.showDailyCheck(planReminders(clock.today()))
        return Result.success()
    }
}

/** Optional evening nudge to log the day's expenses, gas and trips. */
@HiltWorker
class EndOfDayWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val notifier: Notifier,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val s = settings.current()
        if (s.remindersEnabled && s.endOfDayReminder) notifier.post(Notice.EndOfDay)
        return Result.success()
    }
}

/** Saves the automatic backup into the owner's folder; tells them if the folder can't be reached. */
@HiltWorker
class AutoBackupWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val autoBackup: AutoBackup,
    private val notifier: Notifier,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!settings.current().autoBackupEnabled) return Result.success()
        when (autoBackup.runNow()) {
            is AutoBackup.Result.Saved -> notifier.cancel(Notice.AutoBackupFailed)
            AutoBackup.Result.Failed -> notifier.post(Notice.AutoBackupFailed)
            AutoBackup.Result.NoFolder -> Unit
        }
        // A missing folder won't fix itself by retrying; the next scheduled run tries again.
        return Result.success()
    }
}

/** Schedules (or cancels) the automatic backup from the settings: every day or week, in the evening. */
@Singleton
class AutoBackupScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    fun schedule(s: AppSettings, replace: Boolean, now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())) {
        val wm = WorkManager.getInstance(context)
        if (!s.autoBackupEnabled || s.autoBackupFolder == null) {
            wm.cancelUniqueWork(AUTO_BACKUP_WORK)
            return
        }
        wm.enqueueUniquePeriodicWork(
            AUTO_BACKUP_WORK,
            if (replace) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AutoBackupWorker>(s.autoBackupFrequency.days, TimeUnit.DAYS)
                .setInitialDelay(ReminderTime.delayUntilNext(now, BACKUP_HOUR, 0).toMillis(), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build(),
        )
    }

    companion object {
        const val AUTO_BACKUP_WORK = "kwentako_auto_backup"
        /** 9 PM: after the store closes, when the day's records are in. */
        const val BACKUP_HOUR = 21
    }
}

/** Schedules (or cancels) the reminder workers from the settings. */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    /**
     * @param replace true when the time changed (restart the schedule at the new time); false to keep
     *   an existing schedule (app start, phone restart).
     */
    fun schedule(s: AppSettings, replace: Boolean, now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())) {
        val wm = WorkManager.getInstance(context)
        val policy = if (replace) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP
        if (!s.remindersEnabled) {
            wm.cancelUniqueWork(DAILY_WORK)
            wm.cancelUniqueWork(END_OF_DAY_WORK)
            return
        }
        wm.enqueueUniquePeriodicWork(
            DAILY_WORK, policy,
            PeriodicWorkRequestBuilder<DailyCheckWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(ReminderTime.delayUntilNext(now, s.reminderHour, s.reminderMinute).toMillis(), TimeUnit.MILLISECONDS)
                .build(),
        )
        if (s.endOfDayReminder) {
            wm.enqueueUniquePeriodicWork(
                END_OF_DAY_WORK, policy,
                PeriodicWorkRequestBuilder<EndOfDayWorker>(1, TimeUnit.DAYS)
                    .setInitialDelay(ReminderTime.delayUntilNext(now, s.endOfDayHour, 0).toMillis(), TimeUnit.MILLISECONDS)
                    .build(),
            )
        } else wm.cancelUniqueWork(END_OF_DAY_WORK)
    }

    suspend fun ensureScheduled(replace: Boolean = false) = schedule(settings.current(), replace)

    companion object {
        const val DAILY_WORK = "kwentako_daily_check"
        const val END_OF_DAY_WORK = "kwentako_end_of_day"
    }
}

/**
 * Puts the reminders back after a phone restart or app update, and re-times them when the clock or
 * time zone changes.
 */
@AndroidEntryPoint
class ReminderRescheduleReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduler: ReminderScheduler

    override fun onReceive(context: Context, intent: Intent) {
        val replace = intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try { scheduler.ensureScheduled(replace) } finally { pending.finish() }
        }
    }
}
