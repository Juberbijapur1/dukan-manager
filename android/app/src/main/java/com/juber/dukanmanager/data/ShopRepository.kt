package com.juber.dukanmanager.data

import android.content.Context
import androidx.room.withTransaction
import java.util.Calendar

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

    private val db = DukanDatabase.get(context)
    private val profileDao = db.shopProfileDao()
    private val parts = db.partDao()
    private val purchases = db.purchaseDao()
    private val customers = db.customerDao()
    private val vehiclesDao = db.vehicleDao()
    private val bills = db.billDao()
    private val billItems = db.billItemDao()
    private val ledger = db.ledgerDao()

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

    suspend fun savePart(part: PartEntity) {
        val stamped = part.copy(updatedAt = System.currentTimeMillis(), synced = false)
        if (part.id == 0L) parts.insert(stamped) else parts.update(stamped)
    }

    suspend fun adjustStock(part: PartEntity, delta: Int) {
        // Stock minus me ja sakta hai (UI spec: sale kabhi block nahi — sirf amber chetaavni).
        parts.update(
            part.copy(
                quantity = part.quantity + delta,
                updatedAt = System.currentTimeMillis(),
                synced = false,
            )
        )
    }

    suspend fun deletePart(part: PartEntity) {
        parts.update(
            part.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                synced = false,
            )
        )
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
    ): PurchaseEntity {
        require(quantity > 0) { "Quantity 0 se zyada honi chahiye" }
        val now = System.currentTimeMillis()
        val purchase = PurchaseEntity(
            supplierName = supplierName.trim(),
            partRemoteId = part.remoteId,
            partName = part.name,
            quantity = quantity,
            purchasePrice = purchasePrice,
            gstRate = gstRate,
            gstAmount = GstCalculator.purchaseGst(quantity, purchasePrice, gstRate),
            totalCost = quantity * purchasePrice,
            createdAt = now,
            updatedAt = now,
        )
        db.withTransaction {
            purchases.insert(purchase)
            val fresh = parts.byRemoteId(part.remoteId) ?: part
            parts.update(
                fresh.copy(
                    quantity = fresh.quantity + quantity,
                    costPrice = purchasePrice,
                    updatedAt = now,
                    synced = false,
                )
            )
        }
        return purchase
    }

    suspend fun deletePurchase(purchase: PurchaseEntity) {
        // Sirf entry soft-delete hoti hai; stock wapas nahi ghata (v1 ka niyam — README dekho).
        purchases.update(
            purchase.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                synced = false,
            )
        )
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
    ): BillEntity {
        require(lines.isNotEmpty()) { "Bill ke liye kam se kam ek part chahiye" }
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
            insertBillLines(bill, lines, calc, now)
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
    ): BillEntity {
        require(lines.isNotEmpty()) { "Bill ke liye kam se kam ek part chahiye" }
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
            // 1. Purani lines: stock wapas + soft delete
            billItems.forBillOnce(original.remoteId).forEach { old ->
                old.productRemoteId?.let { partRemoteId ->
                    parts.byRemoteId(partRemoteId)?.let { part ->
                        parts.update(
                            part.copy(
                                quantity = part.quantity + old.quantity,
                                updatedAt = now,
                                synced = false,
                            )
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
            insertBillLines(updated, lines, calc, now)
            val udhaar = updated.udhaarAmount
            val cust = customer ?: updated.customerRemoteId?.let { customers.byRemoteId(it) }
            if (udhaar > 0.0 && cust != null) {
                ledger.insert(udhaarEntry(cust.remoteId, updated, udhaar, now))
            }
        }
        return updated
    }

    /** Lines insert + stock kam — createBill/updateBill dono ke liye. Transaction ke andar chalao. */
    private suspend fun insertBillLines(
        bill: BillEntity,
        lines: List<CartLine>,
        calc: GstBillResult,
        now: Long,
    ) {
        lines.forEachIndexed { index, line ->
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
            val fresh = parts.byRemoteId(line.part.remoteId) ?: line.part
            parts.update(
                fresh.copy(
                    // Minus stock allowed hai (amber warning UI me) — sale block nahi hoti.
                    quantity = fresh.quantity - line.quantity,
                    updatedAt = now,
                    synced = false,
                )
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

    /** Galat bill hatao — soft delete; stock wapas nahi aata (v1 ka niyam, README me likha hai). */
    suspend fun deleteBill(bill: BillEntity) {
        bills.update(
            bill.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                synced = false,
            )
        )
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
        listOf(brakePad, oilFilter, clutch, bulb, airFilter).forEach { parts.insert(it) }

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
