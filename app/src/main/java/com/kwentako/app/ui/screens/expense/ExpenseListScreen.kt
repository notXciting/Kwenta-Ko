package com.kwentako.app.ui.screens.expense

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.filled.Wallet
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.local.relation.CategoryTotal
import com.kwentako.app.data.local.relation.ExpenseNameTotal
import com.kwentako.app.data.repository.ExpenseRepository
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.usecase.AddExpenseUseCase
import com.kwentako.app.ui.components.ChoiceChips
import com.kwentako.app.ui.components.EmptyState
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.RangePreset
import com.kwentako.app.ui.components.SearchField
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.components.uiText
import com.kwentako.app.util.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ExpenseFilter(val range: RangePreset = RangePreset.THIS_MONTH, val categoryId: Long? = null, val linkedOnly: Boolean = false, val query: String = "")

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExpenseListViewModel @Inject constructor(
    private val repo: ExpenseRepository,
    private val addExpense: AddExpenseUseCase,
    private val messenger: UserMessenger,
    private val clock: AppClock,
) : ViewModel() {
    val filter = MutableStateFlow(ExpenseFilter())

    val categories = repo.allCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val expenses = filter.flatMapLatest { f ->
        val (from, to) = f.range.range(clock.today())
        repo.expenses(from, to, f.categoryId, f.linkedOnly, f.query.trim())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val totals = filter.flatMapLatest { f ->
        val (from, to) = f.range.range(clock.today())
        repo.categoryTotals(from, to)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Drill-down: the named expenses inside the tapped category. */
    var drillDown by mutableStateOf<Pair<CategoryTotal, List<ExpenseNameTotal>>?>(null)
        private set

    fun openCategory(total: CategoryTotal) = viewModelScope.launch {
        val (from, to) = filter.value.range.range(clock.today())
        drillDown = total to repo.namesInCategory(total.categoryId, from, to)
    }
    fun closeDrillDown() { drillDown = null }

    fun update(t: (ExpenseFilter) -> ExpenseFilter) { filter.value = t(filter.value) }

    fun delete(id: Long) = viewModelScope.launch {
        if (addExpense.delete(id) is SaveResult.Success) messenger.showUndo(uiText(R.string.msg_expense_deleted)) { addExpense.restore(id) }
    }
}

@Composable
fun ExpenseListScreen(
    onOpen: (Long) -> Unit,
    onAdd: () -> Unit,
    onBack: (() -> Unit)? = null,
    vm: ExpenseListViewModel = hiltViewModel(),
) {

    val f by vm.filter.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val totals by vm.totals.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { KTopBar(stringResource(R.string.expenses_title), onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Default.Add, null) }, text = { Text(stringResource(R.string.action_add_expense)) })
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SearchField(f.query, { q -> vm.update { it.copy(query = q) } }) }
            item { ChoiceChips(RangePreset.entries, f.range, { stringResource(it.label) }, { r -> vm.update { it.copy(range = r) } }) }
            item {
                val all: Long? = null
                ChoiceChips(listOf(all) + categories.map { it.id }, f.categoryId, { id ->
                    if (id == null) stringResource(R.string.filter_all) else categories.firstOrNull { it.id == id }?.name.orEmpty()
                }, { id -> vm.update { it.copy(categoryId = id) } })
            }
            item {
                FilterChip(
                    selected = f.linkedOnly,
                    onClick = { vm.update { it.copy(linkedOnly = !it.linkedOnly) } },
                    leadingIcon = { Icon(Icons.Default.LocalShipping, null) },
                    label = { Text(stringResource(R.string.filter_delivery_pickup), style = MaterialTheme.typography.labelLarge) },
                )
            }
            if (totals.isNotEmpty()) item {
                SectionCard(title = stringResource(R.string.expenses_by_category)) {
                    totals.forEach { t ->
                        TextButton(onClick = { vm.openCategory(t) }) {
                            InfoRow(t.categoryName + if (t.isArchived) " " + stringResource(R.string.archived_suffix) else "", money(t.total))
                        }
                    }
                    InfoRow(stringResource(R.string.total), money(totals.sumOf { it.total }), bold = true)
                    Text(stringResource(R.string.expenses_tap_category), style = MaterialTheme.typography.bodySmall)
                }
            }
            val list = expenses
            if (list != null && list.isEmpty()) item {
                EmptyState(Icons.Default.Wallet, stringResource(R.string.expenses_empty_title), stringResource(R.string.expenses_empty_hint),
                    actionLabel = stringResource(R.string.action_add_expense), onAction = onAdd)
            }
            items(list.orEmpty(), key = { it.expense.id }) { row ->
                SectionCard(modifier = Modifier.animateItem(fadeInSpec = null), onClick = { onOpen(row.expense.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.expense.name, style = MaterialTheme.typography.titleMedium)
                            Text("${row.categoryName} · ${row.expense.date.display()}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (row.expense.saleId != null || row.expense.purchaseId != null) Icon(Icons.Default.LocalShipping, stringResource(R.string.filter_delivery_pickup), tint = MaterialTheme.colorScheme.primary)
                        Text(money(row.expense.amount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { vm.delete(row.expense.id) }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
                    }
                }
            }
        }
    }
    vm.drillDown?.let { (total, names) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = vm::closeDrillDown,
            title = { Text(total.categoryName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEach { InfoRow(stringResource(R.string.name_with_count, it.name, it.count), money(it.total)) }
                    InfoRow(stringResource(R.string.total), money(total.total), bold = true)
                }
            },
            confirmButton = { TextButton(onClick = vm::closeDrillDown) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}
