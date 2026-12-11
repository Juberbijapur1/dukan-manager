package com.juber.dukanmanager.sync

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.juber.dukanmanager.data.BillEntity
import com.juber.dukanmanager.data.BillItemEntity
import com.juber.dukanmanager.data.CustomerEntity
import com.juber.dukanmanager.data.DukanDatabase
import com.juber.dukanmanager.data.LedgerEntryEntity
import com.juber.dukanmanager.data.PartEntity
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

            prefs.edit().putLong(lastPullKey(uid), maxSeen).apply()
            SyncResult(pushed = pushed, pulled = pulled)
        } catch (e: Exception) {
            SyncResult(error = e.message ?: "Sync fail ho gaya")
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
