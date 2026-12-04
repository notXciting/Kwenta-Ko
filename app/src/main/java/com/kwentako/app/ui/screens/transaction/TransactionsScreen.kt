package com.kwentako.app.ui.screens.transaction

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
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.local.dao.ListingDao
import com.kwentako.app.data.local.entity.PurchaseStatus
import com.kwentako.app.data.local.entity.SaleStatus
import com.kwentako.app.data.repository.InventoryRepository
import com.kwentako.app.ui.components.ChoiceChips
import com.kwentako.app.ui.components.EmptyState
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.PickerDialog
import com.kwentako.app.ui.components.PickerField
import com.kwentako.app.ui.components.PurchaseStatusBadge
import com.kwentako.app.ui.components.RangePreset
import com.kwentako.app.ui.components.SaleStatusBadge
import com.kwentako.app.ui.components.SearchField
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.navigation.TxnMode
import com.kwentako.app.util.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

/** Status filter shared by sales (UTANG) and purchases (UNPAID). */
enum class StatusFilter { ALL, PAID, PARTIAL, UNPAID }

/** One row of the history list, independent of sale/purchase. */
data class HistoryRow(
    val mode: TxnMode, val id: Long, val date: LocalDate, val name: String?, val total: Long, val balance: Long,
    val saleStatus: SaleStatus? = null, val purchaseStatus: PurchaseStatus? = null,
)

data class HistoryFilter(
    val mode: TxnMode = TxnMode.SALE,
    val range: RangePreset = RangePreset.THIS_MONTH,
    val status: StatusFilter = StatusFilter.ALL,
    val itemId: Long? = null,
    val query: String = "",
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TransactionsViewModel @Inject constructor(listing: ListingDao, inventory: InventoryRepository, private val clock: AppClock) : ViewModel() {
    val filter = MutableStateFlow(HistoryFilter())
    val items = inventory.items().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val rows = filter.flatMapLatest { f ->
        val (from, to) = f.range.range(clock.today())
        when (f.mode) {
            TxnMode.SALE -> {
                val status = when (f.status) {
                    StatusFilter.ALL -> null; StatusFilter.PAID -> SaleStatus.PAID
                    StatusFilter.PARTIAL -> SaleStatus.PARTIAL; StatusFilter.UNPAID -> SaleStatus.UTANG
                }
                listing.sales(from, to, null, status, f.itemId, f.query.trim()).map { l ->
                    l.map { HistoryRow(TxnMode.SALE, it.id, it.date, it.customerName, it.totalAmount, it.balance, saleStatus = it.status) }
                }
            }
            TxnMode.PURCHASE -> {
                val status = when (f.status) {
                    StatusFilter.ALL -> null; StatusFilter.PAID -> PurchaseStatus.PAID
                    StatusFilter.PARTIAL -> PurchaseStatus.PARTIAL; StatusFilter.UNPAID -> PurchaseStatus.UNPAID
                }
                listing.purchases(from, to, null, status, f.itemId, f.query.trim()).map { l ->
                    l.map { HistoryRow(TxnMode.PURCHASE, it.id, it.date, it.supplierName, it.totalAmount, it.balance, purchaseStatus = it.status) }
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val summary = rows.map { r -> r.orEmpty().let { it.sumOf { x -> x.total } to it.sumOf { x -> x.balance } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L to 0L)

    fun update(transform: (HistoryFilter) -> HistoryFilter) { filter.value = transform(filter.value) }
}

@Composable
fun TransactionsScreen(
    onOpen: (TxnMode, Long) -> Unit,
    onBack: (() -> Unit)? = null,
    onNew: ((TxnMode) -> Unit)? = null,
    vm: TransactionsViewModel = hiltViewModel(),
) {
    val f by vm.filter.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()
    var itemPicker by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = { KTopBar(stringResource(R.string.transactions_title), onBack) },
        floatingActionButton = {
            if (onNew != null) ExtendedFloatingActionButton(
                onClick = { onNew(f.mode) },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(stringResource(if (f.mode == TxnMode.SALE) R.string.action_new_sale else R.string.action_new_purchase)) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    TxnMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(f.mode == m, { vm.update { it.copy(mode = m) } }, SegmentedButtonDefaults.itemShape(i, 2)) {
                            Text(stringResource(if (m == TxnMode.SALE) R.string.sales else R.string.purchases))
                        }
                    }
                }
            }
            item { SearchField(f.query, { q -> vm.update { it.copy(query = q) } }) }
            item { ChoiceChips(RangePreset.entries, f.range, { stringResource(it.label) }, { r -> vm.update { it.copy(range = r) } }) }
            item {
                ChoiceChips(StatusFilter.entries, f.status, { s -> stringResource(s.label(f.mode)) }, { s -> vm.update { it.copy(status = s) } })
            }
            item {
                PickerField(
                    stringResource(R.string.filter_item), items.firstOrNull { it.item.id == f.itemId }?.item?.name,
                    stringResource(R.string.filter_all_items), { itemPicker = true },
                )
            }
            item {
                SectionCard {
                    InfoRow(stringResource(R.string.total), money(summary.first), bold = true)
                    InfoRow(stringResource(R.string.balance), money(summary.second), valueColor = MaterialTheme.colorScheme.error)
                }
            }
            val list = rows
            if (list != null && list.isEmpty()) item {
                EmptyState(Icons.AutoMirrored.Filled.ReceiptLong, stringResource(R.string.history_empty_title), stringResource(R.string.history_empty_hint))
            }
            items(list.orEmpty(), key = { "${it.mode}-${it.id}" }) { row ->
                SectionCard(modifier = Modifier.animateItem(fadeInSpec = null), onClick = { onOpen(row.mode, row.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.name ?: stringResource(R.string.walk_in_customer), style = MaterialTheme.typography.titleMedium)
                            Text(row.date.display(), style = MaterialTheme.typography.bodySmall)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(money(row.total), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            row.saleStatus?.let { SaleStatusBadge(it) }
                            row.purchaseStatus?.let { PurchaseStatusBadge(it) }
                        }
                    }
                    if (row.balance > 0) InfoRow(stringResource(R.string.balance), money(row.balance), valueColor = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (itemPicker) PickerDialog(
        title = stringResource(R.string.filter_item),
        options = items,
        label = { it.item.name },
        onPick = { picked -> vm.update { it.copy(itemId = picked.item.id) } },
        onDismiss = { itemPicker = false },
        extraOption = stringResource(R.string.filter_all_items),
        onExtra = { vm.update { it.copy(itemId = null) } },
    )
}

fun StatusFilter.label(mode: TxnMode): Int = when (this) {
    StatusFilter.ALL -> R.string.filter_all
    StatusFilter.PAID -> R.string.status_paid
    StatusFilter.PARTIAL -> R.string.status_partial
    StatusFilter.UNPAID -> if (mode == TxnMode.SALE) R.string.status_utang else R.string.status_unpaid
}

