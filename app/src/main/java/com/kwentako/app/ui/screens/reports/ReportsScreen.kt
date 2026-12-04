package com.kwentako.app.ui.screens.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import com.kwentako.app.R
import com.kwentako.app.data.export.FileSharing
import com.kwentako.app.data.export.shareFailed
import com.kwentako.app.data.export.ReportExporter
import com.kwentako.app.ui.components.DocumentPreview
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.domain.usecase.BuildReportUseCase
import com.kwentako.app.domain.usecase.CategoryWithNames
import com.kwentako.app.domain.usecase.Report
import com.kwentako.app.ui.components.BigButton
import com.kwentako.app.ui.components.ChoiceChips
import com.kwentako.app.ui.components.DateField
import com.kwentako.app.ui.components.EmptyState
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.KTopBar
import com.kwentako.app.ui.components.RangePreset
import com.kwentako.app.ui.components.SectionCard
import com.kwentako.app.ui.components.StatCard
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.components.formatQty
import com.kwentako.app.ui.components.money
import com.kwentako.app.ui.components.uiText
import com.kwentako.app.util.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

/** A range choice: a preset, or a custom from–to. */
sealed interface ReportRange {
    data class Preset(val preset: RangePreset) : ReportRange
    data class Custom(val from: LocalDate, val to: LocalDate) : ReportRange
}

@HiltViewModel
class ReportsViewModel @Inject constructor(
    private val build: BuildReportUseCase,
    private val exporter: ReportExporter,
    private val settings: SettingsRepository,
    private val messenger: UserMessenger,
    private val clock: AppClock,
) : ViewModel() {
    val today: LocalDate = clock.today()
    var range by mutableStateOf<ReportRange>(ReportRange.Preset(RangePreset.THIS_MONTH))
        private set
    var report by mutableStateOf<Report?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** Report pages shown on screen before sharing; null when the preview is closed. */
    var previewPages by mutableStateOf<List<ImageBitmap>?>(null)
        private set

    fun preview() = viewModelScope.launch {
        val r = report ?: return@launch
        busy = true
        try {
            val name = settings.current().businessName
            previewPages = withContext(Dispatchers.Default) { exporter.previewPages(r, name, today).map { it.asImageBitmap() } }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            messenger.show(uiText(R.string.msg_backup_failed))
        } finally { busy = false }
    }

    fun closePreview() { previewPages = null }

    /** Files ready to hand to the share sheet (needs an Activity context, so the screen does it). */
    private val shares = Channel<Pair<File, String>>(Channel.BUFFERED)
    val shareRequests = shares.receiveAsFlow()

    fun selectRange(r: ReportRange) { range = r; load() }

    fun load() = viewModelScope.launch {
        val (from, to) = resolve(range)
        report = build(from, to)
    }

    private suspend fun resolve(r: ReportRange): Pair<LocalDate, LocalDate> = when (r) {
        is ReportRange.Custom -> if (r.to.isBefore(r.from)) r.to to r.from else r.from to r.to
        is ReportRange.Preset ->
            if (r.preset == RangePreset.ALL) (build.firstRecordDate() ?: today).let { minOf(it, today) to today }
            else r.preset.range(today)
    }

    fun export(pdf: Boolean) = viewModelScope.launch {
        val r = report ?: return@launch
        busy = true
        try {
            val name = settings.current().businessName
            val file = withContext(Dispatchers.IO) { if (pdf) exporter.writePdf(r, name, today) else exporter.writeCsv(r, name, today) }
            messenger.show(uiText(R.string.msg_export_ready, file.name))
            shares.send(file to if (pdf) FileSharing.PDF else FileSharing.CSV)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            messenger.show(uiText(R.string.msg_backup_failed)) // "Could not finish. Please try again."
        } finally { busy = false }
    }
}

@Composable
fun ReportsScreen(onBack: () -> Unit, vm: ReportsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.action_share)
    LaunchedEffect(vm) { vm.shareRequests.collect { (file, mime) -> if (!FileSharing.share(context, file, mime, shareTitle)) shareFailed(context) } }
    // Data may have changed on other screens: rebuild whenever the screen is shown.
    LifecycleResumeEffect(Unit) { vm.load(); onPauseOrDispose { } }
    var drill by remember { mutableStateOf<CategoryWithNames?>(null) }
    val r = vm.report
    Scaffold(topBar = { KTopBar(stringResource(R.string.reports_title), onBack) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val presets = listOf(RangePreset.TODAY, RangePreset.THIS_WEEK, RangePreset.THIS_MONTH, RangePreset.LAST_MONTH, RangePreset.THIS_YEAR, RangePreset.ALL)
                val options: List<ReportRange?> = presets.map { ReportRange.Preset(it) } + listOf(null)
                val current: ReportRange? = vm.range.takeIf { it is ReportRange.Preset }
                ChoiceChips(options, current, { o ->
                    if (o is ReportRange.Preset) stringResource(o.preset.label) else stringResource(R.string.range_custom)
                }, { o -> vm.selectRange(o ?: ReportRange.Custom(vm.today.withDayOfMonth(1), vm.today)) })
            }
            (vm.range as? ReportRange.Custom)?.let { c ->
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DateField(stringResource(R.string.export_from), c.from, { vm.selectRange(c.copy(from = it)) }, Modifier.weight(1f))
                        DateField(stringResource(R.string.export_to), c.to, { vm.selectRange(c.copy(to = it)) }, Modifier.weight(1f))
                    }
                }
            }
            if (r == null) return@LazyColumn
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigButton(stringResource(R.string.action_preview_report), { vm.preview() }, Modifier.weight(1f), icon = Icons.Default.Visibility, enabled = !vm.busy)
                    BigButton(stringResource(R.string.action_share_csv), { vm.export(pdf = false) }, Modifier.weight(1f), icon = Icons.Default.TableChart, enabled = !vm.busy,
                        container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            val empty = r.saleCount == 0 && r.purchasesTotal == 0L && r.totalExpenses == 0L
            if (empty) {
                item { EmptyState(Icons.Default.BarChart, stringResource(R.string.report_empty_title), stringResource(R.string.report_empty_hint)) }
                return@LazyColumn
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard(stringResource(R.string.report_total_sales), money(r.salesTotal), Modifier.weight(1f), sub = pluralStringResource(R.plurals.report_sales_count_sub, r.saleCount, r.saleCount))
                    StatCard(stringResource(R.string.report_net_profit), money(r.profit.netProfit), Modifier.weight(1f),
                        valueColor = if (r.profit.netProfit < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
            }
            item { ProfitCard(r) }
            if (r.chart.size > 1) item {
                SectionCard(title = stringResource(R.string.report_by_period)) { SalesExpensesChart(r.chart) }
            }
            item {
                SectionCard(title = stringResource(R.string.expenses_by_category)) {
                    if (r.expenseCategories.isEmpty()) Text(stringResource(R.string.report_nothing))
                    r.expenseCategories.forEach { c ->
                        TextButton(onClick = { drill = c }) {
                            InfoRow(c.total.categoryName + if (c.total.isArchived) " " + stringResource(R.string.archived_suffix) else "", money(c.total.total))
                        }
                    }
                    InfoRow(stringResource(R.string.report_total_expenses), money(r.totalExpenses), bold = true)
                    Text(stringResource(R.string.expenses_tap_category), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (r.pickupBySupplier.isNotEmpty() || r.deliveryByCustomer.isNotEmpty()) item {
                SectionCard(title = stringResource(R.string.report_transport_routes)) {
                    r.pickupBySupplier.forEach { InfoRow(pluralStringResource(R.plurals.report_route_row, it.count, stringResource(R.string.report_pickup_from, it.name), it.count), money(it.cost)) }
                    r.deliveryByCustomer.forEach { InfoRow(pluralStringResource(R.plurals.report_route_row, it.count, stringResource(R.string.report_delivery_to, it.name), it.count), money(it.cost)) }
                }
            }
            if (r.bestSellers.isNotEmpty()) item {
                SectionCard(title = stringResource(R.string.report_best_sellers)) {
                    r.bestSellers.forEach { i ->
                        InfoRow(i.name, money(i.revenue), bold = true)
                        Text(stringResource(R.string.report_item_row, stringResource(R.string.qty_with_unit, formatQty(i.baseQuantity), i.baseUnit), money(i.profit)),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (r.topCustomers.isNotEmpty()) item {
                SectionCard(title = stringResource(R.string.report_top_customers)) {
                    r.topCustomers.forEach { c ->
                        InfoRow(c.name, money(c.bought), bold = true)
                        if (c.outstanding > 0) Text(stringResource(R.string.report_still_owes, money(c.outstanding)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            item { InfoRow(stringResource(R.string.report_total_purchases), money(r.purchasesTotal)) }
        }
    }
    vm.previewPages?.let { pages ->
        DocumentPreview(title = stringResource(R.string.report_preview_title), pages = pages, onDismiss = vm::closePreview) {
            BigButton(stringResource(R.string.action_share_pdf), { vm.export(pdf = true) }, Modifier.weight(1f), icon = Icons.Default.PictureAsPdf, enabled = !vm.busy)
            BigButton(stringResource(R.string.action_share_csv), { vm.export(pdf = false) }, Modifier.weight(1f), icon = Icons.Default.TableChart, enabled = !vm.busy,
                container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
    drill?.let { c ->
        AlertDialog(
            onDismissRequest = { drill = null },
            title = { Text(c.total.categoryName) },
            text = {
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    c.names.forEach { InfoRow(stringResource(R.string.name_with_count, it.name, it.count), money(it.total)) }
                    InfoRow(stringResource(R.string.total), money(c.total.total), bold = true)
                }
            },
            confirmButton = { TextButton(onClick = { drill = null }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}

/** The profit lines, each on its own row, gross and net in bold. */
@Composable
private fun ProfitCard(r: Report) {
    val p = r.profit
    SectionCard(title = stringResource(R.string.report_profit)) {
        InfoRow(stringResource(R.string.report_item_sales), money(p.itemRevenue))
        InfoRow(stringResource(R.string.report_cost_of_goods), money(-p.costOfGoods))
        InfoRow(stringResource(R.string.gross_profit), money(p.grossProfit), bold = true)
        p.grossMarginPercent?.let { Text(stringResource(R.string.report_margin, formatQty(Math.round(it * 10) / 10.0)), style = MaterialTheme.typography.bodySmall) }
        if (p.deliveryFees > 0) InfoRow(stringResource(R.string.report_delivery_fees), money(p.deliveryFees))
        InfoRow(stringResource(R.string.report_business_expenses), money(-p.businessExpenses))
        InfoRow(stringResource(R.string.report_transport_costs), money(-p.transportCosts))
        InfoRow(stringResource(R.string.report_net_profit), money(p.netProfit), bold = true,
            valueColor = if (p.netProfit < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        if (p.transportInItemCost > 0) Text(stringResource(R.string.report_transport_in_cost_note), style = MaterialTheme.typography.bodySmall)
    }
}
