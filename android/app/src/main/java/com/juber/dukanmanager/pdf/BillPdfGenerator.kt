package com.juber.dukanmanager.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.juber.dukanmanager.data.AmountWords
import com.juber.dukanmanager.data.BillEntity
import com.juber.dukanmanager.data.BillItemEntity
import com.juber.dukanmanager.data.GstCalculator
import com.juber.dukanmanager.data.SaleType
import com.juber.dukanmanager.data.ShopProfileEntity
import com.juber.dukanmanager.ui.money
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bill ka PDF roop — DATA_MODEL.md "Bill ke do roop" dekho.
 *
 * Bill bante hi (aur har edit ke baad) yahan se tax-invoice PDF banta hai:
 * dukaan naam/GSTIN header, bill no + taarikh, graahak + gaadi, lines (HSN ke saath),
 * HSN-wise GST breakup, discount, round-off, grand total **shabdon me**.
 * File: `Bills/Bill_<billNumber>_<yyyy-MM-dd>.pdf` — edit par wahi file overwrite hoti hai,
 * taaki device copy hamesha app record se mile. PDF sirf copy hai; sach database record hai.
 *
 * Sirf Android framework (android.graphics.pdf) — koi bahari library nahi.
 */
object BillPdfGenerator {

    private const val PAGE_W = 595 // A4 points
    private const val PAGE_H = 842
    private const val MARGIN = 36f

    /** Bills folder — external files (FileProvider se share hota hai), na mile to internal. */
    fun billsDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "Bills").apply { mkdirs() }
    }

    fun fileFor(context: Context, bill: BillEntity): File {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(bill.createdAt))
        return File(billsDir(context), "Bill_${bill.billNumber}_$date.pdf")
    }

    /** PDF banao (ya edit ke baad dobara banao — wahi file overwrite). Bani file wapas. */
    fun generate(
        context: Context,
        profile: ShopProfileEntity,
        bill: BillEntity,
        items: List<BillItemEntity>,
    ): File {
        val doc = PdfDocument()
        val bold = Paint().apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val normal = Paint().apply { typeface = Typeface.SANS_SERIF }
        val right = Paint(normal).apply { textAlign = Paint.Align.RIGHT }
        val rightBold = Paint(bold).apply { textAlign = Paint.Align.RIGHT }

        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
        var canvas = page.canvas
        var y = MARGIN

        fun newPage() {
            doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            canvas = page.canvas
            y = MARGIN
        }
        fun line(text: String, x: Float, size: Float, paint: Paint, dy: Float = size + 6f) {
            paint.textSize = size
            canvas.drawText(text, x, y, paint)
            y += dy
        }
        fun rule() {
            val p = Paint().apply { strokeWidth = 1f }
            canvas.drawLine(MARGIN, y, PAGE_W - MARGIN, y, p)
            y += 10f
        }

        // ---------- Header: dukaan ----------
        line(profile.shopName.ifBlank { "Apni Dukaan" }, MARGIN, 20f, bold, 26f)
        if (profile.address.isNotBlank()) line(profile.address, MARGIN, 10f, normal, 14f)
        val contactLine = buildString {
            if (profile.phone.isNotBlank()) append("Phone: ${profile.phone}")
            if (profile.ownerName.isNotBlank()) {
                if (isNotEmpty()) append("  •  ")
                append("Malik: ${profile.ownerName}")
            }
        }
        if (contactLine.isNotEmpty()) line(contactLine, MARGIN, 10f, normal, 14f)
        if (profile.gstin.isNotBlank() || bill.shopGstin.isNotBlank()) {
            line("GSTIN: ${profile.gstin.ifBlank { bill.shopGstin }}", MARGIN, 10f, bold, 16f)
        }
        rule()
        line("TAX INVOICE", MARGIN, 13f, bold, 18f)

        // ---------- Bill meta ----------
        val dateText = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale("en", "IN")).format(Date(bill.createdAt))
        line("Bill No: ${bill.billNumber}    Date: $dateText", MARGIN, 11f, normal, 15f)
        line("Graahak: ${bill.customerName}", MARGIN, 11f, normal, 15f)
        if (bill.customerGstin.isNotBlank()) line("Graahak GSTIN: ${bill.customerGstin}", MARGIN, 10f, normal, 14f)
        if (bill.vehicleNumber.isNotBlank() || bill.vehicleModel.isNotBlank()) {
            line("Gaadi: ${bill.vehicleModel} — ${bill.vehicleNumber}".trim(' ', '—'), MARGIN, 11f, normal, 16f)
        }
        rule()

        // ---------- Lines ----------
        bold.textSize = 10f
        canvas.drawText("Part", MARGIN, y, bold)
        canvas.drawText("HSN", 300f, y, bold)
        canvas.drawText("Qty", 360f, y, bold)
        canvas.drawText("Rate", 470f, y, rightBold.apply { textSize = 10f })
        canvas.drawText("Amount", PAGE_W - MARGIN, y, rightBold)
        y += 14f
        rule()
        for (item in items) {
            if (y > PAGE_H - 190f) newPage()
            normal.textSize = 10f
            val name = if (item.productName.length > 38) item.productName.take(37) + "…" else item.productName
            canvas.drawText(name, MARGIN, y, normal)
            canvas.drawText(item.hsnCode.ifBlank { "—" }, 300f, y, normal)
            canvas.drawText(item.quantity.toString(), 360f, y, normal)
            right.textSize = 10f
            canvas.drawText(money(item.price), 470f, y, right)
            canvas.drawText(money(item.lineTotal), PAGE_W - MARGIN, y, right)
            y += 13f
            normal.textSize = 8f
            canvas.drawText(
                "GST ${trimRate(item.gstRate)}% • Taxable ${money(item.taxableAmount)} • Tax ${money(item.taxAmount)}",
                MARGIN + 8f, y, normal,
            )
            y += 15f
        }
        rule()

        // ---------- HSN-wise breakup ----------
        if (y > PAGE_H - 170f) newPage()
        line("GST Breakup (HSN-wise)", MARGIN, 11f, bold, 15f)
        for (row in GstCalculator.hsnBreakup(items)) {
            normal.textSize = 10f
            canvas.drawText(
                "HSN ${row.hsnCode} @ ${trimRate(row.gstRate)}%",
                MARGIN, y, normal,
            )
            right.textSize = 10f
            canvas.drawText(
                "Taxable ${money(row.taxableAmount)} • Tax ${money(row.taxAmount)}",
                PAGE_W - MARGIN, y, right,
            )
            y += 14f
        }
        y += 4f
        rule()

        // ---------- Totals ----------
        fun totalRow(label: String, value: String, isBold: Boolean = false) {
            val labelPaint = if (isBold) bold else normal
            val valuePaint = if (isBold) rightBold else right
            labelPaint.textSize = 11f; valuePaint.textSize = 11f
            canvas.drawText(label, 330f, y, labelPaint)
            canvas.drawText(value, PAGE_W - MARGIN, y, valuePaint)
            y += 15f
        }
        totalRow("Subtotal", money(bill.subtotal))
        if (bill.discount > 0) totalRow("Discount", "− " + money(bill.discount))
        totalRow("Taxable Value", money(bill.taxableValue))
        if (bill.saleType == SaleType.INTER) {
            totalRow("IGST", money(bill.igstAmount))
        } else {
            totalRow("CGST", money(bill.cgstAmount))
            totalRow("SGST", money(bill.sgstAmount))
        }
        if (bill.roundOff != 0.0) totalRow("Round Off", money(bill.roundOff))
        totalRow("GRAND TOTAL", money(bill.total), isBold = true)
        y += 2f
        line("Shabdon me: ${AmountWords.of(bill.total)}", MARGIN, 9.5f, normal, 14f)
        line(
            "Cash mila: ${money(bill.paidAmount)}" +
                if (bill.udhaarAmount > 0) "   •   Udhaar baki: ${money(bill.udhaarAmount)}" else "   •   Pura bhugtan ho gaya",
            MARGIN, 10f, normal, 18f,
        )
        rule()
        line("Dhanyavaad! — DukanManager se bana bill.", MARGIN, 9f, normal, 12f)

        doc.finishPage(page)
        val out = fileFor(context, bill)
        FileOutputStream(out).use { doc.writeTo(it) }
        doc.close()
        return out
    }

    /** WhatsApp/share ke liye chooser intent (FileProvider URI ke saath). */
    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Bill bhejo")
    }

    private fun trimRate(rate: Double): String =
        if (rate == rate.toLong().toDouble()) rate.toLong().toString() else rate.toString()
}
