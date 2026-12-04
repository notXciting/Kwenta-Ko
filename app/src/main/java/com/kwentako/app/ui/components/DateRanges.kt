package com.kwentako.app.ui.components

import androidx.annotation.StringRes
import com.kwentako.app.R
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Date-range presets used by list and report filters. */
enum class RangePreset(@StringRes val label: Int) {
    TODAY(R.string.range_today),
    THIS_WEEK(R.string.range_this_week),
    THIS_MONTH(R.string.range_this_month),
    LAST_MONTH(R.string.range_last_month),
    THIS_YEAR(R.string.range_this_year),
    ALL(R.string.range_all);

    /** Inclusive (from, to) for [today]. Weeks start on Monday. */
    fun range(today: LocalDate): Pair<LocalDate, LocalDate> = when (this) {
        TODAY -> today to today
        THIS_WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) to today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        THIS_MONTH -> today.withDayOfMonth(1) to today.with(TemporalAdjusters.lastDayOfMonth())
        LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1) to today.minusMonths(1).with(TemporalAdjusters.lastDayOfMonth())
        THIS_YEAR -> today.withDayOfYear(1) to today.with(TemporalAdjusters.lastDayOfYear())
        ALL -> EARLIEST to LATEST
    }

    companion object {
        val EARLIEST: LocalDate = LocalDate.of(2000, 1, 1)
        val LATEST: LocalDate = LocalDate.of(2100, 12, 31)
    }
}
