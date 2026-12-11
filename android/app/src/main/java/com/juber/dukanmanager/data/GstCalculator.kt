package com.juber.dukanmanager.data

import kotlin.math.roundToLong

/**
 * GST hisaab — DATA_MODEL.md ka "GST hisaab ka kram" bilkul waisa hi.
 * Ye pure function hai (koi Android/Room dependency nahi) taaki desktop ka
 * gst.py isse line-to-line milaya ja sake aur test ho sake.
 *
 * Kram: line total → (GST-inclusive ho to pehle base nikalo) → discount (tax se pehle)
 * → taxable value → GST (INTRA: CGST+SGST aadha-aadha, INTER: IGST pura) → round-off.
 */

/** Calculator ko di jane wali ek line — part ke snapshot values. */
data class GstLineInput(
    val name: String,
    val hsnCode: String,
    val gstRate: Double,
    val unitPrice: Double,
    val unitCost: Double,
    val quantity: Int,
)

/** Ek line ka ginna hua natija. */
data class GstLineResult(
    val input: GstLineInput,
    val lineTotal: Double,
    val taxableAmount: Double,
    val taxAmount: Double,
)

/** Pure bill ka ginna hua natija — BillEntity ke GST fields yahin se bharte hain. */
data class GstBillResult(
    val lines: List<GstLineResult>,
    val subtotal: Double,
    val discountAmount: Double,
    val taxableValue: Double,
    val cgstAmount: Double,
    val sgstAmount: Double,
    val igstAmount: Double,
    val gstTotal: Double,
    val roundOff: Double,
    val grandTotal: Double,
    val costTotal: Double,
    val profit: Double,
)

/** HSN-wise tax breakup ki ek row (bill par dikhane ke liye). */
data class HsnBreakupRow(
    val hsnCode: String,
    val gstRate: Double,
    val taxableAmount: Double,
    val taxAmount: Double,
)

object GstCalculator {

    /** 2 decimal tak round — paisa hisaab har jagah ek jaisa rahe. */
    fun round2(value: Double): Double = (value * 100).roundToLong() / 100.0

    fun calculate(
        lines: List<GstLineInput>,
        discountType: String,
        discountValue: Double,
        saleType: String,
        priceIncludesGst: Boolean,
    ): GstBillResult {
        require(lines.isNotEmpty()) { "Bill ke liye kam se kam ek line chahiye" }

        val subtotal = round2(lines.sumOf { it.unitPrice * it.quantity })

        // Kadam 2: har line ki taxable base (discount se pehle).
        val bases = lines.map { line ->
            val gross = line.unitPrice * line.quantity
            if (priceIncludesGst) gross / (1.0 + line.gstRate / 100.0) else gross
        }
        val baseTotal = bases.sum()

        // Kadam 3: discount — pehle, tax se pehle. FLAT ₹ ya PERCENT %.
        val discountAmount = when (discountType) {
            DiscountType.PERCENT -> round2(baseTotal * discountValue.coerceIn(0.0, 100.0) / 100.0)
            else -> round2(discountValue.coerceAtLeast(0.0).coerceAtMost(baseTotal))
        }
        val keepRatio = if (baseTotal > 0) (baseTotal - discountAmount) / baseTotal else 1.0

        // Kadam 4: taxable value + per-line GST.
        val lineResults = lines.mapIndexed { index, line ->
            val taxable = round2(bases[index] * keepRatio)
            GstLineResult(
                input = line,
                lineTotal = round2(line.unitPrice * line.quantity),
                taxableAmount = taxable,
                taxAmount = round2(taxable * line.gstRate / 100.0),
            )
        }
        val taxableValue = round2(lineResults.sumOf { it.taxableAmount })
        val gstTotal = round2(lineResults.sumOf { it.taxAmount })

        // Kadam 5: INTRA → CGST+SGST, INTER → IGST.
        val cgst: Double
        val sgst: Double
        val igst: Double
        if (saleType == SaleType.INTER) {
            cgst = 0.0; sgst = 0.0; igst = gstTotal
        } else {
            cgst = round2(gstTotal / 2.0); sgst = round2(gstTotal - cgst); igst = 0.0
        }

        // Kadam 6: round-off najdeeki rupee tak.
        val beforeRound = taxableValue + gstTotal
        val grandTotal = beforeRound.roundToLong().toDouble()
        val roundOff = round2(grandTotal - beforeRound)

        // Kadam 7: munafa — taxable bikri minus beché parts ki laagat.
        val costTotal = round2(lines.sumOf { it.unitCost * it.quantity })
        val profit = round2(taxableValue - costTotal)

        return GstBillResult(
            lines = lineResults,
            subtotal = subtotal,
            discountAmount = discountAmount,
            taxableValue = taxableValue,
            cgstAmount = cgst,
            sgstAmount = sgst,
            igstAmount = igst,
            gstTotal = gstTotal,
            roundOff = roundOff,
            grandTotal = grandTotal,
            costTotal = costTotal,
            profit = profit,
        )
    }

    /** Kharid par input GST: qty × per-piece base keemat × rate%. */
    fun purchaseGst(quantity: Int, purchasePrice: Double, gstRate: Double): Double =
        round2(quantity * purchasePrice * gstRate / 100.0)

    /** Bill items ko (HSN, rate) se group karke tax breakup. */
    fun hsnBreakup(items: List<BillItemEntity>): List<HsnBreakupRow> =
        items.groupBy { it.hsnCode to it.gstRate }
            .map { (key, group) ->
                HsnBreakupRow(
                    hsnCode = key.first.ifBlank { "—" },
                    gstRate = key.second,
                    taxableAmount = round2(group.sumOf { it.taxableAmount }),
                    taxAmount = round2(group.sumOf { it.taxAmount }),
                )
            }
            .sortedBy { it.hsnCode }
}

/**
 * Rakam shabdon me — Indian system (hazaar, lakh, crore), bill PDF ke liye.
 * amountInWordsIndian(2800) → "Rupees Two Thousand Eight Hundred Only"
 */
object AmountWords {
    private val ones = arrayOf(
        "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
        "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
        "Seventeen", "Eighteen", "Nineteen",
    )
    private val tens = arrayOf(
        "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety",
    )

    private fun twoDigits(n: Int): String = when {
        n < 20 -> ones[n]
        else -> listOf(tens[n / 10], ones[n % 10]).filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun threeDigits(n: Int): String = when {
        n < 100 -> twoDigits(n)
        else -> listOf(ones[n / 100] + " Hundred", twoDigits(n % 100))
            .filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun of(amount: Double): String {
        var rupees = amount.toLong()
        val paise = ((amount - rupees) * 100).roundToLong().toInt()
        if (rupees == 0L && paise == 0) return "Rupees Zero Only"
        val parts = mutableListOf<String>()
        val crore = (rupees / 10_000_000).toInt(); rupees %= 10_000_000
        val lakh = (rupees / 100_000).toInt(); rupees %= 100_000
        val thousand = (rupees / 1_000).toInt(); rupees %= 1_000
        if (crore > 0) parts += threeDigits(crore) + " Crore"
        if (lakh > 0) parts += twoDigits(lakh) + " Lakh"
        if (thousand > 0) parts += twoDigits(thousand) + " Thousand"
        if (rupees > 0) parts += threeDigits(rupees.toInt())
        var result = "Rupees " + parts.joinToString(" ")
        if (paise > 0) result += " and Paise " + twoDigits(paise)
        return "$result Only"
    }
}
