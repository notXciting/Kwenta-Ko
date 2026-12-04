package com.kwentako.app.ui.screens.transaction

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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import com.kwentako.app.data.local.dao.PurchaseDao
import com.kwentako.app.data.local.dao.SaleDao
import com.kwentako.app.data.local.entity.ItemUnit
import com.kwentako.app.data.local.relation.ItemWithUnits
import com.kwentako.app.data.repository.InventoryRepository
import com.kwentako.app.data.repository.PartyRepository
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.domain.usecase.LineInput
import com.kwentako.app.domain.usecase.ManagePartyUseCase
import com.kwentako.app.domain.usecase.PartyInput
import com.kwentako.app.domain.usecase.PurchaseInput
import com.kwentako.app.domain.usecase.RecordPurchaseUseCase
import com.kwentako.app.domain.usecase.RecordSaleUseCase
import com.kwentako.app.domain.usecase.SaleInput
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.ui.components.ChoiceChips
import com.kwentako.app.ui.components.DateField
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.MoneyField
import com.kwentako.app.ui.components.NumberField
import com.kwentako.app.ui.components.PickerDialog
import com.kwentako.app.ui.components.PickerField
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.TextInput
import com.kwentako.app.ui.components.UiText
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.asString
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.components.moneyInput
import com.kwentako.app.ui.components.parseQty
import com.kwentako.app.ui.components.qtyInput
import com.kwentako.app.ui.components.stockText
import com.kwentako.app.ui.components.toUiText
import com.kwentako.app.ui.components.uiText
import com.kwentako.app.ui.navigation.TxnMode
import com.kwentako.app.ui.navigation.orNull
import com.kwentako.app.util.AppClock
import com.kwentako.app.util.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

/** One line on the editor, holding exactly what the owner typed. */
data class EditorLine(val key: Long, val itemId: Long? = null, val unitId: Long? = null, val quantity: String = "1", val price: String = "") {
    val total: Long get() = Money.round((parseQty(quantity) ?: 0.0) * (Money.parse(price) ?: 0))
}

data class PartyOption(val id: Long, val name: String)

/** New/edit sale or purchase. The mode comes from the route. */
@HiltViewModel
class TransactionEditorViewModel @Inject constructor(
    handle: SavedStateHandle,
    inventory: InventoryRepository,
    partyRepo: PartyRepository,
    private val manageParty: ManagePartyUseCase,
    private val sales: RecordSaleUseCase,
    private val purchases: RecordPurchaseUseCase,
    private val saleDao: SaleDao,
    private val purchaseDao: PurchaseDao,
    private val messenger: UserMessenger,
    clock: AppClock,
) : ViewModel() {
    val mode = TxnMode.valueOf(checkNotNull(handle["mode"]))
    val editId: Long? = handle.get<Long>("id")?.orNull()
    private val keys = AtomicLong()

    val items = inventory.items().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val parties = (if (mode == TxnMode.SALE) partyRepo.customers().map { l -> l.map { PartyOption(it.id, it.name) } }
    else partyRepo.suppliers().map { l -> l.map { PartyOption(it.id, it.name) } })
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val today: LocalDate = clock.today()
    var partyId by mutableStateOf(handle.get<Long>("partyId")?.orNull())
    var date by mutableStateOf(today)
    val lines = mutableStateListOf(EditorLine(keys.incrementAndGet()))
    var deliveryFee by mutableStateOf("")
    var paidNow by mutableStateOf("")
    var dueDate by mutableStateOf<LocalDate?>(null)
    var notes by mutableStateOf("")
    var alreadyPaid by mutableStateOf(0L)
    var error by mutableStateOf<UiText?>(null)
    var savedId by mutableStateOf<Long?>(null)

    val total: Long get() = lines.sumOf { it.total } + if (mode == TxnMode.SALE) (Money.parse(deliveryFee) ?: 0) else 0
    val paid: Long get() = if (editId != null) alreadyPaid else (Money.parse(paidNow) ?: 0)
    val balance: Long get() = (total - paid).coerceAtLeast(0)

    init {
        editId?.let { id -> viewModelScope.launch { load(id) } }
    }

    private suspend fun load(id: Long) {
        val loaded = when (mode) {
            TxnMode.SALE -> saleDao.getById(id)?.let { s ->
                partyId = s.customerId; date = s.date; dueDate = s.dueDate; notes = s.notes.orEmpty()
                deliveryFee = moneyInput(s.deliveryFeeCharged); alreadyPaid = s.amountPaid
                saleDao.getLines(id).map { EditorLine(keys.incrementAndGet(), it.itemId, it.unitId, qtyInput(it.quantity), moneyInput(it.unitPrice)) }
            }
            TxnMode.PURCHASE -> purchaseDao.getById(id)?.let { p ->
                partyId = p.supplierId; date = p.date; dueDate = p.dueDate; notes = p.notes.orEmpty(); alreadyPaid = p.amountPaid
                purchaseDao.getLines(id).map { EditorLine(keys.incrementAndGet(), it.itemId, it.unitId, qtyInput(it.quantity), moneyInput(it.unitCost)) }
            }
        } ?: return
        lines.clear(); lines += loaded
    }

    fun addLine() { lines += EditorLine(keys.incrementAndGet()) }
    fun removeLine(index: Int) { lines.removeAt(index); if (lines.isEmpty()) addLine() }

    /** Picking an item selects its biggest unit and fills in its default price. */
    fun pickItem(index: Int, item: ItemWithUnits) {
        val unit = item.units.filter { !it.isArchived }.maxByOrNull { it.conversionToBaseUnit }
        lines[index] = lines[index].copy(itemId = item.item.id, unitId = unit?.id, price = unit?.let { moneyInput(defaultPrice(it)) } ?: "")
    }

    fun pickUnit(index: Int, unit: ItemUnit) {
        lines[index] = lines[index].copy(unitId = unit.id, price = moneyInput(defaultPrice(unit)))
    }

    fun updateLine(index: Int, line: EditorLine) { lines[index] = line }

    private fun defaultPrice(unit: ItemUnit) = if (mode == TxnMode.SALE) unit.defaultSellPrice else unit.defaultBuyPrice

    fun fullyPaid() { paidNow = moneyInput(total) }
    fun notPaid() { paidNow = "" }

    fun addParty(name: String) = viewModelScope.launch {
        val r = if (mode == TxnMode.SALE) manageParty.saveCustomer(null, PartyInput(name)) else manageParty.saveSupplier(null, PartyInput(name))
        (r as? SaveResult.Success)?.let { partyId = it.value }
    }

    fun save() = viewModelScope.launch {
        error = null
        val inputs = lines.filter { it.itemId != null || it.price.isNotBlank() }.map { l ->
            if (l.itemId == null || l.unitId == null) { error = uiText(R.string.error_pick_item); return@launch }
            val price = Money.parse(l.price) ?: run {
                error = ValidationError.Required(Field.PRICE).toUiText(); return@launch
            }
            LineInput(l.itemId, l.unitId, parseQty(l.quantity) ?: 0.0, price)
        }
        if (mode == TxnMode.SALE && partyId == null && balance > 0) { error = uiText(R.string.error_utang_needs_customer); return@launch }
        if (mode == TxnMode.PURCHASE && partyId == null) { error = uiText(R.string.error_pick_supplier); return@launch }
        val id = editId
        val result = when (mode) {
            TxnMode.SALE -> {
                val input = SaleInput(partyId, date, inputs, Money.parse(deliveryFee) ?: 0, dueDate.takeIf { balance > 0 }, notes)
                if (id == null) sales.create(input, paid) else sales.edit(id, input)
            }
            TxnMode.PURCHASE -> {
                val input = PurchaseInput(partyId!!, date, inputs, dueDate.takeIf { balance > 0 }, notes)
                if (id == null) purchases.create(input, paid) else purchases.edit(id, input)
            }
        }
        when (result) {
            is SaveResult.Success -> {
                messenger.show(uiText(R.string.msg_saved))
                messenger.showWarnings(result.warnings)
                savedId = result.value
            }
            is SaveResult.Invalid -> error = result.toUiText()
        }
    }
}

@Composable
fun TransactionEditorScreen(
    onBack: () -> Unit,
    onSaved: (TxnMode, Long, Boolean) -> Unit,
    onAddItem: () -> Unit,
    vm: TransactionEditorViewModel = hiltViewModel(),
) {
    LaunchedEffect(vm.savedId) { vm.savedId?.let { onSaved(vm.mode, it, vm.editId != null) } }
    val items by vm.items.collectAsStateWithLifecycle()
    val parties by vm.parties.collectAsStateWithLifecycle()
    val itemsById = items.associateBy { it.item.id }
    val isSale = vm.mode == TxnMode.SALE
    var partyPicker by rememberSaveable { mutableStateOf(false) }
    var itemPickerFor by rememberSaveable { mutableStateOf<Int?>(null) }

    val title = when {
        isSale && vm.editId == null -> R.string.sale_new_title
        isSale -> R.string.sale_edit_title
        vm.editId == null -> R.string.purchase_new_title
        else -> R.string.purchase_edit_title
    }
    Scaffold(topBar = { KTopBar(stringResource(title), onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PickerField(
                label = stringResource(if (isSale) R.string.field_customer else R.string.field_supplier),
                value = parties.firstOrNull { it.id == vm.partyId }?.name,
                placeholder = stringResource(if (isSale) R.string.walk_in_customer else R.string.pick_supplier),
                onClick = { partyPicker = true },
            )
            DateField(stringResource(R.string.field_date), vm.date, { vm.date = it })

            if (items.isEmpty()) {
                SectionCard {
                    Text(stringResource(R.string.editor_no_items), style = MaterialTheme.typography.bodyLarge)
                    BigButton(stringResource(R.string.action_add_item), onAddItem, icon = Icons.Default.Add)
                }
            }

            vm.lines.forEachIndexed { index, line ->
                val item = line.itemId?.let(itemsById::get)
                val units = item?.units?.filter { !it.isArchived }.orEmpty()
                val unit = units.firstOrNull { it.id == line.unitId }
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PickerField(stringResource(R.string.field_item), item?.item?.name, stringResource(R.string.pick_item), { itemPickerFor = index }, Modifier.weight(1f))
                        IconButton(onClick = { vm.removeLine(index) }) { Icon(Icons.Default.Delete, stringResource(R.string.action_remove)) }
                    }
                    if (item != null) Text(stringResource(R.string.in_stock, stockText(item.item, units)), style = MaterialTheme.typography.bodySmall)
                    if (units.size > 1) ChoiceChips(units, unit, { it.unitName }, { vm.pickUnit(index, it) })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(stringResource(R.string.field_quantity), line.quantity, { vm.updateLine(index, line.copy(quantity = it)) }, Modifier.weight(1f))
                        MoneyField(
                            stringResource(if (isSale) R.string.field_price_each else R.string.field_cost_each), line.price,
                            { vm.updateLine(index, line.copy(price = it)) }, Modifier.weight(1.3f),
                        )
                    }
                    InfoRow(stringResource(R.string.line_total), money(line.total), bold = true)
                    if (isSale && item != null && unit != null) ProfitHint(item, unit, Money.parse(line.price))
                }
            }
            OutlinedButton(onClick = vm::addLine) { Icon(Icons.Default.Add, null); Text(stringResource(R.string.action_add_line)) }

            if (isSale) MoneyField(stringResource(R.string.field_delivery_fee), vm.deliveryFee, { vm.deliveryFee = it })

            SectionCard {
                InfoRow(stringResource(R.string.total), money(vm.total), bold = true)
                if (vm.editId == null) {
                    MoneyField(stringResource(R.string.field_amount_paid_now), vm.paidNow, { vm.paidNow = it })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BigButton(stringResource(R.string.action_fully_paid), vm::fullyPaid, Modifier.weight(1f))
                        BigButton(
                            stringResource(if (isSale) R.string.status_utang else R.string.status_unpaid), vm::notPaid, Modifier.weight(1f),
                            container = MaterialTheme.colorScheme.errorContainer, content = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                } else {
                    InfoRow(stringResource(R.string.already_paid), money(vm.alreadyPaid))
                    Text(stringResource(R.string.editor_payments_hint), style = MaterialTheme.typography.bodySmall)
                }
                InfoRow(
                    stringResource(R.string.balance), money(vm.balance), bold = true,
                    valueColor = if (vm.balance > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            if (vm.balance > 0) DateField(stringResource(R.string.field_due_date), vm.dueDate, { vm.dueDate = it }, onClear = { vm.dueDate = null })
            TextInput(stringResource(R.string.field_note), vm.notes, { vm.notes = it }, singleLine = false)
            vm.error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold) }
            BigButton(stringResource(R.string.action_save), { vm.save() }, icon = Icons.Default.Save)
        }
    }

    if (partyPicker) PickerDialog(
        title = stringResource(if (isSale) R.string.field_customer else R.string.field_supplier),
        options = parties,
        label = { it.name },
        onPick = { vm.partyId = it.id },
        onDismiss = { partyPicker = false },
        extraOption = if (isSale) stringResource(R.string.walk_in_customer) else null,
        onExtra = if (isSale) ({ vm.partyId = null }) else null,
        onAddNew = { vm.addParty(it) },
    )
    itemPickerFor?.let { index ->
        PickerDialog(
            title = stringResource(R.string.pick_item),
            options = items,
            label = { it.item.name },
            sublabel = { stockText(it.item, it.units) },
            onPick = { vm.pickItem(index, it) },
            onDismiss = { itemPickerFor = null },
        )
    }
}

/** "Cost ₱2,500.00 · Profit ₱250.00 (9%)" under a sale line. */
@Composable
private fun ProfitHint(item: ItemWithUnits, unit: ItemUnit, price: Long?) {
    if (item.item.averageCost <= 0 || price == null || price <= 0) return
    val cost = Math.round(item.item.averageCost * unit.conversionToBaseUnit)
    val profit = price - cost
    val pct = (profit * 100.0 / price).toInt()
    Text(
        stringResource(R.string.profit_hint, money(cost), money(profit), pct),
        style = MaterialTheme.typography.bodyMedium,
        color = if (profit < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
    )
}
