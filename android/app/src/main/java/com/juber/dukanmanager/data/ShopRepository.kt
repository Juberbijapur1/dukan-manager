package com.juber.dukanmanager.data

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import java.util.Calendar
import java.util.UUID

/** Billing screen se aane wali ek cart line. */
data class CartLine(
    val part: PartEntity,
    val quantity: Int,
) {
    val lineTotal: Double get() = part.price * quantity
}

/** Ek din ke hisaab ka summary — Dashboard aur Report dono yahi istemal karte hain. */
data class DaySummary(
    val totalSales: Double = 0.0,
    val cashReceived: Double = 0.0,
    val udhaarGiven: Double = 0.0,
    val billCount: Int = 0,
    val paymentsReceived: Double = 0.0,
    val profit: Double = 0.0,
    val gstCollected: Double = 0.0,
)

/** Ek part ki ek bikri — bill line + us bill ki taarikh/number (recent sales ke liye). */
data class PartSale(
    val bill: BillEntity,
    val item: BillItemEntity,
)

/** Ek mahine ka GSTR-style GST summary — Reports screen ke liye. */
data class GstSummary(
    val gstCollected: Double = 0.0,
    val gstPaid: Double = 0.0,
    val totalSales: Double = 0.0,
    val profit: Double = 0.0,
    val billCount: Int = 0,
) {
    /** Dena padega (negative = input credit aage jayega). */
    val netPayable: Double get() = gstCollected - gstPaid
}

/**
 * Dukaan ke saare "kaam ke niyam" ek jagah — bill banana, stock ghatana,
 * stock-in (purchase), udhaar likhna, vasuli. UI seedha DAO ko nahi chhoota;
 * sab yahan se hota hai, taaki Android aur Desktop ke niyam ek jaise rahein (DATA_MODEL.md).
 */
class ShopRepository(context: Context) {

    private val appContext = context.applicationContext
    private val db = DukanDatabase.get(appContext)
    private val profileDao = db.shopProfileDao()
    private val parts = db.partDao()
    private val purchases = db.purchaseDao()
    private val customers = db.customerDao()
    private val vehiclesDao = db.vehicleDao()
    private val bills = db.billDao()
    private val billItems = db.billItemDao()
    private val ledger = db.ledgerDao()
    private val movements = db.stockMovementDao()
    private val aiAudit = db.aiAuditLogDao()

    /**
     * Is install ki sthir pehchan (pehli baar banti hai, prefs me rehti hai) —
     * har stock movement / AI audit entry par likhi jati hai taaki pata chale
     * badlav kis device se aaya. Koi personal jaankari nahi hai isme.
     */
    val deviceId: String by lazy {
        val prefs = appContext.getSharedPreferences("dukan_device", Context.MODE_PRIVATE)
        prefs.getString("deviceId", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("deviceId", it).apply()
        }
    }

    // ---------- Shop profile ----------

    /** Profile na ho to placeholder ("Apni Dukaan") bana do — Settings me asli bharna hai. */
    suspend fun ensureProfile(): ShopProfileEntity {
        profileDao.profileOnce()?.let { return it }
        val profile = ShopProfileEntity()
        profileDao.insert(profile)
        return profile
    }

    suspend fun saveProfile(profile: ShopProfileEntity) {
        val stamped = profile.copy(updatedAt = System.currentTimeMillis(), synced = false)
        if (profile.id == 0L) profileDao.insert(stamped) else profileDao.update(stamped)
    }

    // ---------- Vehicles ----------

    suspend fun saveVehicle(vehicle: VehicleEntity) {
        val stamped = vehicle.copy(updatedAt = System.currentTimeMillis(), synced = false)
        if (vehicle.id == 0L) vehiclesDao.insert(stamped) else vehiclesDao.update(stamped)
    }

    suspend fun deleteVehicle(vehicle: VehicleEntity) {
        vehiclesDao.update(
            vehicle.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                synced = false,
            )
        )
    }

    // ---------- Parts ----------

    /**
     * Wahi part number (normalized milaan — "BP-2041" = "bp 2041") wala doosra
     * zinda part, ho to. [excludeRemoteId] apne aap ko chhodne ke liye.
     * UI save se pehle chetaavni dikha sakta hai; [savePart] khud bhi rokta hai.
     */
    suspend fun findDuplicatePartNumber(
        partNumber: String,
        excludeRemoteId: String? = null,
    ): PartEntity? {
        val normalized = InventoryTools.normalizePartNumber(partNumber)
        if (normalized.isEmpty()) return null
        return parts.withPartNumber().firstOrNull {
            it.remoteId != excludeRemoteId &&
                InventoryTools.normalizePartNumber(it.partNumber) == normalized
        }
    }

    /**
     * Part save karo (naya ya edit) — ek hi transaction me part + (quantity
     * badli ho to) stock movement.
     *
     * Niyam (Inventory 2.0):
     * - Naam zaroori, keematein >= 0, naya/badla GST rate supported slab me
     *   ([InventoryTools.validatePart]) — galti par IllegalArgumentException
     *   saaf Hinglish sandesh ke saath (UI ko pakad kar dikhana hai).
     * - Duplicate part number: naya part ya badla hua number kisi aur se takraye
     *   to reject. Purana duplicate bina number badle edit ho to chalega —
     *   purana data band nahi hota.
     * - Naya part: OPENING movement (0 quantity par bhi — history me janm dikhe).
     * - Edit me quantity badli: CORRECTION movement.
     * - createdAt edit par kabhi nahi badalta.
     * Save hua part (local id samet) wapas milta hai.
     */
    suspend fun savePart(
        part: PartEntity,
        actor: String = "owner",
        reason: String = "",
    ): PartEntity {
        val now = System.currentTimeMillis()
        return db.withTransaction {
            // remoteId hi asal pehchan hai (local id device-badla ja sakta hai).
            val existing = parts.byRemoteId(part.remoteId)
            val errors = InventoryTools.validatePart(part, existing)
            require(errors.isEmpty()) { errors.joinToString("; ") }

            val numberChanged = existing == null ||
                InventoryTools.normalizePartNumber(existing.partNumber) !=
                InventoryTools.normalizePartNumber(part.partNumber)
            if (numberChanged) {
                val duplicate = findDuplicatePartNumber(part.partNumber, part.remoteId)
                require(duplicate == null) {
                    "Part number '${part.partNumber.trim()}' pehle se '${duplicate?.name}' " +
                        "par hai — doosra number do ya usi part ko edit karo"
                }
            }

            if (existing == null) {
                val stamped = part.copy(
                    id = 0,
                    name = part.name.trim(),
                    createdAt = if (part.createdAt > 0) part.createdAt else now,
                    updatedAt = now,
                    deleted = false,
                    synced = false,
                )
                val localId = parts.insert(stamped)
                val saved = stamped.copy(id = localId)
                recordMovement(
                    part = saved,
                    type = StockMovementType.OPENING,
                    delta = saved.quantity,
                    previousQuantity = 0,
                    reason = reason.ifBlank { "Naya part — opening balance" },
                    actor = actor,
                    referenceType = MovementReferenceType.PART,
                    referenceId = saved.remoteId,
                    now = now,
                )
                saved
            } else {
                val stamped = part.copy(
                    id = existing.id,
                    name = part.name.trim(),
                    createdAt = if (existing.createdAt > 0) existing.createdAt else now,
                    updatedAt = now,
                    synced = false,
                )
                parts.update(stamped)
                val delta = stamped.quantity - existing.quantity
                if (delta != 0) {
                    recordMovement(
                        part = stamped,
                        type = StockMovementType.CORRECTION,
                        delta = delta,
                        previousQuantity = existing.quantity,
                        reason = reason.ifBlank { "Part edit me quantity sudhaari gayi" },
                        actor = actor,
                        referenceType = MovementReferenceType.PART,
                        referenceId = stamped.remoteId,
                        now = now,
                    )
                }
                stamped
            }
        }
    }

    /**
     * Stock haath se badhao/ghatao — part update + movement ek transaction me.
     * [type] se return/damage bhi yahi se hota hai:
     * CUSTOMER_RETURN (+qty), SUPPLIER_RETURN (-qty), DAMAGED (-qty),
     * MANUAL_ADJUSTMENT (aam +/-). Quantity hamesha taza DB row se ginti hai,
     * purane [part] snapshot se nahi. Part DB me na ho/deleted ho to reject.
     * Stock minus me ja sakta hai (UI spec: sale kabhi block nahi — sirf amber chetaavni).
     */
    suspend fun adjustStock(
        part: PartEntity,
        delta: Int,
        type: String = StockMovementType.MANUAL_ADJUSTMENT,
        reason: String = "",
        actor: String = "owner",
        referenceType: String = MovementReferenceType.MANUAL,
        referenceId: String? = null,
    ): PartEntity {
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val fresh = parts.byRemoteId(part.remoteId)
            require(fresh != null && !fresh.deleted) {
                "Part '${part.name}' record me nahi mila — stock adjust nahi hua"
            }
            if (delta == 0) return@withTransaction fresh
            val updated = fresh.copy(
                quantity = fresh.quantity + delta,
                updatedAt = now,
                synced = false,
            )
            parts.update(updated)
            recordMovement(
                part = updated,
                type = type,
                delta = delta,
                previousQuantity = fresh.quantity,
                reason = reason.ifBlank { defaultReasonFor(type) },
                actor = actor,
                referenceType = referenceType,
                referenceId = referenceId,
                now = now,
            )
            updated
        }
    }

    /** remoteId se stock adjust (AI tools ke liye — part object zaroori nahi). */
    suspend fun adjustStockByRemoteId(
        partRemoteId: String,
        delta: Int,
        type: String = StockMovementType.MANUAL_ADJUSTMENT,
        reason: String = "",
        actor: String = "owner",
    ): PartEntity {
        val part = parts.byRemoteId(partRemoteId)
        require(part != null && !part.deleted) { "Part record me nahi mila ($partRemoteId)" }
        return adjustStock(part, delta, type, reason, actor)
    }

    /** Graahak return — stock wapas badha. [quantity] positive do. */
    suspend fun recordCustomerReturn(
        part: PartEntity,
        quantity: Int,
        reason: String = "",
        actor: String = "owner",
    ): PartEntity {
        require(quantity > 0) { "Return quantity 0 se zyada honi chahiye" }
        return adjustStock(
            part, quantity, StockMovementType.CUSTOMER_RETURN,
            reason.ifBlank { "Graahak return" }, actor,
        )
    }

    /** Supplier ko maal wapas — stock ghata. [quantity] positive do. */
    suspend fun recordSupplierReturn(
        part: PartEntity,
        quantity: Int,
        reason: String = "",
        actor: String = "owner",
    ): PartEntity {
        require(quantity > 0) { "Return quantity 0 se zyada honi chahiye" }
        return adjustStock(
            part, -quantity, StockMovementType.SUPPLIER_RETURN,
            reason.ifBlank { "Supplier ko wapas" }, actor,
        )
    }

    /** Toota/kharab maal hatao — stock ghata. [quantity] positive do. */
    suspend fun recordDamaged(
        part: PartEntity,
        quantity: Int,
        reason: String = "",
        actor: String = "owner",
    ): PartEntity {
        require(quantity > 0) { "Damaged quantity 0 se zyada honi chahiye" }
        return adjustStock(
            part, -quantity, StockMovementType.DAMAGED,
            reason.ifBlank { "Kharab/toota maal" }, actor,
        )
    }

    suspend fun deletePart(part: PartEntity) {
        // Quantity nahi badalti, isliye movement nahi — sirf soft delete.
        // Movement history bani rehti hai (partName snapshot ke saath).
        parts.update(
            part.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                synced = false,
            )
        )
    }

    private fun defaultReasonFor(type: String): String = when (type) {
        StockMovementType.CUSTOMER_RETURN -> "Graahak return"
        StockMovementType.SUPPLIER_RETURN -> "Supplier ko wapas"
        StockMovementType.DAMAGED -> "Kharab/toota maal"
        StockMovementType.CORRECTION -> "Quantity correction"
        else -> "Haath se stock adjustment"
    }

    /**
     * Ek movement likho. Hamesha quantity badalne wale transaction ke ANDAR
     * chalao. remoteId har baar naya UUID; insert IGNORE hai isliye wahi
     * movement dobara likhne ki koshish (retry/sync) doosri entry nahi banati.
     */
    private suspend fun recordMovement(
        part: PartEntity,
        type: String,
        delta: Int,
        previousQuantity: Int,
        reason: String,
        actor: String,
        referenceType: String,
        referenceId: String?,
        now: Long,
        reversalOfRemoteId: String? = null,
    ): StockMovementEntity {
        val movement = StockMovementEntity(
            partRemoteId = part.remoteId,
            partId = part.id.takeIf { it != 0L },
            partName = part.name,
            type = type,
            delta = delta,
            previousQuantity = previousQuantity,
            newQuantity = previousQuantity + delta,
            reason = reason,
            timestamp = now,
            actor = actor,
            deviceId = deviceId,
            referenceType = referenceType,
            referenceId = referenceId,
            reversalOfRemoteId = reversalOfRemoteId,
            updatedAt = now,
            synced = false,
        )
        movements.insertIgnore(movement)
        return movement
    }

    // ---------- Inventory sawal-jawab (summary/history/movers) ----------

    /** UI ke liye live flows. */
    fun stockMovements(limit: Int = 200): Flow<List<StockMovementEntity>> =
        movements.recent(limit)

    fun movementsForPart(
        partRemoteId: String,
        limit: Int = 200,
    ): Flow<List<StockMovementEntity>> = movements.forPart(partRemoteId, limit)

    fun aiAuditLogs(limit: Int = 100): Flow<List<AiAuditLogEntity>> = aiAudit.recent(limit)

    suspend fun inventorySummary(): InventorySummary =
        InventoryTools.summarize(parts.allOnce())

    suspend fun lowStockParts(): List<PartEntity> =
        InventoryTools.lowStockParts(parts.allOnce())

    suspend fun outOfStockParts(): List<PartEntity> =
        InventoryTools.outOfStockParts(parts.allOnce())

    /** Stock ki keemat — [atCost] true = cost par, false = sale price par. */
    suspend fun inventoryValue(atCost: Boolean = true): Double =
        InventoryTools.stockValue(parts.allOnce(), atCost)

    suspend fun movementHistory(
        partRemoteId: String,
        limit: Int = 200,
    ): List<StockMovementEntity> = movements.forPartOnce(partRemoteId, limit)

    /** Ek part ki haal ki bikri (bill number/taarikh ke saath), nayi pehle. */
    suspend fun recentSalesForPart(partRemoteId: String, limit: Int = 20): List<PartSale> =
        billItems.forPart(partRemoteId, limit).mapNotNull { item ->
            bills.byRemoteId(item.billRemoteId)
                ?.takeIf { !it.deleted }
                ?.let { PartSale(it, item) }
        }.sortedByDescending { it.bill.createdAt }

    /** Ek part ki haal ki kharid (stock-in), nayi pehle. */
    suspend fun recentPurchasesForPart(
        partRemoteId: String,
        limit: Int = 20,
    ): List<PurchaseEntity> = purchases.forPart(partRemoteId, limit)

    /**
     * Pichhle [days] din ke tez bikne wale parts.
     * Bikri SALE movements se ginti hai; us range me movement hi na hon
     * (Inventory 2.0 se pehle ka data) to bill lines se — ek bikri do baar nahi.
     */
    suspend fun fastMovingParts(days: Int = 30, limit: Int = 10): List<PartMovementStats> =
        InventoryTools.fastMovers(movementStats(days), limit)

    /** Stock pada hai par bikri dheemi/nahi — pichhle [days] din ke hisaab se. */
    suspend fun slowMovingParts(days: Int = 30, limit: Int = 10): List<PartMovementStats> =
        InventoryTools.slowMovers(movementStats(days), limit)

    private suspend fun movementStats(days: Int): List<PartMovementStats> {
        val from = System.currentTimeMillis() - days.coerceAtLeast(1) * 86_400_000L
        val rangeMovements = movements.since(from)
        val items = billItems.allOnce()
        val billDates = mutableMapOf<String, Long?>()
        items.map { it.billRemoteId }.distinct().forEach { billRemoteId ->
            billDates[billRemoteId] = bills.byRemoteId(billRemoteId)
                ?.takeIf { !it.deleted }?.createdAt
        }
        val saleEvents = InventoryTools.saleEvents(rangeMovements, items, billDates, from)
        return InventoryTools.movementStats(parts.allOnce(), rangeMovements, saleEvents)
    }

    /** AI audit entry likho (InventoryAiTools istemal karta hai). */
    suspend fun logAiAudit(
        action: String,
        status: String,
        summary: String,
        details: String = "",
        partRemoteId: String? = null,
        actor: String = "ai",
    ): AiAuditLogEntity {
        val now = System.currentTimeMillis()
        val entry = AiAuditLogEntity(
            action = action,
            status = status,
            summary = summary,
            details = details,
            partRemoteId = partRemoteId,
            actor = actor,
            deviceId = deviceId,
            timestamp = now,
            updatedAt = now,
            synced = false,
        )
        aiAudit.insertIgnore(entry)
        return entry
    }

    // ---------- Stock-in / Purchases ----------

    /**
     * Supplier se parts aaye — ek hi transaction me:
     * 1. Purchase entry banti hai
     * 2. Part ka stock utna badhta hai aur costPrice is kharid keemat se update hoti hai
     */
    suspend fun recordPurchase(
        supplierName: String,
        part: PartEntity,
        quantity: Int,
        purchasePrice: Double,
        gstRate: Double = part.gstRate,
        actor: String = "owner",
    ): PurchaseEntity {
        require(quantity > 0) { "Quantity 0 se zyada honi chahiye" }
        require(purchasePrice >= 0.0 && !purchasePrice.isNaN()) {
            "Kharid keemat 0 se kam nahi ho sakti"
        }
        val now = System.currentTimeMillis()
        lateinit var purchase: PurchaseEntity
        db.withTransaction {
            val fresh = parts.byRemoteId(part.remoteId)
            require(fresh != null && !fresh.deleted) {
                "Part '${part.name}' record me nahi mila — stock-in nahi hua"
            }
            // GST: supported slab, ya part ka purana (legacy) rate jaisa hai waisa.
            require(
                InventoryTools.isSupportedGstRate(gstRate) ||
                    kotlin.math.abs(gstRate - fresh.gstRate) < 0.001
            ) {
                "GST rate ${InventoryTools.SUPPORTED_GST_RATES.joinToString("/")}% " +
                    "me se ek hona chahiye"
            }
            purchase = PurchaseEntity(
                supplierName = supplierName.trim(),
                partRemoteId = fresh.remoteId,
                partName = fresh.name,
                quantity = quantity,
                purchasePrice = purchasePrice,
                gstRate = gstRate,
                gstAmount = GstCalculator.purchaseGst(quantity, purchasePrice, gstRate),
                totalCost = quantity * purchasePrice,
                createdAt = now,
                updatedAt = now,
            )
            purchases.insert(purchase)
            val updated = fresh.copy(
                quantity = fresh.quantity + quantity,
                costPrice = purchasePrice,
                supplier = supplierName.trim().ifBlank { fresh.supplier },
                updatedAt = now,
                synced = false,
            )
            parts.update(updated)
            recordMovement(
                part = updated,
                type = StockMovementType.PURCHASE,
                delta = quantity,
                previousQuantity = fresh.quantity,
                reason = "Stock-in" + supplierName.trim()
                    .takeIf { it.isNotEmpty() }?.let { " — $it" }.orEmpty(),
                actor = actor,
                referenceType = MovementReferenceType.PURCHASE,
                referenceId = purchase.remoteId,
                now = now,
            )
        }
        return purchase
    }

    /**
     * Galat stock-in hatao (Inventory 2.0): purchase soft-delete aur utna stock
     * REVERSAL movement ke saath ghata hai, taaki quantity aur movement history
     * kabhi alag na hon. Pehle se deleted purchase dobara delete karne par kuch
     * nahi hota — stock do baar nahi ghatta. Part soft-deleted/missing ho to
     * bhi purchase delete hota hai, par quantity chhooti nahi (history me
     * part ka snapshot pehle se hai).
     */
    suspend fun deletePurchase(purchase: PurchaseEntity, actor: String = "owner") {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val fresh = purchases.byRemoteId(purchase.remoteId) ?: return@withTransaction
            if (fresh.deleted) return@withTransaction
            purchases.update(fresh.copy(deleted = true, updatedAt = now, synced = false))
            val partRemoteId = fresh.partRemoteId ?: return@withTransaction
            val part = parts.byRemoteId(partRemoteId) ?: return@withTransaction
            if (part.deleted) return@withTransaction
            val originalMovement = movements
                .forReference(MovementReferenceType.PURCHASE, fresh.remoteId)
                .firstOrNull { it.type == StockMovementType.PURCHASE }
            val updated = part.copy(
                quantity = part.quantity - fresh.quantity,
                updatedAt = now,
                synced = false,
            )
            parts.update(updated)
            recordMovement(
                part = updated,
                type = StockMovementType.REVERSAL,
                delta = -fresh.quantity,
                previousQuantity = part.quantity,
                reason = "Stock-in delete — purchase reversal",
                actor = actor,
                referenceType = MovementReferenceType.PURCHASE,
                referenceId = fresh.remoteId,
                now = now,
                reversalOfRemoteId = originalMovement?.remoteId,
            )
        }
    }

    // ---------- Customers ----------

    suspend fun saveCustomer(customer: CustomerEntity) {
        val stamped = customer.copy(updatedAt = System.currentTimeMillis(), synced = false)
        if (customer.id == 0L) customers.insert(stamped) else customers.update(stamped)
    }

    suspend fun deleteCustomer(customer: CustomerEntity) {
        customers.update(
            customer.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                synced = false,
            )
        )
    }

    // ---------- Billing ----------

    /**
     * Bill pakka karo — ek hi transaction me:
     * 1. GST hisaab GstCalculator se (discount pehle, tax baad me; CGST/SGST ya IGST; round-off)
     * 2. Bill header + lines save (graahak/gaadi/GSTIN snapshots ke saath)
     * 3. Har line ka stock ghatana
     * 4. Udhaar bacha ho aur graahak chuna ho to ledger me UDHAAR entry
     * Bana hua BillEntity wapas milta hai.
     */
    suspend fun createBill(
        lines: List<CartLine>,
        customer: CustomerEntity?,
        discountType: String = DiscountType.FLAT,
        discountValue: Double = 0.0,
        paidAmount: Double = Double.MAX_VALUE,
        saleType: String = SaleType.INTRA,
        priceIncludesGst: Boolean = false,
        vehicle: VehicleEntity? = null,
        vehicleNumber: String = "",
        vehicleModel: String = "",
        actor: String = "owner",
    ): BillEntity {
        require(lines.isNotEmpty()) { "Bill ke liye kam se kam ek part chahiye" }
        require(lines.all { it.quantity > 0 }) { "Har line ki quantity 0 se zyada honi chahiye" }
        val now = System.currentTimeMillis()
        val calc = GstCalculator.calculate(
            lines = lines.map { it.toGstInput() },
            discountType = discountType,
            discountValue = discountValue,
            saleType = saleType,
            priceIncludesGst = priceIncludesGst,
        )
        val paid = paidAmount.coerceIn(0.0, calc.grandTotal)
        val profile = ensureProfile()

        val bill = BillEntity(
            billNumber = bills.maxBillNumber() + 1,
            customerRemoteId = customer?.remoteId,
            customerName = customer?.name ?: "Walk-in",
            customerGstin = customer?.gstin ?: "",
            vehicleRemoteId = vehicle?.remoteId,
            vehicleNumber = vehicleNumber.ifBlank {
                vehicle?.vehicleNumber ?: customer?.vehicleNumber ?: ""
            },
            vehicleModel = vehicleModel.ifBlank {
                vehicle?.label ?: customer?.vehicleModel ?: ""
            },
            shopGstin = profile.gstin,
            subtotal = calc.subtotal,
            discountType = discountType,
            discount = calc.discountAmount,
            priceIncludesGst = priceIncludesGst,
            saleType = saleType,
            taxableValue = calc.taxableValue,
            cgstAmount = calc.cgstAmount,
            sgstAmount = calc.sgstAmount,
            igstAmount = calc.igstAmount,
            gstTotal = calc.gstTotal,
            roundOff = calc.roundOff,
            total = calc.grandTotal,
            costTotal = calc.costTotal,
            profit = calc.profit,
            paidAmount = paid,
            createdAt = now,
            updatedAt = now,
        )

        db.withTransaction {
            bills.insert(bill)
            insertBillLines(bill, lines, calc, now, actor, edited = false)
            val udhaar = bill.udhaarAmount
            if (udhaar > 0.0 && customer != null) {
                ledger.insert(udhaarEntry(customer.remoteId, bill, udhaar, now))
            }
        }
        return bill
    }

    /**
     * Bill EDIT — purana bill naye hisaab se dobara banta hai (bill number/taarikh wahi):
     * 1. Purani lines ka stock wapas + purani lines soft-delete
     * 2. Purani bill-linked udhaar entry soft-delete
     * 3. Naya GST hisaab, header update, nayi lines + stock kam, nayi udhaar entry (ho to)
     * PDF iske baad dobara banta hai (BillPdfGenerator) — device copy hamesha record se milti hai.
     */
    suspend fun updateBill(
        original: BillEntity,
        lines: List<CartLine>,
        customer: CustomerEntity?,
        discountType: String,
        discountValue: Double,
        paidAmount: Double,
        saleType: String,
        priceIncludesGst: Boolean,
        vehicle: VehicleEntity? = null,
        vehicleNumber: String = "",
        vehicleModel: String = "",
        actor: String = "owner",
    ): BillEntity {
        require(lines.isNotEmpty()) { "Bill ke liye kam se kam ek part chahiye" }
        require(lines.all { it.quantity > 0 }) { "Har line ki quantity 0 se zyada honi chahiye" }
        val now = System.currentTimeMillis()
        val calc = GstCalculator.calculate(
            lines = lines.map { it.toGstInput() },
            discountType = discountType,
            discountValue = discountValue,
            saleType = saleType,
            priceIncludesGst = priceIncludesGst,
        )
        val paid = paidAmount.coerceIn(0.0, calc.grandTotal)
        val profile = ensureProfile()

        val updated = original.copy(
            customerRemoteId = customer?.remoteId,
            customerName = customer?.name ?: "Walk-in",
            customerGstin = customer?.gstin ?: "",
            vehicleRemoteId = vehicle?.remoteId ?: original.vehicleRemoteId,
            vehicleNumber = vehicleNumber.ifBlank {
                vehicle?.vehicleNumber ?: original.vehicleNumber
            },
            vehicleModel = vehicleModel.ifBlank {
                vehicle?.label ?: original.vehicleModel
            },
            shopGstin = profile.gstin,
            subtotal = calc.subtotal,
            discountType = discountType,
            discount = calc.discountAmount,
            priceIncludesGst = priceIncludesGst,
            saleType = saleType,
            taxableValue = calc.taxableValue,
            cgstAmount = calc.cgstAmount,
            sgstAmount = calc.sgstAmount,
            igstAmount = calc.igstAmount,
            gstTotal = calc.gstTotal,
            roundOff = calc.roundOff,
            total = calc.grandTotal,
            costTotal = calc.costTotal,
            profit = calc.profit,
            paidAmount = paid,
            updatedAt = now,
            synced = false,
        )

        db.withTransaction {
            // 1. Purani lines: stock wapas (REVERSAL movement) + soft delete.
            //    Asal SALE movements se jod kar reversalOfRemoteId bharte hain;
            //    purana (2.0 se pehle ka) bill ho to movement na mile — tab bhi
            //    reversal likhta hai, bas link khali rehta hai.
            val originalSales = movements
                .forReference(MovementReferenceType.BILL, original.remoteId)
                .filter { it.type == StockMovementType.SALE }
                .toMutableList()
            billItems.forBillOnce(original.remoteId).forEach { old ->
                old.productRemoteId?.let { partRemoteId ->
                    parts.byRemoteId(partRemoteId)?.let { part ->
                        val restored = part.copy(
                            quantity = part.quantity + old.quantity,
                            updatedAt = now,
                            synced = false,
                        )
                        parts.update(restored)
                        val originalMovement = originalSales
                            .firstOrNull { it.partRemoteId == partRemoteId }
                        if (originalMovement != null) originalSales.remove(originalMovement)
                        recordMovement(
                            part = restored,
                            type = StockMovementType.REVERSAL,
                            delta = old.quantity,
                            previousQuantity = part.quantity,
                            reason = "Bill #${original.billNumber} edit — purani line wapas",
                            actor = actor,
                            referenceType = MovementReferenceType.BILL,
                            referenceId = original.remoteId,
                            now = now,
                            reversalOfRemoteId = originalMovement?.remoteId,
                        )
                    }
                }
                billItems.update(old.copy(deleted = true, updatedAt = now, synced = false))
            }
            // 2. Purani udhaar entry soft delete
            ledger.forBill(original.remoteId).forEach { entry ->
                ledger.update(entry.copy(deleted = true, updatedAt = now, synced = false))
            }
            // 3. Header + nayi lines + nayi udhaar
            bills.update(updated)
            insertBillLines(updated, lines, calc, now, actor, edited = true)
            val udhaar = updated.udhaarAmount
            val cust = customer ?: updated.customerRemoteId?.let { customers.byRemoteId(it) }
            if (udhaar > 0.0 && cust != null) {
                ledger.insert(udhaarEntry(cust.remoteId, updated, udhaar, now))
            }
        }
        return updated
    }

    /**
     * Lines insert + stock kam + SALE movement — createBill/updateBill dono ke liye.
     * Transaction ke andar chalao. Line ka part DB me na ho/deleted ho to poora
     * bill reject (transaction rollback) — aadha bill kabhi save nahi hota.
     * Ek hi part ki kai lines hon to har line ka alag movement banta hai aur
     * previous/new quantity ki chain sahi rehti hai.
     */
    private suspend fun insertBillLines(
        bill: BillEntity,
        lines: List<CartLine>,
        calc: GstBillResult,
        now: Long,
        actor: String,
        edited: Boolean,
    ) {
        lines.forEachIndexed { index, line ->
            val fresh = parts.byRemoteId(line.part.remoteId)
            require(fresh != null && !fresh.deleted) {
                "Part '${line.part.name}' record me nahi mila — bill save nahi hua"
            }
            val result = calc.lines[index]
            billItems.insert(
                BillItemEntity(
                    billRemoteId = bill.remoteId,
                    productRemoteId = line.part.remoteId,
                    productName = line.part.name,
                    hsnCode = line.part.hsnCode,
                    gstRate = line.part.gstRate,
                    price = line.part.price,
                    costPrice = line.part.costPrice,
                    quantity = line.quantity,
                    lineTotal = result.lineTotal,
                    taxableAmount = result.taxableAmount,
                    taxAmount = result.taxAmount,
                    updatedAt = now,
                )
            )
            val updated = fresh.copy(
                // Minus stock allowed hai (amber warning UI me) — sale block nahi hoti.
                quantity = fresh.quantity - line.quantity,
                updatedAt = now,
                synced = false,
            )
            parts.update(updated)
            recordMovement(
                part = updated,
                type = StockMovementType.SALE,
                delta = -line.quantity,
                previousQuantity = fresh.quantity,
                reason = if (edited) {
                    "Bill #${bill.billNumber} edit — nayi line"
                } else {
                    "Bill #${bill.billNumber} bikri"
                },
                actor = actor,
                referenceType = MovementReferenceType.BILL,
                referenceId = bill.remoteId,
                now = now,
            )
        }
    }

    private fun udhaarEntry(
        customerRemoteId: String,
        bill: BillEntity,
        amount: Double,
        now: Long,
    ): LedgerEntryEntity = LedgerEntryEntity(
        customerRemoteId = customerRemoteId,
        type = LedgerType.UDHAAR,
        amount = amount,
        note = "Bill #${bill.billNumber} ka udhaar",
        billRemoteId = bill.remoteId,
        createdAt = now,
        updatedAt = now,
    )

    private fun CartLine.toGstInput(): GstLineInput = GstLineInput(
        name = part.name,
        hsnCode = part.hsnCode,
        gstRate = part.gstRate,
        unitPrice = part.price,
        unitCost = part.costPrice,
        quantity = quantity,
    )

    /**
     * Galat bill hatao (Inventory 2.0): bill + lines soft-delete aur har line ka
     * stock REVERSAL movement ke saath wapas. (v1 me stock wapas nahi aata tha —
     * ab movement history ke saath wapas aata hai, warna stock hamesha kam rehta.)
     * Udhaar ledger entry jaan-boojh kar nahi chhedi jati (purana niyam).
     * Pehle se deleted bill dobara delete karne par kuch nahi hota —
     * stock do baar wapas nahi aata.
     */
    suspend fun deleteBill(bill: BillEntity, actor: String = "owner") {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val freshBill = bills.byRemoteId(bill.remoteId) ?: return@withTransaction
            if (freshBill.deleted) return@withTransaction
            val originalSales = movements
                .forReference(MovementReferenceType.BILL, freshBill.remoteId)
                .filter { it.type == StockMovementType.SALE }
                .toMutableList()
            billItems.forBillOnce(freshBill.remoteId).forEach { item ->
                item.productRemoteId?.let { partRemoteId ->
                    parts.byRemoteId(partRemoteId)?.let { part ->
                        val restored = part.copy(
                            quantity = part.quantity + item.quantity,
                            updatedAt = now,
                            synced = false,
                        )
                        parts.update(restored)
                        val originalMovement = originalSales
                            .firstOrNull { it.partRemoteId == partRemoteId }
                        if (originalMovement != null) originalSales.remove(originalMovement)
                        recordMovement(
                            part = restored,
                            type = StockMovementType.REVERSAL,
                            delta = item.quantity,
                            previousQuantity = part.quantity,
                            reason = "Bill #${freshBill.billNumber} delete — stock wapas",
                            actor = actor,
                            referenceType = MovementReferenceType.BILL,
                            referenceId = freshBill.remoteId,
                            now = now,
                            reversalOfRemoteId = originalMovement?.remoteId,
                        )
                    }
                }
                billItems.update(item.copy(deleted = true, updatedAt = now, synced = false))
            }
            bills.update(
                freshBill.copy(deleted = true, updatedAt = now, synced = false)
            )
        }
    }

    // ---------- Ledger / Udhaar ----------

    /** Graahak ne purana udhaar chukaya. */
    suspend fun recordPayment(customer: CustomerEntity, amount: Double, note: String = "Cash vasuli") {
        val now = System.currentTimeMillis()
        ledger.insert(
            LedgerEntryEntity(
                customerRemoteId = customer.remoteId,
                type = LedgerType.PAYMENT,
                amount = amount,
                note = note,
                createdAt = now,
                updatedAt = now,
            )
        )
    }

    /** Bina bill ke seedha udhaar (purana khata, haath-udhaar). */
    suspend fun addManualUdhaar(customer: CustomerEntity, amount: Double, note: String) {
        val now = System.currentTimeMillis()
        ledger.insert(
            LedgerEntryEntity(
                customerRemoteId = customer.remoteId,
                type = LedgerType.UDHAAR,
                amount = amount,
                note = note,
                createdAt = now,
                updatedAt = now,
            )
        )
    }

    suspend fun deleteLedgerEntry(entry: LedgerEntryEntity) {
        ledger.update(
            entry.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                synced = false,
            )
        )
    }

    // ---------- Report helpers ----------

    companion object {
        /** Kisi din ke [subah 12 baje, agle din 12 baje) ka day-range millis me. */
        fun dayRange(millis: Long): Pair<Long, Long> {
            val cal = Calendar.getInstance().apply {
                timeInMillis = millis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val start = cal.timeInMillis
            cal.add(Calendar.DAY_OF_MONTH, 1)
            return start to cal.timeInMillis
        }

        fun summarize(dayBills: List<BillEntity>, paymentsReceived: Double): DaySummary =
            DaySummary(
                totalSales = dayBills.sumOf { it.total },
                cashReceived = dayBills.sumOf { it.paidAmount },
                udhaarGiven = dayBills.sumOf { it.udhaarAmount },
                billCount = dayBills.size,
                paymentsReceived = paymentsReceived,
                profit = dayBills.sumOf { it.profit },
                gstCollected = dayBills.sumOf { it.gstTotal },
            )

        /** Kisi mahine ke [1 taarikh, agle mahine ki 1 taarikh) ka range millis me. */
        fun monthRange(millis: Long): Pair<Long, Long> {
            val cal = Calendar.getInstance().apply {
                timeInMillis = millis
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val start = cal.timeInMillis
            cal.add(Calendar.MONTH, 1)
            return start to cal.timeInMillis
        }

        /** Mahine ke bills + purchases se GSTR-style summary. */
        fun summarizeGst(monthBills: List<BillEntity>, monthPurchases: List<PurchaseEntity>): GstSummary =
            GstSummary(
                gstCollected = monthBills.sumOf { it.gstTotal },
                gstPaid = monthPurchases.sumOf { it.gstAmount },
                totalSales = monthBills.sumOf { it.total },
                profit = monthBills.sumOf { it.profit },
                billCount = monthBills.size,
            )
    }

    // ---------- Sample data (pehli baar khali app ke liye) ----------

    suspend fun seedSamples() {
        val now = System.currentTimeMillis()
        ensureProfile()
        val brakePad = PartEntity(
            name = "Brake Pad Set — Front", partNumber = "BP-2041", brand = "Bosch",
            vehicleCompany = "Mahindra", vehicleModel = "Bolero", rackLocation = "Rack A-2",
            hsnCode = "8708", gstRate = 18.0,
            price = 1450.0, costPrice = 1150.0, quantity = 6, lowStockAt = 2,
        )
        val oilFilter = PartEntity(
            name = "Oil Filter", partNumber = "OF-118", brand = "Mahindra Genuine",
            vehicleCompany = "Mahindra", vehicleModel = "Scorpio", rackLocation = "Rack A-4",
            hsnCode = "8421", gstRate = 18.0,
            price = 320.0, costPrice = 240.0, quantity = 3, lowStockAt = 5,
        )
        val clutch = PartEntity(
            name = "Clutch Plate", partNumber = "CL-5520", brand = "Luk",
            vehicleCompany = "Tata", vehicleModel = "Nexon", rackLocation = "Rack B-1",
            hsnCode = "8708", gstRate = 18.0,
            price = 3800.0, costPrice = 3100.0, quantity = 2, lowStockAt = 1,
        )
        val bulb = PartEntity(
            name = "Headlight Bulb H4", partNumber = "HB-H4", brand = "Philips",
            vehicleCompany = "", vehicleModel = "", rackLocation = "Rack C-3",
            hsnCode = "8539", gstRate = 28.0,
            price = 450.0, costPrice = 330.0, quantity = 14, lowStockAt = 4,
        )
        val airFilter = PartEntity(
            name = "Air Filter", partNumber = "AF-309", brand = "Purolator",
            vehicleCompany = "Maruti Suzuki", vehicleModel = "Swift", rackLocation = "Rack A-1",
            hsnCode = "8421", gstRate = 18.0,
            price = 550.0, costPrice = 410.0, quantity = 8, lowStockAt = 3,
        )
        // Sample parts ke saath OPENING movement bhi — history shuru se sahi rahe.
        db.withTransaction {
            listOf(brakePad, oilFilter, clutch, bulb, airFilter).forEach { sample ->
                val localId = parts.insert(sample)
                recordMovement(
                    part = sample.copy(id = localId),
                    type = StockMovementType.OPENING,
                    delta = sample.quantity,
                    previousQuantity = 0,
                    reason = "Sample data — opening balance",
                    actor = "owner",
                    referenceType = MovementReferenceType.PART,
                    referenceId = sample.remoteId,
                    now = now,
                )
            }
        }

        purchases.insert(
            PurchaseEntity(
                supplierName = "Sharma Auto Distributors",
                partRemoteId = brakePad.remoteId,
                partName = brakePad.name,
                quantity = 10,
                purchasePrice = 1150.0,
                gstRate = 18.0,
                gstAmount = GstCalculator.purchaseGst(10, 1150.0, 18.0),
                totalCost = 11500.0,
                createdAt = now - 2 * 86_400_000L,
                updatedAt = now - 2 * 86_400_000L,
            )
        )

        val ramesh = CustomerEntity(
            name = "Ramesh Patil", phone = "9876543210",
            vehicleNumber = "MH 12 AB 1234", vehicleModel = "Mahindra Bolero",
            address = "Gali No. 3", notes = "Roz ka graahak",
        )
        val imran = CustomerEntity(
            name = "Imran Sheikh", phone = "9812345678",
            vehicleNumber = "KA 05 MN 4321", vehicleModel = "Mahindra Scorpio",
        )
        customers.insert(ramesh)
        customers.insert(imran)

        vehiclesDao.insert(
            VehicleEntity(
                vehicleNumber = "MH 12 AB 1234",
                company = "Mahindra",
                model = "Bolero",
                customerRemoteId = ramesh.remoteId,
                customerName = ramesh.name,
            )
        )

        ledger.insert(
            LedgerEntryEntity(
                customerRemoteId = ramesh.remoteId,
                type = LedgerType.UDHAAR,
                amount = 1450.0,
                note = "Brake pad ka udhaar",
                createdAt = now - 86_400_000L,
                updatedAt = now - 86_400_000L,
            )
        )
        ledger.insert(
            LedgerEntryEntity(
                customerRemoteId = ramesh.remoteId,
                type = LedgerType.PAYMENT,
                amount = 1000.0,
                note = "Cash vasuli",
                createdAt = now - 3_600_000L,
                updatedAt = now - 3_600_000L,
            )
        )
    }
}
