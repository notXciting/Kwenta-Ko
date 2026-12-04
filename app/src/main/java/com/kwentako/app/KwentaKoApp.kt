package com.kwentako.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.domain.usecase.SeedDefaultsUseCase
import com.kwentako.app.worker.Notifier
import com.kwentako.app.ui.lock.AppLock
import com.kwentako.app.util.AppClock
import androidx.lifecycle.ProcessLifecycleOwner
import com.kwentako.app.worker.ReminderScheduler
import com.kwentako.app.worker.AutoBackupScheduler
import kotlinx.coroutines.flow.distinctUntilChangedBy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class KwentaKoApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var seedDefaults: SeedDefaultsUseCase
    @Inject lateinit var notifier: Notifier
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var backupScheduler: AutoBackupScheduler
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var appLock: AppLock
    @Inject lateinit var clock: AppClock

    /** Lives as long as the process; used for one-off startup work. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    /** Notifications, receipts and reports use the language chosen in Settings too. */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(com.kwentako.app.util.AppLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch { seedDefaults() }
        notifier.createChannels()
        ProcessLifecycleOwner.get().lifecycle.addObserver(appLock)
        // The weekly backup reminder counts from the setup day until the first backup.
        appScope.launch {
            if (settings.current().setupEpochDay == null) settings.update { it.copy(setupEpochDay = clock.today().toEpochDay()) }
        }
        // Keep the reminder schedule in step with Settings: keep it as-is at startup,
        // restart it at the new time whenever the owner changes the reminder settings.
        appScope.launch {
            var first = true
            settings.settings
                .distinctUntilChangedBy { listOf(it.remindersEnabled, it.reminderHour, it.reminderMinute, it.endOfDayReminder, it.endOfDayHour) }
                .collect { s ->
                    scheduler.schedule(s, replace = !first)
                    first = false
                }
        }
        appScope.launch {
            var first = true
            settings.settings
                .distinctUntilChangedBy { listOf(it.autoBackupEnabled, it.autoBackupFolder, it.autoBackupFrequency) }
                .collect { s ->
                    backupScheduler.schedule(s, replace = !first)
                    first = false
                }
        }
    }
}
