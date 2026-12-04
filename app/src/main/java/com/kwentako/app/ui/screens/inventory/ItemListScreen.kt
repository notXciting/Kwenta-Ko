package com.kwentako.app.ui.screens.inventory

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
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.kwentako.app.data.local.relation.ItemWithUnits
import com.kwentako.app.data.repository.InventoryRepository
import com.kwentako.app.ui.components.EmptyState
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.SearchField
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.stockText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ItemListViewModel @Inject constructor(repo: InventoryRepository) : ViewModel() {
    val query = MutableStateFlow("")
    val items = query.flatMapLatest { repo.items(it.trim()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

fun ItemWithUnits.isLow() = item.lowStockThreshold > 0 && item.currentStock <= item.lowStockThreshold

@Composable
fun ItemListScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, onAdd: () -> Unit, vm: ItemListViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { KTopBar(stringResource(R.string.items_title), onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Default.Add, null) }, text = { Text(stringResource(R.string.action_add_item)) })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            SearchField(query, { vm.query.value = it }, Modifier.padding(vertical = 8.dp))
            val list = items ?: return@Column
            if (list.isEmpty()) {
                EmptyState(
                    Icons.Default.Inventory2,
                    stringResource(if (query.isBlank()) R.string.items_empty_title else R.string.search_no_results),
                    stringResource(R.string.items_empty_hint),
                    actionLabel = if (query.isBlank()) stringResource(R.string.action_add_item) else null,
                    onAction = onAdd,
                )
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list, key = { it.item.id }) { row ->
                        SectionCard(modifier = Modifier.animateItem(fadeInSpec = null), onClick = { onOpen(row.item.id) }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(row.item.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                                if (row.isLow()) Icon(Icons.Default.Warning, stringResource(R.string.low_stock), tint = MaterialTheme.colorScheme.error)
                            }
                            Text(
                                stockText(row.item, row.units),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (row.isLow()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                            if (row.isLow()) Text(stringResource(R.string.low_stock), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
