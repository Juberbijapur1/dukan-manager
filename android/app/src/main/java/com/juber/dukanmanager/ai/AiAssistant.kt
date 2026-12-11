package com.juber.dukanmanager.ai

import com.juber.dukanmanager.data.DukanDatabase
import com.juber.dukanmanager.data.ShopRepository
import com.juber.dukanmanager.ui.money
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * On-device dukaan sahayak.
 *
 * Niyam (sabse upar): **AI numbers kabhi khud nahi banata.** App pehle apne data se
 * ek compact summary (context) banata hai — dukaan profile, aaj ki bikri, stock,
 * low-stock, graahak + unka udhaar, gaadiyon ke record — aur wahi model ko diya jata hai.
 * Data me jo nahi hai, jawab me "data me nahi hai" saaf likha jata hai.
 *
 * Do raste:
 * 1. Bundled GGUF model load ho (llama.cpp) → model context padh kar Hinglish me jawab deta hai.
 * 2. Model load na ho (native lib abhi stub hai) → [DataAnswers] wahi data se
 *    seedha, pakka jawab deta hai. Dono haal me numbers data se hi aate hain.
 */

// ---------- Snapshot: context ka kachcha data (dono raston ke liye ek) ----------

data class CustomerFact(
    val name: String,
    val phone: String,
    val balance: Double,
    val vehicleLabel: String,
)

data class VehicleFact(
    val number: String,
    val label: String,
    val ownerName: String,
    /** "12 Nov: Brake Pad Set ×1 — ₹1,450" jaisi aakhiri entries. */
    val recentWork: List<String>,
    val totalSpent: Double,
)

data class ShopSnapshot(
    val shopName: String,
    val ownerName: String,
    val shopPhone: String,
    val shopGstin: String,
    val todaySales: Double,
    val todayBills: Int,
    val todayProfit: Double,
    val monthGstCollected: Double,
    val monthGstPaid: Double,
    val monthGstNet: Double,
    val totalOutstanding: Double,
    val lowStock: List<String>,
    val stockLines: List<String>,
    val customers: List<CustomerFact>,
    val vehicles: List<VehicleFact>,
)

/** Room se snapshot banana — har sawal par taza. */
class AiContextBuilder(private val db: DukanDatabase) {

    suspend fun build(): ShopSnapshot {
        val profile = db.shopProfileDao().profileOnce()
        val parts = db.partDao().all().first()
        val customers = db.customerDao().all().first()
        val vehicles = db.vehicleDao().all().first()
        val bills = db.billDao().all().first()
        val balances = db.ledgerDao().balances().first()
            .associate { it.customerRemoteId to it.balance }

        val (from, to) = ShopRepository.dayRange(System.currentTimeMillis())
        val todayBills = bills.filter { it.createdAt in from until to }
        val (mFrom, mTo) = ShopRepository.monthRange(System.currentTimeMillis())
        val monthBills = bills.filter { it.createdAt in mFrom until mTo }
        val monthPurchases = db.purchaseDao().forRange(mFrom, mTo).first()
        val gstSummary = ShopRepository.summarizeGst(monthBills, monthPurchases)
        val dateFmt = SimpleDateFormat("dd MMM", Locale("en", "IN"))

        val vehicleFacts = vehicles.map { vehicle ->
            val vehicleBills = bills.filter { it.vehicleRemoteId == vehicle.remoteId }
            val work = mutableListOf<String>()
            var spent = 0.0
            for (bill in vehicleBills) {
                spent += bill.total
                val items = db.billItemDao().forBill(bill.remoteId).first()
                for (item in items) {
                    work += "${dateFmt.format(Date(bill.createdAt))}: ${item.productName} ×${item.quantity} — ${money(item.lineTotal)}"
                }
            }
            VehicleFact(
                number = vehicle.vehicleNumber,
                label = vehicle.label,
                ownerName = vehicle.customerName,
                recentWork = work.take(8),
                totalSpent = spent,
            )
        }

        return ShopSnapshot(
            shopName = profile?.shopName ?: "Apni Dukaan",
            ownerName = profile?.ownerName ?: "",
            shopPhone = profile?.phone ?: "",
            shopGstin = profile?.gstin ?: "",
            todaySales = todayBills.sumOf { it.total },
            todayBills = todayBills.size,
            todayProfit = todayBills.sumOf { it.profit },
            monthGstCollected = gstSummary.gstCollected,
            monthGstPaid = gstSummary.gstPaid,
            monthGstNet = gstSummary.netPayable,
            totalOutstanding = balances.values.sum(),
            lowStock = parts.filter { it.isLowStock }
                .map { "${it.name} (sirf ${it.quantity} bacha)" },
            stockLines = parts.map { part ->
                "${part.name} — stock ${part.quantity}, keemat ${money(part.price)}" +
                    if (part.vehicleLabel.isNotEmpty()) ", ${part.vehicleLabel} ke liye" else ""
            },
            customers = customers.map { customer ->
                CustomerFact(
                    name = customer.name,
                    phone = customer.phone,
                    balance = balances[customer.remoteId] ?: 0.0,
                    vehicleLabel = customer.vehicleModel,
                )
            },
            vehicles = vehicleFacts,
        )
    }

    /** Snapshot ko model ke liye compact text me badlo (token budget dhyaan me). */
    fun contextText(s: ShopSnapshot): String = buildString {
        appendLine("DUKAAN: ${s.shopName}; malik: ${s.ownerName.ifBlank { "—" }}; phone: ${s.shopPhone.ifBlank { "—" }}; GSTIN: ${s.shopGstin.ifBlank { "nahi bhara" }}")
        appendLine("AAJ: bikri ${money(s.todaySales)}, ${s.todayBills} bill, munafa ${money(s.todayProfit)}")
        appendLine("IS MAHINE GST: collected ${money(s.monthGstCollected)}, paid (input) ${money(s.monthGstPaid)}, net payable ${money(s.monthGstNet)}")
        appendLine("KUL BAKAYA (sab graahak): ${money(s.totalOutstanding)}")
        appendLine("LOW STOCK: ${if (s.lowStock.isEmpty()) "koi nahi" else s.lowStock.joinToString("; ")}")
        appendLine("STOCK:")
        s.stockLines.take(60).forEach { appendLine("- $it") }
        appendLine("GRAAHAK (naam — udhaar bakaya):")
        s.customers.take(40).forEach { c ->
            appendLine("- ${c.name}: ${money(c.balance)}${if (c.vehicleLabel.isNotBlank()) " (${c.vehicleLabel})" else ""}")
        }
        appendLine("GAADIYAN:")
        s.vehicles.take(30).forEach { v ->
            appendLine("- ${v.number} ${v.label}, malik ${v.ownerName.ifBlank { "—" }}, kul kharcha ${money(v.totalSpent)}")
            v.recentWork.forEach { appendLine("    $it") }
        }
    }
}

// ---------- Data se seedha jawab (model na ho tab) ----------

/**
 * Jaane-pehchane sawalon ke pakke jawab — seedha snapshot se, koi andaza nahi.
 * Jo sawal na samjhe, wahan bhi uplabdh data ka saar de deta hai.
 */
object DataAnswers {

    fun answer(question: String, s: ShopSnapshot): String {
        val q = question.lowercase()
        return when {
            // Dukaan ka naam / profile
            ("dukaan" in q && ("naam" in q || "name" in q)) || "hamari dukaan" in q ->
                buildString {
                    append("Hamari dukaan ka naam hai: ${s.shopName}.")
                    if (s.ownerName.isNotBlank()) append(" Malik: ${s.ownerName}.")
                    if (s.shopPhone.isNotBlank()) append(" Phone: ${s.shopPhone}.")
                    if (s.shopGstin.isNotBlank()) append(" GSTIN: ${s.shopGstin}.")
                }

            // Aaj ki bikri
            "aaj" in q && ("sale" in q || "bikri" in q || "kitn" in q) ->
                "Aaj ki kul bikri ${money(s.todaySales)} hai (${s.todayBills} bill bane). " +
                    "Aaj ka munafa lagbhag ${money(s.todayProfit)} hai."

            // Sabse zyada udhaar / kul bakaya
            "sabse zyada udhaar" in q || "sabse zyada bakaya" in q -> {
                val top = s.customers.filter { it.balance > 0 }.maxByOrNull { it.balance }
                if (top == null) "Abhi kisi graahak par udhaar bakaya nahi hai."
                else "Sabse zyada udhaar ${top.name} par hai: ${money(top.balance)}."
            }
            "kul bakaya" in q || "kul udhaar" in q ->
                "Sab graahakon ka kul bakaya ${money(s.totalOutstanding)} hai."

            // Is mahine ka GST
            "gst" in q && ("mahin" in q || "month" in q) ->
                "Is mahine GST collected ${money(s.monthGstCollected)}, kharid par diya (input) " +
                    "${money(s.monthGstPaid)}, net GST payable ${money(s.monthGstNet)} hai."

            // Udhaar wale log
            "udhaar wale" in q -> {
                val debtors = s.customers.filter { it.balance > 0 }
                    .sortedByDescending { it.balance }
                if (debtors.isEmpty()) "Abhi kisi graahak par udhaar bakaya nahi hai."
                else "Udhaar wale graahak: " + debtors.joinToString("; ") { "${it.name}: ${money(it.balance)}" } +
                    ". Kul bakaya ${money(s.totalOutstanding)}."
            }

            // Low stock / khatm hone wale parts
            "low stock" in q || "khatm" in q || "kam stock" in q ->
                if (s.lowStock.isEmpty()) "Abhi koi part low stock me nahi hai."
                else "Ye parts khatm hone wale hain: ${s.lowStock.joinToString("; ")}."

            // Kisi graahak ke baare me (naam match)
            else -> {
                val customer = s.customers.firstOrNull { it.name.lowercase() in q || q in it.name.lowercase() && it.name.length > 2 }
                    ?: s.customers.firstOrNull { c -> c.name.split(" ").any { part -> part.length > 2 && part.lowercase() in q } }
                if (customer != null) {
                    return buildString {
                        append("${customer.name}")
                        if (customer.vehicleLabel.isNotBlank()) append(" (${customer.vehicleLabel})")
                        append(" — udhaar bakaya: ${money(customer.balance)}.")
                        if (customer.phone.isNotBlank()) append(" Phone: ${customer.phone}.")
                    }
                }
                // Kisi gaadi ke baare me (number plate match, spaces hata kar)
                val squeezed = q.replace(" ", "")
                val vehicle = s.vehicles.firstOrNull { v ->
                    v.number.lowercase().replace(" ", "") in squeezed ||
                        v.label.isNotBlank() && v.label.lowercase() in q
                }
                if (vehicle != null) {
                    return buildString {
                        append("${vehicle.number} (${vehicle.label}), malik ${vehicle.ownerName.ifBlank { "—" }}. ")
                        append("Is gaadi par kul ${money(vehicle.totalSpent)} ka kaam/parts hue hain. ")
                        if (vehicle.recentWork.isEmpty()) append("Abhi is gaadi ka koi bill record nahi hai.")
                        else append("Record: " + vehicle.recentWork.joinToString("; ") + ".")
                    }
                }
                // Kisi part ka stock
                val stockHit = s.stockLines.firstOrNull { line ->
                    line.substringBefore(" — ").split(" ").any { w -> w.length > 3 && w.lowercase() in q }
                }
                if (stockHit != null) return stockHit + "."
                // Kuch match nahi — uplabdh data ka saar, saaf shabdon me
                "Is sawal ka pakka jawab mere paas maujood data me nahi mila. " +
                    "Main ye bata sakta hoon: aaj ki bikri ${money(s.todaySales)}, " +
                    "kul bakaya ${money(s.totalOutstanding)}, " +
                    "aur ${if (s.lowStock.isEmpty()) "koi part low stock me nahi hai" else "low stock: " + s.lowStock.joinToString(", ")}."
            }
        }
    }
}

// ---------- Assistant ----------

data class AiAnswer(
    val text: String,
    /** true = bundled model ne jawab diya; false = data se seedha jawab. */
    val fromModel: Boolean,
)

class AiAssistant(
    private val contextBuilder: AiContextBuilder,
    private val engine: LlamaEngine,
) {
    companion object {
        /** Model ke liye hidayat — numbers sirf context se, warna saaf mana. */
        const val SYSTEM_PROMPT =
            "Tum ek vehicle spare parts dukaan ke sahayak ho. Neeche dukaan ka asal data (CONTEXT) diya hai. " +
                "Jawab sirf usi data se do — numbers bilkul khud mat banao. Data me jawab na ho to saaf kaho " +
                "'ye data me nahi hai'. Jawab chhota, saaf Hinglish (Roman Hindi) me do."
    }

    suspend fun ask(question: String): AiAnswer {
        val snapshot = contextBuilder.build()
        if (engine.isReady) {
            val prompt = buildString {
                appendLine(SYSTEM_PROMPT)
                appendLine()
                appendLine("CONTEXT:")
                append(contextBuilder.contextText(snapshot))
                appendLine()
                append("SAWAL: $question")
                appendLine("JAWAB:")
            }
            return try {
                AiAnswer(engine.generate(prompt).trim(), fromModel = true)
            } catch (e: Exception) {
                AiAnswer(DataAnswers.answer(question, snapshot), fromModel = false)
            }
        }
        return AiAnswer(DataAnswers.answer(question, snapshot), fromModel = false)
    }
}
