package com.kwentako.app.ui.screens.expense

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.kwentako.app.data.local.dao.ExpenseDao
import com.kwentako.app.data.local.dao.ExpenseCategoryDao
import com.kwentako.app.data.local.dao.ListingDao
import com.kwentako.app.data.local.entity.DefaultCategory
import com.kwentako.app.ui.components.PickerDialog
import com.kwentako.app.ui.components.PickerField
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import com.kwentako.app.data.local.entity.PaymentMethod
import com.kwentako.app.data.local.entity.RecurringInterval
import com.kwentako.app.data.local.relation.ExpenseNameSuggestion
import com.kwentako.app.data.repository.ExpenseRepository
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.usecase.AddExpenseUseCase
import com.kwentako.app.domain.usecase.ExpenseInput
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.ui.components.ChoiceChips
import com.kwentako.app.ui.components.DateField
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.MoneyField
import com.kwentako.app.ui.components.TextInput
import com.kwentako.app.ui.components.UiText
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.asString
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.components.moneyInput
import com.kwentako.app.ui.components.toUiText
import com.kwentako.app.ui.components.uiText
import com.kwentako.app.ui.navigation.orNull
import com.kwentako.app.util.AppClock
import com.kwentako.app.util.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.kwentako.app.util.ReceiptStorage
import com.kwentako.app.ui.components.display

@HiltViewModel
class ExpenseEditorViewModel @Inject constructor(
    handle: SavedStateHandle,
    repo: ExpenseRepository,
    private val expenseDao: ExpenseDao,
    private val addExpense: AddExpenseUseCase,
    private val messenger: UserMessenger,
    private val receipts: ReceiptStorage,
    listing: ListingDao,
    private val categoryDao: ExpenseCategoryDao,
    clock: AppClock,
) : ViewModel() {
    val editId: Long? = handle.get<Long>("id")?.orNull()
    val categories = repo.activeCategories().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Optional link: the sale this cost delivered, or the purchase it picked up. */
    var saleId by mutableStateOf(handle.get<Long>("saleId")?.orNull())
        private set
    var purchaseId by mutableStateOf(handle.get<Long>("purchaseId")?.orNull())
        private set
    private val recent = clock.today().minusDays(60) to clock.today()
    val recentSales = listing.sales(recent.first, recent.second, null, null, null, "")
        .map { l -> l.map { LinkOption(it.id, it.customerName, it.date, it.totalAmount) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recentPurchases = listing.purchases(recent.first, recent.second, null, null, null, "")
        .map { l -> l.map { LinkOption(it.id, it.supplierName, it.date, it.totalAmount) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var name by mutableStateOf("")
        private set
    var amount by mutableStateOf("")
    var categoryId by mutableStateOf<Long?>(null)
    var newCategory by mutableStateOf<String?>(null) // non-null while typing a new category
    var date by mutableStateOf(clock.today())
    var note by mutableStateOf("")
    var paymentMethod by mutableStateOf<PaymentMethod?>(null)
    var receiptUri by mutableStateOf<String?>(null)
    var recurring by mutableStateOf(false)
    var interval by mutableStateOf(RecurringInterval.MONTHLY)
    var suggestions by mutableStateOf<List<ExpenseNameSuggestion>>(emptyList())
        private set
    var error by mutableStateOf<UiText?>(null)
    var done by mutableStateOf(false)
    private var suggestJob: Job? = null

    init {
        val id = editId
        val copyFrom = handle.get<Long>("copyFrom")?.orNull()
        if (id == null && copyFrom != null) viewModelScope.launch {
            // "Rent is due. Add it?" — pre-fill from last time; the owner checks and taps Save.
            expenseDao.getById(copyFrom)?.let { e ->
                name = e.name; amount = moneyInput(e.amount); categoryId = e.categoryId; note = e.note.orEmpty()
                paymentMethod = e.paymentMethod; recurring = e.isRecurring; interval = e.recurringInterval ?: RecurringInterval.MONTHLY
            }
        } else if (id == null) {
            refreshSuggestions()
            // Opened from a sale/purchase ("Add delivery cost"): most often it is gas.
            if (saleId != null || purchaseId != null) viewModelScope.launch {
                categoryDao.getBySystemKey(DefaultCategory.GAS.name)?.takeIf { !it.isArchived }?.let { gas ->
                    categoryId = gas.id
                    if (name.isBlank()) name = gas.name
                }
            }
        } else viewModelScope.launch {
            val e = expenseDao.getById(id) ?: return@launch
            name = e.name; amount = moneyInput(e.amount); categoryId = e.categoryId; date = e.date; note = e.note.orEmpty()
            paymentMethod = e.paymentMethod; receiptUri = e.receiptPhotoUri; recurring = e.isRecurring
            interval = e.recurringInterval ?: RecurringInterval.MONTHLY; saleId = e.saleId; purchaseId = e.purchaseId
        }
    }

    /** Typing a name shows matching earlier names; an exact match fills in its category. */
    fun onNameChange(value: String) {
        name = value
        refreshSuggestions()
    }

    private fun refreshSuggestions() {
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            delay(150)
            val list = addExpense.suggestions(name)
            suggestions = list.filterNot { it.name.equals(name.trim(), ignoreCase = true) }.take(6)
            if (categoryId == null && newCategory == null) {
                list.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }?.let { categoryId = it.categoryId }
            }
        }
    }

    fun applySuggestion(s: ExpenseNameSuggestion) {
        name = s.name
        categoryId = s.categoryId
        newCategory = null
        if (amount.isBlank()) amount = moneyInput(s.amount)
        suggestions = emptyList()
    }

    fun pickCategory(id: Long) { categoryId = id; newCategory = null }
    fun startNewCategory() { categoryId = null; newCategory = "" }

    /** Copies the picked photo into app storage so it survives even if the original is deleted. */
    fun attachReceipt(uri: Uri) = viewModelScope.launch { receiptUri = receipts.save(uri) }

    /** Links to a sale (delivery) or a purchase (pickup); at most one of them. */
    fun linkSale(id: Long?) { saleId = id; if (id != null) purchaseId = null }
    fun linkPurchase(id: Long?) { purchaseId = id; if (id != null) saleId = null }

    fun save() = viewModelScope.launch {
        error = null
        val input = ExpenseInput(
            name = name, amount = Money.parse(amount) ?: 0, date = date,
            categoryId = categoryId.takeIf { newCategory == null }, newCategoryName = newCategory,
            note = note, paymentMethod = paymentMethod, receiptPhotoUri = receiptUri,
            saleId = saleId, purchaseId = purchaseId,
            isRecurring = recurring, recurringInterval = if (recurring) interval else null,
        )
        val id = editId
        when (val r = if (id == null) addExpense.create(input) else addExpense.edit(id, input)) {
            is SaveResult.Success -> { messenger.show(uiText(R.string.msg_expense_saved, Money.format(input.amount))); done = true }
            is SaveResult.Invalid -> error = r.toUiText()
        }
    }

    fun delete() = viewModelScope.launch {
        val id = editId ?: return@launch
        if (addExpense.delete(id) is SaveResult.Success) {
            messenger.showUndo(uiText(R.string.msg_expense_deleted)) { addExpense.restore(id) }
            done = true
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseEditorScreen(onBack: () -> Unit, onSaved: () -> Unit, onManageCategories: () -> Unit, vm: ExpenseEditorViewModel = hiltViewModel()) {
    LaunchedEffect(vm.done) { if (vm.done) onSaved() }
    val categories by vm.categories.collectAsStateWithLifecycle()
    var more by rememberSaveable { mutableStateOf(vm.editId != null || vm.saleId != null || vm.purchaseId != null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::attachReceipt) }

    Scaffold(
        topBar = {
            KTopBar(stringResource(if (vm.editId == null) R.string.expense_new_title else R.string.expense_edit_title), onBack) {
                if (vm.editId != null) IconButton(onClick = vm::delete) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextInput(stringResource(R.string.expense_name_hint), vm.name, vm::onNameChange)
            if (vm.suggestions.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.suggestions.forEach { s ->
                        AssistChip(
                            onClick = { vm.applySuggestion(s) },
                            leadingIcon = { Icon(Icons.Default.History, null) },
                            label = { Text("${s.name} · ${money(s.amount)}", style = MaterialTheme.typography.labelLarge) },
                        )
                    }
                }
            }
            MoneyField(stringResource(R.string.field_amount), vm.amount, { vm.amount = it })

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.field_category), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onManageCategories) { Text(stringResource(R.string.action_manage)) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                categories.forEach { c ->
                    FilterChip(
                        selected = c.id == vm.categoryId && vm.newCategory == null,
                        onClick = { vm.pickCategory(c.id) },
                        label = { Text(c.name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 8.dp)) },
                    )
                }
                FilterChip(
                    selected = vm.newCategory != null,
                    onClick = vm::startNewCategory,
                    leadingIcon = { Icon(Icons.Default.Add, null) },
                    label = { Text(stringResource(R.string.new_category), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 8.dp)) },
                )
            }
            vm.newCategory?.let { typed ->
                TextInput(stringResource(R.string.new_category_name), typed, { vm.newCategory = it })
            }
            DateField(stringResource(R.string.field_date), vm.date, { vm.date = it })

            OutlinedButton(onClick = { more = !more }) {
                Icon(if (more) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                Text(stringResource(R.string.more_options))
            }
            if (more) {
                TextInput(stringResource(R.string.field_note), vm.note, { vm.note = it }, singleLine = false)
                Text(stringResource(R.string.field_payment_method), style = MaterialTheme.typography.titleSmall)
                ChoiceChips(PaymentMethod.entries, vm.paymentMethod, { stringResource(it.label()) }, { vm.paymentMethod = if (vm.paymentMethod == it) null else it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.expense_repeats), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(vm.recurring, { vm.recurring = it })
                }
                if (vm.recurring) ChoiceChips(RecurringInterval.entries, vm.interval, { stringResource(it.label()) }, { vm.interval = it })
                LinkSection(vm)
                OutlinedButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Default.PhotoCamera, null)
                    Text(stringResource(if (vm.receiptUri == null) R.string.attach_receipt else R.string.receipt_attached))
                }
                if (vm.receiptUri != null) TextButton(onClick = { vm.receiptUri = null }) { Text(stringResource(R.string.remove_receipt)) }
            }
            vm.error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold) }
            BigButton(stringResource(R.string.action_save), { vm.save() }, icon = Icons.Default.Save)
        }
    }
}

fun PaymentMethod.label(): Int = when (this) {
    PaymentMethod.CASH -> R.string.payment_cash
    PaymentMethod.GCASH -> R.string.payment_gcash
    PaymentMethod.OTHER -> R.string.payment_other
}

fun RecurringInterval.label(): Int = when (this) {
    RecurringInterval.WEEKLY -> R.string.interval_weekly
    RecurringInterval.MONTHLY -> R.string.interval_monthly
}

/** A recent sale or purchase an expense can be linked to. */
data class LinkOption(val id: Long, val partyName: String?, val date: LocalDate, val total: Long)

private enum class LinkKind { NONE, DELIVERY, PICKUP }

/** "Was this for a delivery or a pickup?" — optional; links the cost to that sale or purchase. */
@Composable
private fun LinkSection(vm: ExpenseEditorViewModel) {
    val sales by vm.recentSales.collectAsStateWithLifecycle()
    val purchases by vm.recentPurchases.collectAsStateWithLifecycle()
    var kind by rememberSaveable { mutableStateOf(LinkKind.NONE) }
    LaunchedEffect(vm.saleId, vm.purchaseId) {
        kind = when { vm.saleId != null -> LinkKind.DELIVERY; vm.purchaseId != null -> LinkKind.PICKUP; else -> kind }
    }
    var picker by rememberSaveable { mutableStateOf(false) }
    val walkIn = stringResource(R.string.walk_in_customer)
    fun label(o: LinkOption) = "${o.partyName ?: walkIn} · ${o.date.display()}"

    Text(stringResource(R.string.expense_link_title), style = MaterialTheme.typography.titleSmall)
    ChoiceChips(LinkKind.entries, kind, { k ->
        stringResource(when (k) { LinkKind.NONE -> R.string.expense_link_none; LinkKind.DELIVERY -> R.string.expense_link_delivery; LinkKind.PICKUP -> R.string.expense_link_pickup })
    }, { k ->
        kind = k
        if (k != LinkKind.DELIVERY) vm.linkSale(null)
        if (k != LinkKind.PICKUP) vm.linkPurchase(null)
    })
    val options = if (kind == LinkKind.DELIVERY) sales else purchases
    val chosen = options.firstOrNull { it.id == (if (kind == LinkKind.DELIVERY) vm.saleId else vm.purchaseId) }
    if (kind != LinkKind.NONE) {
        PickerField(
            stringResource(if (kind == LinkKind.DELIVERY) R.string.expense_link_which_sale else R.string.expense_link_which_purchase),
            chosen?.let(::label), stringResource(R.string.expense_link_choose), { picker = true },
        )
    }
    if (picker) PickerDialog(
        title = stringResource(if (kind == LinkKind.DELIVERY) R.string.expense_link_which_sale else R.string.expense_link_which_purchase),
        options = options,
        label = ::label,
        sublabel = { money(it.total) },
        onPick = { if (kind == LinkKind.DELIVERY) vm.linkSale(it.id) else vm.linkPurchase(it.id) },
        onDismiss = { picker = false },
    )
}
