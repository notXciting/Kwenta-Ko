package com.kwentako.app.ui.screens.home

import com.kwentako.app.ui.components.rememberStagger
import com.kwentako.app.ui.components.staggerIn
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.remember
import com.kwentako.app.ui.components.animatedAmount
import com.kwentako.app.ui.components.pressScale
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.kwentako.app.ui.components.IconCircle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.kwentako.app.R
import com.kwentako.app.data.local.dao.ExpenseDao
import com.kwentako.app.data.local.dao.ItemDao
import com.kwentako.app.data.local.dao.ListingDao
import com.kwentako.app.data.local.entity.Item
import com.kwentako.app.data.local.relation.CustomerBalance
import com.kwentako.app.data.local.relation.ExpenseTotals
import com.kwentako.app.data.local.relation.SupplierBalance
import com.kwentako.app.data.repository.PartyRepository
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.ui.components.ActionTile
import com.kwentako.app.ui.components.rememberNotificationAccess
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.RangePreset
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.StatCard
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.formatQty
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.navigation.PartyKind
import com.kwentako.app.ui.navigation.Routes
import com.kwentako.app.ui.navigation.TxnMode
import com.kwentako.app.util.AppClock
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.TextButton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

data class HomeState(
    val businessName: String = "",
    val todaySales: Long = 0,
    val todayProfit: Long = 0,
    val toReceive: Long = 0,
    val toPay: Long = 0,
    val monthExpenses: ExpenseTotals = ExpenseTotals(0, 0),
    val lowStock: List<Item> = emptyList(),
    val overdueCustomers: List<CustomerBalance> = emptyList(),
    val overdueSuppliers: List<SupplierBalance> = emptyList(),
    val today: LocalDate = LocalDate.now(),
)


@HiltViewModel
class HomeViewModel @Inject constructor(
    listing: ListingDao,
    itemDao: ItemDao,
    expenseDao: ExpenseDao,
    parties: PartyRepository,
    private val settings: SettingsRepository,
    clock: AppClock,
) : ViewModel() {
    private val today = clock.today()
    private val month = RangePreset.THIS_MONTH.range(today)

    private val money = combine(
        listing.salesTotal(today, today), listing.grossProfit(today, today), listing.totalToReceive(), listing.totalToPay(),
        expenseDao.observeTotals(month.first, month.second),
    ) { sales, profit, receive, pay, expenses -> HomeState(todaySales = sales, todayProfit = profit, toReceive = receive, toPay = pay, monthExpenses = expenses, today = today) }

    private val base = combine(money, itemDao.observeLowStock(), parties.customerBalances(), parties.supplierBalances(), settings.settings) { m, low, customers, suppliers, s ->
        m.copy(
            businessName = s.businessName,
            lowStock = low,
            overdueCustomers = customers.filter { it.outstanding > 0 && it.earliestDueDate != null && !it.earliestDueDate.isAfter(today) },
            overdueSuppliers = suppliers.filter { it.outstanding > 0 && it.earliestDueDate != null && !it.earliestDueDate.isAfter(today) },
        )
    }

    val state = base
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState(today = today))

    /** null until loaded; then whether we already asked for notification permission once. */
    val reminderPrefs = settings.settings.map { it.notificationPromptShown to it.remindersEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun markPromptShown() = viewModelScope.launch { settings.update { it.copy(notificationPromptShown = true) } }
}

@Composable
fun HomeScreen(nav: NavController, vm: HomeViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val prefs by vm.reminderPrefs.collectAsStateWithLifecycle()
    val access = rememberNotificationAccess(openSettingsIfRefused = false)
    // Ask once, right after setup, so reminders can work. If she says no, Home shows a card instead.
    LaunchedEffect(prefs) {
        val (asked, enabled) = prefs ?: return@LaunchedEffect
        if (!asked && enabled && !access.allowed) { vm.markPromptShown(); access.request() }
    }
    val stagger = rememberStagger()
    Scaffold(topBar = { KTopBar(stringResource(R.string.app_name)) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = 0) { Box(Modifier.animateItem(fadeInSpec = null).staggerIn(stagger, 0)) { TodayHero(s, onClick = { nav.navigate(Routes.TRANSACTIONS) }) } }
            item(key = 1) { Box(Modifier.animateItem(fadeInSpec = null).staggerIn(stagger, 1)) {
                TileGrid(
                    listOf(
                        Tile(R.string.action_new_sale, Icons.Default.PointOfSale) { nav.navigate(Routes.newTxn(TxnMode.SALE)) },
                        Tile(R.string.action_new_purchase, Icons.Default.ShoppingCart) { nav.navigate(Routes.newTxn(TxnMode.PURCHASE)) },
                        Tile(R.string.action_add_payment, Icons.Default.Payments, accent = true) { nav.navigate(Routes.balances()) },
                        Tile(R.string.action_add_expense, Icons.Default.Wallet, accent = true) { nav.navigate(Routes.expenseEditor()) },
                    )
                )
            } }
            if (prefs?.first == true && prefs?.second == true && !access.allowed) item(key = 2) { Box(Modifier.animateItem(fadeInSpec = null).staggerIn(stagger, 2)) {
                AlertCard(Icons.Default.NotificationsOff, stringResource(R.string.reminders_off_title), stringResource(R.string.reminders_off_body)) {
                    nav.navigate(Routes.SETTINGS)
                }
            } }
            item(key = 3) { Box(Modifier.animateItem(fadeInSpec = null).staggerIn(stagger, 3)) {
                SectionCard(title = stringResource(R.string.home_money_title)) {
                    MoneyRow(Icons.AutoMirrored.Filled.CallReceived, stringResource(R.string.home_to_receive), money(s.toReceive), MaterialTheme.colorScheme.primary) {
                        nav.navigate(Routes.balances(PartyKind.CUSTOMER))
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MoneyRow(Icons.AutoMirrored.Filled.CallMade, stringResource(R.string.home_to_pay), money(s.toPay), MaterialTheme.colorScheme.error, accent = true) {
                        nav.navigate(Routes.balances(PartyKind.SUPPLIER))
                    }
                }
            } }
            item(key = 4) { Box(Modifier.animateItem(fadeInSpec = null).staggerIn(stagger, 4)) {
                StatCard(
                    stringResource(R.string.home_month_expenses), money(s.monthExpenses.total),
                    sub = stringResource(R.string.home_transport_part, money(s.monthExpenses.transportPart)),
                ) { nav.navigate(Routes.EXPENSES) }
            } }
            if (s.overdueCustomers.isNotEmpty() || s.overdueSuppliers.isNotEmpty()) item(key = 5) { Box(Modifier.animateItem(fadeInSpec = null).staggerIn(stagger, 5)) {
                SectionCard(title = stringResource(R.string.home_overdue)) {
                    s.overdueCustomers.take(5).forEach { c ->
                        InfoRow(stringResource(R.string.home_owes_you, c.name, c.earliestDueDate!!.display()), money(c.outstanding), valueColor = MaterialTheme.colorScheme.primary)
                    }
                    s.overdueSuppliers.take(5).forEach { sup ->
                        InfoRow(stringResource(R.string.home_you_owe, sup.name, sup.earliestDueDate!!.display()), money(sup.outstanding), valueColor = MaterialTheme.colorScheme.error)
                    }
                }
            } }
            if (s.lowStock.isNotEmpty()) item(key = 6) { Box(Modifier.animateItem(fadeInSpec = null).staggerIn(stagger, 6)) {
                SectionCard(title = stringResource(R.string.home_low_stock), onClick = { nav.navigate(Routes.ITEMS) }) {
                    s.lowStock.take(6).forEach { item ->
                        InfoRow(item.name, stringResource(R.string.qty_with_unit, formatQty(item.currentStock), item.baseUnit), valueColor = MaterialTheme.colorScheme.error)
                    }
                }
            } }
        }
    }
}

/** The one big number on Home: today's sales, with today's profit under it. */
@Composable
private fun TodayHero(s: HomeState, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        interactionSource = press,
        modifier = Modifier.pressScale(press, 0.97f).fillMaxWidth(),
    ) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (s.businessName.isNotBlank()) Text(s.businessName, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.home_today_sales), style = MaterialTheme.typography.bodyLarge)
            Text(money(animatedAmount(s.todaySales)), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.home_today_profit_value, money(animatedAmount(s.todayProfit))), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun MoneyRow(icon: ImageVector, label: String, value: String, valueColor: Color, accent: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconCircle(icon, accent = accent, size = 44.dp)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

@Composable
private fun AlertCard(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Surface(onClick = onClick, interactionSource = press, modifier = Modifier.pressScale(press, 0.97f), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private data class Tile(val label: Int, val icon: ImageVector, val accent: Boolean = false, val onClick: () -> Unit)

@Composable
private fun TileGrid(tiles: List<Tile>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { t -> ActionTile(stringResource(t.label), t.icon, t.onClick, Modifier.weight(1f), accent = t.accent) }
                if (row.size == 1) Column(Modifier.weight(1f)) {}
            }
        }
    }
}
