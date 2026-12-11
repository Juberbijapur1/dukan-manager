package com.juber.dukanmanager.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.juber.dukanmanager.sync.AuthState
import com.juber.dukanmanager.ui.theme.DangerRed
import com.juber.dukanmanager.ui.theme.InfoCyan
import com.juber.dukanmanager.ui.theme.NeonGreen
import com.juber.dukanmanager.ui.theme.PanelBorder
import com.juber.dukanmanager.ui.theme.PanelSurface
import com.juber.dukanmanager.ui.theme.TextMuted
import com.juber.dukanmanager.ui.theme.WarnAmber

/**
 * Home / Dashboard — UI_SPEC 4.1: header, AI entry card, hero sales card
 * (amount-hero 40sp), quick actions 2×2, alerts strip, recent bills, sync sthiti.
 */
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenReport: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenAi: () -> Unit = {},
    onQuickAction: (String) -> Unit = {},
    onBillClick: (String) -> Unit = {},
) {
    val summary by viewModel.todaySummary.collectAsState()
    val profile by viewModel.profile.collectAsState()
    val lowStock by viewModel.lowStock.collectAsState()
    val outstanding by viewModel.totalOutstanding.collectAsState()
    val partCount by viewModel.partCount.collectAsState()
    val inventorySummary by viewModel.inventorySummary.collectAsState()
    val recentBills by viewModel.recentBills.collectAsState()
    val authState by viewModel.authState.collectAsState()
    val syncMessage by viewModel.syncMessage.collectAsState()
    val syncing by viewModel.syncing.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        // ---- Header ----
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = profile?.shopName ?: "DukanManager",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = formatDay(System.currentTimeMillis()),
                        color = TextMuted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                OutlinedButton(onClick = onOpenSettings) { Text("Settings") }
            }
        }

        // ---- AI entry card (hamesha dikhne wala raasta) ----
        item {
            Spacer(Modifier.height(12.dp))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenAi() },
                colors = CardDefaults.cardColors(containerColor = PanelSurface),
                border = BorderStroke(1.5.dp, InfoCyan),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Shop Sahayak (AI)",
                            color = InfoCyan,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = "Shop se kuch bhi poocho — aaj ki sale, stock, udhaar...",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text("→", color = InfoCyan, style = MaterialTheme.typography.titleLarge)
                }
            }
        }

        // ---- Hero sales card ----
        item {
            SectionTitle("Aaj ka hisaab")
            Card(
                colors = CardDefaults.cardColors(containerColor = PanelSurface),
                border = BorderStroke(1.dp, PanelBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Aaj Ki Sale",
                        color = TextMuted,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = money(summary.totalSales),
                        style = MaterialTheme.typography.displayLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Bills: ${summary.billCount} · Cash ${money(summary.cashReceived)} · " +
                            "Udhaar ${money(summary.udhaarGiven)}",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatCard("Munafa", money(summary.profit), Modifier.weight(1f))
                        StatCard("GST jama", money(summary.gstCollected), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatCard("Vasuli (purana udhaar)", money(summary.paymentsReceived), Modifier.weight(1f))
                        StatCard("Kul bakaya", money(outstanding), Modifier.weight(1f))
                    }
                }
            }
            TextButton(onClick = onOpenReport) {
                Text("Report aur monthly GST summary dekho →")
            }
        }

        // ---- Quick actions 2×2 ----
        item {
            SectionTitle("Quick actions")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickActionCard("Naya Bill", "billNew", Modifier.weight(1f), onQuickAction)
                QuickActionCard("Stock Dekho", "stock", Modifier.weight(1f), onQuickAction)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickActionCard("Udhaar Khata", "customers", Modifier.weight(1f), onQuickAction)
                QuickActionCard("Parts Order (Kharid)", "purchases", Modifier.weight(1f), onQuickAction)
            }
        }

        // ---- Inventory 2.0 summary ----
        item {
            SectionTitle("Inventory")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                InventorySummaryCard(
                    title = "Total Parts",
                    value = inventorySummary.totalParts.toString(),
                    subtitle = "${inventorySummary.totalUnits} units",
                    accent = NeonGreen,
                    modifier = Modifier.weight(1f),
                ) { onQuickAction("stock") }
                InventorySummaryCard(
                    title = "Inventory Value",
                    value = money(inventorySummary.stockValueAtCost),
                    subtitle = "kharid keemat par",
                    accent = InfoCyan,
                    modifier = Modifier.weight(1f),
                ) { onQuickAction("stock") }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                InventorySummaryCard(
                    title = "Kam Stock",
                    value = inventorySummary.lowStockCount.toString(),
                    subtitle = "tap karke dekho",
                    accent = WarnAmber,
                    modifier = Modifier.weight(1f),
                ) { onQuickAction("stock/LOW") }
                InventorySummaryCard(
                    title = "Out of Stock",
                    value = inventorySummary.outOfStockCount.toString(),
                    subtitle = "tap karke dekho",
                    accent = DangerRed,
                    modifier = Modifier.weight(1f),
                ) { onQuickAction("stock/OUT") }
            }
        }

        // ---- Alerts strip ----
        item {
            SectionTitle("Chetaavni")
            if (lowStock.isEmpty() && outstanding <= 0.0) {
                Text(
                    text = "Sab theek hai — na low stock, na bakaya.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (lowStock.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = PanelSurface),
                    border = BorderStroke(1.dp, WarnAmber),
                    modifier = Modifier
                        .fillMaxWidth()
                         .clickable { onQuickAction("stock/LOW") },
                ) {
                    Text(
                        text = "Kam Stock: ${lowStock.size} parts — tap karke dekho",
                        color = WarnAmber,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
            if (outstanding > 0.0) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = PanelSurface),
                    border = BorderStroke(1.dp, DangerRed),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onQuickAction("customers") },
                ) {
                    Text(
                        text = "Udhaar bakaya: ${money(outstanding)} — vasuli ke liye tap karo",
                        color = DangerRed,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }

        // ---- Recent bills ----
        item {
            SectionTitle("Haal ke bill")
            if (recentBills.isEmpty()) {
                EmptyState("Aaj abhi koi bill nahi bana.")
            }
        }
        items(recentBills, key = { it.id }) { bill ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onBillClick(bill.remoteId) }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Bill #${bill.billNumber} — ${bill.customerName}")
                    Text(
                        text = formatDate(bill.createdAt),
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    money(bill.total),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // ---- Low stock detail ----
        if (lowStock.isNotEmpty()) {
            item { SectionTitle("Low stock parts") }
            items(lowStock, key = { it.id }) { part ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(part.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = buildString {
                                append("Sirf ${part.quantity} bacha")
                                if (part.vehicleLabel.isNotEmpty()) append(" • ${part.vehicleLabel}")
                                if (part.rackLocation.isNotEmpty()) append(" • ${part.rackLocation}")
                            },
                            color = if (part.quantity <= 0) DangerRed else WarnAmber,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TagChip("LOW STOCK", if (part.quantity <= 0) DangerRed else WarnAmber)
                }
            }
        }

        // ---- Sync sthiti ----
        item {
            SectionTitle("Sync")
            Text(
                text = when (val s = authState) {
                    is AuthState.SignedIn -> "Login: ${s.email} — yahi email desktop par bhi chalega."
                    is AuthState.NotConfigured -> "Local mode — data sirf is phone me hai."
                    else -> "Login nahi hai — sync band hai."
                },
                color = TextMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
            syncMessage?.let {
                Text(
                    text = it,
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { viewModel.syncNow() }, enabled = !syncing) {
                    Text(if (syncing) "Sync ho raha hai..." else "Abhi sync karo")
                }
                if (authState is AuthState.SignedIn) {
                    OutlinedButton(onClick = { viewModel.signOut() }) {
                        Text("Logout")
                    }
                }
            }
        }

        // ---- Pehli baar: sample data ----
        if (partCount == 0) {
            item {
                SectionTitle("Shuruaat")
                Text(
                    text = "App khali hai. Demo parts/graahak daal kar dekhna hai to:",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { viewModel.seedSamples() }) {
                    Text("Sample data daalo")
                }
            }
        }
    }
}

@Composable
private fun QuickActionCard(
    label: String,
    route: String,
    modifier: Modifier = Modifier,
    onQuickAction: (String) -> Unit,
) {
    Card(
        modifier = modifier
            .height(84.dp)
            .clickable { onQuickAction(route) },
        colors = CardDefaults.cardColors(containerColor = PanelSurface),
        border = BorderStroke(1.dp, PanelBorder),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = label,
                color = NeonGreen,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "Tap karo →",
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Kisi bhi din ki sales report + monthly GST summary — UI_SPEC 4.9 ka basic roop. */
@Composable
fun ReportsScreen(viewModel: ReportsViewModel) {
    val summary by viewModel.daySummary.collectAsState()
    val bills by viewModel.dayBills.collectAsState()
    val dayMillis by viewModel.dayMillis.collectAsState()
    val gstSummary by viewModel.gstSummary.collectAsState()
    val monthMillis by viewModel.monthMillis.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        item {
            Text(
                text = "Daily Report",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OutlinedButton(onClick = { viewModel.shiftDay(-1) }) { Text("← Pichhla din") }
                TextButton(onClick = { viewModel.goToday() }) {
                    Text(formatDay(dayMillis), fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(onClick = { viewModel.shiftDay(1) }) { Text("Agla din →") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("Kul bikri", money(summary.totalSales), Modifier.weight(1f))
                StatCard("Bill bane", summary.billCount.toString(), Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("Cash aaya", money(summary.cashReceived), Modifier.weight(1f))
                StatCard("Udhaar gaya", money(summary.udhaarGiven), Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    "Vasuli (purana udhaar wapas)",
                    money(summary.paymentsReceived),
                    Modifier.weight(1f),
                )
                StatCard("Munafa", money(summary.profit), Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            StatCard(
                "GST jama hua (us din ke bills par)",
                money(summary.gstCollected),
                Modifier.fillMaxWidth(),
            )

            // ---- Monthly GST summary (GSTR-style) ----
            SectionTitle("Monthly GST Summary")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OutlinedButton(onClick = { viewModel.shiftMonth(-1) }) { Text("← Pichhla mahina") }
                TextButton(onClick = { }) {
                    Text(formatMonth(monthMillis), fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(onClick = { viewModel.shiftMonth(1) }) { Text("Agla →") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("GST collected (sales)", money(gstSummary.gstCollected), Modifier.weight(1f))
                StatCard("GST paid (kharid, input)", money(gstSummary.gstPaid), Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    if (gstSummary.netPayable >= 0) "Net GST payable" else "Input credit bacha",
                    money(kotlin.math.abs(gstSummary.netPayable)),
                    Modifier.weight(1f),
                )
                StatCard("Mahine ka munafa", money(gstSummary.profit), Modifier.weight(1f))
            }
            Text(
                text = "Mahine ki kul bikri ${money(gstSummary.totalSales)} • ${gstSummary.billCount} bill. " +
                    "Ye summary hisaab ke liye hai — asal GSTR filing CA/portal se hi karo.",
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )

            SectionTitle("Us din ke bill")
            if (bills.isEmpty()) {
                EmptyState("Is din koi bill nahi bana.")
            }
        }
        items(bills, key = { it.id }) { bill ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("Bill #${bill.billNumber} — ${bill.customerName}")
                    Text(
                        text = buildString {
                            append(formatDate(bill.createdAt))
                            if (bill.vehicleNumber.isNotEmpty()) append(" • ${bill.vehicleNumber}")
                        },
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(money(bill.total), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
