package com.juber.dukanmanager.data

import kotlin.math.abs

/**
 * Inventory 2.0 ke shudh (pure) hisaab — koi DB/Android nahi, isliye UI,
 * repository aur AI tools teeno ek hi niyam istemal karte hain aur ye
 * aasaani se test ho sakta hai.
 *
 * Quantity negative ho sakti hai (sale kabhi block nahi hoti — UI spec);
 * summary/value me negative stock alag se gina jata hai taaki chhupa na rahe.
 */

/** Ek-jhalak inventory summary (dashboard/AI ke liye). */
data class InventorySummary(
    val totalParts: Int = 0,
    /** Sab parts ki kul quantity (negative samet). */
    val totalUnits: Int = 0,
    val lowStockCount: Int = 0,
    val outOfStockCount: Int = 0,
    /** Quantity 0 se neeche wale parts (bina stock ke bik gaye). */
    val negativeStockCount: Int = 0,
    /** Cost price par stock ki keemat (sirf positive quantity gini jati hai). */
    val stockValueAtCost: Double = 0.0,
    /** Sale price par stock ki keemat (sirf positive quantity). */
    val stockValueAtPrice: Double = 0.0,
    val categoryCount: Int = 0,
    /** Desired level se neeche wale parts ki sankhya. */
    val belowDesiredCount: Int = 0,
) {
    /** Saara stock bik jaye to lagbhag munafa. */
    val potentialProfit: Double get() = stockValueAtPrice - stockValueAtCost
}

/** Ek part ki movement/bikri gatividhi — fast/slow mover list ki row. */
data class PartMovementStats(
    val part: PartEntity,
    /** Range me biki kul quantity (positive sankhya). */
    val soldQuantity: Int = 0,
    /** Range me aayi (purchase/return) kul quantity. */
    val stockedInQuantity: Int = 0,
    val movementCount: Int = 0,
    val lastMovementAt: Long? = null,
)

/** Bikri ki ek ghatna — movement ya (purane data me) bill line se bani. */
data class SaleEvent(
    val partRemoteId: String,
    val quantity: Int,
    val timestamp: Long,
)

/** Parts list ki chhantai ke vikalp (UI dropdown ke liye). */
enum class InventorySort {
    NAME_ASC,
    QUANTITY_ASC,
    QUANTITY_DESC,
    PRICE_ASC,
    PRICE_DESC,
    VALUE_DESC,
    RECENTLY_UPDATED,
    LOW_STOCK_FIRST,
}

object InventoryTools {

    /**
     * Bharat ke aam GST slab jo app maanta hai. Pehle GST free-text tha
     * (seed data me 18/28 hain); naya/badla hua rate inhi me se hona chahiye.
     * Purana record bina rate badle save ho to uska purana rate chalega
     * (ShopRepository.savePart) — taaki purana data edit karna band na ho.
     */
    val SUPPORTED_GST_RATES: List<Double> = listOf(0.0, 5.0, 12.0, 18.0, 28.0)

    fun isSupportedGstRate(rate: Double): Boolean =
        SUPPORTED_GST_RATES.any { abs(it - rate) < 0.001 }

    /**
     * Part number ka milaan-roop: bade akshar, space/hyphen/underscore hata kar.
     * "BP-2041", "bp 2041" aur "BP2041" ek hi number maane jate hain.
     */
    fun normalizePartNumber(partNumber: String): String =
        partNumber.trim().uppercase().replace(Regex("[\\s\\-_./]"), "")

    /**
     * Part ke buniyaadi niyam. Galtiyon ki list wapas (khali = theek hai).
     * [existing] diya ho to GST sirf tab jaancha jata hai jab rate badla ho —
     * purana ajeeb rate wala record naam/keemat edit karne par nahi rukta.
     * Duplicate part-number ki jaanch yahan nahi hai (use DB chahiye) —
     * ShopRepository.findDuplicatePartNumber dekho.
     */
    fun validatePart(part: PartEntity, existing: PartEntity? = null): List<String> {
        val errors = mutableListOf<String>()
        if (part.name.isBlank()) errors += "Part ka naam zaroori hai"
        if (part.price < 0.0) errors += "Sale price 0 se kam nahi ho sakti"
        if (part.costPrice < 0.0) errors += "Cost price 0 se kam nahi ho sakti"
        if (part.price.isNaN() || part.costPrice.isNaN()) errors += "Keemat sahi sankhya honi chahiye"
        val gstChanged = existing == null || abs(existing.gstRate - part.gstRate) >= 0.001
        if (gstChanged && !isSupportedGstRate(part.gstRate)) {
            errors += "GST rate ${SUPPORTED_GST_RATES.joinToString("/")}% me se ek hona chahiye"
        }
        if (part.lowStockAt < 0) errors += "Low-stock level 0 se kam nahi ho sakta"
        if (part.desiredStockLevel < 0) errors += "Desired stock level 0 se kam nahi ho sakta"
        return errors
    }

    fun summarize(parts: List<PartEntity>): InventorySummary {
        val live = parts.filter { !it.deleted }
        return InventorySummary(
            totalParts = live.size,
            totalUnits = live.sumOf { it.quantity },
            // Health ke liye low = stock hai par threshold par/neeche; out alag gina jata hai.
            lowStockCount = live.count { it.quantity > 0 && it.quantity <= it.lowStockAt },
            outOfStockCount = live.count { it.isOutOfStock },
            negativeStockCount = live.count { it.quantity < 0 },
            stockValueAtCost = stockValue(live, atCost = true),
            stockValueAtPrice = stockValue(live, atCost = false),
            categoryCount = live.map { it.category.trim() }
                .filter { it.isNotEmpty() }.distinct().size,
            belowDesiredCount = live.count { it.shortageToDesired > 0 },
        )
    }

    /** Stock ki keemat — negative quantity 0 gini jati hai (keemat negative nahi hoti). */
    fun stockValue(parts: List<PartEntity>, atCost: Boolean): Double =
        parts.filter { !it.deleted }.sumOf { part ->
            val qty = part.quantity.coerceAtLeast(0)
            qty * if (atCost) part.costPrice else part.price
        }

    fun lowStockParts(parts: List<PartEntity>): List<PartEntity> =
        parts.filter { it.isLowStock }.sortedBy { it.quantity }

    fun outOfStockParts(parts: List<PartEntity>): List<PartEntity> =
        parts.filter { it.isOutOfStock }.sortedBy { it.quantity }

    /**
     * Khoj + filter. Query naam/part number/barcode/brand/category/vehicle/
     * supplier/rack — sab me dhoondhta hai (har shabd kahin-na-kahin milna chahiye).
     * Dhyaan: DB se aaya text bharosa-mand nahi maana jata — ye sirf milaan hai,
     * koi query/SQL nahi banti.
     */
    fun searchParts(
        parts: List<PartEntity>,
        query: String = "",
        category: String? = null,
        vehicle: String? = null,
        onlyLowStock: Boolean = false,
        onlyOutOfStock: Boolean = false,
    ): List<PartEntity> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return parts.filter { part ->
            if (part.deleted) return@filter false
            if (onlyLowStock && !part.isLowStock) return@filter false
            if (onlyOutOfStock && !part.isOutOfStock) return@filter false
            if (!category.isNullOrBlank() &&
                !part.category.equals(category.trim(), ignoreCase = true)
            ) return@filter false
            if (!vehicle.isNullOrBlank()) {
                val v = vehicle.trim().lowercase()
                val hay = listOf(
                    part.vehicleCompany, part.vehicleModel, part.vehicleVariant,
                    part.vehicleYearRange,
                ).joinToString(" ").lowercase()
                if (v !in hay) return@filter false
            }
            if (words.isEmpty()) return@filter true
            val haystack = listOf(
                part.name, part.partNumber, part.barcode, part.brand, part.category,
                part.vehicleCompany, part.vehicleModel, part.vehicleVariant,
                part.vehicleYearRange, part.supplier, part.rackLocation, part.description,
            ).joinToString(" ").lowercase()
            val normalizedNumber = normalizePartNumber(part.partNumber).lowercase()
            words.all { word -> word in haystack || word.replace("-", "") in normalizedNumber }
        }
    }

    fun sortParts(parts: List<PartEntity>, sort: InventorySort): List<PartEntity> =
        when (sort) {
            InventorySort.NAME_ASC -> parts.sortedBy { it.name.lowercase() }
            InventorySort.QUANTITY_ASC -> parts.sortedBy { it.quantity }
            InventorySort.QUANTITY_DESC -> parts.sortedByDescending { it.quantity }
            InventorySort.PRICE_ASC -> parts.sortedBy { it.price }
            InventorySort.PRICE_DESC -> parts.sortedByDescending { it.price }
            InventorySort.VALUE_DESC -> parts.sortedByDescending {
                it.quantity.coerceAtLeast(0) * it.costPrice
            }
            InventorySort.RECENTLY_UPDATED -> parts.sortedByDescending { it.updatedAt }
            InventorySort.LOW_STOCK_FIRST -> parts.sortedWith(
                compareByDescending<PartEntity> { it.isLowStock }.thenBy { it.quantity }
            )
        }

    /**
     * Har part ki gatividhi: bikri [saleEvents] se, stock-in aur aakhiri
     * movement [movements] se. Sale events repository banata hai — SALE
     * movements hon to wahi, warna purani bill lines (2.0 se pehle ka data),
     * taaki ek bikri do baar na gini jaye.
     */
    fun movementStats(
        parts: List<PartEntity>,
        movements: List<StockMovementEntity>,
        saleEvents: List<SaleEvent>,
    ): List<PartMovementStats> {
        val soldByPart = saleEvents.groupBy { it.partRemoteId }
            .mapValues { (_, events) -> events.sumOf { it.quantity } }
        val movementsByPart = movements.filter { !it.deleted }.groupBy { it.partRemoteId }
        return parts.filter { !it.deleted }.map { part ->
            val own = movementsByPart[part.remoteId].orEmpty()
            PartMovementStats(
                part = part,
                soldQuantity = soldByPart[part.remoteId] ?: 0,
                stockedInQuantity = own
                    .filter {
                        it.type == StockMovementType.PURCHASE ||
                            it.type == StockMovementType.CUSTOMER_RETURN
                    }
                    .sumOf { it.delta.coerceAtLeast(0) },
                movementCount = own.size,
                lastMovementAt = own.maxOfOrNull { it.timestamp },
            )
        }
    }

    /**
     * Bikri ghatnayein banao: range me SALE movements hon to wahi (2.0 ke baad
     * ka data), warna bill lines + bill taarikh (purana data). Dono ek saath
     * kabhi nahi ginte — ek bikri do baar nahi ginni chahiye.
     * [billCreatedAt] bill remoteId -> taarikh (deleted/na-mila bill = null/absent).
     */
    fun saleEvents(
        rangeMovements: List<StockMovementEntity>,
        billItems: List<BillItemEntity>,
        billCreatedAt: Map<String, Long?>,
        fromMillis: Long,
    ): List<SaleEvent> {
        val saleMovements = rangeMovements.filter {
            !it.deleted && it.type == StockMovementType.SALE
        }
        if (saleMovements.isNotEmpty()) {
            return saleMovements.map {
                SaleEvent(it.partRemoteId, -it.delta.coerceAtMost(0), it.timestamp)
            }
        }
        return billItems.mapNotNull { item ->
            val partRemoteId = item.productRemoteId ?: return@mapNotNull null
            val billDate = billCreatedAt[item.billRemoteId] ?: return@mapNotNull null
            if (item.deleted || billDate < fromMillis) return@mapNotNull null
            SaleEvent(partRemoteId, item.quantity, billDate)
        }
    }

    /** Sabse tez bikne wale — biki quantity ke hisaab se, sirf jinki bikri hui. */
    fun fastMovers(stats: List<PartMovementStats>, limit: Int = 10): List<PartMovementStats> =
        stats.filter { it.soldQuantity > 0 }
            .sortedWith(
                compareByDescending<PartMovementStats> { it.soldQuantity }
                    .thenByDescending { it.movementCount }
            )
            .take(limit)

    /**
     * Sabse dheere chalne wale — stock pada hai par bikri kam/nahi.
     * Pehle kam bikri, phir purana aakhiri movement (kabhi na chala ho to sabse pehle).
     */
    fun slowMovers(stats: List<PartMovementStats>, limit: Int = 10): List<PartMovementStats> =
        stats.filter { it.part.quantity > 0 }
            .sortedWith(
                compareBy<PartMovementStats> { it.soldQuantity }
                    .thenBy { it.lastMovementAt ?: Long.MIN_VALUE }
                    .thenByDescending { it.part.quantity }
            )
            .take(limit)
}
