package com.kwentako.app.data.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.kwentako.app.R
import com.kwentako.app.data.local.dao.ListingDao
import com.kwentako.app.ui.components.display
import com.kwentako.app.ui.components.formatQty
import com.kwentako.app.util.Money
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

data class ReceiptLine(val itemName: String, val quantity: Double, val unitName: String, val unitPrice: Long, val total: Long)

/** What a sale receipt shows. Money in centavos. */
data class ReceiptData(
    val businessName: String,
    val saleId: Long,
    val date: LocalDate,
    val customerName: String?,
    val lines: List<ReceiptLine>,
    val deliveryFee: Long,
    val total: Long,
    val paid: Long,
) {
    val balance: Long get() = (total - paid).coerceAtLeast(0)
}

/**
 * Draws a narrow, till-style receipt (about 80 mm wide). The same drawing is used for the PDF and
 * the PNG image, so both look identical.
 */
class ReceiptRenderer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val listing: ListingDao,
    private val pages: PageSinkFactory,
) {
    suspend fun load(saleId: Long, businessName: String): ReceiptData? {
        val sale = listing.sale(saleId).first() ?: return null
        val lines = listing.saleLines(saleId).first().map {
            ReceiptLine(it.itemName, it.line.quantity, it.unitName, it.line.unitPrice, it.line.lineTotal)
        }
        return ReceiptData(businessName, sale.id, sale.date, sale.customerName, lines, sale.deliveryFeeCharged, sale.totalAmount, sale.amountPaid)
    }

    fun writePdf(data: ReceiptData): File {
        val sink = pages.create()
        draw(sink.startPage(WIDTH.toInt(), height(data).toInt(), 1), data)
        sink.finishPage()
        val file = FileSharing.exportFile(context, FileSharing.receiptName(data.saleId, "pdf"))
        file.outputStream().use { sink.writeTo(it) }
        sink.close()
        return file
    }

    /** The receipt as an image; used for the on-screen preview and for the PNG. */
    fun bitmap(data: ReceiptData, scale: Float = 3f): Bitmap {
        val bitmap = Bitmap.createBitmap((WIDTH * scale).toInt(), (height(data) * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.scale(scale, scale)
        draw(canvas, data)
        return bitmap
    }

    /** PNG at 3× scale so it is sharp in chat apps. */
    fun writePng(data: ReceiptData): File {
        val bitmap = bitmap(data)
        val file = FileSharing.exportFile(context, FileSharing.receiptName(data.saleId, "png"))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }

    /** Everything the receipt prints, top to bottom, as (left, right, style). Also used by tests. */
    fun rows(d: ReceiptData): List<Row> = buildList {
        add(Row(d.businessName.ifBlank { s(R.string.app_name) }, style = Style.TITLE))
        add(Row(context.getString(R.string.receipt_number, d.saleId), d.date.display(), Style.SMALL))
        add(Row(context.getString(R.string.receipt_customer, d.customerName ?: s(R.string.walk_in_customer)), style = Style.SMALL))
        add(Row("", style = Style.RULE))
        d.lines.forEach { l ->
            add(Row(l.itemName, style = Style.BODY))
            add(Row(context.getString(R.string.line_detail, formatQty(l.quantity), l.unitName, Money.format(l.unitPrice)), Money.format(l.total), Style.SMALL))
        }
        if (d.deliveryFee > 0) add(Row(s(R.string.field_delivery_fee), Money.format(d.deliveryFee), Style.BODY))
        add(Row("", style = Style.RULE))
        add(Row(s(R.string.receipt_total), Money.format(d.total), Style.BOLD))
        add(Row(s(R.string.paid), Money.format(d.paid), Style.BODY))
        add(Row(s(R.string.balance), Money.format(d.balance), Style.BOLD))
        add(Row("", style = Style.RULE))
        add(Row(s(R.string.receipt_thanks), style = Style.CENTER))
        add(Row(s(R.string.powered_by), style = Style.FOOTER))
    }

    enum class Style(val size: Float, val height: Float) { TITLE(15f, 24f), BODY(10f, 15f), BOLD(11f, 17f), SMALL(8.5f, 13f), RULE(0f, 8f), CENTER(9.5f, 16f), FOOTER(7f, 14f) }
    data class Row(val left: String, val right: String = "", val style: Style)

    private fun height(d: ReceiptData) = PAD * 2 + rows(d).sumOf { it.style.height.toDouble() }.toFloat()

    private fun draw(canvas: Canvas, d: ReceiptData) {
        var y = PAD
        val ink = Color.rgb(0x1C, 0x1B, 0x17)
        rows(d).forEach { row ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = row.style.size
                color = if (row.style == Style.FOOTER || row.style == Style.SMALL) Color.DKGRAY else ink
                typeface = if (row.style == Style.TITLE || row.style == Style.BOLD) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            val baseline = y + row.style.height - 4f
            when (row.style) {
                Style.RULE -> canvas.drawLine(PAD, y + 4f, WIDTH - PAD, y + 4f, Paint().apply { color = Color.LTGRAY; strokeWidth = 0.7f })
                Style.TITLE, Style.CENTER, Style.FOOTER -> {
                    val text = PdfWriter.fit(row.left, p, WIDTH - 2 * PAD)
                    canvas.drawText(text, (WIDTH - p.measureText(text)) / 2, baseline, p)
                }
                else -> {
                    val right = row.right
                    canvas.drawText(PdfWriter.fit(row.left, p, WIDTH - 2 * PAD - p.measureText(right) - 6f), PAD, baseline, p)
                    if (right.isNotEmpty()) canvas.drawText(right, WIDTH - PAD - p.measureText(right), baseline, p)
                }
            }
            y += row.style.height
        }
    }

    private fun s(id: Int) = context.getString(id)

    companion object {
        const val WIDTH = 227f // ≈ 80 mm at 72 pt/inch
        const val PAD = 12f
    }
}
