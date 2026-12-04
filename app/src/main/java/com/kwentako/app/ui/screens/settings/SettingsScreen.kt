package com.kwentako.app.ui.screens.settings

import android.content.Context
import com.kwentako.app.domain.usecase.ChangeLanguageUseCase
import com.kwentako.app.util.AppLanguage
import com.kwentako.app.util.AppLocale
import com.kwentako.app.ui.components.ConfirmDialog
import com.kwentako.app.ui.components.ChoiceChips
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kwentako.app.BuildConfig
import com.kwentako.app.R
import com.kwentako.app.data.local.entity.TransportAllocationMethod
import com.kwentako.app.data.repository.AppSettings
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.data.repository.ThemeMode
import com.kwentako.app.domain.usecase.ApplyTransportCostUseCase
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.data.repository.ColorTheme
import com.kwentako.app.ui.theme.colorSchemeFor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.kwentako.app.ui.lock.AppLock
import com.kwentako.app.ui.lock.Biometrics
import com.kwentako.app.ui.lock.PinPad
import com.kwentako.app.ui.lock.PinEntry
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Lock
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.kwentako.app.ui.components.rememberNotificationAccess
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.kwentako.app.ui.components.ChoiceChips
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.NumberField
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.TextInput
import com.kwentako.app.ui.components.parseQty
import com.kwentako.app.ui.components.qtyInput
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val transport: ApplyTransportCostUseCase,
    val appLock: AppLock,
    private val changeLanguage: ChangeLanguageUseCase,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val language: AppLanguage = AppLocale.current(context)

    /** Saves the new language, renames untouched default categories, then restarts the app in it. */
    fun setLanguage(to: AppLanguage) = viewModelScope.launch {
        changeLanguage(language, to)
        AppLocale.save(context, to)
        AppLocale.restart(context)
    }

    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun update(t: (AppSettings) -> AppSettings) = viewModelScope.launch { repo.update(t) }

    /** Changing transport-in-cost settings re-applies allocation to every purchase. */
    fun updateTransport(t: (AppSettings) -> AppSettings) = viewModelScope.launch {
        repo.update(t)
        transport.reapplyAll()
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onManageCategories: () -> Unit, onBackup: () -> Unit = {}, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    Scaffold(topBar = { KTopBar(stringResource(R.string.settings_title), onBack) }) { padding ->
        val settings = s ?: return@Scaffold
        var businessName by remember { mutableStateOf(settings.businessName) }
        var threshold by remember { mutableStateOf(if (settings.lowStockDefaultThreshold > 0) qtyInput(settings.lowStockDefaultThreshold) else "") }
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard(title = stringResource(R.string.settings_business)) {
                TextInput(stringResource(R.string.onboarding_business_name), businessName, { businessName = it; vm.update { s -> s.copy(businessName = it.trim()) } })
                NumberField(stringResource(R.string.settings_low_stock_default), threshold, {
                    threshold = it; vm.update { s -> s.copy(lowStockDefaultThreshold = parseQty(it) ?: 0.0) }
                })
            }
            RemindersSection(settings, vm)
            SectionCard(title = stringResource(R.string.settings_display)) {
                Text(stringResource(R.string.settings_color_theme), style = MaterialTheme.typography.titleSmall)
                ThemePicker(settings.colorTheme, dark = when (settings.themeMode) {
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                }) { t -> vm.update { it.copy(colorTheme = t) } }
                Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
                ChoiceChips(ThemeMode.entries, settings.themeMode, { stringResource(it.label()) }, { m -> vm.update { it.copy(themeMode = m) } })
                SwitchRow(stringResource(R.string.settings_large_text), settings.largeText) { v -> vm.update { it.copy(largeText = v) } }
            }
            SectionCard(title = stringResource(R.string.settings_costs)) {
                SwitchRow(stringResource(R.string.settings_include_transport), settings.includeTransportInItemCost) { v ->
                    vm.updateTransport { it.copy(includeTransportInItemCost = v) }
                }
                Text(stringResource(R.string.settings_include_transport_hint), style = MaterialTheme.typography.bodySmall)
                if (settings.includeTransportInItemCost) ChoiceChips(
                    TransportAllocationMethod.entries, settings.transportAllocation,
                    { stringResource(if (it == TransportAllocationMethod.BY_VALUE) R.string.allocation_by_value else R.string.allocation_by_quantity) },
                    { m -> vm.updateTransport { it.copy(transportAllocation = m) } },
                )
            }
            BigButton(stringResource(R.string.backup_title), onBackup, icon = Icons.Default.Backup)
            AppLockSection(settings, vm)
            LanguageSection(vm)
            BigButton(stringResource(R.string.categories_title), onManageCategories, icon = Icons.Default.Category,
                container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
            SectionCard(title = stringResource(R.string.settings_about)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.app_tagline))
                InfoRow(stringResource(R.string.settings_version), BuildConfig.VERSION_NAME)
                InfoRow(stringResource(R.string.settings_developer), stringResource(R.string.developer_name))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemindersSection(settings: AppSettings, vm: SettingsViewModel) {
    val access = rememberNotificationAccess(openSettingsIfRefused = true)
    var pickTime by remember { mutableStateOf(false) }
    SectionCard(title = stringResource(R.string.settings_reminders)) {
        SwitchRow(stringResource(R.string.settings_reminders_on), settings.remindersEnabled) { v -> vm.update { it.copy(remindersEnabled = v) } }
        if (settings.remindersEnabled) {
            Text(stringResource(R.string.settings_reminders_hint), style = MaterialTheme.typography.bodySmall)
            InfoRow(stringResource(R.string.settings_reminder_time), formatTime(settings.reminderHour, settings.reminderMinute))
            OutlinedButton(onClick = { pickTime = true }) { Text(stringResource(R.string.action_change_time)) }
            SwitchRow(stringResource(R.string.settings_end_of_day), settings.endOfDayReminder) { v -> vm.update { it.copy(endOfDayReminder = v) } }
            if (settings.endOfDayReminder) ChoiceChips(listOf(17, 18, 19, 20, 21), settings.endOfDayHour, { formatTime(it, 0) }, { h -> vm.update { it.copy(endOfDayHour = h) } })
            if (!access.allowed) {
                Text(stringResource(R.string.reminders_off_body), color = MaterialTheme.colorScheme.error)
                BigButton(stringResource(R.string.action_turn_on_notifications), access.request, icon = Icons.Default.NotificationsActive)
            }
        }
    }
    if (pickTime) {
        val state = rememberTimePickerState(settings.reminderHour, settings.reminderMinute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text(stringResource(R.string.settings_reminder_time)) },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = {
                    vm.update { it.copy(reminderHour = state.hour, reminderMinute = state.minute) }
                    pickTime = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

private enum class PinFlow { SET, CHANGE, DISABLE }

@Composable
private fun AppLockSection(settings: AppSettings, vm: SettingsViewModel) {
    val context = LocalContext.current
    var flow by remember { mutableStateOf<PinFlow?>(null) }
    val enabled = settings.appLockEnabled && settings.pinHash != null
    SectionCard(title = stringResource(R.string.settings_app_lock)) {
        Text(stringResource(if (enabled) R.string.lock_is_on else R.string.lock_is_off), style = MaterialTheme.typography.bodyMedium)
        if (!enabled) {
            BigButton(stringResource(R.string.lock_turn_on), { flow = PinFlow.SET }, icon = Icons.Default.Lock)
        } else {
            if (Biometrics.available(context)) {
                SwitchRow(stringResource(R.string.lock_fingerprint_switch), settings.biometricUnlock) { v -> vm.update { it.copy(biometricUnlock = v) } }
                Text(stringResource(R.string.lock_fingerprint_hint), style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = { flow = PinFlow.CHANGE }) { Text(stringResource(R.string.lock_change_pin)) }
            OutlinedButton(onClick = { flow = PinFlow.DISABLE }) { Text(stringResource(R.string.lock_turn_off)) }
        }
    }
    flow?.let { f -> PinDialog(f, vm.appLock, onDone = { flow = null }) }
}

/**
 * Asks for PINs step by step: SET = new + confirm; CHANGE = current + new + confirm; DISABLE = current.
 */
@Composable
private fun PinDialog(flow: PinFlow, lock: AppLock, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(if (flow == PinFlow.SET) 1 else 0) } // 0 current, 1 new, 2 confirm
    val pin = remember { PinEntry() }
    var first by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDone,
        title = {
            Text(stringResource(when (step) { 0 -> R.string.lock_enter_current; 1 -> R.string.lock_choose_pin; else -> R.string.lock_confirm_pin }))
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                PinPad(pin.value.length, onDigit = { d ->
                    error = null
                    val entered = pin.onDigit(d) ?: return@PinPad
                    pin.clear()
                    scope.launch {
                        when (step) {
                            0 -> if (!lock.checkPin(entered)) error = R.string.lock_wrong_pin_simple
                                 else if (flow == PinFlow.DISABLE) { lock.disable(entered); onDone() }
                                 else step = 1
                            1 -> { first = entered; step = 2 }
                            else -> if (entered == first) { lock.setPin(entered); onDone() } else { error = R.string.lock_pins_differ; step = 1 }
                        }
                    }
                }, onDelete = pin::delete)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** "8:00 AM" in the phone's locale. */
private fun formatTime(hour: Int, minute: Int): String =
    LocalTime.of(hour, minute).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

fun ColorTheme.label(): Int = when (this) {
    ColorTheme.PALAY -> R.string.color_theme_palay
    ColorTheme.BIGAS -> R.string.color_theme_bigas
    ColorTheme.DAGAT -> R.string.color_theme_dagat
    ColorTheme.UBE -> R.string.color_theme_ube
    ColorTheme.HIGH_CONTRAST -> R.string.color_theme_high_contrast
}

/**
 * One big tappable card per theme, previewed in its own colours (top bar colour, accent, background)
 * so the owner sees what she picks. The chosen one has a thick outline and a check mark.
 */
@Composable
private fun ThemePicker(selected: ColorTheme, dark: Boolean, onSelect: (ColorTheme) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ColorTheme.entries.forEach { theme ->
            val scheme = colorSchemeFor(theme, dark)
            val isSelected = theme == selected
            val name = stringResource(theme.label())
            Surface(
                onClick = { onSelect(theme) },
                shape = MaterialTheme.shapes.medium,
                color = scheme.background,
                contentColor = scheme.onBackground,
                border = BorderStroke(if (isSelected) 3.dp else 1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().semantics { this.selected = isSelected; role = Role.RadioButton },
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Swatch(scheme.primary)
                    Swatch(scheme.secondaryContainer)
                    Text(name, style = MaterialTheme.typography.titleMedium, color = scheme.onBackground, modifier = Modifier.weight(1f))
                    if (isSelected) Icon(Icons.Default.CheckCircle, stringResource(R.string.theme_selected), tint = scheme.primary)
                }
            }
        }
    }
}

@Composable
private fun Swatch(color: Color) = Box(Modifier.size(28.dp).background(color, CircleShape))

fun ThemeMode.label(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

@Composable
private fun LanguageSection(vm: SettingsViewModel) {
    var confirm by remember { mutableStateOf<AppLanguage?>(null) }
    SectionCard(title = stringResource(R.string.settings_language)) {
        // Each language is written in its own words, so it can be found even when the app is in the other one.
        ChoiceChips(AppLanguage.entries, vm.language, { stringResource(languageName(it)) }, { if (it != vm.language) confirm = it })
        Text(stringResource(R.string.settings_language_hint), style = MaterialTheme.typography.bodySmall)
        InfoRow(stringResource(R.string.settings_currency), stringResource(R.string.settings_currency_value))
    }
    confirm?.let { to ->
        ConfirmDialog(
            title = stringResource(languageName(to)),
            text = stringResource(R.string.settings_language_confirm),
            confirmLabel = stringResource(R.string.action_ok),
            onConfirm = { vm.setLanguage(to) },
            onDismiss = { confirm = null },
        )
    }
}

private fun languageName(language: AppLanguage) = when (language) {
    AppLanguage.ENGLISH -> R.string.language_english
    AppLanguage.FILIPINO -> R.string.language_filipino
}
