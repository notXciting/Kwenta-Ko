package com.kwentako.app.ui.screens.reports

import com.kwentako.app.ui.components.Expandable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kwentako.app.R
import com.kwentako.app.domain.logic.ChartBucket
import com.kwentako.app.domain.logic.ChartBuckets
import com.kwentako.app.domain.logic.Granularity
import com.kwentako.app.ui.components.InfoRow
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.money
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Categorical slots 1 and 2 (blue, orange) of the validated reference palette, each with its own
 * light and dark step. Checked against this app's surfaces (#FFF8EC light, #121A13 dark): all
 * checks pass; light orange is under 3:1, so the chart always has a legend, the selected values
 * and a table view.
 */
private object ChartColors {
    val salesLight = Color(0xFF257DE0)
    val salesDark = Color(0xFF338CED)
    val expensesLight = Color(0xFFF47230)
    val expensesDark = Color(0xFFE76624)
}

/** Peso amounts for an axis: ₱0, ₱500, ₱2.5K, ₱12K, ₱1.2M. */
fun compactPeso(centavos: Long, symbol: String = "₱"): String {
    val pesos = centavos / 100.0
    fun trim(v: Double) = BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    return when {
        pesos >= 1_000_000 -> symbol + trim(pesos / 1_000_000) + "M"
        pesos >= 1_000 -> symbol + trim(pesos / 1_000) + "K"
        else -> symbol + trim(pesos)
    }
}

/**
 * Sales vs expenses as grouped columns over time (one shared money axis). Tap a period to see its
 * exact values; "Show numbers" lists every period.
 */
@Composable
fun SalesExpensesChart(buckets: List<ChartBucket>, modifier: Modifier = Modifier) {
    if (buckets.isEmpty()) return
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val salesColor = if (dark) ChartColors.salesDark else ChartColors.salesLight
    val expensesColor = if (dark) ChartColors.expensesDark else ChartColors.expensesLight
    val text = MaterialTheme.colorScheme.onSurface
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val band = MaterialTheme.colorScheme.surfaceVariant
    val measurer = rememberTextMeasurer()
    val granularity = ChartBuckets.granularityFor(buckets.first().start, buckets.last().end)
    val labelFormat = remember(granularity) {
        DateTimeFormatter.ofPattern(if (granularity == Granularity.MONTH) "MMM" else "MMM d", Locale.getDefault())
    }
    var selected by remember(buckets) { mutableIntStateOf(buckets.indexOfLast { it.sales > 0 || it.expenses > 0 }.coerceAtLeast(0)) }
    var showTable by remember { mutableStateOf(false) }
    val axis = ChartBuckets.niceAxis(buckets.maxOf { maxOf(it.sales, it.expenses) })
    val axisStyle = TextStyle(fontSize = 12.sp, color = textSecondary)
    val salesLabel = stringResource(R.string.sales)
    val expensesLabel = stringResource(R.string.expenses_title)
    val summary = stringResource(R.string.chart_description, money(buckets.sumOf { it.sales }), money(buckets.sumOf { it.expenses }))

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Legend (two series → always shown; text in text ink, identity from the swatch).
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendKey(salesColor, salesLabel)
            LegendKey(expensesColor, expensesLabel)
        }
        val b = buckets[selected.coerceIn(buckets.indices)]
        Text(
            periodLabel(b, granularity, labelFormat) + " · " + salesLabel + " " + money(b.sales) + " · " + expensesLabel + " " + money(b.expenses),
            style = MaterialTheme.typography.bodyMedium, color = text,
        )
        Canvas(
            Modifier.fillMaxWidth().height(220.dp)
                .semantics { contentDescription = summary }
                .pointerInput(buckets) {
                    detectTapGestures { tap ->
                        val left = 56.dp.toPx()
                        val slot = (size.width - left) / buckets.size
                        selected = ((tap.x - left) / slot).toInt().coerceIn(buckets.indices)
                    }
                },
        ) {
            val left = 56.dp.toPx()
            val bottom = size.height - 24.dp.toPx()
            val top = 8.dp.toPx()
            val plotW = size.width - left
            val slot = plotW / buckets.size
            val gap = 2.dp.toPx()
            val barW = minOf(24.dp.toPx(), (slot * 0.7f - gap) / 2f).coerceAtLeast(2f)
            val radius = minOf(4.dp.toPx(), barW / 2)
            fun yOf(v: Long) = bottom - (bottom - top) * (v.toFloat() / axis.last())

            // Selected period band
            drawRect(band, Offset(left + selected * slot, top), Size(slot, bottom - top))
            // Recessive hairline grid + y ticks
            axis.forEach { v ->
                val y = yOf(v)
                drawLine(grid, Offset(left, y), Offset(size.width, y), strokeWidth = 1f)
                val label = measurer.measure(compactPeso(v), axisStyle)
                drawText(label, topLeft = Offset(left - label.size.width - 6.dp.toPx(), y - label.size.height / 2))
            }
            // Columns: square at the baseline, 4dp rounded data end, 2dp surface gap between the pair.
            buckets.forEachIndexed { i, bucket ->
                val center = left + slot * i + slot / 2
                fun column(x: Float, value: Long, color: Color) {
                    if (value <= 0) return
                    val y = yOf(value)
                    val path = Path().apply {
                        addRoundRect(RoundRect(x, y, x + barW, bottom, topLeftCornerRadius = CornerRadius(radius), topRightCornerRadius = CornerRadius(radius)))
                    }
                    drawPath(path, color)
                }
                column(center - gap / 2 - barW, bucket.sales, salesColor)
                column(center + gap / 2, bucket.expenses, expensesColor)
            }
            // X labels: as many as fit without colliding.
            val sample = measurer.measure("Sep 30", axisStyle).size.width + 8.dp.toPx()
            val every = kotlin.math.ceil(sample / slot).toInt().coerceAtLeast(1)
            buckets.forEachIndexed { i, bucket ->
                if (i % every != 0) return@forEachIndexed // the selected period is named in full above the chart
                val label = measurer.measure(bucket.start.format(labelFormat), axisStyle.copy(color = if (i == selected) text else textSecondary))
                val x = (left + slot * i + slot / 2 - label.size.width / 2).coerceIn(left, size.width - label.size.width)
                drawText(label, topLeft = Offset(x, bottom + 4.dp.toPx()))
            }
        }
        TextButton(onClick = { showTable = !showTable }) {
            Text(stringResource(if (showTable) R.string.chart_hide_numbers else R.string.chart_show_numbers))
        }
        Expandable(showTable, spacing = 10.dp) {
            buckets.forEach { row ->
                InfoRow(periodLabel(row, granularity, labelFormat), "${money(row.sales)} / ${money(row.expenses)}")
            }
            Text(stringResource(R.string.chart_table_hint), style = MaterialTheme.typography.bodySmall, color = textSecondary)
        }
    }
}

@Composable
private fun LegendKey(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(14.dp).background(color, RoundedCornerShape(3.dp)))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun periodLabel(b: ChartBucket, g: Granularity, f: DateTimeFormatter): String = when {
    b.start == b.end -> b.start.display()
    g == Granularity.MONTH -> b.start.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
    else -> b.start.format(f) + " – " + b.end.format(f)
}
