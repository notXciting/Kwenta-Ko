package com.kwentako.app.ui.screens.more

import com.kwentako.app.ui.components.rememberStagger
import com.kwentako.app.ui.components.staggerIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kwentako.app.R
import com.kwentako.app.ui.components.IconCircle
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.navigation.PartyKind
import com.kwentako.app.ui.navigation.Routes

/** One row of the More tab: icon in a soft circle, title, short hint. */
private data class MoreEntry(val icon: ImageVector, val title: Int, val hint: Int, val route: String, val accent: Boolean = false)

/** "More" tab: everything that is not on Home, Sales or Expenses, grouped into two cards. */
@Composable
fun MoreScreen(onNavigate: (String) -> Unit) {
    val store = listOf(
        MoreEntry(Icons.Default.Inventory2, R.string.items_title, R.string.more_items_hint, Routes.ITEMS),
        MoreEntry(Icons.Default.People, R.string.customers_title, R.string.more_customers_hint, Routes.parties(PartyKind.CUSTOMER)),
        MoreEntry(Icons.Default.Storefront, R.string.suppliers_title, R.string.more_suppliers_hint, Routes.parties(PartyKind.SUPPLIER)),
        MoreEntry(Icons.Default.AccountBalanceWallet, R.string.balances_title, R.string.more_balances_hint, Routes.balances()),
    )
    val app = listOf(
        MoreEntry(Icons.Default.BarChart, R.string.reports_title, R.string.more_reports_hint, Routes.REPORTS, accent = true),
        MoreEntry(Icons.Default.Settings, R.string.settings_title, R.string.more_settings_hint, Routes.SETTINGS, accent = true),
    )
    val stagger = rememberStagger()
    Scaffold(topBar = { KTopBar(stringResource(R.string.more_title)) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { EntryCard(store, onNavigate, Modifier.staggerIn(stagger, 0)) }
            item { EntryCard(app, onNavigate, Modifier.staggerIn(stagger, 1)) }
        }
    }
}

@Composable
private fun EntryCard(entries: List<MoreEntry>, onNavigate: (String) -> Unit, modifier: Modifier = Modifier) {
    SectionCard(modifier) {
        entries.forEachIndexed { i, e ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth().clickable { onNavigate(e.route) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                IconCircle(e.icon, accent = e.accent, size = 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(e.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(e.hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
