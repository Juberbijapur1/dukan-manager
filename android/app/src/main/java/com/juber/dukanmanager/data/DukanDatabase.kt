package com.juber.dukanmanager.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * DB version history:
 * - v2: pehla public schema (profile, parts, purchases, customers, vehicles,
 *   bills, bill_items, ledger) — destructive fallback ke saath chalta tha.
 * - v3 (Inventory 2.0): parts me naye fields (category/barcode/unit/supplier/
 *   description/notes/desiredStockLevel/createdAt/vehicleVariant/vehicleYearRange)
 *   + stock_movements + ai_audit_logs tables. [MIGRATION_2_3] data bachakar
 *   aage badhta hai; destructive fallback HATA diya gaya hai — aage ke har
 *   version ke liye asli migration likhna padega, warna app khulega hi nahi
 *   (ye jaan-boojh kar hai: chup-chaap data udne se behtar hai rukna).
 */
@Database(
    entities = [
        ShopProfileEntity::class,
        PartEntity::class,
        PurchaseEntity::class,
        CustomerEntity::class,
        VehicleEntity::class,
        BillEntity::class,
        BillItemEntity::class,
        LedgerEntryEntity::class,
        StockMovementEntity::class,
        AiAuditLogEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class DukanDatabase : RoomDatabase() {
    abstract fun shopProfileDao(): ShopProfileDao
    abstract fun partDao(): PartDao
    abstract fun purchaseDao(): PurchaseDao
    abstract fun customerDao(): CustomerDao
    abstract fun vehicleDao(): VehicleDao
    abstract fun billDao(): BillDao
    abstract fun billItemDao(): BillItemDao
    abstract fun ledgerDao(): LedgerDao
    abstract fun stockMovementDao(): StockMovementDao
    abstract fun aiAuditLogDao(): AiAuditLogDao

    companion object {
        @Volatile
        private var INSTANCE: DukanDatabase? = null

        fun get(context: Context): DukanDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DukanDatabase::class.java,
                    "dukanmanager.db",
                ).addMigrations(MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }

        /**
         * v2 -> v3, bina data khoye.
         *
         * SQL bilkul waisa hai jaisa Room v3 schema ke liye khud banata:
         * column type/NOT NULL/DEFAULT aur index ke naam (index_<table>_<columns>)
         * sab entity definition se milte hain — warna Room khulte samay
         * schema-check me fail ho jata hai. Part ke naye columns ke DEFAULT
         * Entities.kt ke @ColumnInfo(defaultValue) se aate hain.
         * Purane parts ka createdAt unke updatedAt se bhar diya jata hai
         * (asal banne ki taarikh v2 me thi hi nahi; updatedAt sabse kareeb hai).
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // ---- parts: Inventory 2.0 ke naye columns ----
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `category` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `barcode` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `unit` TEXT NOT NULL DEFAULT 'piece'")
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `supplier` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `description` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `notes` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `desiredStockLevel` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `vehicleVariant` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `parts` ADD COLUMN `vehicleYearRange` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `parts` SET `createdAt` = `updatedAt` WHERE `createdAt` = 0")

                // ---- stock_movements (append-only audit; FK nahi — Entities.kt dekho) ----
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `stock_movements` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`remoteId` TEXT NOT NULL, " +
                        "`partRemoteId` TEXT NOT NULL, " +
                        "`partId` INTEGER, " +
                        "`partName` TEXT NOT NULL, " +
                        "`type` TEXT NOT NULL, " +
                        "`delta` INTEGER NOT NULL, " +
                        "`previousQuantity` INTEGER NOT NULL, " +
                        "`newQuantity` INTEGER NOT NULL, " +
                        "`reason` TEXT NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, " +
                        "`actor` TEXT NOT NULL, " +
                        "`deviceId` TEXT NOT NULL, " +
                        "`referenceType` TEXT NOT NULL, " +
                        "`referenceId` TEXT, " +
                        "`reversalOfRemoteId` TEXT, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "`deleted` INTEGER NOT NULL, " +
                        "`synced` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_stock_movements_remoteId` " +
                        "ON `stock_movements` (`remoteId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stock_movements_partRemoteId_timestamp` " +
                        "ON `stock_movements` (`partRemoteId`, `timestamp`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stock_movements_timestamp` " +
                        "ON `stock_movements` (`timestamp`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stock_movements_referenceType_referenceId` " +
                        "ON `stock_movements` (`referenceType`, `referenceId`)"
                )

                // ---- ai_audit_logs ----
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_audit_logs` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`remoteId` TEXT NOT NULL, " +
                        "`action` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`summary` TEXT NOT NULL, " +
                        "`details` TEXT NOT NULL, " +
                        "`partRemoteId` TEXT, " +
                        "`actor` TEXT NOT NULL, " +
                        "`deviceId` TEXT NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "`deleted` INTEGER NOT NULL, " +
                        "`synced` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_audit_logs_remoteId` " +
                        "ON `ai_audit_logs` (`remoteId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ai_audit_logs_timestamp` " +
                        "ON `ai_audit_logs` (`timestamp`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ai_audit_logs_action_timestamp` " +
                        "ON `ai_audit_logs` (`action`, `timestamp`)"
                )
            }
        }
    }
}
