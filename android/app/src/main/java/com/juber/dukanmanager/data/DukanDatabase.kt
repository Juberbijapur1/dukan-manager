package com.juber.dukanmanager.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
    ],
    version = 2,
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

    companion object {
        @Volatile
        private var INSTANCE: DukanDatabase? = null

        fun get(context: Context): DukanDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DukanDatabase::class.java,
                    "dukanmanager.db",
                ).fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
