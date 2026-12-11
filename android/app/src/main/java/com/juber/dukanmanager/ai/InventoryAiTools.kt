package com.juber.dukanmanager.ai

import com.juber.dukanmanager.data.AiAuditStatus
import com.juber.dukanmanager.data.DukanDatabase
import com.juber.dukanmanager.data.InventorySummary
import com.juber.dukanmanager.data.InventoryTools
import com.juber.dukanmanager.data.PartEntity
import com.juber.dukanmanager.data.PartMovementStats
import com.juber.dukanmanager.data.PartSale
import com.juber.dukanmanager.data.PurchaseEntity
import com.juber.dukanmanager.data.ShopRepository
import com.juber.dukanmanager.data.StockMovementEntity
import com.juber.dukanmanager.data.StockMovementType
import com.juber.dukanmanager.data.newRemoteId

/**
 * AI sahayak ke controlled inventory tools (Inventory 2.0).
 *
 * Suraksha niyam:
 * - Read tools sirf structured data dete hain — AI number khud nahi banata.
 * - Action tools seedha kuch NAHI badalte. Pehle ek [PreparedInventoryAction]
 *   banta hai (validate karke), malik ko summary dikhta hai, aur sirf
 *   [confirmPreparedAction] par asal badlav hota hai — woh bhi
 *   [ShopRepository] ke niyamon se (movement + validation samet).
 * - Har prepare/confirm/reject/fail ai_audit_logs me likha jata hai.
 * - DB ka text (part naam/notes aadi) bharosa-mand nahi hai: yahan woh sirf
 *   data ki tarah padha/dikhaya jata hai, kabhi instruction ki tarah nahi.
 *   Koi SQL, shell ya file access in tools me hai hi nahi.
 * - Taiyaar action 10 minute me expire ho jata hai; ek baar confirm/reject
 *   ke baad dobara nahi chal sakta.
 *
 * [repository] null ho to sirf read tools chalte hain (action confirm par
 * saaf error milega) — AiAssistant ka bina-context fallback yahi istemal karta hai.
 */
class InventoryAiTools(
    private val db: DukanDatabase,
    private val repository: ShopRepository? = null,
) {
    companion object {
        /** Tool naam — audit log aur UI dono yahi istemal karein. */
        const val TOOL_SEARCH_PARTS = "search_parts"
        const val TOOL_GET_PART_DETAILS = "get_part_details"
        const val TOOL_GET_STOCK_QUANTITY = "get_stock_quantity"
        const val TOOL_GET_LOW_STOCK = "get_low_stock_parts"
        const val TOOL_GET_OUT_OF_STOCK = "get_out_of_stock_parts"
        const val TOOL_GET_MOVEMENT_HISTORY = "get_stock_movement_history"
        const val TOOL_GET_SUMMARY = "get_inventory_summary"
        const val TOOL_GET_FAST_MOVING = "get_fast_moving_parts"
        const val TOOL_GET_SLOW_MOVING = "get_slow_moving_parts"
        const val TOOL_GET_VALUE = "get_inventory_value"
        const val TOOL_CREATE_PART = "create_part"
        const val TOOL_UPDATE_PART = "update_part"
        const val TOOL_RECORD_STOCK_IN = "record_stock_in"
        const val TOOL_ADJUST_STOCK = "adjust_stock"
        const val TOOL_RECORD_STOCK_RETURN = "record_stock_return"

        const val PREPARED_ACTION_TTL_MILLIS: Long = 10 * 60 * 1000L
    }

    // ---------- Structured result prakar ----------

    /** Part khoj ka natija — ek mila, kai mile (chunna padega), ya nahi mila. */
    sealed interface PartResolution {
        data class Found(val part: PartEntity) : PartResolution
        data class Ambiguous(val candidates: List<PartEntity>) : PartResolution
        data object NotFound : PartResolution
    }

    /** Ek part ki poori jaankari — part + haal ki history/bikri/kharid. */
    data class PartDetails(
        val part: PartEntity,
        val recentMovements: List<StockMovementEntity>,
        val recentSales: List<PartSale>,
        val recentPurchases: List<PurchaseEntity>,
    )

    /** Taiyaar (par abhi na chala) action — UI summary dikha kar pushti maange. */
    data class PreparedInventoryAction(
        val id: String,
        val tool: String,
        val summary: String,
        val details: String,
        val partRemoteId: String?,
        val createdAt: Long,
        val expiresAt: Long,
        val requiresConfirmation: Boolean = true,
    )

    /** Confirm/reject ka natija. */
    data class AiActionResult(
        val success: Boolean,
        val message: String,
        val part: PartEntity? = null,
    )

    /** update_part ke badlav — jo field null hai woh nahi badlega. */
    data class PartChanges(
        val name: String? = null,
        val partNumber: String? = null,
        val brand: String? = null,
        val category: String? = null,
        val barcode: String? = null,
        val unit: String? = null,
        val supplier: String? = null,
        val description: String? = null,
        val notes: String? = null,
        val vehicleCompany: String? = null,
        val vehicleModel: String? = null,
        val vehicleVariant: String? = null,
        val vehicleYearRange: String? = null,
        val rackLocation: String? = null,
        val hsnCode: String? = null,
        val gstRate: Double? = null,
        val price: Double? = null,
        val costPrice: Double? = null,
        val quantity: Int? = null,
        val lowStockAt: Int? = null,
        val desiredStockLevel: Int? = null,
    )

    private sealed interface PendingPayload {
        data class CreatePart(val part: PartEntity) : PendingPayload
        data class UpdatePart(val part: PartEntity) : PendingPayload
        data class StockIn(
            val partRemoteId: String,
            val supplierName: String,
            val quantity: Int,
            val purchasePrice: Double,
            val gstRate: Double,
        ) : PendingPayload

        data class Adjust(
            val partRemoteId: String,
            val delta: Int,
            val type: String,
            val reason: String,
        ) : PendingPayload
    }

    private data class Pending(
        val action: PreparedInventoryAction,
        val payload: PendingPayload,
    )

    private val pending = LinkedHashMap<String, Pending>()

    // ---------- Read tools ----------

    /** Naam/number/barcode/brand/category/vehicle se parts khojo. */
    suspend fun searchParts(query: String, limit: Int = 20): List<PartEntity> =
        InventoryTools.searchParts(db.partDao().allOnce(), query).take(limit)

    /**
     * Query ko ek part me badlo: pehle remoteId, phir exact part number/barcode,
     * phir khoj. Kai milein to [PartResolution.Ambiguous] — AI andaza nahi lagayega.
     */
    suspend fun resolvePart(query: String): PartResolution {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return PartResolution.NotFound
        db.partDao().byRemoteId(trimmed)?.takeIf { !it.deleted }?.let {
            return PartResolution.Found(it)
        }
        val all = db.partDao().allOnce()
        val normalized = InventoryTools.normalizePartNumber(trimmed)
        val exact = all.filter {
            InventoryTools.normalizePartNumber(it.partNumber) == normalized ||
                (it.barcode.isNotBlank() && it.barcode.trim() == trimmed)
        }
        if (exact.size == 1) return PartResolution.Found(exact.first())
        if (exact.size > 1) return PartResolution.Ambiguous(exact)
        val hits = InventoryTools.searchParts(all, trimmed)
        return when {
            hits.isEmpty() -> PartResolution.NotFound
            hits.size == 1 -> PartResolution.Found(hits.first())
            else -> {
                // Naam ka exact milaan ho to wahi, warna chunna padega.
                val nameExact = hits.filter { it.name.equals(trimmed, ignoreCase = true) }
                if (nameExact.size == 1) PartResolution.Found(nameExact.first())
                else PartResolution.Ambiguous(hits.take(10))
            }
        }
    }

    /**
     * Sawal ke vaakya me jinke naam/part number/barcode aaye hon woh parts —
     * sabse lamba naam pehle (zyada pakka milaan). AiAssistant isse tay karta
     * hai ki sawal kisi khaas part ke baare me hai ya nahi.
     */
    suspend fun mentionedParts(question: String): List<PartEntity> {
        val q = question.lowercase()
        val normalizedQuestion = InventoryTools.normalizePartNumber(question).lowercase()
        return db.partDao().allOnce().filter { part ->
            part.name.length > 2 && part.name.lowercase() in q ||
                part.partNumber.isNotBlank() &&
                InventoryTools.normalizePartNumber(part.partNumber).lowercase()
                    .let { it.length > 2 && it in normalizedQuestion } ||
                part.barcode.isNotBlank() && part.barcode.trim() in question
        }.sortedByDescending { it.name.length }
    }

    suspend fun getPartDetails(query: String): PartResolution = resolvePart(query)

    /** Part mile to uski poori detail; na mile/kai milein to null + resolution alag se lo. */
    suspend fun getPartDetailsOrNull(query: String, historyLimit: Int = 10): PartDetails? {
        val part = (resolvePart(query) as? PartResolution.Found)?.part ?: return null
        return partDetails(part, historyLimit)
    }

    suspend fun partDetails(part: PartEntity, historyLimit: Int = 10): PartDetails {
        val sales = db.billItemDao().forPart(part.remoteId, historyLimit).mapNotNull { item ->
            db.billDao().byRemoteId(item.billRemoteId)
                ?.takeIf { !it.deleted }
                ?.let { PartSale(it, item) }
        }.sortedByDescending { it.bill.createdAt }
        return PartDetails(
            part = part,
            recentMovements = db.stockMovementDao().forPartOnce(part.remoteId, historyLimit),
            recentSales = sales,
            recentPurchases = db.purchaseDao().forPart(part.remoteId, historyLimit),
        )
    }

    /** Sirf quantity — part na mile to null (AI "data me nahi hai" kahega). */
    suspend fun getStockQuantity(query: String): Int? =
        (resolvePart(query) as? PartResolution.Found)?.part?.quantity

    suspend fun getLowStockParts(): List<PartEntity> =
        InventoryTools.lowStockParts(db.partDao().allOnce())

    suspend fun getOutOfStockParts(): List<PartEntity> =
        InventoryTools.outOfStockParts(db.partDao().allOnce())

    suspend fun getStockMovementHistory(
        query: String,
        limit: Int = 20,
    ): List<StockMovementEntity>? {
        val part = (resolvePart(query) as? PartResolution.Found)?.part ?: return null
        return db.stockMovementDao().forPartOnce(part.remoteId, limit)
    }

    suspend fun getInventorySummary(): InventorySummary =
        InventoryTools.summarize(db.partDao().allOnce())

    /** Stock ki keemat — [atCost] true = cost par, false = sale price par. */
    suspend fun getInventoryValue(atCost: Boolean = true): Double =
        InventoryTools.stockValue(db.partDao().allOnce(), atCost)

    suspend fun getFastMovingParts(days: Int = 30, limit: Int = 10): List<PartMovementStats> =
        InventoryTools.fastMovers(movementStats(days), limit)

    suspend fun getSlowMovingParts(days: Int = 30, limit: Int = 10): List<PartMovementStats> =
        InventoryTools.slowMovers(movementStats(days), limit)

    private suspend fun movementStats(days: Int): List<PartMovementStats> {
        val from = System.currentTimeMillis() - days.coerceAtLeast(1) * 86_400_000L
        val rangeMovements = db.stockMovementDao().since(from)
        val items = db.billItemDao().allOnce()
        val billDates = mutableMapOf<String, Long?>()
        items.map { it.billRemoteId }.distinct().forEach { billRemoteId ->
            billDates[billRemoteId] = db.billDao().byRemoteId(billRemoteId)
                ?.takeIf { !it.deleted }?.createdAt
        }
        val saleEvents = InventoryTools.saleEvents(rangeMovements, items, billDates, from)
        return InventoryTools.movementStats(db.partDao().allOnce(), rangeMovements, saleEvents)
    }

    // ---------- Action taiyaari (koi badlav nahi, sirf validation + audit) ----------

    suspend fun prepareCreatePart(
        name: String,
        partNumber: String = "",
        brand: String = "",
        category: String = "",
        barcode: String = "",
        unit: String = "piece",
        supplier: String = "",
        description: String = "",
        notes: String = "",
        vehicleCompany: String = "",
        vehicleModel: String = "",
        vehicleVariant: String = "",
        vehicleYearRange: String = "",
        rackLocation: String = "",
        hsnCode: String = "",
        gstRate: Double = 18.0,
        price: Double = 0.0,
        costPrice: Double = 0.0,
        quantity: Int = 0,
        lowStockAt: Int = 2,
        desiredStockLevel: Int = 0,
    ): PreparedInventoryAction {
        val part = PartEntity(
            name = name.trim(),
            partNumber = partNumber.trim(),
            brand = brand.trim(),
            category = category.trim(),
            barcode = barcode.trim(),
            unit = unit.trim().ifEmpty { "piece" },
            supplier = supplier.trim(),
            description = description.trim(),
            notes = notes.trim(),
            vehicleCompany = vehicleCompany.trim(),
            vehicleModel = vehicleModel.trim(),
            vehicleVariant = vehicleVariant.trim(),
            vehicleYearRange = vehicleYearRange.trim(),
            rackLocation = rackLocation.trim(),
            hsnCode = hsnCode.trim(),
            gstRate = gstRate,
            price = price,
            costPrice = costPrice,
            quantity = quantity,
            lowStockAt = lowStockAt,
            desiredStockLevel = desiredStockLevel,
        )
        val errors = InventoryTools.validatePart(part).toMutableList()
        repository?.findDuplicatePartNumber(part.partNumber)?.let { duplicate ->
            errors += "Part number '${part.partNumber}' pehle se '${duplicate.name}' par hai"
        }
        require(errors.isEmpty()) { errors.joinToString("; ") }
        return prepare(
            tool = TOOL_CREATE_PART,
            summary = "Naya part banao: ${part.name}" +
                (if (part.partNumber.isNotBlank()) " (${part.partNumber})" else "") +
                ", stock ${part.quantity} ${part.unit}, keemat ₹${trimNumber(part.price)}",
            details = "name=${part.name}; partNumber=${part.partNumber}; brand=${part.brand}; " +
                "category=${part.category}; quantity=${part.quantity}; price=${part.price}; " +
                "costPrice=${part.costPrice}; gstRate=${part.gstRate}",
            partRemoteId = part.remoteId,
            payload = PendingPayload.CreatePart(part),
        )
    }

    suspend fun prepareUpdatePart(
        partRemoteId: String,
        changes: PartChanges,
    ): PreparedInventoryAction {
        val existing = requireLivePart(partRemoteId)
        val updated = existing.copy(
            name = changes.name?.trim() ?: existing.name,
            partNumber = changes.partNumber?.trim() ?: existing.partNumber,
            brand = changes.brand?.trim() ?: existing.brand,
            category = changes.category?.trim() ?: existing.category,
            barcode = changes.barcode?.trim() ?: existing.barcode,
            unit = changes.unit?.trim()?.ifEmpty { existing.unit } ?: existing.unit,
            supplier = changes.supplier?.trim() ?: existing.supplier,
            description = changes.description?.trim() ?: existing.description,
            notes = changes.notes?.trim() ?: existing.notes,
            vehicleCompany = changes.vehicleCompany?.trim() ?: existing.vehicleCompany,
            vehicleModel = changes.vehicleModel?.trim() ?: existing.vehicleModel,
            vehicleVariant = changes.vehicleVariant?.trim() ?: existing.vehicleVariant,
            vehicleYearRange = changes.vehicleYearRange?.trim() ?: existing.vehicleYearRange,
            rackLocation = changes.rackLocation?.trim() ?: existing.rackLocation,
            hsnCode = changes.hsnCode?.trim() ?: existing.hsnCode,
            gstRate = changes.gstRate ?: existing.gstRate,
            price = changes.price ?: existing.price,
            costPrice = changes.costPrice ?: existing.costPrice,
            quantity = changes.quantity ?: existing.quantity,
            lowStockAt = changes.lowStockAt ?: existing.lowStockAt,
            desiredStockLevel = changes.desiredStockLevel ?: existing.desiredStockLevel,
        )
        val errors = InventoryTools.validatePart(updated, existing).toMutableList()
        if (InventoryTools.normalizePartNumber(updated.partNumber) !=
            InventoryTools.normalizePartNumber(existing.partNumber)
        ) {
            repository?.findDuplicatePartNumber(updated.partNumber, existing.remoteId)
                ?.let { duplicate ->
                    errors += "Part number '${updated.partNumber}' pehle se " +
                        "'${duplicate.name}' par hai"
                }
        }
        require(errors.isEmpty()) { errors.joinToString("; ") }
        val changedFields = describeChanges(existing, updated)
        require(changedFields.isNotEmpty()) { "Koi badlav nahi diya gaya" }
        return prepare(
            tool = TOOL_UPDATE_PART,
            summary = "Part badlo: ${existing.name} — $changedFields",
            details = "partRemoteId=${existing.remoteId}; changes=$changedFields",
            partRemoteId = existing.remoteId,
            payload = PendingPayload.UpdatePart(updated),
        )
    }

    suspend fun prepareRecordStockIn(
        partRemoteId: String,
        quantity: Int,
        purchasePrice: Double,
        supplierName: String = "",
        gstRate: Double? = null,
    ): PreparedInventoryAction {
        val part = requireLivePart(partRemoteId)
        require(quantity > 0) { "Stock-in quantity 0 se zyada honi chahiye" }
        require(purchasePrice >= 0.0 && !purchasePrice.isNaN()) {
            "Kharid keemat 0 se kam nahi ho sakti"
        }
        val rate = gstRate ?: part.gstRate
        require(
            InventoryTools.isSupportedGstRate(rate) ||
                kotlin.math.abs(rate - part.gstRate) < 0.001
        ) { "GST rate supported slab me se ek hona chahiye" }
        return prepare(
            tool = TOOL_RECORD_STOCK_IN,
            summary = "Stock-in: ${part.name} +$quantity ${part.unit}" +
                (if (supplierName.isNotBlank()) " (${supplierName.trim()} se)" else "") +
                ", kharid keemat ₹${trimNumber(purchasePrice)}; " +
                "stock ${part.quantity} se ${part.quantity + quantity} hoga",
            details = "partRemoteId=${part.remoteId}; quantity=$quantity; " +
                "purchasePrice=$purchasePrice; supplier=${supplierName.trim()}; gstRate=$rate",
            partRemoteId = part.remoteId,
            payload = PendingPayload.StockIn(
                partRemoteId = part.remoteId,
                supplierName = supplierName.trim(),
                quantity = quantity,
                purchasePrice = purchasePrice,
                gstRate = rate,
            ),
        )
    }

    suspend fun prepareAdjustStock(
        partRemoteId: String,
        delta: Int,
        type: String = StockMovementType.MANUAL_ADJUSTMENT,
        reason: String = "",
    ): PreparedInventoryAction {
        val part = requireLivePart(partRemoteId)
        require(delta != 0) { "Adjustment 0 nahi ho sakta" }
        require(type in ADJUSTABLE_TYPES) { "Is prakar ka adjustment AI se nahi hota: $type" }
        return prepare(
            tool = TOOL_ADJUST_STOCK,
            summary = "Stock adjust: ${part.name} ${if (delta > 0) "+$delta" else "$delta"} " +
                "${part.unit} ($type); stock ${part.quantity} se ${part.quantity + delta} hoga",
            details = "partRemoteId=${part.remoteId}; delta=$delta; type=$type; " +
                "reason=${reason.trim()}",
            partRemoteId = part.remoteId,
            payload = PendingPayload.Adjust(part.remoteId, delta, type, reason.trim()),
        )
    }

    /** Return taiyaar karo — graahak se wapas (+stock) ya supplier ko wapas (-stock). */
    suspend fun prepareRecordStockReturn(
        partRemoteId: String,
        quantity: Int,
        fromCustomer: Boolean = true,
        reason: String = "",
    ): PreparedInventoryAction {
        val part = requireLivePart(partRemoteId)
        require(quantity > 0) { "Return quantity 0 se zyada honi chahiye" }
        val type = if (fromCustomer) {
            StockMovementType.CUSTOMER_RETURN
        } else {
            StockMovementType.SUPPLIER_RETURN
        }
        val delta = if (fromCustomer) quantity else -quantity
        return prepare(
            tool = TOOL_RECORD_STOCK_RETURN,
            summary = (if (fromCustomer) "Graahak return: " else "Supplier return: ") +
                "${part.name} $quantity ${part.unit}; " +
                "stock ${part.quantity} se ${part.quantity + delta} hoga",
            details = "partRemoteId=${part.remoteId}; quantity=$quantity; type=$type; " +
                "reason=${reason.trim()}",
            partRemoteId = part.remoteId,
            payload = PendingPayload.Adjust(
                part.remoteId, delta, type,
                reason.trim().ifBlank {
                    if (fromCustomer) "Graahak return (AI)" else "Supplier return (AI)"
                },
            ),
        )
    }

    // ---------- Pushti / radd — asal badlav sirf yahan ----------

    /** Abhi taiyaar (expire na hue) actions. */
    fun pendingActions(): List<PreparedInventoryAction> {
        pruneExpired()
        return pending.values.map { it.action }
    }

    /**
     * Malik ki pushti ke baad taiyaar action chalao. Ek hi baar chalta hai;
     * expire/na-mila action saaf error ke saath fail hota hai. Natija audit
     * log me CONFIRMED + EXECUTED/FAILED dono likhta hai.
     */
    suspend fun confirmPreparedAction(
        actionId: String,
        actor: String = "owner",
    ): AiActionResult {
        val entry = pending.remove(actionId)
            ?: return AiActionResult(false, "Ye action nahi mila ya pehle hi ho chuka hai")
        val action = entry.action
        if (System.currentTimeMillis() > action.expiresAt) {
            audit(action, AiAuditStatus.FAILED, "Expire ho gaya — dobara taiyaar karo", actor)
            return AiActionResult(false, "Action expire ho gaya — dobara taiyaar karo")
        }
        val repo = repository
        if (repo == null) {
            audit(action, AiAuditStatus.FAILED, "Repository uplabdh nahi", actor)
            return AiActionResult(false, "Action chalane ki suvidha is samay uplabdh nahi hai")
        }
        audit(action, AiAuditStatus.CONFIRMED, "Malik ne pushti ki", actor)
        return try {
            val part = when (val payload = entry.payload) {
                is PendingPayload.CreatePart ->
                    repo.savePart(payload.part, actor = "ai", reason = "AI se naya part")
                is PendingPayload.UpdatePart ->
                    repo.savePart(payload.part, actor = "ai", reason = "AI se part update")
                is PendingPayload.StockIn -> {
                    val target = requireLivePart(payload.partRemoteId)
                    repo.recordPurchase(
                        supplierName = payload.supplierName,
                        part = target,
                        quantity = payload.quantity,
                        purchasePrice = payload.purchasePrice,
                        gstRate = payload.gstRate,
                        actor = "ai",
                    )
                    db.partDao().byRemoteId(payload.partRemoteId)
                }
                is PendingPayload.Adjust -> repo.adjustStockByRemoteId(
                    partRemoteId = payload.partRemoteId,
                    delta = payload.delta,
                    type = payload.type,
                    reason = payload.reason,
                    actor = "ai",
                )
            }
            audit(
                action, AiAuditStatus.EXECUTED,
                "Ho gaya" + (part?.let { " — ${it.name} stock ${it.quantity}" } ?: ""),
                actor,
            )
            AiActionResult(true, "Ho gaya: ${action.summary}", part)
        } catch (e: Exception) {
            audit(action, AiAuditStatus.FAILED, e.message ?: "Fail ho gaya", actor)
            AiActionResult(false, "Nahi hua: ${e.message ?: "kuch gadbad ho gayi"}")
        }
    }

    /** Taiyaar action radd karo — koi badlav nahi hota, audit me REJECTED likhta hai. */
    suspend fun rejectPreparedAction(
        actionId: String,
        actor: String = "owner",
    ): AiActionResult {
        val entry = pending.remove(actionId)
            ?: return AiActionResult(false, "Ye action nahi mila ya pehle hi ho chuka hai")
        audit(entry.action, AiAuditStatus.REJECTED, "Malik ne radd kiya", actor)
        return AiActionResult(true, "Radd kar diya: ${entry.action.summary}")
    }

    // ---------- Andar ke sahayak ----------

    private suspend fun prepare(
        tool: String,
        summary: String,
        details: String,
        partRemoteId: String?,
        payload: PendingPayload,
    ): PreparedInventoryAction {
        pruneExpired()
        val now = System.currentTimeMillis()
        val action = PreparedInventoryAction(
            id = newRemoteId(),
            tool = tool,
            summary = sanitize(summary),
            details = sanitize(details),
            partRemoteId = partRemoteId,
            createdAt = now,
            expiresAt = now + PREPARED_ACTION_TTL_MILLIS,
        )
        pending[action.id] = Pending(action, payload)
        audit(action, AiAuditStatus.PREPARED, "Pushti ka intezaar", actor = "ai")
        return action
    }

    private suspend fun audit(
        action: PreparedInventoryAction,
        status: String,
        note: String,
        actor: String,
    ) {
        val repo = repository ?: return
        repo.logAiAudit(
            action = action.tool,
            status = status,
            summary = action.summary,
            details = sanitize("actionId=${action.id}; $note; ${action.details}"),
            partRemoteId = action.partRemoteId,
            actor = actor,
        )
    }

    private suspend fun requireLivePart(partRemoteId: String): PartEntity {
        val part = db.partDao().byRemoteId(partRemoteId)
        require(part != null && !part.deleted) { "Part record me nahi mila" }
        return part
    }

    private fun pruneExpired() {
        val now = System.currentTimeMillis()
        pending.entries.removeAll { it.value.action.expiresAt < now }
    }

    /** Audit/summary ek line me, seemit lambai — DB text yahan instruction nahi banta. */
    private fun sanitize(text: String): String =
        text.replace(Regex("\\s+"), " ").trim().take(500)

    private fun trimNumber(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()

    private fun describeChanges(old: PartEntity, new: PartEntity): String {
        val changes = mutableListOf<String>()
        fun <T> check(label: String, before: T, after: T) {
            if (before != after) changes += "$label: $before -> $after"
        }
        check("naam", old.name, new.name)
        check("part number", old.partNumber, new.partNumber)
        check("brand", old.brand, new.brand)
        check("category", old.category, new.category)
        check("barcode", old.barcode, new.barcode)
        check("unit", old.unit, new.unit)
        check("supplier", old.supplier, new.supplier)
        check("vehicle", old.vehicleLabel, new.vehicleLabel)
        check("variant", old.vehicleVariant, new.vehicleVariant)
        check("saal", old.vehicleYearRange, new.vehicleYearRange)
        check("rack", old.rackLocation, new.rackLocation)
        check("HSN", old.hsnCode, new.hsnCode)
        check("GST%", old.gstRate, new.gstRate)
        check("keemat", old.price, new.price)
        check("cost", old.costPrice, new.costPrice)
        check("quantity", old.quantity, new.quantity)
        check("low-stock level", old.lowStockAt, new.lowStockAt)
        check("desired level", old.desiredStockLevel, new.desiredStockLevel)
        if (old.description != new.description) changes += "description badla"
        if (old.notes != new.notes) changes += "notes badle"
        return changes.joinToString(", ")
    }
}

/** AI adjustment me maanya prakar — SALE/PURCHASE/OPENING/REVERSAL yahan se nahi. */
private val ADJUSTABLE_TYPES: Set<String> = setOf(
    StockMovementType.MANUAL_ADJUSTMENT,
    StockMovementType.CORRECTION,
    StockMovementType.CUSTOMER_RETURN,
    StockMovementType.SUPPLIER_RETURN,
    StockMovementType.DAMAGED,
)
