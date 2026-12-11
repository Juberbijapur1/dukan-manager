package com.juber.dukanmanager.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Saare DAO ek hi pattern par hain:
 * - Aam UI queries sirf zinda (deleted = 0) records dikhati hain.
 * - `unsynced()` aur `byRemoteId()` sync engine ke liye hain.
 * - Delete hamesha soft hai — entity ko `deleted = true, synced = false` karke update karo.
 */

@Dao
interface ShopProfileDao {
    /** Profile ek hi hoti hai — pehli row hi profile hai. */
    @Query("SELECT * FROM shop_profile LIMIT 1")
    fun profile(): Flow<ShopProfileEntity?>

    @Query("SELECT * FROM shop_profile LIMIT 1")
    suspend fun profileOnce(): ShopProfileEntity?

    @Query("SELECT * FROM shop_profile WHERE synced = 0")
    suspend fun unsynced(): List<ShopProfileEntity>

    @Insert
    suspend fun insert(entity: ShopProfileEntity): Long

    @Update
    suspend fun update(entity: ShopProfileEntity)

    @Query("UPDATE shop_profile SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles WHERE deleted = 0 ORDER BY vehicleNumber ASC")
    fun all(): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicles WHERE deleted = 0 AND customerRemoteId = :customerRemoteId ORDER BY vehicleNumber ASC")
    fun forCustomer(customerRemoteId: String): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicles WHERE id = :id")
    fun byId(id: Long): Flow<VehicleEntity?>

    @Query("SELECT * FROM vehicles WHERE remoteId = :remoteId")
    suspend fun byRemoteId(remoteId: String): VehicleEntity?

    @Query("SELECT * FROM vehicles WHERE synced = 0")
    suspend fun unsynced(): List<VehicleEntity>

    @Insert
    suspend fun insert(entity: VehicleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VehicleEntity)

    @Update
    suspend fun update(entity: VehicleEntity)

    @Query("UPDATE vehicles SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}

@Dao
interface PartDao {
    @Query("SELECT * FROM parts WHERE deleted = 0 ORDER BY name ASC")
    fun all(): Flow<List<PartEntity>>

    /** Ek-baari list (transaction/validation/AI tools ke liye). */
    @Query("SELECT * FROM parts WHERE deleted = 0 ORDER BY name ASC")
    suspend fun allOnce(): List<PartEntity>

    @Query("SELECT * FROM parts WHERE deleted = 0 AND quantity <= lowStockAt ORDER BY quantity ASC")
    fun lowStock(): Flow<List<PartEntity>>

    @Query("SELECT * FROM parts WHERE deleted = 0 AND quantity <= 0 ORDER BY quantity ASC")
    fun outOfStock(): Flow<List<PartEntity>>

    /**
     * Duplicate part-number jaanch ke ummeedvaar — partNumber bhara ho wahi.
     * Asli milaan normalized (case/space/hyphen hata kar) Kotlin me hota hai
     * (InventoryTools.normalizePartNumber), kyunki SQL me woh saaf nahi banta.
     */
    @Query("SELECT * FROM parts WHERE deleted = 0 AND partNumber != ''")
    suspend fun withPartNumber(): List<PartEntity>

    @Query("SELECT * FROM parts WHERE id = :id")
    fun byId(id: Long): Flow<PartEntity?>

    @Query("SELECT * FROM parts WHERE remoteId = :remoteId")
    suspend fun byRemoteId(remoteId: String): PartEntity?

    @Query("SELECT * FROM parts WHERE synced = 0")
    suspend fun unsynced(): List<PartEntity>

    @Insert
    suspend fun insert(entity: PartEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PartEntity)

    @Update
    suspend fun update(entity: PartEntity)

    @Query("UPDATE parts SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}

@Dao
interface PurchaseDao {
    @Query("SELECT * FROM purchases WHERE deleted = 0 ORDER BY createdAt DESC")
    fun all(): Flow<List<PurchaseEntity>>

    /** Monthly GST summary ke liye — ek range ki kharid (input GST ginne ko). */
    @Query("SELECT * FROM purchases WHERE deleted = 0 AND createdAt >= :fromMillis AND createdAt < :toMillis ORDER BY createdAt DESC")
    fun forRange(fromMillis: Long, toMillis: Long): Flow<List<PurchaseEntity>>

    /** Ek part ki haal ki kharid (stock-in history). */
    @Query("SELECT * FROM purchases WHERE deleted = 0 AND partRemoteId = :partRemoteId ORDER BY createdAt DESC LIMIT :limit")
    suspend fun forPart(partRemoteId: String, limit: Int = 20): List<PurchaseEntity>

    @Query("SELECT * FROM purchases WHERE remoteId = :remoteId")
    suspend fun byRemoteId(remoteId: String): PurchaseEntity?

    @Query("SELECT * FROM purchases WHERE synced = 0")
    suspend fun unsynced(): List<PurchaseEntity>

    @Insert
    suspend fun insert(entity: PurchaseEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PurchaseEntity)

    @Update
    suspend fun update(entity: PurchaseEntity)

    @Query("UPDATE purchases SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}

@Dao
interface CustomerDao {
    @Query("SELECT * FROM customers WHERE deleted = 0 ORDER BY name ASC")
    fun all(): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers WHERE id = :id")
    fun byId(id: Long): Flow<CustomerEntity?>

    @Query("SELECT * FROM customers WHERE remoteId = :remoteId")
    suspend fun byRemoteId(remoteId: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE synced = 0")
    suspend fun unsynced(): List<CustomerEntity>

    @Insert
    suspend fun insert(entity: CustomerEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CustomerEntity)

    @Update
    suspend fun update(entity: CustomerEntity)

    @Query("UPDATE customers SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}

@Dao
interface BillDao {
    @Query("SELECT * FROM bills WHERE deleted = 0 ORDER BY createdAt DESC")
    fun all(): Flow<List<BillEntity>>

    @Query("SELECT * FROM bills WHERE deleted = 0 AND createdAt >= :fromMillis AND createdAt < :toMillis ORDER BY createdAt DESC")
    fun forRange(fromMillis: Long, toMillis: Long): Flow<List<BillEntity>>

    @Query("SELECT * FROM bills WHERE id = :id")
    fun byId(id: Long): Flow<BillEntity?>

    @Query("SELECT * FROM bills WHERE remoteId = :remoteId")
    suspend fun byRemoteId(remoteId: String): BillEntity?

    @Query("SELECT COALESCE(MAX(billNumber), 0) FROM bills")
    suspend fun maxBillNumber(): Int

    @Query("SELECT * FROM bills WHERE synced = 0")
    suspend fun unsynced(): List<BillEntity>

    @Insert
    suspend fun insert(entity: BillEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BillEntity)

    @Update
    suspend fun update(entity: BillEntity)

    @Query("UPDATE bills SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}

@Dao
interface BillItemDao {
    @Query("SELECT * FROM bill_items WHERE deleted = 0 AND billRemoteId = :billRemoteId ORDER BY id ASC")
    fun forBill(billRemoteId: String): Flow<List<BillItemEntity>>

    /** Bill edit ke liye ek-baari list (transaction ke andar). */
    @Query("SELECT * FROM bill_items WHERE deleted = 0 AND billRemoteId = :billRemoteId ORDER BY id ASC")
    suspend fun forBillOnce(billRemoteId: String): List<BillItemEntity>

    /** Ek part ki haal ki bikri lines (bill ki taarikh BillDao se milegi). */
    @Query("SELECT * FROM bill_items WHERE deleted = 0 AND productRemoteId = :partRemoteId ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun forPart(partRemoteId: String, limit: Int = 20): List<BillItemEntity>

    /** Saari zinda lines ek baar (fast/slow mover fallback ke liye). */
    @Query("SELECT * FROM bill_items WHERE deleted = 0")
    suspend fun allOnce(): List<BillItemEntity>

    @Query("SELECT * FROM bill_items WHERE remoteId = :remoteId")
    suspend fun byRemoteId(remoteId: String): BillItemEntity?

    @Query("SELECT * FROM bill_items WHERE synced = 0")
    suspend fun unsynced(): List<BillItemEntity>

    @Insert
    suspend fun insert(entity: BillItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BillItemEntity)

    @Update
    suspend fun update(entity: BillItemEntity)

    @Query("UPDATE bill_items SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}

@Dao
interface LedgerDao {
    @Query("SELECT * FROM ledger WHERE deleted = 0 AND customerRemoteId = :customerRemoteId ORDER BY createdAt DESC")
    fun forCustomer(customerRemoteId: String): Flow<List<LedgerEntryEntity>>

    /** Graahak ka bakaya: UDHAAR jodo, PAYMENT ghatao. Hisaab hamesha yahin se banta hai. */
    @Query(
        "SELECT COALESCE(SUM(CASE WHEN type = 'UDHAAR' THEN amount ELSE -amount END), 0) " +
            "FROM ledger WHERE deleted = 0 AND customerRemoteId = :customerRemoteId"
    )
    fun balanceFor(customerRemoteId: String): Flow<Double>

    /** Saare graahakon ka kul bakaya (dashboard ke liye). */
    @Query(
        "SELECT COALESCE(SUM(CASE WHEN type = 'UDHAAR' THEN amount ELSE -amount END), 0) " +
            "FROM ledger WHERE deleted = 0"
    )
    fun totalOutstanding(): Flow<Double>

    /** Har graahak ka bakaya ek saath (customers list ke liye). */
    @Query(
        "SELECT customerRemoteId, COALESCE(SUM(CASE WHEN type = 'UDHAAR' THEN amount ELSE -amount END), 0) AS balance " +
            "FROM ledger WHERE deleted = 0 GROUP BY customerRemoteId"
    )
    fun balances(): Flow<List<CustomerBalanceRow>>

    /** Ek din ki vasuli (purane udhaar ki wapsi). */
    @Query(
        "SELECT COALESCE(SUM(amount), 0) FROM ledger " +
            "WHERE deleted = 0 AND type = 'PAYMENT' AND createdAt >= :fromMillis AND createdAt < :toMillis"
    )
    fun paymentsForRange(fromMillis: Long, toMillis: Long): Flow<Double>

    /** Bill edit par purani udhaar entry badalne ke liye — us bill ki zinda ledger entries. */
    @Query("SELECT * FROM ledger WHERE deleted = 0 AND billRemoteId = :billRemoteId")
    suspend fun forBill(billRemoteId: String): List<LedgerEntryEntity>

    @Query("SELECT * FROM ledger WHERE remoteId = :remoteId")
    suspend fun byRemoteId(remoteId: String): LedgerEntryEntity?

    @Query("SELECT * FROM ledger WHERE synced = 0")
    suspend fun unsynced(): List<LedgerEntryEntity>

    @Insert
    suspend fun insert(entity: LedgerEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LedgerEntryEntity)

    @Update
    suspend fun update(entity: LedgerEntryEntity)

    @Query("UPDATE ledger SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}

/** LedgerDao.balances() ki ek row — graahak aur uska kul bakaya. */
data class CustomerBalanceRow(
    val customerRemoteId: String,
    val balance: Double,
)

/**
 * Stock movements — append-only audit. Insert hamesha IGNORE: ek hi remoteId
 * do baar aaye (sync dobara pull / retry) to doosri baar chup-chaap chhod do,
 * taaki quantity kabhi do baar na badle. Return -1 = pehle se tha.
 */
@Dao
interface StockMovementDao {
    @Query("SELECT * FROM stock_movements WHERE deleted = 0 ORDER BY timestamp DESC, id DESC")
    fun all(): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements WHERE deleted = 0 ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun recent(limit: Int = 100): Flow<List<StockMovementEntity>>

    /** Ek part ki poori history, nayi pehle. */
    @Query(
        "SELECT * FROM stock_movements WHERE deleted = 0 AND partRemoteId = :partRemoteId " +
            "ORDER BY timestamp DESC, id DESC LIMIT :limit"
    )
    fun forPart(partRemoteId: String, limit: Int = 200): Flow<List<StockMovementEntity>>

    @Query(
        "SELECT * FROM stock_movements WHERE deleted = 0 AND partRemoteId = :partRemoteId " +
            "ORDER BY timestamp DESC, id DESC LIMIT :limit"
    )
    suspend fun forPartOnce(partRemoteId: String, limit: Int = 200): List<StockMovementEntity>

    /** Ek samay-range ke movements (fast/slow mover hisaab ke liye), purane pehle. */
    @Query(
        "SELECT * FROM stock_movements WHERE deleted = 0 AND timestamp >= :fromMillis " +
            "ORDER BY timestamp ASC, id ASC"
    )
    suspend fun since(fromMillis: Long): List<StockMovementEntity>

    /** Saare movements purane-pehle (sync reconciliation ke liye). */
    @Query("SELECT * FROM stock_movements WHERE deleted = 0 ORDER BY timestamp ASC, id ASC")
    suspend fun allOnce(): List<StockMovementEntity>

    /** Ek bill/purchase se jude movements — reversal ko asal movement se jodne ke liye. */
    @Query(
        "SELECT * FROM stock_movements WHERE deleted = 0 AND referenceType = :referenceType " +
            "AND referenceId = :referenceId ORDER BY timestamp ASC, id ASC"
    )
    suspend fun forReference(referenceType: String, referenceId: String): List<StockMovementEntity>

    @Query("SELECT * FROM stock_movements WHERE remoteId = :remoteId")
    suspend fun byRemoteId(remoteId: String): StockMovementEntity?

    @Query("SELECT * FROM stock_movements WHERE synced = 0")
    suspend fun unsynced(): List<StockMovementEntity>

    /** Idempotent insert — duplicate remoteId par -1, koi exception nahi. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: StockMovementEntity): Long

    @Update
    suspend fun update(entity: StockMovementEntity)

    @Query("UPDATE stock_movements SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}

/** AI audit logs — append-only; insert IGNORE taaki sync pull idempotent rahe. */
@Dao
interface AiAuditLogDao {
    @Query("SELECT * FROM ai_audit_logs WHERE deleted = 0 ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun recent(limit: Int = 100): Flow<List<AiAuditLogEntity>>

    @Query("SELECT * FROM ai_audit_logs WHERE deleted = 0 ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun recentOnce(limit: Int = 100): List<AiAuditLogEntity>

    @Query("SELECT * FROM ai_audit_logs WHERE remoteId = :remoteId")
    suspend fun byRemoteId(remoteId: String): AiAuditLogEntity?

    @Query("SELECT * FROM ai_audit_logs WHERE synced = 0")
    suspend fun unsynced(): List<AiAuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: AiAuditLogEntity): Long

    @Update
    suspend fun update(entity: AiAuditLogEntity)

    @Query("UPDATE ai_audit_logs SET synced = 1 WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String)
}
