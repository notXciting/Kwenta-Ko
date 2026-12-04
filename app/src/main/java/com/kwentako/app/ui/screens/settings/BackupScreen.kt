package com.kwentako.app.ui.screens.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.backup.BackupCheck
import com.kwentako.app.data.backup.BackupManager
import com.kwentako.app.data.export.FileSharing
import com.kwentako.app.data.export.shareFailed
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.uiText
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class BackupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backup: BackupManager,
    private val settingsRepo: SettingsRepository,
    private val messenger: UserMessenger,
) : ViewModel() {
    val settings = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    var busy by mutableStateOf(false)
        private set
    /** A checked backup waiting for the owner to confirm the restore. */
    var pending by mutableStateOf<Pair<File, BackupCheck>?>(null)
        private set

    private val shares = Channel<File>(Channel.BUFFERED)
    val shareRequests = shares.receiveAsFlow()

    fun suggestedName() = backup.suggestedName()

    /** "Save to phone": writes into the file the owner chose (Downloads, SD card, Drive folder…). */
    fun saveTo(uri: Uri) = work {
        context.contentResolver.openOutputStream(uri)?.use { backup.writeBackup(it) }
        messenger.show(uiText(R.string.msg_backup_saved))
    }

    fun share() = work { shares.send(backup.writeShareableBackup()) }

    fun pickRestore(uri: Uri) = work {
        val input = context.contentResolver.openInputStream(uri) ?: return@work
        pending = backup.stage(input)
    }

    fun cancelRestore() { pending?.first?.delete(); pending = null }

    fun confirmRestore() = work {
        val file = pending?.first ?: return@work
        pending = null
        if (backup.restore(file)) backup.restartApp() else messenger.show(uiText(R.string.backup_damaged))
    }

    fun setWeeklyReminder(on: Boolean) = viewModelScope.launch { settingsRepo.update { it.copy(weeklyBackupReminder = on) } }

    private fun work(block: suspend () -> Unit) = viewModelScope.launch {
        busy = true
        try { block() } catch (e: Exception) { messenger.show(uiText(R.string.msg_backup_failed)) } finally { busy = false }
    }
}

@Composable
fun BackupScreen(onBack: () -> Unit, vm: BackupViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val shareTitle = stringResource(R.string.action_share)
    LaunchedEffect(vm) { vm.shareRequests.collect { if (!FileSharing.share(context, it, FileSharing.DB, shareTitle)) shareFailed(context) } }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FileSharing.DB)) { uri -> uri?.let(vm::saveTo) }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::pickRestore) }
    Scaffold(topBar = { KTopBar(stringResource(R.string.backup_title), onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard {
                InfoRow(stringResource(R.string.backup_last), s?.lastBackupEpochDay?.let { LocalDate.ofEpochDay(it).display() } ?: stringResource(R.string.backup_never), bold = true)
                Text(stringResource(R.string.backup_explain), style = MaterialTheme.typography.bodyMedium)
            }
            BigButton(stringResource(R.string.backup_save_phone), { saveLauncher.launch(vm.suggestedName()) }, icon = Icons.Default.SaveAlt, enabled = !vm.busy)
            BigButton(stringResource(R.string.backup_share), vm::share, icon = Icons.Default.CloudUpload, enabled = !vm.busy,
                container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(stringResource(R.string.backup_share_hint), style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.backup_weekly_reminder), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(s?.weeklyBackupReminder ?: true, vm::setWeeklyReminder)
            }
            SectionCard(title = stringResource(R.string.backup_restore_title)) {
                Text(stringResource(R.string.backup_restore_explain), style = MaterialTheme.typography.bodyMedium)
                BigButton(stringResource(R.string.backup_restore), { openLauncher.launch(arrayOf("*/*")) }, icon = Icons.Default.Restore, enabled = !vm.busy,
                    container = MaterialTheme.colorScheme.errorContainer, content = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
    vm.pending?.let { (_, check) ->
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text(stringResource(R.string.backup_restore_title)) },
            text = {
                Text(
                    when (check) {
                        is BackupCheck.Valid -> stringResource(R.string.backup_restore_confirm, check.sales, check.purchases, check.expenses, check.items)
                        BackupCheck.NotKwentaKo -> stringResource(R.string.backup_not_kwentako)
                        is BackupCheck.TooNew -> stringResource(R.string.backup_too_new)
                        BackupCheck.Damaged -> stringResource(R.string.backup_damaged)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            confirmButton = {
                if (check is BackupCheck.Valid) TextButton(onClick = vm::confirmRestore) { Text(stringResource(R.string.backup_restore_now), color = MaterialTheme.colorScheme.error) }
                else TextButton(onClick = vm::cancelRestore) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { if (check is BackupCheck.Valid) TextButton(onClick = vm::cancelRestore) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
