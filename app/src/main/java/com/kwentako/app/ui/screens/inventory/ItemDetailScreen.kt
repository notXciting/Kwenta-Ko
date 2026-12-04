package com.kwentako.app.ui.screens.inventory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.local.entity.AdjustmentReason
import com.kwentako.app.data.local.entity.ItemUnit
import com.kwentako.app.data.local.entity.MovementSource
import com.kwentako.app.data.repository.InventoryRepository
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.usecase.AdjustStockUseCase
import com.kwentako.app.domain.usecase.SaveItemUseCase
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.ui.components.ChoiceChips
import com.kwentako.app.ui.components.ConfirmDialog
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.NumberField
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.TextInput
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.formatQty
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.components.parseQty
import com.kwentako.app.ui.components.stockText
import com.kwentako.app.ui.components.toUiText
import com.kwentako.app.ui.components.uiText
import com.kwentako.app.util.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ItemDetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    repo: InventoryRepository,
    private val adjustStock: AdjustStockUseCase,
    private val saveItem: SaveItemUseCase,
    private val messenger: UserMessenger,
    private val clock: AppClock,
) : ViewModel() {
    val id: Long = checkNotNull(handle["id"])
    val item = repo.item(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val priceHistory = repo.priceHistory(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val movements = repo.movements(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Adds (or removes, if [remove]) [quantity] of [unit] for [reason]. */
    fun adjust(unit: ItemUnit, quantity: Double, remove: Boolean, reason: AdjustmentReason, note: String, onDone: () -> Unit) = viewModelScope.launch {
        val change = quantity * unit.conversionToBaseUnit * if (remove) -1 else 1
        when (val r = adjustStock(id, change, reason, clock.today(), note)) {
            is SaveResult.Success -> { messenger.show(uiText(R.string.msg_stock_adjusted)); messenger.showWarnings(r.warnings); onDone() }
            is SaveResult.Invalid -> messenger.show(r.toUiText())
        }
    }

    fun archive(onDone: () -> Unit) = viewModelScope.launch {
        saveItem.setArchived(id, true)
        messenger.showUndo(uiText(R.string.msg_item_archived)) { saveItem.setArchived(id, false) }
        onDone()
    }
}

@Composable
fun ItemDetailScreen(onBack: () -> Unit, onEdit: (Long) -> Unit, vm: ItemDetailViewModel = hiltViewModel()) {
    val data by vm.item.collectAsStateWithLifecycle()
    val history by vm.priceHistory.collectAsStateWithLifecycle()
    val movements by vm.movements.collectAsStateWithLifecycle()
    var showAdjust by rememberSaveable { mutableStateOf(false) }
    var confirmArchive by rememberSaveable { mutableStateOf(false) }
    val row = data
    Scaffold(
        topBar = {
            KTopBar(row?.item?.name ?: "", onBack) {
                IconButton(onClick = { onEdit(vm.id) }) { Icon(Icons.Default.Edit, stringResource(R.string.action_edit)) }
                IconButton(onClick = { confirmArchive = true }) { Icon(Icons.Default.Archive, stringResource(R.string.action_archive)) }
            }
        },
    ) { padding ->
        if (row == null) return@Scaffold
        val units = row.units.filter { !it.isArchived }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard(title = stringResource(R.string.item_stock)) {
                    Text(stockText(row.item, units), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                        color = if (row.isLow()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    InfoRow(stringResource(R.string.item_total_in_base), stringResource(R.string.qty_with_unit, formatQty(row.item.currentStock), row.item.baseUnit))
                    InfoRow(stringResource(R.string.item_avg_cost, row.item.baseUnit), money(Math.round(row.item.averageCost)))
                    if (row.item.lowStockThreshold > 0) InfoRow(stringResource(R.string.field_threshold), stringResource(R.string.qty_with_unit, formatQty(row.item.lowStockThreshold), row.item.baseUnit))
                    BigButton(stringResource(R.string.action_adjust_stock), { showAdjust = true }, icon = Icons.Default.Tune)
                }
            }
            item {
                SectionCard(title = stringResource(R.string.item_units_prices)) {
                    units.forEach { u ->
                        Text(u.unitName, style = MaterialTheme.typography.titleMedium)
                        InfoRow(stringResource(R.string.item_buy_price), money(u.defaultBuyPrice))
                        InfoRow(stringResource(R.string.item_sell_price), money(u.defaultSellPrice))
                    }
                }
            }
            if (history.isNotEmpty()) item {
                SectionCard(title = stringResource(R.string.item_price_history)) {
                    history.take(20).forEach { h ->
                        InfoRow(stringResource(R.string.price_history_row, h.date.display(), h.supplierName, h.unitName), money(h.unitCost))
                    }
                }
            }
            if (movements.isNotEmpty()) item { Text(stringResource(R.string.item_movements), style = MaterialTheme.typography.titleMedium) }
            items(movements.take(50), key = { it.id }) { m ->
                Row(Modifier.animateItem(fadeInSpec = null)) {
                    Text("${m.date.display()} · ${stringResource(m.source.label())}", modifier = Modifier.weight(1f))
                    Text(
                        (if (m.change > 0) "+" else "") + stringResource(R.string.qty_with_unit, formatQty(m.change), row.item.baseUnit),
                        color = if (m.change < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        if (showAdjust) AdjustStockDialog(units, onDismiss = { showAdjust = false }) { unit, qty, remove, reason, note ->
            vm.adjust(unit, qty, remove, reason, note) { showAdjust = false }
        }
    }
    if (confirmArchive) ConfirmDialog(
        stringResource(R.string.action_archive), stringResource(R.string.item_archive_confirm), stringResource(R.string.action_archive),
        onConfirm = { vm.archive(onBack) }, onDismiss = { confirmArchive = false },
    )
}

fun MovementSource.label(): Int = when (this) {
    MovementSource.PURCHASE -> R.string.movement_purchase
    MovementSource.SALE -> R.string.movement_sale
    MovementSource.ADJUSTMENT -> R.string.movement_adjustment
    MovementSource.EDIT -> R.string.movement_edit
    MovementSource.DELETE -> R.string.movement_delete
}

fun AdjustmentReason.label(): Int = when (this) {
    AdjustmentReason.DAMAGED -> R.string.reason_damaged
    AdjustmentReason.SPILLAGE -> R.string.reason_spillage
    AdjustmentReason.COUNT_CORRECTION -> R.string.reason_count
    AdjustmentReason.OTHER -> R.string.reason_other
}

@Composable
private fun AdjustStockDialog(
    units: List<ItemUnit>,
    onDismiss: () -> Unit,
    onSave: (ItemUnit, Double, Boolean, AdjustmentReason, String) -> Unit,
) {
    var unit by remember { mutableStateOf(units.minByOrNull { it.conversionToBaseUnit }) }
    var qty by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf(true) }
    var reason by remember { mutableStateOf(AdjustmentReason.DAMAGED) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_adjust_stock)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(remove, { remove = true }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.adjust_remove)) }
                    SegmentedButton(!remove, { remove = false }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.adjust_add)) }
                }
                ChoiceChips(units, unit, { it.unitName }, { unit = it })
                NumberField(stringResource(R.string.field_quantity), qty, { qty = it })
                ChoiceChips(AdjustmentReason.entries, reason, { stringResource(it.label()) }, { reason = it })
                TextInput(stringResource(R.string.field_note), note, { note = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val q = parseQty(qty)
                val u = unit
                if (q != null && q > 0 && u != null) onSave(u, q, remove, reason, note)
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
