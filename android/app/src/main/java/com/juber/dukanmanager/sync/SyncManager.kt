package com.juber.dukanmanager.sync

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.juber.dukanmanager.data.BillEntity
import com.juber.dukanmanager.data.BillItemEntity
import com.juber.dukanmanager.data.CustomerEntity
import com.juber.dukanmanager.data.DukanDatabase
import androidx.room.withTransaction
import com.juber.dukanmanager.data.AiAuditLogEntity
import com.juber.dukanmanager.data.LedgerEntryEntity
import com.juber.dukanmanager.data.PartEntity
import com.juber.dukanmanager.data.StockMovementEntity
import com.juber.dukanmanager.data.PurchaseEntity
import com.juber.dukanmanager.data.ShopProfileEntity
import com.juber.dukanmanager.data.VehicleEntity
import kotlinx.coroutines.tasks.await

/** Ek sync round ka natija — Dashboard par dikhane ke liye. */
data class SyncResult(
    val pushed: Int = 0,
    val pulled: Int = 0,
    val skipped: Boolean = false,
    val error: String? = null,
)

/**
 * Room (local) ↔ Firestore (cloud) sync engine. Niyam DATA_MODEL.md me hain:
 * offline-first, push `synced = false` wale, pull `updatedAt > lastPull` wale,
 * takraav par bada updatedAt jeet-ta hai (last-write-wins), delete hamesha soft.
 *
 * Path: shops/{uid}/<collection>/{remoteId} — desktop app bilkul yahi path padhta/likhta hai.
 *
 * Inventory 2.0: stock_movements aur ai_audit_logs append-only audit hain.
 * Part ki quantity materialized snapshot hai (LWW) — movement pull par quantity
 * par delta dobara NAHI lagta, warna do baar ghat-badh jati. Movement sirf
 * record hota hai (remoteId unique, insert IGNORE = idempotent); agar part
 * snapshot movement se purana pad jaye (part doc sync na hua ho) to aakhir me
 * [reconcileStockFromMovements] quantity ko sabse naye movement ke
 * newQuantity tak le aata hai — shartein wahan likhi hain.
 */
class SyncManager(context: Context) {

    private val appContext = context.applicationContext
    private val db = DukanDatabase.get(appContext)
    private val prefs = appContext.getSharedPreferences("dukan_sync", Context.MODE_PRIVATE)

    suspend fun syncNow(uid: String?): SyncResult {
        if (uid == null) return SyncResult(skipped = true)
        val firestore = try {
            FirebaseFirestore.getInstance()
        } catch (e: Exception) {
            return SyncResult(error = "Firebase configure nahi hai: ${e.message}")
        }
        val shop = firestore.collection("shops").document(uid)
        return try {
            var pushed = 0
            var pulled = 0

            // ---------- PUSH: local badlav cloud par ----------
            db.shopProfileDao().unsynced().forEach { p ->
                shop.collection(FirebaseConfig.Collections.SHOP_PROFILE)
                    .document(p.remoteId).set(p.toMap()).await()
                db.shopProfileDao().markSynced(p.remoteId); pushed++
            }
            db.partDao().unsynced().forEach { p ->
                shop.collection(FirebaseConfig.Collections.PARTS)
                    .document(p.remoteId).set(p.toMap()).await()
                db.partDao().markSynced(p.remoteId); pushed++
            }
            db.purchaseDao().unsynced().forEach { p ->
                shop.collection(FirebaseConfig.Collections.PURCHASES)
                    .document(p.remoteId).set(p.toMap()).await()
                db.purchaseDao().markSynced(p.remoteId); pushed++
            }
            db.customerDao().unsynced().forEach { c ->
                shop.collection(FirebaseConfig.Collections.CUSTOMERS)
                    .document(c.remoteId).set(c.toMap()).await()
                db.customerDao().markSynced(c.remoteId); pushed++
            }
            db.billDao().unsynced().forEach { b ->
                shop.collection(FirebaseConfig.Collections.BILLS)
                    .document(b.remoteId).set(b.toMap()).await()
                db.billDao().markSynced(b.remoteId); pushed++
            }
            db.billItemDao().unsynced().forEach { item ->
                shop.collection(FirebaseConfig.Collections.BILL_ITEMS)
                    .document(item.remoteId).set(item.toMap()).await()
                db.billItemDao().markSynced(item.remoteId); pushed++
            }
            db.ledgerDao().unsynced().forEach { entry ->
                shop.collection(FirebaseConfig.Collections.LEDGER)
                    .document(entry.remoteId).set(entry.toMap()).await()
                db.ledgerDao().markSynced(entry.remoteId); pushed++
            }
            db.vehicleDao().unsynced().forEach { v ->
                shop.collection(FirebaseConfig.Collections.VEHICLES)
                    .document(v.remoteId).set(v.toMap()).await()
                db.vehicleDao().markSynced(v.remoteId); pushed++
            }
            db.stockMovementDao().unsynced().forEach { m ->
                shop.collection(FirebaseConfig.Collections.STOCK_MOVEMENTS)
                    .document(m.remoteId).set(m.toMap()).await()
                db.stockMovementDao().markSynced(m.remoteId); pushed++
            }
            db.aiAuditLogDao().unsynced().forEach { entry ->
                shop.collection(FirebaseConfig.Collections.AI_AUDIT_LOGS)
                    .document(entry.remoteId).set(entry.toMap()).await()
                db.aiAuditLogDao().markSynced(entry.remoteId); pushed++
            }

            // ---------- PULL: cloud ke naye badlav local me ----------
            val lastPull = prefs.getLong(lastPullKey(uid), 0L)
            var maxSeen = lastPull

            suspend fun pullCollection(name: String, apply: suspend (String, Map<String, Any?>) -> Unit) {
                val snapshot = shop.collection(name)
                    .whereGreaterThan("updatedAt", lastPull)
                    .get().await()
                for (doc in snapshot.documents) {
                    @Suppress("UNCHECKED_CAST")
                    val data = doc.data as? Map<String, Any?> ?: continue
                    apply(doc.id, data)
                    pulled++
                    val updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: 0L
                    if (updatedAt > maxSeen) maxSeen = updatedAt
                }
            }

            pullCollection(FirebaseConfig.Collections.SHOP_PROFILE) { remoteId, data ->
                val remote = shopProfileFromMap(remoteId, data)
                val local = db.shopProfileDao().profileOnce()
                if (local == null) {
                    db.shopProfileDao().insert(remote)
                } else if (remote.updatedAt > local.updatedAt) {
                    db.shopProfileDao().update(remote.copy(id = local.id))
                }
            }
            pullCollection(FirebaseConfig.Collections.PARTS) { remoteId, data ->
                val remote = partFromMap(remoteId, data)
                val local = db.partDao().byRemoteId(remoteId)
                if (local == null) {
                    db.partDao().insert(remote)
                } else if (remote.updatedAt > local.updatedAt) {
                    db.partDao().update(remote.copy(id = local.id))
                }
            }
            pullCollection(FirebaseConfig.Collections.PURCHASES) { remoteId, data ->
                val remote = purchaseFromMap(remoteId, data)
                val local = db.purchaseDao().byRemoteId(remoteId)
                if (local == null) {
                    db.purchaseDao().insert(remote)
                } else if (remote.updatedAt > local.updatedAt) {
                    db.purchaseDao().update(remote.copy(id = local.id))
                }
            }
            pullCollection(FirebaseConfig.Collections.CUSTOMERS) { remoteId, data ->
                val remote = customerFromMap(remoteId, data)
                val local = db.customerDao().byRemoteId(remoteId)
                if (local == null) {
                    db.customerDao().insert(remote)
                } else if (remote.updatedAt > local.updatedAt) {
                    db.customerDao().update(remote.copy(id = local.id))
                }
            }
            pullCollection(FirebaseConfig.Collections.BILLS) { remoteId, data ->
                val remote = billFromMap(remoteId, data)
                val local = db.billDao().byRemoteId(remoteId)
                if (local == null) {
                    db.billDao().insert(remote)
                } else if (remote.updatedAt > local.updatedAt) {
                    db.billDao().update(remote.copy(id = local.id))
                }
            }
            pullCollection(FirebaseConfig.Collections.BILL_ITEMS) { remoteId, data ->
                val remote = billItemFromMap(remoteId, data)
                val local = db.billItemDao().byRemoteId(remoteId)
                if (local == null) {
                    db.billItemDao().insert(remote)
                } else if (remote.updatedAt > local.updatedAt) {
                    db.billItemDao().update(remote.copy(id = local.id))
                }
            }
            pullCollection(FirebaseConfig.Collections.LEDGER) { remoteId, data ->
                val remote = ledgerFromMap(remoteId, data)
                val local = db.ledgerDao().byRemoteId(remoteId)
                if (local == null) {
                    db.ledgerDao().insert(remote)
                } else if (remote.updatedAt > local.updatedAt) {
                    db.ledgerDao().update(remote.copy(id = local.id))
                }
            }
            pullCollection(FirebaseConfig.Collections.VEHICLES) { remoteId, data ->
                val remote = vehicleFromMap(remoteId, data)
                val local = db.vehicleDao().byRemoteId(remoteId)
                if (local == null) {
                    db.vehicleDao().insert(remote)
                } else if (remote.updatedAt > local.updatedAt) {
                    db.vehicleDao().update(remote.copy(id = local.id))
                }
            }
            // Movements: sirf record karo (quantity par delta mat lagao — part
            // snapshot wahi badlav pehle se liye hue hai). insert IGNORE se
            // dobara pull idempotent hai. partId local part se bhar do.
            pullCollection(FirebaseConfig.Collections.STOCK_MOVEMENTS) { remoteId, data ->
                val remote = stockMovementFromMap(remoteId, data)
                val localPart = db.partDao().byRemoteId(remote.partRemoteId)
                db.stockMovementDao().insertIgnore(
                    remote.copy(partId = localPart?.id)
                )
            }
            pullCollection(FirebaseConfig.Collections.AI_AUDIT_LOGS) { remoteId, data ->
                val remote = aiAuditLogFromMap(remoteId, data)
                val local = db.aiAuditLogDao().byRemoteId(remoteId)
                if (local == null) {
                    db.aiAuditLogDao().insertIgnore(remote)
                } else if (remote.updatedAt > local.updatedAt) {
                    db.aiAuditLogDao().update(remote.copy(id = local.id))
                }
            }

            reconcileStockFromMovements()

            prefs.edit().putLong(lastPullKey(uid), maxSeen).apply()
            SyncResult(pushed = pushed, pulled = pulled)
        } catch (e: Exception) {
            SyncResult(error = e.message ?: "Sync fail ho gaya")
        }
    }

    /**
     * Quantity snapshot ko movement audit se milao — sirf tab jab surakshit
     * roop se tay ho sake:
     * - Part ka sabse naya movement part snapshot se naya ho
     *   (movement.timestamp > part.updatedAt): matlab part doc purana hai,
     *   movement wala badlav snapshot me aaya hi nahi.
     * - Part par local unsynced badlav na ho (synced = true): warna local
     *   kaam ko kuchalna padega — woh push hokar LWW se khud tay hoga.
     * Tab quantity = us movement ka newQuantity, updatedAt = movement ka
     * updatedAt, synced = true (cloud par yahi haal hai, dobara push nahi).
     *
     * Seema (limitation): do device ek saath offline badlav karein to
     * quantity LWW snapshot se tay hogi aur movement chain me tod dikh sakta
     * hai (previousQuantity na mile) — audit sach dikhayega, quantity ek
     * device ki jeetegi. Delta jod-jod kar quantity banana jaan-boojh kar
     * nahi kiya: wahi do-baar-ginti ki jad hai.
     * Ye pass har sync par chalta hai aur idempotent hai — shartein poori
     * na hon to kuch nahi badalta.
     */
    private suspend fun reconcileStockFromMovements() {
        val movementsByPart = db.stockMovementDao().allOnce().groupBy { it.partRemoteId }
        if (movementsByPart.isEmpty()) return
        db.withTransaction {
            db.partDao().allOnce().forEach { part ->
                if (!part.synced) return@forEach
                val latest = movementsByPart[part.remoteId]
                    ?.maxWithOrNull(compareBy({ it.timestamp }, { it.updatedAt }, { it.id }))
                    ?: return@forEach
                if (latest.timestamp > part.updatedAt &&
                    latest.newQuantity != part.quantity
                ) {
                    db.partDao().update(
                        part.copy(
                            quantity = latest.newQuantity,
                            updatedAt = latest.updatedAt,
                            synced = true,
                        )
                    )
                }
            }
        }
    }

    private fun lastPullKey(uid: String) = "lastPull_$uid"
}

// ---------- Entity <-> Firestore map ----------
// `synced` field jaan-boojh kar map me NAHI hai — wo sirf local hai (DATA_MODEL.md).

private fun num(value: Any?): Double = (value as? Number)?.toDouble() ?: 0.0
private fun numLong(value: Any?): Long = (value as? Number)?.toLong() ?: 0L
private fun numInt(value: Any?): Int = (value as? Number)?.toInt() ?: 0
private fun str(value: Any?): String = value as? String ?: ""
private fun bool(value: Any?): Boolean = value as? Boolean ?: false

fun PartEntity.toMap(): Map<String, Any?> = mapOf(
    "name" to name,
    "partNumber" to partNumber,
    "brand" to brand,
    "vehicleCompany" to vehicleCompany,
    "vehicleModel" to vehicleModel,
    "rackLocation" to rackLocation,
    "hsnCode" to hsnCode,
    "gstRate" to gstRate,
    "price" to price,
    "costPrice" to costPrice,
    "quantity" to quantity,
    "lowStockAt" to lowStockAt,
    "category" to category,
    "barcode" to barcode,
    "unit" to unit,
    "supplier" to supplier,
    "description" to description,
    "notes" to notes,
    "desiredStockLevel" to desiredStockLevel,
    "createdAt" to createdAt,
    "vehicleVariant" to vehicleVariant,
    "vehicleYearRange" to vehicleYearRange,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun partFromMap(remoteId: String, data: Map<String, Any?>): PartEntity = PartEntity(
    remoteId = remoteId,
    name = str(data["name"]),
    partNumber = str(data["partNumber"]),
    brand = str(data["brand"]),
    vehicleCompany = str(data["vehicleCompany"]),
    vehicleModel = str(data["vehicleModel"]),
    rackLocation = str(data["rackLocation"]),
    hsnCode = str(data["hsnCode"]),
    gstRate = num(data["gstRate"]).let { if (it == 0.0 && data["gstRate"] == null) 18.0 else it },
    price = num(data["price"]),
    costPrice = num(data["costPrice"]),
    quantity = numInt(data["quantity"]),
    lowStockAt = numInt(data["lowStockAt"]).let { if (it == 0) 2 else it },
    // Inventory 2.0 fields — purane (v2) doc me na hon to surakshit default.
    category = str(data["category"]),
    barcode = str(data["barcode"]),
    unit = str(data["unit"]).ifEmpty { "piece" },
    supplier = str(data["supplier"]),
    description = str(data["description"]),
    notes = str(data["notes"]),
    desiredStockLevel = numInt(data["desiredStockLevel"]),
    createdAt = numLong(data["createdAt"]).let {
        if (it == 0L) numLong(data["updatedAt"]) else it
    },
    vehicleVariant = str(data["vehicleVariant"]),
    vehicleYearRange = str(data["vehicleYearRange"]),
    updatedAt = numLong(data["updatedAt"]),
    deleted = bool(data["deleted"]),
    synced = true,
)

fun ShopProfileEntity.toMap(): Map<String, Any?> = mapOf(
    "shopName" to shopName,
    "ownerName" to ownerName,
    "address" to address,
    "phone" to phone,
    "gstin" to gstin,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun shopProfileFromMap(remoteId: String, data: Map<String, Any?>): ShopProfileEntity = ShopProfileEntity(
    remoteId = remoteId,
    shopName = str(data["shopName"]).ifEmpty { "Apni Dukaan" },
    ownerName = str(data["ownerName"]),
    address = str(data["address"]),
    phone = str(data["phone"]),
    gstin = str(data["gstin"]),
    updatedAt = numLong(data["updatedAt"]),
    deleted = bool(data["deleted"]),
    synced = true,
)

fun VehicleEntity.toMap(): Map<String, Any?> = mapOf(
    "vehicleNumber" to vehicleNumber,
    "company" to company,
    "model" to model,
    "customerRemoteId" to customerRemoteId,
    "customerName" to customerName,
    "notes" to notes,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun vehicleFromMap(remoteId: String, data: Map<String, Any?>): VehicleEntity = VehicleEntity(
    remoteId = remoteId,
    vehicleNumber = str(data["vehicleNumber"]),
    company = str(data["company"]),
    model = str(data["model"]),
    customerRemoteId = data["customerRemoteId"] as? String,
    customerName = str(data["customerName"]),
    notes = str(data["notes"]),
    updatedAt = numLong(data["updatedAt"]),
    deleted = bool(data["deleted"]),
    synced = true,
)

fun PurchaseEntity.toMap(): Map<String, Any?> = mapOf(
    "supplierName" to supplierName,
    "partRemoteId" to partRemoteId,
    "partName" to partName,
    "quantity" to quantity,
    "purchasePrice" to purchasePrice,
    "gstRate" to gstRate,
    "gstAmount" to gstAmount,
    "totalCost" to totalCost,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun purchaseFromMap(remoteId: String, data: Map<String, Any?>): PurchaseEntity = PurchaseEntity(
    remoteId = remoteId,
    supplierName = str(data["supplierName"]),
    partRemoteId = data["partRemoteId"] as? String,
    partName = str(data["partName"]),
    quantity = numInt(data["quantity"]),
    purchasePrice = num(data["purchasePrice"]),
    gstRate = num(data["gstRate"]),
    gstAmount = num(data["gstAmount"]),
    totalCost = num(data["totalCost"]),
    createdAt = numLong(data["createdAt"]),
    updatedAt = numLong(data["updatedAt"]),
    deleted = bool(data["deleted"]),
    synced = true,
)

fun CustomerEntity.toMap(): Map<String, Any?> = mapOf(
    "name" to name,
    "phone" to phone,
    "gstin" to gstin,
    "vehicleNumber" to vehicleNumber,
    "vehicleModel" to vehicleModel,
    "address" to address,
    "notes" to notes,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun customerFromMap(remoteId: String, data: Map<String, Any?>): CustomerEntity = CustomerEntity(
    remoteId = remoteId,
    name = str(data["name"]),
    phone = str(data["phone"]),
    gstin = str(data["gstin"]),
    vehicleNumber = str(data["vehicleNumber"]),
    vehicleModel = str(data["vehicleModel"]),
    address = str(data["address"]),
    notes = str(data["notes"]),
    updatedAt = numLong(data["updatedAt"]),
    deleted = bool(data["deleted"]),
    synced = true,
)

fun BillEntity.toMap(): Map<String, Any?> = mapOf(
    "billNumber" to billNumber,
    "customerRemoteId" to customerRemoteId,
    "customerName" to customerName,
    "customerGstin" to customerGstin,
    "vehicleRemoteId" to vehicleRemoteId,
    "vehicleNumber" to vehicleNumber,
    "vehicleModel" to vehicleModel,
    "shopGstin" to shopGstin,
    "subtotal" to subtotal,
    "discountType" to discountType,
    "discount" to discount,
    "priceIncludesGst" to priceIncludesGst,
    "saleType" to saleType,
    "taxableValue" to taxableValue,
    "cgstAmount" to cgstAmount,
    "sgstAmount" to sgstAmount,
    "igstAmount" to igstAmount,
    "gstTotal" to gstTotal,
    "roundOff" to roundOff,
    "total" to total,
    "costTotal" to costTotal,
    "profit" to profit,
    "paidAmount" to paidAmount,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun billFromMap(remoteId: String, data: Map<String, Any?>): BillEntity = BillEntity(
    remoteId = remoteId,
    billNumber = numInt(data["billNumber"]),
    customerRemoteId = data["customerRemoteId"] as? String,
    customerName = str(data["customerName"]).ifEmpty { "Walk-in" },
    customerGstin = str(data["customerGstin"]),
    vehicleRemoteId = data["vehicleRemoteId"] as? String,
    vehicleNumber = str(data["vehicleNumber"]),
    vehicleModel = str(data["vehicleModel"]),
    shopGstin = str(data["shopGstin"]),
    subtotal = num(data["subtotal"]),
    discountType = str(data["discountType"]).ifEmpty { "FLAT" },
    discount = num(data["discount"]),
    priceIncludesGst = bool(data["priceIncludesGst"]),
    saleType = str(data["saleType"]).ifEmpty { "INTRA" },
    taxableValue = num(data["taxableValue"]),
    cgstAmount = num(data["cgstAmount"]),
    sgstAmount = num(data["sgstAmount"]),
    igstAmount = num(data["igstAmount"]),
    gstTotal = num(data["gstTotal"]),
    roundOff = num(data["roundOff"]),
    total = num(data["total"]),
    costTotal = num(data["costTotal"]),
    profit = num(data["profit"]),
    paidAmount = num(data["paidAmount"]),
    createdAt = numLong(data["createdAt"]),
    updatedAt = numLong(data["updatedAt"]),
    deleted = bool(data["deleted"]),
    synced = true,
)

fun BillItemEntity.toMap(): Map<String, Any?> = mapOf(
    "billRemoteId" to billRemoteId,
    "productRemoteId" to productRemoteId,
    "productName" to productName,
    "hsnCode" to hsnCode,
    "gstRate" to gstRate,
    "price" to price,
    "costPrice" to costPrice,
    "quantity" to quantity,
    "lineTotal" to lineTotal,
    "taxableAmount" to taxableAmount,
    "taxAmount" to taxAmount,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun billItemFromMap(remoteId: String, data: Map<String, Any?>): BillItemEntity = BillItemEntity(
    remoteId = remoteId,
    billRemoteId = str(data["billRemoteId"]),
    productRemoteId = data["productRemoteId"] as? String,
    productName = str(data["productName"]),
    hsnCode = str(data["hsnCode"]),
    gstRate = num(data["gstRate"]),
    price = num(data["price"]),
    costPrice = num(data["costPrice"]),
    quantity = numInt(data["quantity"]),
    lineTotal = num(data["lineTotal"]),
    taxableAmount = num(data["taxableAmount"]),
    taxAmount = num(data["taxAmount"]),
    updatedAt = numLong(data["updatedAt"]),
    deleted = bool(data["deleted"]),
    synced = true,
)

fun LedgerEntryEntity.toMap(): Map<String, Any?> = mapOf(
    "customerRemoteId" to customerRemoteId,
    "type" to type,
    "amount" to amount,
    "note" to note,
    "billRemoteId" to billRemoteId,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun ledgerFromMap(remoteId: String, data: Map<String, Any?>): LedgerEntryEntity = LedgerEntryEntity(
    remoteId = remoteId,
    customerRemoteId = str(data["customerRemoteId"]),
    type = str(data["type"]).ifEmpty { "UDHAAR" },
    amount = num(data["amount"]),
    note = str(data["note"]),
    billRemoteId = data["billRemoteId"] as? String,
    createdAt = numLong(data["createdAt"]),
    updatedAt = numLong(data["updatedAt"]),
    deleted = bool(data["deleted"]),
    synced = true,
)

// ---------- Inventory 2.0: stock movements + AI audit ----------
// partId local hai, map me nahi jata. Type strings canonical hain:
// OPENING, PURCHASE, SALE, CUSTOMER_RETURN, SUPPLIER_RETURN, DAMAGED,
// MANUAL_ADJUSTMENT, CORRECTION, REVERSAL (Entities.StockMovementType).

fun StockMovementEntity.toMap(): Map<String, Any?> = mapOf(
    "partRemoteId" to partRemoteId,
    "partName" to partName,
    "type" to type,
    "delta" to delta,
    "previousQuantity" to previousQuantity,
    "newQuantity" to newQuantity,
    "reason" to reason,
    "timestamp" to timestamp,
    "actor" to actor,
    "deviceId" to deviceId,
    "referenceType" to referenceType,
    "referenceId" to referenceId,
    "reversalOfRemoteId" to reversalOfRemoteId,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun stockMovementFromMap(remoteId: String, data: Map<String, Any?>): StockMovementEntity =
    StockMovementEntity(
        remoteId = remoteId,
        partRemoteId = str(data["partRemoteId"]),
        partId = null, // pull ke samay local part se bhara jata hai
        partName = str(data["partName"]),
        type = str(data["type"]).ifEmpty { "MANUAL_ADJUSTMENT" },
        delta = numInt(data["delta"]),
        previousQuantity = numInt(data["previousQuantity"]),
        newQuantity = numInt(data["newQuantity"]),
        reason = str(data["reason"]),
        timestamp = numLong(data["timestamp"]).let {
            if (it == 0L) numLong(data["updatedAt"]) else it
        },
        actor = str(data["actor"]).ifEmpty { "owner" },
        deviceId = str(data["deviceId"]),
        referenceType = str(data["referenceType"]).ifEmpty { "MANUAL" },
        referenceId = data["referenceId"] as? String,
        reversalOfRemoteId = data["reversalOfRemoteId"] as? String,
        updatedAt = numLong(data["updatedAt"]),
        deleted = bool(data["deleted"]),
        synced = true,
    )

fun AiAuditLogEntity.toMap(): Map<String, Any?> = mapOf(
    "action" to action,
    "status" to status,
    "summary" to summary,
    "details" to details,
    "partRemoteId" to partRemoteId,
    "actor" to actor,
    "deviceId" to deviceId,
    "timestamp" to timestamp,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
)

fun aiAuditLogFromMap(remoteId: String, data: Map<String, Any?>): AiAuditLogEntity =
    AiAuditLogEntity(
        remoteId = remoteId,
        action = str(data["action"]),
        status = str(data["status"]).ifEmpty { "EXECUTED" },
        summary = str(data["summary"]),
        details = str(data["details"]),
        partRemoteId = data["partRemoteId"] as? String,
        actor = str(data["actor"]).ifEmpty { "ai" },
        deviceId = str(data["deviceId"]),
        timestamp = numLong(data["timestamp"]).let {
            if (it == 0L) numLong(data["updatedAt"]) else it
        },
        updatedAt = numLong(data["updatedAt"]),
        deleted = bool(data["deleted"]),
        synced = true,
    )
