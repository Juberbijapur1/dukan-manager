package com.juber.dukanmanager.sync

import android.content.Context
import com.google.firebase.FirebaseApp

/**
 * Firebase placeholder / sthiti.
 *
 * ASLI CONFIG YAHAN NAHI HAI — aur honi bhi nahi chahiye (repo public hai).
 * Asli connection `android/app/google-services.json` se banta hai, jo tum apne
 * Firebase project se download karke wahan rakhoge (.gitignore me hai, repo me nahi jayegi).
 * Pure steps: repo root ki README.md → "Firebase setup".
 *
 * Jab tak wo file nahi hai, [isConfigured] false rahega aur app **Local mode** me
 * chalega: saare features chalenge, data sirf phone me rahega, sync band rahega.
 */
object FirebaseConfig {

    /** google-services.json maujood hai aur Firebase initialize ho gaya? */
    fun isConfigured(context: Context): Boolean =
        try {
            FirebaseApp.getApps(context).isNotEmpty() ||
                FirebaseApp.initializeApp(context) != null
        } catch (e: Exception) {
            false
        }

    /** Firestore me is dukaan ka root path — shops/{uid}. DATA_MODEL.md dekho. */
    fun shopPath(uid: String): String = "shops/$uid"

    object Collections {
        const val SHOP_PROFILE = "shopProfile"
        const val PARTS = "parts"
        const val PURCHASES = "purchases"
        const val BILLS = "bills"
        const val BILL_ITEMS = "billItems"
        const val CUSTOMERS = "customers"
        const val VEHICLES = "vehicles"
        const val LEDGER = "ledger"
        // Inventory 2.0 — append-only audit collections.
        const val STOCK_MOVEMENTS = "stockMovements"
        const val AI_AUDIT_LOGS = "aiAuditLogs"
    }
}
