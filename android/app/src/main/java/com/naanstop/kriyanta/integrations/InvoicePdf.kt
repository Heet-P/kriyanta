package com.naanstop.kriyanta.integrations

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import com.naanstop.kriyanta.core.Invoice
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A clean A5 invoice in the Kriyanta style (navy band, signal-yellow total), drawn with PdfDocument. */
internal object InvoicePdf {
    private const val W = 420   // A5 in PostScript points
    private const val H = 595
    private const val M = 28f
    private val NAVY = 0xFF0B1830.toInt()
    private val YELLOW = 0xFFF5C518.toInt()
    private val INK = 0xFF1B2433.toInt()
    private val MUTED = 0xFF6B7385.toInt()
    private val RULE = 0xFFDCE1EA.toInt()
    private val ZEBRA = 0xFFF3F5F9.toInt()

    fun render(context: Context, invoice: Invoice, out: File) {
        val regular = font(context, "mukta_regular") ?: Typeface.DEFAULT
        val semibold = font(context, "mukta_semibold") ?: Typeface.DEFAULT_BOLD
        val bold = font(context, "mukta_extrabold") ?: font(context, "mukta_bold") ?: Typeface.DEFAULT_BOLD
        fun paint(tf: Typeface, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT, spacing: Float = 0f) =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = size; this.color = color; textAlign = align; letterSpacing = spacing }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, 1).create())
        val c: Canvas = page.canvas
        val right = W - M

        // Header band
        fill.color = NAVY; c.drawRect(0f, 0f, W.toFloat(), 104f, fill)
        fill.color = YELLOW; c.drawRect(0f, 104f, W.toFloat(), 108f, fill)
        c.drawText("बिल  ·  TAX INVOICE", M, 34f, paint(semibold, 8.5f, YELLOW, spacing = 0.12f))
        c.drawText(fit(invoice.shop.ifBlank { "Invoice" }, paint(bold, 20f, 0xFFFFFFFF.toInt()), 230f), M, 64f, paint(bold, 20f, 0xFFFFFFFF.toInt()))
        c.drawText("Order confirmation", M, 84f, paint(regular, 9f, 0xFFB8C2D6.toInt()))
        c.drawText("INVOICE NO", right, 34f, paint(semibold, 8f, YELLOW, Paint.Align.RIGHT, 0.12f))
        c.drawText(invoice.invoiceNo, right, 60f, paint(bold, 16f, 0xFFFFFFFF.toInt(), Paint.Align.RIGHT))

        // Bill to / date
        val label = paint(semibold, 7.5f, MUTED, spacing = 0.14f)
        c.drawText("BILL TO", M, 140f, label)
        c.drawText(fit(invoice.customer.ifBlank { "Customer" }, paint(bold, 15f, NAVY), 240f), M, 160f, paint(bold, 15f, NAVY))
        c.drawText("DATE", right, 140f, paint(semibold, 7.5f, MUTED, Paint.Align.RIGHT, 0.14f))
        val date = SimpleDateFormat("d MMM yyyy", Locale("en", "IN")).format(Date(invoice.createdAt))
        c.drawText(date, right, 160f, paint(semibold, 11f, INK, Paint.Align.RIGHT))

        // Items table
        val colQty = 250f; val colRate = 322f
        var y = 188f
        fill.color = NAVY; c.drawRect(M, y, right, y + 22f, fill)
        val th = paint(semibold, 8f, 0xFFFFFFFF.toInt(), spacing = 0.1f)
        val thR = paint(semibold, 8f, 0xFFFFFFFF.toInt(), Paint.Align.RIGHT, 0.1f)
        c.drawText("ITEM", M + 10f, y + 14.5f, th)
        c.drawText("QTY", colQty, y + 14.5f, thR)
        c.drawText("RATE", colRate, y + 14.5f, thR)
        c.drawText("AMOUNT", right - 10f, y + 14.5f, thR)
        y += 22f
        val td = paint(regular, 10.5f, INK)
        val tdR = paint(regular, 10.5f, INK, Paint.Align.RIGHT)
        val tdB = paint(semibold, 10.5f, INK, Paint.Align.RIGHT)
        val rule = Paint().apply { color = RULE; strokeWidth = 0.7f }
        invoice.items.forEachIndexed { i, item ->
            if (i % 2 == 1) { fill.color = ZEBRA; c.drawRect(M, y, right, y + 26f, fill) }
            c.drawText(fit(item.name, td, colQty - M - 60f), M + 10f, y + 17f, td)
            c.drawText(Inr.number(item.qty), colQty, y + 17f, tdR)
            c.drawText(Inr.format(item.unitPrice), colRate, y + 17f, tdR)
            c.drawText(Inr.format(item.qty * item.unitPrice), right - 10f, y + 17f, tdB)
            y += 26f
            c.drawLine(M, y, right, y, rule)
        }

        // Total
        y += 16f
        fill.color = YELLOW
        c.drawRoundRect(RectF(222f, y, right, y + 40f), 4f, 4f, fill)
        c.drawText("TOTAL", 236f, y + 24.5f, paint(semibold, 9f, NAVY, spacing = 0.14f))
        c.drawText(Inr.format(invoice.total), right - 12f, y + 27f, paint(bold, 18f, NAVY, Paint.Align.RIGHT))
        val count = invoice.items.sumOf { it.qty }
        c.drawText("${Inr.number(count)} item${if (count == 1.0) "" else "s"}", M, y + 25f, paint(regular, 9.5f, MUTED))

        // Footer
        val fy = H - 46f
        c.drawLine(M, fy, right, fy, rule)
        c.drawText("Thank you for your order!", M, fy + 18f, paint(semibold, 9.5f, NAVY))
        c.drawText("Generated by Kriyanta", right, fy + 18f, paint(regular, 8.5f, MUTED, Paint.Align.RIGHT))
        c.drawText("Prepared on this phone and approved by the shop before sending.", M, fy + 31f, paint(regular, 7.5f, MUTED))
        fill.color = YELLOW; c.drawRect(0f, H - 5f, W.toFloat(), H.toFloat(), fill)

        doc.finishPage(page)
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, out.name + ".tmp")
        try {
            tmp.outputStream().use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
    }

    private fun fit(text: String, p: TextPaint, width: Float): String =
        TextUtils.ellipsize(text, p, width, TextUtils.TruncateAt.END).toString()

    private fun font(context: Context, name: String): Typeface? {
        val id = context.resources.getIdentifier(name, "font", context.packageName)
        return if (id == 0) null else runCatching { ResourcesCompat.getFont(context, id) }.getOrNull()
    }
}
