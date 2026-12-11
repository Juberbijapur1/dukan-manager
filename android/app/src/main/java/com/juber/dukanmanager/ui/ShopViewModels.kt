package com.juber.dukanmanager.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.juber.dukanmanager.data.BillEntity
import com.juber.dukanmanager.data.BillItemEntity
import com.juber.dukanmanager.data.CartLine
import com.juber.dukanmanager.data.CustomerEntity
import com.juber.dukanmanager.data.DaySummary
import com.juber.dukanmanager.data.DiscountType
import com.juber.dukanmanager.data.DukanDatabase
import com.juber.dukanmanager.data.GstSummary
import com.juber.dukanmanager.data.LedgerEntryEntity
import com.juber.dukanmanager.data.InventorySummary
import com.juber.dukanmanager.data.InventoryTools
import com.juber.dukanmanager.data.PartEntity
import com.juber.dukanmanager.data.PurchaseEntity
import com.juber.dukanmanager.data.SaleType
import com.juber.dukanmanager.data.ShopProfileEntity
import com.juber.dukanmanager.data.ShopRepository
import com.juber.dukanmanager.data.StockMovementEntity
import com.juber.dukanmanager.data.AiAuditLogEntity
import com.juber.dukanmanager.data.newRemoteId
import com.juber.dukanmanager.data.VehicleEntity
import com.juber.dukanmanager.pdf.BillPdfGenerator
import kotlinx.coroutines.flow.first
import java.io.File
import com.juber.dukanmanager.sync.AuthManager
import com.juber.dukanmanager.sync.AuthState
import com.juber.dukanmanager.sync.SyncManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// Saare ViewModel ek hi pattern par: AndroidViewModel + Room Flow -> StateFlow.
// Kaam ke niyam ShopRepository me hain; ViewModel sirf state rakhta hai.

class DashboardViewModel(app: Application) : AndroidViewModel(app) {
    private val db = DukanDatabase.get(app)
    private val repo = ShopRepository(app)
    private val authManager = AuthManager(app)
    private val syncManager = SyncManager(app)

    val authState: StateFlow<AuthState> = authManager.state

    /** Dukaan ki profile — dashboard par naam dikhane ke liye. */
    val profile: StateFlow<ShopProfileEntity?> = db.shopProfileDao().profile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val todayRange = ShopRepository.dayRange(System.currentTimeMillis())

    val todaySummary: StateFlow<DaySummary> = combine(
        db.billDao().forRange(todayRange.first, todayRange.second),
        db.ledgerDao().paymentsForRange(todayRange.first, todayRange.second),
    ) { dayBills, payments -> ShopRepository.summarize(dayBills, payments) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DaySummary())

    val lowStock: StateFlow<List<PartEntity>> = db.partDao().lowStock()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val totalOutstanding: StateFlow<Double> = db.ledgerDao().totalOutstanding()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0.0)

    val partCount: StateFlow<Int> = db.partDao().all()
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Inventory 2.0 dashboard summary — value/health ek hi hisaab se. */
    val inventorySummary: StateFlow<InventorySummary> = db.partDao().all()
        .map { InventoryTools.summarize(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InventorySummary())

    /** Home par dikhane ke liye aakhiri 5 bill. */
    val recentBills: StateFlow<List<BillEntity>> = db.billDao().all()
        .map { it.take(5) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    /** App khulte hi ek baar sync ki koshish (login ho tabhi) + profile pakki karo. */
    init {
        viewModelScope.launch { repo.ensureProfile() }
        syncNow()
    }

    fun syncNow() {
        val uid = authManager.currentUid()
        if (uid == null) {
            _syncMessage.value = when (authState.value) {
                is AuthState.NotConfigured ->
                    "Local mode — Firebase configure nahi hai, data sirf is phone me hai."
                else -> "Sync ke liye pehle login karo."
            }
            return
        }
        viewModelScope.launch {
            _syncing.value = true
            val result = syncManager.syncNow(uid)
            _syncing.value = false
            _syncMessage.value = when {
                result.error != null -> "Sync fail: ${result.error}"
                result.skipped -> "Sync skip ho gaya."
                else -> "Sync ho gaya — ${result.pushed} bheje, ${result.pulled} aaye."
            }
        }
    }

    fun signOut() {
        authManager.signOut()
    }

    fun seedSamples() {
        viewModelScope.launch { repo.seedSamples() }
    }
}

class PartsViewModel(app: Application) : AndroidViewModel(app) {
    private val db = DukanDatabase.get(app)
    private val repo = ShopRepository(app)

    val parts: StateFlow<List<PartEntity>> = db.partDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val purchases: StateFlow<List<PurchaseEntity>> = db.purchaseDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Inventory 2.0: append-only stock history (dashboard/detail/AI audit ke liye). */
    val movements: StateFlow<List<StockMovementEntity>> = db.stockMovementDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val aiAuditLogs: StateFlow<List<AiAuditLogEntity>> = db.aiAuditLogDao().recent(100)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bills: StateFlow<List<BillEntity>> = db.billDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun partById(id: Long): Flow<PartEntity?> = db.partDao().byId(id)

    fun movementsFor(partRemoteId: String): Flow<List<StockMovementEntity>> =
        db.stockMovementDao().forPart(partRemoteId)

    fun save(part: PartEntity) {
        viewModelScope.launch { repo.savePart(part) }
    }

    /** Form ke liye: validation/duplicate error UI ko wapas, form saaf nahi hota. */
    fun save(part: PartEntity, onResult: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            try {
                repo.savePart(part)
                onResult(true, null)
            } catch (e: Exception) {
                onResult(false, e.message ?: "Part save nahi hua")
            }
        }
    }

    fun duplicate(part: PartEntity, onResult: (Boolean, String?) -> Unit) {
        val now = System.currentTimeMillis()
        val copy = part.copy(
            id = 0,
            remoteId = newRemoteId(),
            name = part.name + " (Copy)",
            partNumber = "",
            barcode = "",
            quantity = 0,
            createdAt = now,
            updatedAt = now,
            deleted = false,
            synced = false,
        )
        save(copy, onResult)
    }

    fun delete(part: PartEntity) {
        viewModelScope.launch { repo.deletePart(part) }
    }

    fun delete(part: PartEntity, onResult: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            try {
                repo.deletePart(part)
                onResult(true, null)
            } catch (e: Exception) {
                onResult(false, e.message ?: "Part delete nahi hua")
            }
        }
    }

    fun adjustStock(part: PartEntity, delta: Int) {
        viewModelScope.launch { repo.adjustStock(part, delta) }
    }

    /** Reason/type ke saath adjustment — movement history lazmi banti hai. */
    fun adjustStock(
        part: PartEntity,
        delta: Int,
        movementType: String,
        reason: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                repo.adjustStock(
                    part = part,
                    delta = delta,
                    type = movementType,
                    reason = reason,
                    actor = "owner",
                )
                onResult(true, null)
            } catch (e: Exception) {
                onResult(false, e.message ?: "Stock adjust nahi hua")
            }
        }
    }

    /** Supplier se stock-in — purchase entry + stock badhega. GST input credit ke liye. */
    fun recordPurchase(
        supplierName: String,
        part: PartEntity,
        quantity: Int,
        purchasePrice: Double,
        gstRate: Double = part.gstRate,
    ) {
        viewModelScope.launch {
            repo.recordPurchase(supplierName, part, quantity, purchasePrice, gstRate)
        }
    }

    fun recordPurchase(
        supplierName: String,
        part: PartEntity,
        quantity: Int,
        purchasePrice: Double,
        gstRate: Double = part.gstRate,
        onResult: (Boolean, String?) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                repo.recordPurchase(supplierName, part, quantity, purchasePrice, gstRate)
                onResult(true, null)
            } catch (e: Exception) {
                onResult(false, e.message ?: "Stock-in save nahi hua")
            }
        }
    }

    fun deletePurchase(purchase: PurchaseEntity) {
        viewModelScope.launch { repo.deletePurchase(purchase) }
    }

    fun deletePurchase(purchase: PurchaseEntity, onResult: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            try {
                repo.deletePurchase(purchase)
                onResult(true, null)
            } catch (e: Exception) {
                onResult(false, e.message ?: "Kharid delete nahi hui")
            }
        }
    }
}

class CustomersViewModel(app: Application) : AndroidViewModel(app) {
    private val db = DukanDatabase.get(app)
    private val repo = ShopRepository(app)

    val customers: StateFlow<List<CustomerEntity>> = db.customerDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** remoteId -> bakaya, customers list me har graahak ke saamne dikhane ke liye. */
    val balances: StateFlow<Map<String, Double>> = db.ledgerDao().balances()
        .map { rows -> rows.associate { it.customerRemoteId to it.balance } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun customerById(id: Long): Flow<CustomerEntity?> = db.customerDao().byId(id)

    fun ledgerFor(customerRemoteId: String): Flow<List<LedgerEntryEntity>> =
        db.ledgerDao().forCustomer(customerRemoteId)

    fun balanceFor(customerRemoteId: String): Flow<Double> =
        db.ledgerDao().balanceFor(customerRemoteId)

    fun save(customer: CustomerEntity) {
        viewModelScope.launch { repo.saveCustomer(customer) }
    }

    fun delete(customer: CustomerEntity) {
        viewModelScope.launch { repo.deleteCustomer(customer) }
    }

    fun recordPayment(customer: CustomerEntity, amount: Double) {
        viewModelScope.launch { repo.recordPayment(customer, amount) }
    }

    fun addUdhaar(customer: CustomerEntity, amount: Double, note: String) {
        viewModelScope.launch { repo.addManualUdhaar(customer, amount, note) }
    }

    fun deleteLedgerEntry(entry: LedgerEntryEntity) {
        viewModelScope.launch { repo.deleteLedgerEntry(entry) }
    }
}

class BillingViewModel(app: Application) : AndroidViewModel(app) {
    private val db = DukanDatabase.get(app)
    private val repo = ShopRepository(app)

    val parts: StateFlow<List<PartEntity>> = db.partDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val customers: StateFlow<List<CustomerEntity>> = db.customerDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Bill par gaadi link karne ke liye — vehicles ki list. */
    val vehicles: StateFlow<List<VehicleEntity>> = db.vehicleDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bills: StateFlow<List<BillEntity>> = db.billDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _cart = MutableStateFlow<List<CartLine>>(emptyList())
    val cart: StateFlow<List<CartLine>> = _cart

    fun addToCart(part: PartEntity) {
        _cart.value = _cart.value.let { lines ->
            val existing = lines.firstOrNull { it.part.remoteId == part.remoteId }
            if (existing == null) {
                lines + CartLine(part, 1)
            } else {
                lines.map {
                    if (it.part.remoteId == part.remoteId) {
                        it.copy(quantity = it.quantity + 1)
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun setLineQuantity(partRemoteId: String, quantity: Int) {
        _cart.value = if (quantity <= 0) {
            _cart.value.filterNot { it.part.remoteId == partRemoteId }
        } else {
            _cart.value.map {
                if (it.part.remoteId == partRemoteId) it.copy(quantity = quantity) else it
            }
        }
    }

    fun clearCart() {
        _cart.value = emptyList()
    }

    /** Bill pakka karo — safal hone par cart khali, PDF banta hai, callback me bill. */
    fun checkout(
        customer: CustomerEntity?,
        discountType: String,
        discountValue: Double,
        paidAmount: Double,
        saleType: String,
        priceIncludesGst: Boolean,
        vehicle: VehicleEntity?,
        vehicleNumber: String,
        vehicleModel: String,
        onDone: (BillEntity) -> Unit,
    ) {
        val lines = _cart.value
        if (lines.isEmpty()) return
        viewModelScope.launch {
            val bill = repo.createBill(
                lines = lines,
                customer = customer,
                discountType = discountType,
                discountValue = discountValue,
                paidAmount = paidAmount,
                saleType = saleType,
                priceIncludesGst = priceIncludesGst,
                vehicle = vehicle,
                vehicleNumber = vehicleNumber,
                vehicleModel = vehicleModel,
            )
            _cart.value = emptyList()
            regeneratePdf(bill)
            onDone(bill)
        }
    }

    // ---------- Bill edit ----------

    private val _editingBill = MutableStateFlow<BillEntity?>(null)
    val editingBill: StateFlow<BillEntity?> = _editingBill

    /** Purane bill ki lines cart me bharo — edit screen yahin se shuru hoti hai. */
    fun startEdit(bill: BillEntity) {
        viewModelScope.launch {
            val items = db.billItemDao().forBill(bill.remoteId).first()
            val allParts = db.partDao().all().first()
            _cart.value = items.mapNotNull { item ->
                val part = allParts.firstOrNull { it.remoteId == item.productRemoteId }
                    ?: return@mapNotNull null
                CartLine(part, item.quantity)
            }
            _editingBill.value = bill
        }
    }

    fun cancelEdit() {
        _editingBill.value = null
        _cart.value = emptyList()
    }

    /** Edit save — stock/GST/udhaar dobara ginte hain (ShopRepository.updateBill), PDF overwrite. */
    fun saveEdit(
        customer: CustomerEntity?,
        discountType: String,
        discountValue: Double,
        paidAmount: Double,
        saleType: String,
        priceIncludesGst: Boolean,
        vehicle: VehicleEntity?,
        vehicleNumber: String,
        vehicleModel: String,
        onDone: (BillEntity) -> Unit,
    ) {
        val original = _editingBill.value ?: return
        val lines = _cart.value
        if (lines.isEmpty()) return
        viewModelScope.launch {
            val bill = repo.updateBill(
                original = original,
                lines = lines,
                customer = customer,
                discountType = discountType,
                discountValue = discountValue,
                paidAmount = paidAmount,
                saleType = saleType,
                priceIncludesGst = priceIncludesGst,
                vehicle = vehicle,
                vehicleNumber = vehicleNumber,
                vehicleModel = vehicleModel,
            )
            _cart.value = emptyList()
            _editingBill.value = null
            regeneratePdf(bill)
            onDone(bill)
        }
    }

    /** Bill ka PDF banao/dobara banao — device copy hamesha record se milti hai. */
    fun regeneratePdf(bill: BillEntity, onDone: (File?) -> Unit = {}) {
        viewModelScope.launch {
            val file = try {
                val profile = repo.ensureProfile()
                val items = db.billItemDao().forBill(bill.remoteId).first()
                BillPdfGenerator.generate(getApplication(), profile, bill, items)
            } catch (e: Exception) {
                null
            }
            onDone(file)
        }
    }

    /** Share ke liye PDF file do (na ho to pehle banao). */
    fun pdfFileFor(bill: BillEntity, onDone: (File?) -> Unit) {
        val existing = BillPdfGenerator.fileFor(getApplication(), bill)
        if (existing.exists()) {
            onDone(existing)
        } else {
            regeneratePdf(bill, onDone)
        }
    }

    fun billItems(billRemoteId: String): Flow<List<BillItemEntity>> =
        db.billItemDao().forBill(billRemoteId)

    fun billByRemoteId(remoteId: String): Flow<BillEntity?> =
        db.billDao().all().map { list -> list.firstOrNull { it.remoteId == remoteId } }

    fun deleteBill(bill: BillEntity) {
        viewModelScope.launch { repo.deleteBill(bill) }
    }
}

class ReportsViewModel(app: Application) : AndroidViewModel(app) {
    private val db = DukanDatabase.get(app)

    private val _dayMillis = MutableStateFlow(System.currentTimeMillis())
    val dayMillis: StateFlow<Long> = _dayMillis

    val daySummary: StateFlow<DaySummary> = _dayMillis
        .flatMapLatest { day ->
            val (from, to) = ShopRepository.dayRange(day)
            combine(
                db.billDao().forRange(from, to),
                db.ledgerDao().paymentsForRange(from, to),
            ) { dayBills, payments -> ShopRepository.summarize(dayBills, payments) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DaySummary())

    val dayBills: StateFlow<List<BillEntity>> = _dayMillis
        .flatMapLatest { day ->
            val (from, to) = ShopRepository.dayRange(day)
            db.billDao().forRange(from, to)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun shiftDay(byDays: Int) {
        _dayMillis.value += byDays * 86_400_000L
    }

    fun goToday() {
        _dayMillis.value = System.currentTimeMillis()
    }

    // ---------- Monthly GST summary ----------

    private val _monthMillis = MutableStateFlow(System.currentTimeMillis())
    val monthMillis: StateFlow<Long> = _monthMillis

    val gstSummary: StateFlow<GstSummary> = _monthMillis
        .flatMapLatest { month ->
            val (from, to) = ShopRepository.monthRange(month)
            combine(
                db.billDao().forRange(from, to),
                db.purchaseDao().forRange(from, to),
            ) { monthBills, monthPurchases -> ShopRepository.summarizeGst(monthBills, monthPurchases) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GstSummary())

    fun shiftMonth(byMonths: Int) {
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = _monthMillis.value
            add(java.util.Calendar.MONTH, byMonths)
        }
        _monthMillis.value = cal.timeInMillis
    }
}

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val db = DukanDatabase.get(app)
    private val repo = ShopRepository(app)

    val profile: StateFlow<ShopProfileEntity?> = db.shopProfileDao().profile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { repo.ensureProfile() }
    }

    fun save(profile: ShopProfileEntity) {
        viewModelScope.launch { repo.saveProfile(profile) }
    }
}

class VehiclesViewModel(app: Application) : AndroidViewModel(app) {
    private val db = DukanDatabase.get(app)
    private val repo = ShopRepository(app)

    val vehicles: StateFlow<List<VehicleEntity>> = db.vehicleDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val customers: StateFlow<List<CustomerEntity>> = db.customerDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun vehicleById(id: Long): Flow<VehicleEntity?> = db.vehicleDao().byId(id)

    /** Ek gaadi ke saare bill (uska poora record yahin se banta hai). */
    fun billsForVehicle(vehicleRemoteId: String): Flow<List<BillEntity>> =
        db.billDao().all().map { all -> all.filter { it.vehicleRemoteId == vehicleRemoteId } }

    fun billItems(billRemoteId: String): Flow<List<BillItemEntity>> =
        db.billItemDao().forBill(billRemoteId)

    fun save(vehicle: VehicleEntity) {
        viewModelScope.launch { repo.saveVehicle(vehicle) }
    }

    fun delete(vehicle: VehicleEntity) {
        viewModelScope.launch { repo.deleteVehicle(vehicle) }
    }
}

class AuthViewModel(app: Application) : AndroidViewModel(app) {
    private val authManager = AuthManager(app)

    val state: StateFlow<AuthState> = authManager.state

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            _busy.value = true
            val result = authManager.signIn(email, password)
            _busy.value = false
            _message.value = (result as? AuthState.Error)?.message
        }
    }

    fun signUp(email: String, password: String) {
        viewModelScope.launch {
            _busy.value = true
            val result = authManager.signUp(email, password)
            _busy.value = false
            _message.value = (result as? AuthState.Error)?.message
        }
    }

    fun signOut() {
        authManager.signOut()
    }
}
