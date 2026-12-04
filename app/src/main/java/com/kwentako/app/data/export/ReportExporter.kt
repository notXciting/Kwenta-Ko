package com.kwentako.app.data.export

import android.content.Context
import com.kwentako.app.R
import com.kwentako.app.domain.usecase.Report
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.formatQty
import com.kwentako.app.util.Money
import android.graphics.Bitmap
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject

/**
 * Writes a [Report] as CSV (for spreadsheets) or PDF (for printing and sharing). Both start with
 * "KwentaKo", the business name and the period, and list expenses with their names.
 */
class ReportExporter @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context,
    private val pages: PageSinkFactory,
) {
    // ------------------------------------------------------------------ CSV

    /** CSV text (UTF-8 with BOM so Excel shows ₱ and ñ correctly). Money as plain numbers, e.g. 5500.00. */
    fun csv(report: Report, businessName: String, today: LocalDate): String {
        val rows = mutableListOf<List<String>>()
        fun row(vararg cells: Any?) { rows += cells.map { it?.toString().orEmpty() } }
        fun blank() { rows += listOf("") }
        val r = report
        row(s(R.string.export_title)); row(s(R.string.onboarding_business_name), businessName)
        row(s(R.string.export_period), r.from.toString(), r.to.toString()); row(s(R.string.export_generated), today.toString())
        blank()
        row(s(R.string.report_summary))
        row(s(R.string.report_total_sales), m(r.salesTotal)); row(s(R.string.report_sale_count), r.saleCount)
        row(s(R.string.report_total_purchases), m(r.purchasesTotal)); row(s(R.string.report_total_expenses), m(r.totalExpenses))
        blank()
        row(s(R.string.report_profit))
        profitLines(r).forEach { (label, amount) -> row(label, m(amount)) }
        blank()
        row(s(R.string.expenses_by_category)); row(s(R.string.field_category), s(R.string.field_name), s(R.string.export_times), s(R.string.field_amount))
        r.expenseCategories.forEach { c ->
            row(c.total.categoryName, "", c.total.count, m(c.total.total))
            c.names.forEach { n -> row("", n.name, n.count, m(n.total)) }
        }
        blank()
        row(s(R.string.report_by_period)); row(s(R.string.export_from), s(R.string.export_to), s(R.string.sales), s(R.string.expenses_title))
        r.chart.forEach { b -> row(b.start, b.end, m(b.sales), m(b.expenses)) }
        blank()
        row(s(R.string.report_best_sellers)); row(s(R.string.field_item), s(R.string.field_quantity), s(R.string.field_unit), s(R.string.sales), s(R.string.gross_profit))
        r.bestSellers.forEach { i -> row(i.name, qty(i.baseQuantity), i.baseUnit, m(i.revenue), m(i.profit)) }
        blank()
        row(s(R.string.report_top_customers)); row(s(R.string.field_customer), s(R.string.report_sale_count), s(R.string.party_total_bought), s(R.string.party_owes_you))
        r.topCustomers.forEach { c -> row(c.name, c.saleCount, m(c.bought), m(c.outstanding)) }
        blank()
        row(s(R.string.report_pickup_by_supplier)); row(s(R.string.field_supplier), s(R.string.report_purchases_col), s(R.string.field_amount))
        r.pickupBySupplier.forEach { p -> row(p.name, p.count, m(p.cost)) }
        blank()
        row(s(R.string.report_delivery_by_customer)); row(s(R.string.field_customer), s(R.string.report_sales_col), s(R.string.field_amount))
        r.deliveryByCustomer.forEach { p -> row(p.name, p.count, m(p.cost)) }
        return "\uFEFF" + rows.joinToString("\r\n") { cells -> cells.joinToString(",") { csvCell(it) } } + "\r\n"
    }

    fun writeCsv(report: Report, businessName: String, today: LocalDate): File =
        FileSharing.exportFile(context, FileSharing.reportName(today, "csv")).apply { writeText(csv(report, businessName, today)) }

    // ------------------------------------------------------------------ PDF

    fun writePdf(report: Report, businessName: String, today: LocalDate): File =
        FileSharing.exportFile(context, FileSharing.reportName(today, "pdf")).also { layout(report, businessName, today, pages.create()).writeTo(it) }

    /** The report's PDF pages as images, for the preview screen (nothing is saved). */
    fun previewPages(report: Report, businessName: String, today: LocalDate, scale: Float = 1.6f): List<Bitmap> =
        BitmapPageSink(scale).also { layout(report, businessName, today, it).finish() }.pages

    private fun layout(report: Report, businessName: String, today: LocalDate, sink: PageSink): PdfWriter {
        val r = report
        val pdf = PdfWriter(sink) { page -> context.getString(R.string.export_footer, today.display(), page) }
        pdf.title(s(R.string.export_title))
        if (businessName.isNotBlank()) pdf.subtitle(businessName)
        pdf.subtitle(context.getString(R.string.export_period_value, r.from.display(), r.to.display()))

        pdf.heading(s(R.string.report_summary))
        pdf.row(s(R.string.report_total_sales), mf(r.salesTotal), strong = true)
        pdf.row(s(R.string.report_sale_count), r.saleCount.toString())
        pdf.row(s(R.string.report_total_purchases), mf(r.purchasesTotal))
        pdf.row(s(R.string.report_total_expenses), mf(r.totalExpenses))

        pdf.heading(s(R.string.report_profit))
        profitLines(r).forEachIndexed { i, (label, amount) ->
            pdf.row(label, mf(amount), strong = i == 2 || i == 6)
        }
        if (r.profit.transportInItemCost > 0) pdf.note(s(R.string.report_transport_in_cost_note))

        pdf.heading(s(R.string.expenses_by_category))
        r.expenseCategories.forEach { c ->
            pdf.row(c.total.categoryName + if (c.total.isArchived) " " + s(R.string.archived_suffix) else "", mf(c.total.total), strong = true)
            c.names.forEach { n -> pdf.row(context.getString(R.string.name_with_count, n.name, n.count), mf(n.total), indent = 14f) }
        }
        if (r.expenseCategories.isEmpty()) pdf.note(s(R.string.report_nothing))

        if (r.chart.isNotEmpty()) {
            pdf.heading(s(R.string.report_by_period))
            pdf.tableRow(listOf(s(R.string.report_period_col), s(R.string.sales), s(R.string.expenses_title)), listOf(2f, 1f, 1f), header = true)
            r.chart.forEach { b -> pdf.tableRow(listOf(periodLabel(b.start, b.end), mf(b.sales), mf(b.expenses)), listOf(2f, 1f, 1f)) }
        }
        if (r.bestSellers.isNotEmpty()) {
            pdf.heading(s(R.string.report_best_sellers))
            pdf.tableRow(listOf(s(R.string.field_item), s(R.string.field_quantity), s(R.string.sales), s(R.string.gross_profit)), listOf(2f, 1f, 1f, 1f), header = true)
            r.bestSellers.forEach { i -> pdf.tableRow(listOf(i.name, context.getString(R.string.qty_with_unit, formatQty(i.baseQuantity), i.baseUnit), mf(i.revenue), mf(i.profit)), listOf(2f, 1f, 1f, 1f)) }
        }
        if (r.topCustomers.isNotEmpty()) {
            pdf.heading(s(R.string.report_top_customers))
            pdf.tableRow(listOf(s(R.string.field_customer), s(R.string.party_total_bought), s(R.string.party_owes_you)), listOf(2f, 1f, 1f), header = true)
            r.topCustomers.forEach { c -> pdf.tableRow(listOf(c.name, mf(c.bought), mf(c.outstanding)), listOf(2f, 1f, 1f)) }
        }
        if (r.pickupBySupplier.isNotEmpty() || r.deliveryByCustomer.isNotEmpty()) {
            pdf.heading(s(R.string.report_transport_routes))
            pdf.tableRow(listOf(s(R.string.report_route), s(R.string.report_times_col), s(R.string.field_amount)), listOf(2f, 1f, 1f), header = true)
            r.pickupBySupplier.forEach { p -> pdf.tableRow(listOf(context.getString(R.string.report_pickup_from, p.name), p.count.toString(), mf(p.cost)), listOf(2f, 1f, 1f)) }
            r.deliveryByCustomer.forEach { p -> pdf.tableRow(listOf(context.getString(R.string.report_delivery_to, p.name), p.count.toString(), mf(p.cost)), listOf(2f, 1f, 1f)) }
        }
        return pdf
    }

    /** The seven profit lines in order: item sales, cost of goods, gross, fees, business, transport, net. */
    fun profitLines(r: Report): List<Pair<String, Long>> = with(r.profit) {
        listOf(
            s(R.string.report_item_sales) to itemRevenue,
            s(R.string.report_cost_of_goods) to -costOfGoods,
            s(R.string.gross_profit) to grossProfit,
            s(R.string.report_delivery_fees) to deliveryFees,
            s(R.string.report_business_expenses) to -businessExpenses,
            s(R.string.report_transport_costs) to -transportCosts,
            s(R.string.report_net_profit) to netProfit,
        )
    }

    private fun periodLabel(start: LocalDate, end: LocalDate) = if (start == end) start.display() else "${start.display()} – ${end.display()}"
    private fun s(id: Int) = context.getString(id)
    private fun mf(centavos: Long) = Money.format(centavos)
    private fun oneDecimal(v: Double) = Math.round(v * 10) / 10.0

    companion object {
        /** Plain number for spreadsheets: 550000 → "5500.00". */
        fun m(centavos: Long): String = BigDecimal.valueOf(centavos, 2).toPlainString()
        fun qty(v: Double): String = BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

        /** RFC 4180: quote cells containing a comma, quote or line break; double inner quotes. */
        fun csvCell(value: String): String =
            if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }
}
