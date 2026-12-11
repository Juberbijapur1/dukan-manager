package com.juber.dukanmanager.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Saara data model [DATA_MODEL.md] (repo root) se aata hai — dono variants (Android/Desktop)
 * ek hi model rakhte hain taaki Firestore sync sahi rahe.
 * DukanManager ek **spare parts** ki dukaan ka app hai (vehicle-diagnosis garage ki parts shop).
 *
 * Har entity me:
 * - `id` — sirf is phone ka local Room key (kabhi sync nahi hota)
 * - `remoteId` — UUID, Firestore document ID; links hamesha isse bante hain
 * - `updatedAt` / `deleted` / `synced` — sync ke teen fields (DATA_MODEL.md dekho)
 */

fun newRemoteId(): String = UUID.randomUUID().toString()

/** Ledger entry ke prakar — UDHAAR bakaya badhata hai, PAYMENT ghatata hai. */
object LedgerType {
    const val UDHAAR = "UDHAAR"
    const val PAYMENT = "PAYMENT"
}

/** Discount ka prakar — seedha ₹ (FLAT) ya % (PERCENT). Hisaab GstCalculator me hai. */
object DiscountType {
    const val FLAT = "FLAT"
    const val PERCENT = "PERCENT"
}

/** Bikri ki jagah — INTRA: CGST+SGST, INTER: IGST. */
object SaleType {
    const val INTRA = "INTRA"
    const val INTER = "INTER"
}

/**
 * Stock movement ke prakar (Inventory 2.0). Har quantity badlav ek movement likhta hai;
 * part.quantity usi ka materialized snapshot hai (sync me LWW), movement append-only audit hai.
 */
object StockMovementType {
    /** Naya part bante samay ki shuruaati quantity. */
    const val OPENING = "OPENING"
    /** Supplier se stock-in (purchase). */
    const val PURCHASE = "PURCHASE"
    /** Bill se bikri — stock ghata. */
    const val SALE = "SALE"
    /** Graahak ne maal wapas kiya — stock badha (delta positive). */
    const val CUSTOMER_RETURN = "CUSTOMER_RETURN"
    /** Maal supplier ko wapas gaya — stock ghata (delta negative). */
    const val SUPPLIER_RETURN = "SUPPLIER_RETURN"
    /** Toota/kharab maal — stock ghata (delta negative). */
    const val DAMAGED = "DAMAGED"
    /** Part edit me quantity haath se sudhaari gayi. */
    const val CORRECTION = "CORRECTION"
    /** Aam haath-adjustment (+/- button, ginti milan). */
    const val MANUAL_ADJUSTMENT = "MANUAL_ADJUSTMENT"
    /** Kisi purane movement ko ulta karna (bill edit/delete). reversalOfRemoteId set hota hai. */
    const val REVERSAL = "REVERSAL"
}

/** Movement kis record se juda hai — referenceId usi record ka remoteId hota hai. */
object MovementReferenceType {
    const val PART = "PART"
    const val PURCHASE = "PURCHASE"
    const val BILL = "BILL"
    const val MANUAL = "MANUAL"
}

/** AI audit log ke status — taiyaar action, pushti, chal gaya, radd, fail. */
object AiAuditStatus {
    const val PREPARED = "PREPARED"
    const val CONFIRMED = "CONFIRMED"
    const val EXECUTED = "EXECUTED"
    const val REJECTED = "REJECTED"
    const val FAILED = "FAILED"
}

/**
 * Dukaan ki profile — ek hi record (remoteId hamesha "profile").
 * Naam + GSTIN har bill par print hota hai; AI assistant ko bhi ye pata hoti hai.
 * Pehli baar placeholder "Apni Dukaan" banta hai — Settings me asli detail bharna hai.
 */
@Entity(
    tableName = "shop_profile",
    indices = [Index(value = ["remoteId"], unique = true)],
)
data class ShopProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = PROFILE_REMOTE_ID,
    val shopName: String = "Apni Dukaan",
    val ownerName: String = "",
    val address: String = "",
    val phone: String = "",
    val gstin: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
) {
    companion object {
        const val PROFILE_REMOTE_ID = "profile"
    }
}

/** Ek vehicle spare part — naam, part number, brand, kis gaadi ke liye, HSN/GST, keemat, stock. */
@Entity(
    tableName = "parts",
    indices = [Index(value = ["remoteId"], unique = true)],
)
data class PartEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = newRemoteId(),
    val name: String,
    val partNumber: String = "",
    val brand: String = "",
    val vehicleCompany: String = "",
    val vehicleModel: String = "",
    val rackLocation: String = "",
    val hsnCode: String = "",
    val gstRate: Double = 18.0,
    val price: Double = 0.0,
    val costPrice: Double = 0.0,
    val quantity: Int = 0,
    val lowStockAt: Int = 2,
    // ---- Inventory 2.0 fields (DB v3). @ColumnInfo defaultValue migration ke
    // ALTER TABLE ... DEFAULT se bilkul milta hai, warna Room schema-check fail hota hai.
    @ColumnInfo(defaultValue = "''") val category: String = "",
    @ColumnInfo(defaultValue = "''") val barcode: String = "",
    /** Gin-ti ki ikai — "piece", "set", "pair", "litre" aadi. */
    @ColumnInfo(defaultValue = "'piece'") val unit: String = "piece",
    /** Aakhiri/usual supplier ka naam (stock-in par apne aap update hota hai). */
    @ColumnInfo(defaultValue = "''") val supplier: String = "",
    @ColumnInfo(defaultValue = "''") val description: String = "",
    @ColumnInfo(defaultValue = "''") val notes: String = "",
    /** Kitna stock rakhna chahte hain (reorder target); 0 = set nahi. */
    @ColumnInfo(defaultValue = "0") val desiredStockLevel: Int = 0,
    /** Part kab bana. Purane (v2) records me migration updatedAt se bhar deta hai. */
    @ColumnInfo(defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    /** Gaadi ka variant, jaise "LX", "ZX Diesel". */
    @ColumnInfo(defaultValue = "''") val vehicleVariant: String = "",
    /** Kis saal ke model ke liye, jaise "2018-2022". */
    @ColumnInfo(defaultValue = "''") val vehicleYearRange: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
) {
    val isLowStock: Boolean get() = !deleted && quantity <= lowStockAt

    val isOutOfStock: Boolean get() = !deleted && quantity <= 0

    /** Desired level se kitna kam hai (0 agar pura/zyada ya level set nahi). */
    val shortageToDesired: Int
        get() = if (desiredStockLevel > 0) (desiredStockLevel - quantity).coerceAtLeast(0) else 0

    /** "Mahindra Bolero" jaisa dikhne wala label; dono khali hon to "". */
    val vehicleLabel: String
        get() = listOf(vehicleCompany, vehicleModel).filter { it.isNotBlank() }.joinToString(" ")
}

/** Supplier se aayi kharid (stock-in) — isse part ka stock badhta hai. GST = input tax credit. */
@Entity(
    tableName = "purchases",
    indices = [
        Index(value = ["remoteId"], unique = true),
        Index(value = ["partRemoteId"]),
    ],
)
data class PurchaseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = newRemoteId(),
    val supplierName: String,
    val partRemoteId: String? = null,
    val partName: String = "",
    val quantity: Int = 0,
    val purchasePrice: Double = 0.0,
    val gstRate: Double = 18.0,
    val gstAmount: Double = 0.0,
    val totalCost: Double = 0.0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
)

/** Graahak — uski gaadi/GSTIN ke saath. Udhaar khata ledger se gina jata hai, yahan store nahi hota. */
@Entity(
    tableName = "customers",
    indices = [Index(value = ["remoteId"], unique = true)],
)
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = newRemoteId(),
    val name: String,
    val phone: String = "",
    val gstin: String = "",
    val vehicleNumber: String = "",
    val vehicleModel: String = "",
    val address: String = "",
    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
)

/** Ek gaadi ka record — malik (customer) se juda. Uske bills bills.vehicleRemoteId se milte hain. */
@Entity(
    tableName = "vehicles",
    indices = [
        Index(value = ["remoteId"], unique = true),
        Index(value = ["customerRemoteId"]),
    ],
)
data class VehicleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = newRemoteId(),
    val vehicleNumber: String,
    val company: String = "",
    val model: String = "",
    val customerRemoteId: String? = null,
    val customerName: String = "",
    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
) {
    /** "Mahindra Bolero" label; dono khali hon to "". */
    val label: String
        get() = listOf(company, model).filter { it.isNotBlank() }.joinToString(" ")
}

/** Ek bill ka header — lines BillItemEntity me hain. GST hisaab GstCalculator se aata hai. */
@Entity(
    tableName = "bills",
    indices = [Index(value = ["remoteId"], unique = true), Index(value = ["createdAt"])],
)
data class BillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = newRemoteId(),
    val billNumber: Int = 0,
    val customerRemoteId: String? = null,
    val customerName: String = "Walk-in",
    val customerGstin: String = "",
    val vehicleRemoteId: String? = null,
    val vehicleNumber: String = "",
    val vehicleModel: String = "",
    val shopGstin: String = "",
    val subtotal: Double = 0.0,
    val discountType: String = DiscountType.FLAT,
    val discount: Double = 0.0,
    val priceIncludesGst: Boolean = false,
    val saleType: String = SaleType.INTRA,
    val taxableValue: Double = 0.0,
    val cgstAmount: Double = 0.0,
    val sgstAmount: Double = 0.0,
    val igstAmount: Double = 0.0,
    val gstTotal: Double = 0.0,
    val roundOff: Double = 0.0,
    val total: Double = 0.0,
    val costTotal: Double = 0.0,
    val profit: Double = 0.0,
    val paidAmount: Double = 0.0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
) {
    /** Bill ka woh hissa jo udhaar gaya (0 agar pura cash mila). */
    val udhaarAmount: Double get() = (total - paidAmount).coerceAtLeast(0.0)
}

/** Bill ki ek line — naam/keemat/HSN/GST bill ke samay ke snapshot hain. */
@Entity(
    tableName = "bill_items",
    indices = [
        Index(value = ["remoteId"], unique = true),
        Index(value = ["billRemoteId"]),
    ],
)
data class BillItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = newRemoteId(),
    val billRemoteId: String,
    val productRemoteId: String? = null,
    val productName: String,
    val hsnCode: String = "",
    val gstRate: Double = 0.0,
    val price: Double = 0.0,
    val costPrice: Double = 0.0,
    val quantity: Int = 1,
    val lineTotal: Double = 0.0,
    val taxableAmount: Double = 0.0,
    val taxAmount: Double = 0.0,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
)

/** Udhaar khate ki ek entry — balance inhi entries se SUM karke banta hai. */
@Entity(
    tableName = "ledger",
    indices = [
        Index(value = ["remoteId"], unique = true),
        Index(value = ["customerRemoteId"]),
    ],
)
data class LedgerEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = newRemoteId(),
    val customerRemoteId: String,
    val type: String = LedgerType.UDHAAR,
    val amount: Double = 0.0,
    val note: String = "",
    val billRemoteId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
)

/**
 * Stock movement — har quantity badlav ki append-only entry (Inventory 2.0).
 *
 * Niyam:
 * - Quantity badalne wala har kaam (opening, purchase, sale, bill edit/delete,
 *   correction, adjustment, return, damage) usi Room transaction me ek movement likhta hai.
 * - Movement kabhi edit nahi hota; galti sudhaarna ho to REVERSAL movement banta hai
 *   ([reversalOfRemoteId] purane movement ki ore ishara karta hai).
 * - [remoteId] unique hai — sync pull do baar aaye to doosri baar ignore (idempotent),
 *   quantity do baar kabhi nahi ghatti-badhti. Part ki quantity snapshot LWW se aati hai;
 *   movement sirf audit + reconciliation ka aadhaar hai (SyncManager dekho).
 * - Foreign key jaan-boojh kar NAHI hai: part soft-delete hota hai aur sync me movement
 *   part se pehle bhi aa sakta hai — FK dono haal me insert rok deta. Link [partRemoteId] se hai.
 * - [partId] sirf local suvidha hai (sync nahi hota); pull par local part se bhar diya jata hai.
 */
@Entity(
    tableName = "stock_movements",
    indices = [
        Index(value = ["remoteId"], unique = true),
        Index(value = ["partRemoteId", "timestamp"]),
        Index(value = ["timestamp"]),
        Index(value = ["referenceType", "referenceId"]),
    ],
)
data class StockMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = newRemoteId(),
    val partRemoteId: String,
    /** Local Room id (sync nahi hota); part local me na ho to null. */
    val partId: Long? = null,
    /** Us samay ka part naam — part delete/rename ho jaye tab bhi history padhi ja sake. */
    val partName: String = "",
    /** [StockMovementType] ka ek maan. */
    val type: String,
    /** Quantity me badlav: + badha, - ghata. newQuantity = previousQuantity + delta. */
    val delta: Int,
    val previousQuantity: Int,
    val newQuantity: Int,
    val reason: String = "",
    /** Movement kab hua (millis). */
    val timestamp: Long = System.currentTimeMillis(),
    /** Kisne kiya — "owner", "ai", aadi. */
    val actor: String = "owner",
    /** Kis device se hua (per-install UUID, ShopRepository.deviceId). */
    val deviceId: String = "",
    /** [MovementReferenceType] ka ek maan. */
    val referenceType: String = MovementReferenceType.MANUAL,
    /** Jude record (bill/purchase) ka remoteId; manual ho to null. */
    val referenceId: String? = null,
    /** REVERSAL ho to jis movement ko ulta kiya uska remoteId. */
    val reversalOfRemoteId: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
)

/**
 * AI sahayak ke action ka audit log (Inventory 2.0).
 * AI seedha stock nahi badalta: pehle PREPARED action banta hai, malik ki pushti
 * (confirm) ke baad hi chalta hai — har kadam yahan likha jata hai aur sync hota hai.
 * [details] me action ke parameters ka saar rehta hai (koi secret/credential nahi).
 * Foreign key yahan bhi nahi — wahi soft-delete/sync-order wala kaaran.
 */
@Entity(
    tableName = "ai_audit_logs",
    indices = [
        Index(value = ["remoteId"], unique = true),
        Index(value = ["timestamp"]),
        Index(value = ["action", "timestamp"]),
    ],
)
data class AiAuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = newRemoteId(),
    /** Tool ka naam, jaise "adjust_stock", "create_part". */
    val action: String,
    /** [AiAuditStatus] ka ek maan. */
    val status: String,
    /** Insaan ke padhne layak ek-line saar. */
    val summary: String = "",
    /** Parameters/result ka vistrit saar (plain text). */
    val details: String = "",
    /** Juda part ho to uska remoteId. */
    val partRemoteId: String? = null,
    val actor: String = "ai",
    val deviceId: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
)
