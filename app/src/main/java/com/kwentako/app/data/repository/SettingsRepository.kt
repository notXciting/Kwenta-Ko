package com.kwentako.app.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kwentako.app.data.local.entity.TransportAllocationMethod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Colour themes; each has its own light and dark version. PALAY is the original green. */
enum class ColorTheme { PALAY, BIGAS, DAGAT, UBE, HIGH_CONTRAST }

/** How often the automatic backup runs. */
enum class AutoBackupFrequency(val days: Long) { DAILY(1), WEEKLY(7) }

/** All user settings. Defaults are what a brand-new install sees. */
data class AppSettings(
    val businessName: String = "",
    val currencySymbol: String = "₱",
    val lowStockDefaultThreshold: Double = 0.0,
    val reminderHour: Int = 8,
    val reminderMinute: Int = 0,
    val includeTransportInItemCost: Boolean = false,
    val transportAllocation: TransportAllocationMethod = TransportAllocationMethod.BY_VALUE,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val colorTheme: ColorTheme = ColorTheme.PALAY,
    val largeText: Boolean = false,
    val languageTag: String = "en",
    val onboardingDone: Boolean = false,
    val appLockEnabled: Boolean = false,
    val endOfDayReminder: Boolean = false,
    val weeklyBackupReminder: Boolean = true,
    val remindersEnabled: Boolean = true,
    val endOfDayHour: Int = 19,
    val notificationPromptShown: Boolean = false,
    /** Day the app was set up (epoch day); the backup reminder counts from here until the first backup. */
    val setupEpochDay: Long? = null,
    val lastBackupEpochDay: Long? = null,
    /** PBKDF2 hash and salt of the app-lock PIN (Base64); null when no PIN is set. */
    val pinHash: String? = null,
    val pinSalt: String? = null,
    val biometricUnlock: Boolean = false,
    /** Automatic backup into a folder the owner picked (a content:// tree URI). */
    val autoBackupEnabled: Boolean = false,
    val autoBackupFolder: String? = null,
    val autoBackupFrequency: AutoBackupFrequency = AutoBackupFrequency.DAILY,
    /** How many automatic backups to keep in the folder; older ones are removed. */
    val autoBackupKeep: Int = 7,
    val lastAutoBackupMillis: Long? = null,
    /** The last automatic backup could not be saved (e.g. the folder was removed or the SD card taken out). */
    val autoBackupFailed: Boolean = false,
)

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun current(): AppSettings = settings.first()
    suspend fun update(transform: (AppSettings) -> AppSettings)
}

private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
    if (value == null) remove(key) else this[key] = value
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "kwentako_settings")

@Singleton
class DataStoreSettingsRepository @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext context: Context,
) : SettingsRepository {
    private val store = context.dataStore

    private object Keys {
        val businessName = stringPreferencesKey("business_name")
        val currency = stringPreferencesKey("currency_symbol")
        val lowStock = doublePreferencesKey("low_stock_default")
        val reminderHour = intPreferencesKey("reminder_hour")
        val reminderMinute = intPreferencesKey("reminder_minute")
        val includeTransport = booleanPreferencesKey("include_transport_in_cost")
        val allocation = stringPreferencesKey("transport_allocation")
        val theme = stringPreferencesKey("theme_mode")
        val colorTheme = stringPreferencesKey("color_theme")
        val largeText = booleanPreferencesKey("large_text")
        val language = stringPreferencesKey("language")
        val onboarding = booleanPreferencesKey("onboarding_done")
        val appLock = booleanPreferencesKey("app_lock")
        val endOfDay = booleanPreferencesKey("end_of_day_reminder")
        val weeklyBackup = booleanPreferencesKey("weekly_backup_reminder")
        val remindersEnabled = booleanPreferencesKey("reminders_enabled")
        val endOfDayHour = intPreferencesKey("end_of_day_hour")
        val notificationPrompt = booleanPreferencesKey("notification_prompt_shown")
        val setupDay = longPreferencesKey("setup_epoch_day")
        val lastBackupDay = longPreferencesKey("last_backup_epoch_day")
        val pinHash = stringPreferencesKey("pin_hash")
        val pinSalt = stringPreferencesKey("pin_salt")
        val biometric = booleanPreferencesKey("biometric_unlock")
        val autoBackup = booleanPreferencesKey("auto_backup")
        val autoBackupFolder = stringPreferencesKey("auto_backup_folder")
        val autoBackupFrequency = stringPreferencesKey("auto_backup_frequency")
        val autoBackupKeep = intPreferencesKey("auto_backup_keep")
        val lastAutoBackup = longPreferencesKey("last_auto_backup_millis")
        val autoBackupFailed = booleanPreferencesKey("auto_backup_failed")
    }

    override val settings: Flow<AppSettings> = store.data.map(::fromPreferences)

    private fun fromPreferences(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            businessName = p[Keys.businessName] ?: d.businessName,
            currencySymbol = p[Keys.currency] ?: d.currencySymbol,
            lowStockDefaultThreshold = p[Keys.lowStock] ?: d.lowStockDefaultThreshold,
            reminderHour = p[Keys.reminderHour] ?: d.reminderHour,
            reminderMinute = p[Keys.reminderMinute] ?: d.reminderMinute,
            includeTransportInItemCost = p[Keys.includeTransport] ?: d.includeTransportInItemCost,
            transportAllocation = p[Keys.allocation]
                ?.let { runCatching { TransportAllocationMethod.valueOf(it) }.getOrNull() } ?: d.transportAllocation,
            themeMode = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            colorTheme = p[Keys.colorTheme]?.let { runCatching { ColorTheme.valueOf(it) }.getOrNull() } ?: d.colorTheme,
            largeText = p[Keys.largeText] ?: d.largeText,
            languageTag = p[Keys.language] ?: d.languageTag,
            onboardingDone = p[Keys.onboarding] ?: d.onboardingDone,
            appLockEnabled = p[Keys.appLock] ?: d.appLockEnabled,
            endOfDayReminder = p[Keys.endOfDay] ?: d.endOfDayReminder,
            weeklyBackupReminder = p[Keys.weeklyBackup] ?: d.weeklyBackupReminder,
            remindersEnabled = p[Keys.remindersEnabled] ?: d.remindersEnabled,
            endOfDayHour = p[Keys.endOfDayHour] ?: d.endOfDayHour,
            notificationPromptShown = p[Keys.notificationPrompt] ?: d.notificationPromptShown,
            setupEpochDay = p[Keys.setupDay],
            lastBackupEpochDay = p[Keys.lastBackupDay],
            pinHash = p[Keys.pinHash],
            pinSalt = p[Keys.pinSalt],
            biometricUnlock = p[Keys.biometric] ?: d.biometricUnlock,
            autoBackupEnabled = p[Keys.autoBackup] ?: d.autoBackupEnabled,
            autoBackupFolder = p[Keys.autoBackupFolder],
            autoBackupFrequency = p[Keys.autoBackupFrequency]
                ?.let { runCatching { AutoBackupFrequency.valueOf(it) }.getOrNull() } ?: d.autoBackupFrequency,
            autoBackupKeep = p[Keys.autoBackupKeep] ?: d.autoBackupKeep,
            lastAutoBackupMillis = p[Keys.lastAutoBackup],
            autoBackupFailed = p[Keys.autoBackupFailed] ?: d.autoBackupFailed,
        )
    }

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { p ->
            val s = transform(fromPreferences(p))
            p[Keys.businessName] = s.businessName
            p[Keys.currency] = s.currencySymbol
            p[Keys.lowStock] = s.lowStockDefaultThreshold
            p[Keys.reminderHour] = s.reminderHour
            p[Keys.reminderMinute] = s.reminderMinute
            p[Keys.includeTransport] = s.includeTransportInItemCost
            p[Keys.allocation] = s.transportAllocation.name
            p[Keys.theme] = s.themeMode.name
            p[Keys.colorTheme] = s.colorTheme.name
            p[Keys.largeText] = s.largeText
            p[Keys.language] = s.languageTag
            p[Keys.onboarding] = s.onboardingDone
            p[Keys.appLock] = s.appLockEnabled
            p[Keys.endOfDay] = s.endOfDayReminder
            p[Keys.weeklyBackup] = s.weeklyBackupReminder
            p[Keys.remindersEnabled] = s.remindersEnabled
            p[Keys.endOfDayHour] = s.endOfDayHour
            p[Keys.notificationPrompt] = s.notificationPromptShown
            p.setOrRemove(Keys.setupDay, s.setupEpochDay)
            p.setOrRemove(Keys.lastBackupDay, s.lastBackupEpochDay)
            p.setOrRemove(Keys.pinHash, s.pinHash)
            p.setOrRemove(Keys.pinSalt, s.pinSalt)
            p[Keys.biometric] = s.biometricUnlock
            p[Keys.autoBackup] = s.autoBackupEnabled
            p.setOrRemove(Keys.autoBackupFolder, s.autoBackupFolder)
            p[Keys.autoBackupFrequency] = s.autoBackupFrequency.name
            p[Keys.autoBackupKeep] = s.autoBackupKeep
            p.setOrRemove(Keys.lastAutoBackup, s.lastAutoBackupMillis)
            p[Keys.autoBackupFailed] = s.autoBackupFailed
        }
    }
}
