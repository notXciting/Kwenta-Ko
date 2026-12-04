package com.kwentako.app.ui.screens.balances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.kwentako.app.data.repository.PartyRepository
import com.kwentako.app.ui.components.ChoiceChips
import com.kwentako.app.ui.components.EmptyState
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.SearchField
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.StatusBadge
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.navigation.PartyKind
import com.kwentako.app.util.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

enum class BalanceSort(val label: Int) { OVERDUE_FIRST(R.string.sort_overdue_first), OLDEST(R.string.sort_oldest), BIGGEST(R.string.sort_biggest) }
enum class BalanceFilter(val label: Int) { ALL(R.string.filter_all), OVERDUE(R.string.filter_overdue), DUE_THIS_WEEK(R.string.filter_due_week) }

data class BalanceRow(val id: Long, val name: String, val outstanding: Long, val dueDate: LocalDate?, val oldest: LocalDate?)

data class BalancesUi(
    val tab: PartyKind = PartyKind.CUSTOMER,
    val sort: BalanceSort = BalanceSort.OVERDUE_FIRST,
    val filter: BalanceFilter = BalanceFilter.ALL,
    val query: String = "",
)

@HiltViewModel
class BalancesViewModel @Inject constructor(handle: SavedStateHandle, repo: PartyRepository, clock: AppClock) : ViewModel() {
    val today: LocalDate = clock.today()
    val ui = MutableStateFlow(BalancesUi(tab = handle.get<String>("tab")?.let(PartyKind::valueOf) ?: PartyKind.CUSTOMER))

    val rows = combine(ui, repo.customerBalances(), repo.supplierBalances()) { u, customers, suppliers ->
        val raw = when (u.tab) {
            PartyKind.CUSTOMER -> customers.map { BalanceRow(it.customerId, it.name, it.outstanding, it.earliestDueDate, it.oldestUnpaidDate) }
            PartyKind.SUPPLIER -> suppliers.map { BalanceRow(it.supplierId, it.name, it.outstanding, it.earliestDueDate, it.oldestUnpaidDate) }
        }
        raw.asSequence()
            .filter { it.outstanding > 0 && it.name.contains(u.query.trim(), ignoreCase = true) }
            .filter {
                when (u.filter) {
                    BalanceFilter.ALL -> true
                    BalanceFilter.OVERDUE -> it.dueDate != null && !it.dueDate.isAfter(today)
                    BalanceFilter.DUE_THIS_WEEK -> it.dueDate != null && !it.dueDate.isAfter(today.plusDays(7))
                }
            }
            .sortedWith(
                when (u.sort) {
                    BalanceSort.OVERDUE_FIRST -> compareBy<BalanceRow> { it.dueDate ?: LocalDate.MAX }.thenBy { it.oldest }
                    BalanceSort.OLDEST -> compareBy { it.oldest ?: LocalDate.MAX }
                    BalanceSort.BIGGEST -> compareByDescending { it.outstanding }
                }
            ).toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun update(t: (BalancesUi) -> BalancesUi) { ui.value = t(ui.value) }
}

/** "Utang" screen: who owes the store (To Receive) and whom the store owes (To Pay). */
@Composable
fun BalancesScreen(onBack: () -> Unit, onOpen: (PartyKind, Long) -> Unit, vm: BalancesViewModel = hiltViewModel()) {
    val u by vm.ui.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    Scaffold(topBar = { KTopBar(stringResource(R.string.balances_title), onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = u.tab.ordinal) {
                Tab(u.tab == PartyKind.CUSTOMER, { vm.update { it.copy(tab = PartyKind.CUSTOMER) } }, text = { Text(stringResource(R.string.tab_to_receive), style = MaterialTheme.typography.titleSmall) })
                Tab(u.tab == PartyKind.SUPPLIER, { vm.update { it.copy(tab = PartyKind.SUPPLIER) } }, text = { Text(stringResource(R.string.tab_to_pay), style = MaterialTheme.typography.titleSmall) })
            }
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { SearchField(u.query, { q -> vm.update { it.copy(query = q) } }) }
                item { ChoiceChips(BalanceFilter.entries, u.filter, { stringResource(it.label) }, { f -> vm.update { it.copy(filter = f) } }) }
                item { ChoiceChips(BalanceSort.entries, u.sort, { stringResource(it.label) }, { s -> vm.update { it.copy(sort = s) } }) }
                val list = rows.orEmpty()
                item {
                    SectionCard {
                        InfoRow(stringResource(if (u.tab == PartyKind.CUSTOMER) R.string.home_to_receive else R.string.home_to_pay), money(list.sumOf { it.outstanding }), bold = true)
                    }
                }
                if (rows != null && list.isEmpty()) item {
                    EmptyState(Icons.Default.CheckCircle, stringResource(R.string.balances_empty_title), stringResource(R.string.balances_empty_hint))
                }
                items(list, key = { it.id }) { row ->
                    val overdue = row.dueDate != null && !row.dueDate.isAfter(vm.today)
                    SectionCard(modifier = Modifier.animateItem(fadeInSpec = null), onClick = { onOpen(u.tab, row.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(row.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            Text(money(row.outstanding), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                                color = if (u.tab == PartyKind.CUSTOMER) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            row.dueDate?.let { Text(stringResource(R.string.due_on, it.display()), style = MaterialTheme.typography.bodyMedium) }
                            if (overdue) StatusBadge(stringResource(R.string.overdue), MaterialTheme.colorScheme.error)
                        }
                        row.oldest?.let { Text(stringResource(R.string.unpaid_since, it.display()), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}
