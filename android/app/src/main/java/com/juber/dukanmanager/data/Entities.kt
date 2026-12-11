package com.juber.dukanmanager.data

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
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val synced: Boolean = false,
) {
    val isLowStock: Boolean get() = !deleted && quantity <= lowStockAt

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
