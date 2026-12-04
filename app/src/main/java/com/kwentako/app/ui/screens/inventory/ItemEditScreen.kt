package com.kwentako.app.ui.screens.inventory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.local.dao.ItemDao
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.usecase.ItemInput
import com.kwentako.app.domain.usecase.SaveItemUseCase
import com.kwentako.app.domain.usecase.UnitInput
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.MoneyField
import com.kwentako.app.ui.components.NumberField
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.TextInput
import com.kwentako.app.ui.components.UiText
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.asString
import com.kwentako.app.ui.components.moneyInput
import com.kwentako.app.ui.components.parseQty
import com.kwentako.app.ui.components.qtyInput
import com.kwentako.app.ui.components.toUiText
import com.kwentako.app.ui.components.uiText
import com.kwentako.app.ui.navigation.orNull
import com.kwentako.app.util.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One editable unit row. Text fields hold what the owner typed. */
data class UnitRow(val id: Long? = null, val name: String = "", val conversion: String = "1", val buy: String = "", val sell: String = "")

@HiltViewModel
class ItemEditViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val itemDao: ItemDao,
    private val saveItem: SaveItemUseCase,
    private val settings: SettingsRepository,
    private val messenger: UserMessenger,
) : ViewModel() {
    val itemId: Long? = handle.get<Long>("id")?.orNull()
    var name by mutableStateOf("")
    var category by mutableStateOf("")
    var baseUnit by mutableStateOf("")
    var threshold by mutableStateOf("")
    var notes by mutableStateOf("")
    var openingStock by mutableStateOf("")
    val units = mutableStateListOf<UnitRow>()
    var error by mutableStateOf<UiText?>(null)
    var saved by mutableStateOf(false)

    init {
        viewModelScope.launch {
            val id = itemId
            if (id == null) {
                val s = settings.current()
                if (s.lowStockDefaultThreshold > 0) threshold = qtyInput(s.lowStockDefaultThreshold)
                units += UnitRow()
                return@launch
            }
            val item = itemDao.getById(id) ?: return@launch
            name = item.name; category = item.category.orEmpty(); baseUnit = item.baseUnit
            threshold = if (item.lowStockThreshold > 0) qtyInput(item.lowStockThreshold) else ""
            notes = item.notes.orEmpty()
            units += itemDao.getUnits(id).filter { !it.isArchived }.map {
                UnitRow(it.id, it.unitName, qtyInput(it.conversionToBaseUnit), moneyInput(it.defaultBuyPrice), moneyInput(it.defaultSellPrice))
            }
        }
    }

    fun save() = viewModelScope.launch {
        val input = ItemInput(
            name = name, baseUnit = baseUnit, category = category, notes = notes,
            lowStockThreshold = parseQty(threshold) ?: 0.0,
            units = units.map {
                UnitInput(it.id, it.name.ifBlank { baseUnit }, parseQty(it.conversion) ?: 0.0, Money.parse(it.buy) ?: 0, Money.parse(it.sell) ?: 0)
            },
        )
        val id = itemId
        val result = if (id == null) {
            // Opening stock is valued at the buying price of the smallest unit.
            val cheapest = input.units.minByOrNull { it.conversionToBaseUnit }
            val costPerBase = cheapest?.let { it.defaultBuyPrice / it.conversionToBaseUnit.coerceAtLeast(0.0001) } ?: 0.0
            saveItem.create(input, openingStock = parseQty(openingStock) ?: 0.0, openingCostPerBaseUnit = costPerBase)
        } else saveItem.update(id, input)
        when (result) {
            is SaveResult.Success -> { messenger.show(uiText(R.string.msg_saved)); saved = true }
            is SaveResult.Invalid -> error = result.toUiText()
        }
    }
}

@Composable
fun ItemEditScreen(onBack: () -> Unit, onSaved: () -> Unit, vm: ItemEditViewModel = hiltViewModel()) {
    LaunchedEffect(vm.saved) { if (vm.saved) onSaved() }
    Scaffold(topBar = { KTopBar(stringResource(if (vm.itemId == null) R.string.item_new_title else R.string.item_edit_title), onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextInput(stringResource(R.string.item_name_hint), vm.name, { vm.name = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput(stringResource(R.string.field_base_unit), vm.baseUnit, { vm.baseUnit = it }, Modifier.weight(1f))
                TextInput(stringResource(R.string.field_item_category), vm.category, { vm.category = it }, Modifier.weight(1f))
            }
            Text(stringResource(R.string.item_base_unit_hint), style = MaterialTheme.typography.bodySmall)
            NumberField(stringResource(R.string.field_threshold), vm.threshold, { vm.threshold = it }, suffix = vm.baseUnit)
            if (vm.itemId == null) NumberField(stringResource(R.string.item_opening_stock), vm.openingStock, { vm.openingStock = it }, suffix = vm.baseUnit)

            Text(stringResource(R.string.item_units_prices), style = MaterialTheme.typography.titleMedium)
            vm.units.forEachIndexed { i, u ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextInput(stringResource(R.string.field_unit_name), u.name, { vm.units[i] = u.copy(name = it) }, Modifier.weight(1f))
                        if (vm.units.size > 1) IconButton(onClick = { vm.units.removeAt(i) }) { Icon(Icons.Default.Delete, stringResource(R.string.action_remove)) }
                    }
                    NumberField(stringResource(R.string.field_conversion_hint, vm.baseUnit.ifBlank { "…" }), u.conversion, { vm.units[i] = u.copy(conversion = it) }, suffix = vm.baseUnit)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MoneyField(stringResource(R.string.item_buy_price), u.buy, { vm.units[i] = u.copy(buy = it) }, Modifier.weight(1f))
                        MoneyField(stringResource(R.string.item_sell_price), u.sell, { vm.units[i] = u.copy(sell = it) }, Modifier.weight(1f))
                    }
                }
            }
            OutlinedButton(onClick = { vm.units += UnitRow() }) {
                Icon(Icons.Default.Add, null); Text(stringResource(R.string.action_add_unit))
            }
            TextInput(stringResource(R.string.field_note), vm.notes, { vm.notes = it }, singleLine = false)
            vm.error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge) }
            BigButton(stringResource(R.string.action_save), { vm.save() }, icon = Icons.Default.Save)
        }
    }
}
