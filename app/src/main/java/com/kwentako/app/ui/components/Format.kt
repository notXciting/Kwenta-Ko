package com.kwentako.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import com.kwentako.app.R
import com.kwentako.app.data.local.entity.Item
import com.kwentako.app.data.local.entity.ItemUnit
import com.kwentako.app.util.Money
import com.kwentako.app.util.Quantity
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Currency symbol from settings, provided at the root. */
val LocalCurrency = staticCompositionLocalOf { "₱" }

@Composable
@ReadOnlyComposable
fun money(centavos: Long): String = Money.format(centavos, LocalCurrency.current)

/** 2.5 → "2.5", 50.0 → "50", 1234.5678 → "1,234.568". */
fun formatQty(value: Double): String = DecimalFormat("#,##0.###", DecimalFormatSymbols(Locale.US)).format(value)

/** Plain number for pre-filling an input (no thousands separator). */
fun qtyInput(value: Double): String = DecimalFormat("0.###", DecimalFormatSymbols(Locale.US)).format(value)

/** Centavos → "1250.50" for pre-filling a money input. */
fun moneyInput(centavos: Long): String = if (centavos == 0L) "" else DecimalFormat("0.00", DecimalFormatSymbols(Locale.US)).format(centavos / 100.0)

fun parseQty(text: String): Double? = text.replace(",", "").trim().toDoubleOrNull()

private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
fun LocalDate.display(): String = format(dateFormat)

/** Material date pickers work in UTC millis. */
fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
fun Long.fromPickerMillis(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

/**
 * Stock in the item's biggest unit plus remainder, e.g. "2 × Sack 50kg + 25 kg".
 * Falls back to "125 kg" when the item has no unit bigger than its base unit.
 */
@Composable
fun stockText(item: Item, units: List<ItemUnit>): String {
    val big = units.filter { !it.isArchived && it.conversionToBaseUnit > 1.0 }.maxByOrNull { it.conversionToBaseUnit }
        ?: return stringResource(R.string.qty_with_unit, formatQty(item.currentStock), item.baseUnit)
    val (whole, rest) = Quantity.split(item.currentStock, big.conversionToBaseUnit)
    return when {
        rest == 0.0 -> stringResource(R.string.stock_whole_units, whole.toString(), big.unitName)
        whole == 0L -> stringResource(R.string.qty_with_unit, formatQty(rest), item.baseUnit)
        else -> stringResource(R.string.stock_split, whole.toString(), big.unitName, formatQty(kotlin.math.abs(rest)), item.baseUnit)
    }
}
