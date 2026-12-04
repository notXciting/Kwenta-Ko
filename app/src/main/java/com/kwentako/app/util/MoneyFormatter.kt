package com.kwentako.app.util

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Money helpers. All amounts in the app are Long centavos (₱1.00 = 100). */
object Money {
    private val symbols = DecimalFormatSymbols(Locale.US)

    /** Formats centavos as e.g. "₱12,345.50" or "-₱300.00". */
    fun format(centavos: Long, symbol: String = "₱"): String {
        val pattern = DecimalFormat("#,##0.00", symbols)
        val text = pattern.format(BigDecimal.valueOf(kotlin.math.abs(centavos), 2))
        return if (centavos < 0) "-$symbol$text" else "$symbol$text"
    }

    /** Parses user input like "1,250.5" or "₱ 300" into centavos; null if not a number. */
    fun parse(text: String): Long? {
        val cleaned = text.replace(",", "").replace("₱", "").trim()
        if (cleaned.isEmpty()) return null
        return cleaned.toBigDecimalOrNull()
            ?.setScale(2, RoundingMode.HALF_UP)
            ?.movePointRight(2)
            ?.toLong()
    }

    /** Rounds a fractional centavo value (e.g. quantity × price) to the nearest centavo. */
    fun round(centavos: Double): Long = Math.round(centavos)
}

/** Quantity helpers. Quantities are Doubles (2.5 sacks) rounded to 4 decimals to avoid drift. */
object Quantity {
    fun round(value: Double): Double = BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).toDouble()

    /**
     * Splits a base-unit stock into whole large units plus remainder,
     * e.g. 125 kg with a 50 kg sack → (2, 25.0). Used to show "2 sacks + 25 kg".
     */
    fun split(stockInBase: Double, conversion: Double): Pair<Long, Double> {
        require(conversion > 0)
        val sign = if (stockInBase < 0) -1 else 1
        val abs = kotlin.math.abs(stockInBase)
        val whole = kotlin.math.floor(abs / conversion + 1e-9).toLong()
        val rest = round(abs - whole * conversion)
        return Pair(sign * whole, sign * rest)
    }
}
