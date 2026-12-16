package com.naanstop.kriyanta.integrations

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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

/**
 * The customer's A5 invoice in the app's look: midnight header with the sun-yellow K tile, "Invoice" in Fraunces with
 * the orange hand-drawn swoosh, a lilac table head, a butter total band, and a small robot in the footer.
 * All text is ink on white/cream or white on midnight (contrast ≥ 4.5:1); orange and sun are decoration only.
 * Mukta is embedded for ₹ and Devanagari.
 */
internal object InvoicePdf {
    private const val W = 420   // A5 in PostScript points
    private const val H = 595
    private const val M = 30f

    // The app's palette (ui/theme/Theme.kt, K).
    private val PAGE = 0xFFFFFCF9.toInt()
    private val CREAM = 0xFFFDF3EC.toInt()
    private val HAIRLINE = 0xFFEEDFD3.toInt()
    private val INK = 0xFF12163A.toInt()
    private val INK2 = 0xFF565A73.toInt()
    private val ROYAL = 0xFF1E2BE0.toInt()
    private val MIDNIGHT = 0xFF1A1E6A.toInt()
    private val ORANGE = 0xFFFF6E3A.toInt()
    private val SUN = 0xFFFFD362.toInt()
    private val LILAC = 0xFFE3E1FC.toInt()
    private val BUTTER = 0xFFFBE6B5.toInt()
    private val WHITE = 0xFFFFFFFF.toInt()

    /** [phone]: the customer's number for the Bill-to block, when known. */
    fun render(context: Context, invoice: Invoice, out: File, phone: String? = null) {
        val regular = font(context, "mukta_regular") ?: Typeface.DEFAULT
        val medium = font(context, "mukta_medium") ?: regular
        val semibold = font(context, "mukta_semibold") ?: Typeface.DEFAULT_BOLD
        val bold = font(context, "mukta_extrabold") ?: font(context, "mukta_bold") ?: Typeface.DEFAULT_BOLD
        val display = font(context, "fraunces_soft_extrabold") ?: bold
        val displaySoft = font(context, "fraunces_soft_semibold") ?: semibold
        fun paint(tf: Typeface, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT, spacing: Float = 0f) =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = size; this.color = color; textAlign = align; letterSpacing = spacing }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, 1).create())
        val c: Canvas = page.canvas
        val right = W - M
        fill.color = PAGE; c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill)

        // ── Header band: K tile, shop, shop line
        fill.color = MIDNIGHT; c.drawRect(0f, 0f, W.toFloat(), 86f, fill)
        kTile(c, M, 26f, 34f, semibold = bold)
        val shop = paint(bold, 17f, WHITE)
        c.drawText(fit(invoice.shop.ifBlank { "Your shop" }, shop, right - M - 48f), M + 46f, 42f, shop)
        c.drawText("Order confirmation and invoice", M + 46f, 58f, paint(medium, 9.5f, LILAC))

        // ── Title with the swoosh; number and date on the right
        val title = paint(display, 32f, INK)
        val titleY = 140f
        c.drawText("Invoice", M, titleY, title)
        swoosh(c, M, M + title.measureText("Invoice"), titleY + 9f)

        val no = paint(bold, 12.5f, ROYAL, Paint.Align.RIGHT, 0.02f)
        val noW = no.measureText(invoice.invoiceNo)
        fill.color = LILAC
        c.drawRoundRect(RectF(right - noW - 22f, 108f, right, 130f), 11f, 11f, fill)
        c.drawText(invoice.invoiceNo, right - 11f, 123.5f, no)
        val date = SimpleDateFormat("d MMM yyyy", Locale("en", "IN")).format(Date(invoice.createdAt))
        c.drawText(date, right, 146f, paint(medium, 10.5f, INK2, Paint.Align.RIGHT))

        // ── Bill to
        var y = 172f
        fill.color = CREAM
        c.drawRoundRect(RectF(M, y, right, y + 54f), 14f, 14f, fill)
        c.drawText("BILL TO", M + 14f, y + 18f, paint(semibold, 7.5f, INK2, spacing = 0.14f))
        val name = paint(bold, 15f, INK)
        c.drawText(fit(invoice.customer.ifBlank { "Customer" }, name, 230f), M + 14f, y + 40f, name)
        phone?.takeIf { it.isNotBlank() }?.let {
            c.drawText("WhatsApp", right - 14f, y + 18f, paint(semibold, 7.5f, INK2, Paint.Align.RIGHT, 0.14f))
            c.drawText(it, right - 14f, y + 40f, paint(medium, 11f, INK, Paint.Align.RIGHT))
        }

        // ── Items
        val colQty = 246f; val colRate = 318f
        y += 72f
        fill.color = LILAC
        c.drawRoundRect(RectF(M, y, right, y + 24f), 10f, 10f, fill)
        val th = paint(semibold, 8f, MIDNIGHT, spacing = 0.12f)
        val thR = paint(semibold, 8f, MIDNIGHT, Paint.Align.RIGHT, 0.12f)
        c.drawText("ITEM", M + 12f, y + 15.5f, th)
        c.drawText("QTY", colQty, y + 15.5f, thR)
        c.drawText("RATE", colRate, y + 15.5f, thR)
        c.drawText("AMOUNT", right - 12f, y + 15.5f, thR)
        y += 24f
        val td = paint(regular, 11f, INK)
        val tdR = paint(regular, 11f, INK, Paint.Align.RIGHT)
        val tdB = paint(semibold, 11f, INK, Paint.Align.RIGHT)
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HAIRLINE; strokeWidth = 0.8f }
        invoice.items.forEachIndexed { i, item ->
            c.drawText(fit(item.name, td, colQty - M - 64f), M + 12f, y + 19f, td)
            c.drawText(Inr.number(item.qty), colQty, y + 19f, tdR)
            c.drawText(Inr.format(item.unitPrice), colRate, y + 19f, tdR)
            c.drawText(Inr.format(item.qty * item.unitPrice), right - 12f, y + 19f, tdB)
            y += 28f
            if (i < invoice.items.lastIndex) c.drawLine(M + 12f, y, right - 12f, y, rule)
        }

        // ── Total
        y += 14f
        fill.color = BUTTER
        c.drawRoundRect(RectF(M, y, right, y + 50f), 16f, 16f, fill)
        val count = invoice.items.sumOf { it.qty }
        c.drawText("Total", M + 16f, y + 23f, paint(bold, 13f, INK))
        c.drawText("${Inr.number(count)} item${if (count == 1.0) "" else "s"}", M + 16f, y + 38f, paint(medium, 9f, INK2))
        c.drawText(Inr.format(invoice.total), right - 16f, y + 33f, paint(display, 24f, INK, Paint.Align.RIGHT))

        // ── Footer: robot, thank-you, small mark
        val fy = H - 74f
        c.drawLine(M, fy, right, fy, rule)
        val robot = mascot(context, 46f)
        val textX = if (robot != null) {
            val rw = 46f * robot.width / robot.height
            c.drawBitmap(robot, null, RectF(M - 4f, fy + 10f, M - 4f + rw, fy + 56f), Paint(Paint.FILTER_BITMAP_FLAG))
            M + rw + 4f
        } else M
        c.drawText("Thank you!", textX, fy + 30f, paint(displaySoft, 15f, INK))
        c.drawText("Prepared on this phone and approved by the shop before sending.", textX, fy + 45f, paint(regular, 8f, INK2))
        val made = paint(medium, 8f, INK2, Paint.Align.RIGHT)
        c.drawText("Made with Kriyanta", right - 16f, fy + 30f, made)
        kTile(c, right - 12f, fy + 21.5f, 12f, semibold = bold)
        fill.color = SUN; c.drawRect(0f, H - 4f, W.toFloat(), H.toFloat(), fill)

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

    /** The Kriyanta mark: a sun-yellow rounded tile with a midnight K. */
    private fun kTile(c: Canvas, x: Float, y: Float, size: Float, semibold: Typeface) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SUN }
        c.drawRoundRect(RectF(x, y, x + size, y + size), size * 0.28f, size * 0.28f, p)
        val k = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = semibold; textSize = size * 0.68f; color = MIDNIGHT; textAlign = Paint.Align.CENTER }
        val fm = k.fontMetrics
        c.drawText("K", x + size / 2f, y + size / 2f - (fm.ascent + fm.descent) / 2f, k)
    }

    /** The app's hand-drawn swoosh: two curved orange strokes under a title. */
    private fun swoosh(c: Canvas, left: Float, right: Float, y: Float) {
        val u = 0.8f
        val w = right - left
        val main = Path().apply {
            moveTo(left - 2 * u, y + 3 * u)
            cubicTo(left + w * 0.30f, y - 3 * u, left + w * 0.70f, y - 2 * u, right + 6 * u, y + 1 * u)
        }
        val second = Path().apply {
            moveTo(left + w * 0.18f, y + 8 * u)
            cubicTo(left + w * 0.45f, y + 4.5f * u, left + w * 0.75f, y + 5 * u, right - w * 0.06f, y + 7 * u)
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ORANGE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        p.strokeWidth = 4.2f * u; c.drawPath(main, p)
        p.strokeWidth = 3.0f * u; c.drawPath(second, p)
    }

    /** mascot_happy, scaled down so the PDF stays small (it is drawn at ~46 pt). */
    private fun mascot(context: Context, pt: Float): Bitmap? = runCatching {
        val id = context.resources.getIdentifier("mascot_happy", "drawable", context.packageName)
        if (id == 0) return null
        val src = BitmapFactory.decodeResource(context.resources, id) ?: return null
        val px = (pt * 3).toInt()
        val scale = px.toFloat() / maxOf(src.width, src.height)
        Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true)
            .also { if (it !== src) src.recycle() }
    }.getOrNull()

    private fun fit(text: String, p: TextPaint, width: Float): String =
        TextUtils.ellipsize(text, p, width, TextUtils.TruncateAt.END).toString()

    private fun font(context: Context, name: String): Typeface? {
        val id = context.resources.getIdentifier(name, "font", context.packageName)
        return if (id == 0) null else runCatching { ResourcesCompat.getFont(context, id) }.getOrNull()
    }
}
