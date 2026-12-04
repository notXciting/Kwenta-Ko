package com.kwentako.app.ui.screens.party

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.local.dao.CustomerDao
import com.kwentako.app.data.local.dao.ListingDao
import com.kwentako.app.data.local.dao.SupplierDao
import com.kwentako.app.data.repository.PartyRepository
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.usecase.AddPaymentUseCase
import com.kwentako.app.domain.usecase.ManagePartyUseCase
import com.kwentako.app.domain.usecase.PartyInput
import com.kwentako.app.domain.usecase.RemovalOutcome
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.ui.components.PaymentReminderMessage
import com.kwentako.app.ui.components.sendSms
import com.kwentako.app.ui.components.shareText
import com.kwentako.app.data.repository.SettingsRepository
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.Sms
import com.kwentako.app.ui.components.ConfirmDialog
import com.kwentako.app.ui.components.EmptyState
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.PaymentDialog
import com.kwentako.app.ui.components.PaymentTarget
import com.kwentako.app.ui.components.PurchaseStatusBadge
import com.kwentako.app.ui.components.RangePreset
import com.kwentako.app.ui.components.SaleStatusBadge
import com.kwentako.app.ui.components.SearchField
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.StatusBadge
import com.kwentako.app.ui.components.TextInput
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.components.toUiText
import com.kwentako.app.ui.components.uiText
import com.kwentako.app.ui.navigation.PartyKind
import com.kwentako.app.ui.navigation.TxnMode
import com.kwentako.app.util.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** A customer or supplier with their balance, for lists. */
data class PartyRow(val id: Long, val name: String, val phone: String?, val address: String?, val notes: String?, val outstanding: Long, val dueDate: LocalDate?)

// ------------------------------------------------------------------------------------------
// List
// ------------------------------------------------------------------------------------------

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PartyListViewModel @Inject constructor(
    handle: SavedStateHandle,
    repo: PartyRepository,
    private val manage: ManagePartyUseCase,
    private val messenger: UserMessenger,
) : ViewModel() {
    val kind = PartyKind.valueOf(checkNotNull(handle["kind"]))
    val query = MutableStateFlow("")

    val rows: Flow<List<PartyRow>> = query.flatMapLatest { q ->
        when (kind) {
            PartyKind.CUSTOMER -> combine(repo.customers(q.trim()), repo.customerBalances()) { list, balances ->
                val byId = balances.associateBy { it.customerId }
                list.map { PartyRow(it.id, it.name, it.phone, it.address, it.notes, byId[it.id]?.outstanding ?: 0, byId[it.id]?.earliestDueDate) }
            }
            PartyKind.SUPPLIER -> combine(repo.suppliers(q.trim()), repo.supplierBalances()) { list, balances ->
                val byId = balances.associateBy { it.supplierId }
                list.map { PartyRow(it.id, it.name, it.phone, it.address, it.notes, byId[it.id]?.outstanding ?: 0, byId[it.id]?.earliestDueDate) }
            }
        }
    }
    val state = rows.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun add(input: PartyInput, onDone: () -> Unit) = viewModelScope.launch {
        val r = if (kind == PartyKind.CUSTOMER) manage.saveCustomer(null, input) else manage.saveSupplier(null, input)
        when (r) {
            is SaveResult.Success -> { messenger.show(uiText(R.string.msg_saved)); onDone() }
            is SaveResult.Invalid -> messenger.show(r.toUiText())
        }
    }
}

@Composable
fun PartyListScreen(onBack: () -> Unit, onOpen: (PartyKind, Long) -> Unit, vm: PartyListViewModel = hiltViewModel()) {
    val rows by vm.state.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    val isCustomer = vm.kind == PartyKind.CUSTOMER
    Scaffold(
        topBar = { KTopBar(stringResource(if (isCustomer) R.string.customers_title else R.string.suppliers_title), onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.Add, null) },
                text = { Text(stringResource(if (isCustomer) R.string.action_add_customer else R.string.action_add_supplier)) })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            SearchField(query, { vm.query.value = it }, Modifier.padding(vertical = 8.dp))
            val list = rows ?: return@Column
            if (list.isEmpty()) EmptyState(
                Icons.Default.People,
                stringResource(if (query.isNotBlank()) R.string.search_no_results else if (isCustomer) R.string.customers_empty_title else R.string.suppliers_empty_title),
                stringResource(if (isCustomer) R.string.customers_empty_hint else R.string.suppliers_empty_hint),
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.id }) { row ->
                    SectionCard(modifier = Modifier.animateItem(fadeInSpec = null), onClick = { onOpen(vm.kind, row.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(row.name, style = MaterialTheme.typography.titleLarge)
                                row.phone?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }
                            if (row.outstanding > 0) StatusBadge(money(row.outstanding), if (isCustomer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
    if (adding) PartyDialog(stringResource(if (isCustomer) R.string.action_add_customer else R.string.action_add_supplier), null, { adding = false }) { input ->
        vm.add(input) { adding = false }
    }
}

@Composable
fun PartyDialog(title: String, initial: PartyRow?, onDismiss: () -> Unit, onSave: (PartyInput) -> Unit) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var phone by remember { mutableStateOf(initial?.phone.orEmpty()) }
    var address by remember { mutableStateOf(initial?.address.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput(stringResource(R.string.field_name), name, { name = it })
                TextInput(stringResource(R.string.field_phone), phone, { phone = it }, keyboardType = KeyboardType.Phone)
                TextInput(stringResource(R.string.field_address), address, { address = it })
                TextInput(stringResource(R.string.field_note), notes, { notes = it })
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(PartyInput(name, phone, address, notes)) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

// ------------------------------------------------------------------------------------------
// Detail
// ------------------------------------------------------------------------------------------

data class PartyTxn(val mode: TxnMode, val id: Long, val date: LocalDate, val total: Long, val balance: Long, val dueDate: LocalDate?,
                    val saleStatus: com.kwentako.app.data.local.entity.SaleStatus? = null,
                    val purchaseStatus: com.kwentako.app.data.local.entity.PurchaseStatus? = null)

@HiltViewModel
class PartyDetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    repo: PartyRepository,
    listing: ListingDao,
    private val customerDao: CustomerDao,
    private val supplierDao: SupplierDao,
    private val manage: ManagePartyUseCase,
    private val payments: AddPaymentUseCase,
    private val messenger: UserMessenger,
    settings: SettingsRepository,
    clock: AppClock,
) : ViewModel() {
    val kind = PartyKind.valueOf(checkNotNull(handle["kind"]))
    val id: Long = checkNotNull(handle["id"])
    val businessName = settings.settings.map { it.businessName }.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val today: LocalDate = clock.today()
    private val all = RangePreset.ALL.range(today)

    val party = when (kind) {
        PartyKind.CUSTOMER -> combine(repo.customers(), repo.customerBalances()) { list, b ->
            val c = list.firstOrNull { it.id == id } ?: customerDao.getById(id) ?: return@combine null
            val bal = b.firstOrNull { it.customerId == id }
            PartyRow(c.id, c.name, c.phone, c.address, c.notes, bal?.outstanding ?: 0, bal?.earliestDueDate)
        }
        PartyKind.SUPPLIER -> combine(repo.suppliers(), repo.supplierBalances()) { list, b ->
            val s = list.firstOrNull { it.id == id } ?: supplierDao.getById(id) ?: return@combine null
            val bal = b.firstOrNull { it.supplierId == id }
            PartyRow(s.id, s.name, s.phone, s.address, s.notes, bal?.outstanding ?: 0, bal?.earliestDueDate)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val txns = when (kind) {
        PartyKind.CUSTOMER -> listing.sales(all.first, all.second, id, null, null, "").map { l ->
            l.map { PartyTxn(TxnMode.SALE, it.id, it.date, it.totalAmount, it.balance, it.dueDate, saleStatus = it.status) }
        }
        PartyKind.SUPPLIER -> listing.purchases(all.first, all.second, id, null, null, "").map { l ->
            l.map { PartyTxn(TxnMode.PURCHASE, it.id, it.date, it.totalAmount, it.balance, it.dueDate, purchaseStatus = it.status) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val paymentHistory = (if (kind == PartyKind.CUSTOMER) repo.customerPayments(id) else repo.supplierPayments(id))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "Receive Payment"/"Pay Supplier": to one transaction, or oldest-first when [targetId] is null. */
    fun pay(amount: Long, date: LocalDate, note: String, targetId: Long?, onDone: () -> Unit) = viewModelScope.launch {
        val r: SaveResult<*> = when (kind) {
            PartyKind.CUSTOMER -> if (targetId != null) payments.receiveForSale(targetId, amount, date, note) else payments.receiveFromCustomer(id, amount, date, note)
            PartyKind.SUPPLIER -> if (targetId != null) payments.payForPurchase(targetId, amount, date, note) else payments.payToSupplier(id, amount, date, note)
        }
        when (r) {
            is SaveResult.Success -> { messenger.show(uiText(R.string.msg_payment_saved)); onDone() }
            is SaveResult.Invalid -> messenger.show(r.toUiText())
        }
    }

    fun save(input: PartyInput, onDone: () -> Unit) = viewModelScope.launch {
        val r = if (kind == PartyKind.CUSTOMER) manage.saveCustomer(id, input) else manage.saveSupplier(id, input)
        if (r is SaveResult.Invalid) messenger.show(r.toUiText()) else onDone()
    }

    /** Deletes when there is no history, otherwise archives (with undo). */
    fun remove(onDone: () -> Unit) = viewModelScope.launch {
        val r = if (kind == PartyKind.CUSTOMER) manage.removeCustomer(id) else manage.removeSupplier(id)
        when ((r as? SaveResult.Success)?.value) {
            RemovalOutcome.DELETED -> messenger.show(uiText(R.string.msg_deleted))
            RemovalOutcome.ARCHIVED -> messenger.showUndo(uiText(R.string.msg_party_archived)) {
                when (kind) {
                    PartyKind.CUSTOMER -> customerDao.getById(id)?.let { customerDao.update(it.copy(isArchived = false)) }
                    PartyKind.SUPPLIER -> supplierDao.getById(id)?.let { supplierDao.update(it.copy(isArchived = false)) }
                }
            }
            null -> return@launch
        }
        onDone()
    }
}

@Composable
fun PartyDetailScreen(
    onBack: () -> Unit,
    onOpenTxn: (TxnMode, Long) -> Unit,
    onNewTxn: (TxnMode, Long) -> Unit,
    vm: PartyDetailViewModel = hiltViewModel(),
) {
    val p by vm.party.collectAsStateWithLifecycle()
    val txns by vm.txns.collectAsStateWithLifecycle()
    val history by vm.paymentHistory.collectAsStateWithLifecycle()
    var paying by rememberSaveable { mutableStateOf(false) }
    var reminding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val businessName by vm.businessName.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val isCustomer = vm.kind == PartyKind.CUSTOMER
    val mode = if (isCustomer) TxnMode.SALE else TxnMode.PURCHASE
    Scaffold(
        topBar = {
            KTopBar(p?.name ?: "", onBack) {
                IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, stringResource(R.string.action_edit)) }
                IconButton(onClick = { confirmRemove = true }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
            }
        },
    ) { padding ->
        val row = p ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard {
                    Text(stringResource(if (isCustomer) R.string.party_owes_you else R.string.party_you_owe), style = MaterialTheme.typography.bodyLarge)
                    Text(money(row.outstanding), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                        color = if (row.outstanding == 0L) MaterialTheme.colorScheme.primary else if (isCustomer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    row.dueDate?.let { InfoRow(stringResource(R.string.field_due_date), it.display(),
                        valueColor = if (!it.isAfter(vm.today)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
                    InfoRow(stringResource(if (isCustomer) R.string.party_total_bought else R.string.party_total_purchased), money(txns.sumOf { it.total }))
                    InfoRow(stringResource(R.string.party_total_paid), money(txns.sumOf { it.total - it.balance }))
                    row.phone?.let { InfoRow(stringResource(R.string.field_phone), it) }
                    row.address?.let { InfoRow(stringResource(R.string.field_address), it) }
                }
            }
            if (row.outstanding > 0) item {
                BigButton(stringResource(if (isCustomer) R.string.action_receive_payment else R.string.action_pay_supplier), { paying = true }, icon = Icons.Default.Payments)
            }
            if (row.outstanding > 0 && isCustomer) item {
                BigButton(
                    stringResource(R.string.action_send_reminder), {
                        val text = PaymentReminderMessage.build(context, businessName, row.name, row.outstanding, row.dueDate)
                        if (row.phone.isNullOrBlank()) context.shareText(text, context.getString(R.string.action_send_reminder)) else reminding = true
                    },
                    icon = Icons.Default.Sms,
                    container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            item {
                BigButton(
                    stringResource(if (isCustomer) R.string.action_new_sale else R.string.action_new_purchase), { onNewTxn(mode, vm.id) },
                    icon = if (isCustomer) Icons.Default.PointOfSale else Icons.Default.ShoppingCart,
                    container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            item { Text(stringResource(R.string.transactions_title), style = MaterialTheme.typography.titleMedium) }
            if (txns.isEmpty()) item { Text(stringResource(R.string.party_no_txns), style = MaterialTheme.typography.bodyLarge) }
            items(txns, key = { it.id }) { t ->
                SectionCard(modifier = Modifier.animateItem(fadeInSpec = null), onClick = { onOpenTxn(t.mode, t.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.date.display(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        t.saleStatus?.let { SaleStatusBadge(it) }
                        t.purchaseStatus?.let { PurchaseStatusBadge(it) }
                    }
                    InfoRow(stringResource(R.string.total), money(t.total))
                    if (t.balance > 0) InfoRow(stringResource(R.string.balance), money(t.balance), valueColor = MaterialTheme.colorScheme.error)
                }
            }
            if (history.isNotEmpty()) item {
                SectionCard(title = stringResource(R.string.payment_history)) {
                    history.forEach { InfoRow(it.date.display() + (it.note?.let { n -> " · $n" } ?: ""), money(it.amount)) }
                }
            }
        }
        if (paying) {
            val open = txns.filter { it.balance > 0 }.sortedBy { it.date }
            PaymentDialog(
                title = stringResource(if (isCustomer) R.string.action_receive_payment else R.string.action_pay_supplier),
                balance = row.outstanding,
                today = vm.today,
                targets = open.map { PaymentTarget(it.id, it.date.display(), it.balance) },
                onDismiss = { paying = false },
                onSave = { amount, date, note, target -> vm.pay(amount, date, note, target) { paying = false } },
            )
        }
        if (reminding) {
            val text = PaymentReminderMessage.build(context, businessName, row.name, row.outstanding, row.dueDate)
            AlertDialog(
                onDismissRequest = { reminding = false },
                title = { Text(stringResource(R.string.action_send_reminder)) },
                text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
                confirmButton = {
                    TextButton(onClick = {
                        reminding = false
                        if (!context.sendSms(row.phone.orEmpty(), text)) context.shareText(text, context.getString(R.string.action_send_reminder))
                    }) { Text(stringResource(R.string.reminder_via_sms)) }
                },
                dismissButton = {
                    TextButton(onClick = { reminding = false; context.shareText(text, context.getString(R.string.action_send_reminder)) }) {
                        Text(stringResource(R.string.reminder_via_other))
                    }
                },
            )
        }
        if (editing) PartyDialog(stringResource(R.string.action_edit), row, { editing = false }) { input -> vm.save(input) { editing = false } }
    }
    if (confirmRemove) ConfirmDialog(
        stringResource(R.string.action_delete), stringResource(R.string.party_remove_confirm), stringResource(R.string.action_delete),
        onConfirm = { vm.remove(onBack) }, onDismiss = { confirmRemove = false },
    )
}
