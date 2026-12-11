package com.juber.dukanmanager.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.juber.dukanmanager.data.InventorySort
import com.juber.dukanmanager.data.InventoryTools
import com.juber.dukanmanager.data.PartEntity
import com.juber.dukanmanager.data.SaleEvent
import com.juber.dukanmanager.data.StockMovementEntity
import com.juber.dukanmanager.data.StockMovementType
import com.juber.dukanmanager.ui.theme.DangerRed
import com.juber.dukanmanager.ui.theme.InfoCyan
import com.juber.dukanmanager.ui.theme.NeonGreen
import com.juber.dukanmanager.ui.theme.PanelBorder
import com.juber.dukanmanager.ui.theme.PanelSurface
import com.juber.dukanmanager.ui.theme.SurfaceRaised
import com.juber.dukanmanager.ui.theme.TextMuted
import com.juber.dukanmanager.ui.theme.WarnAmber
import java.io.File
import kotlin.math.abs

private fun PartEntity.fullVehicleLabel(): String = listOf(
    vehicleCompany, vehicleModel, vehicleVariant, vehicleYearRange,
).filter { it.isNotBlank() }.joinToString(" ")

private fun PartEntity.marginPercent(): Double =
    if (costPrice > 0.0) ((price - costPrice) / costPrice) * 100.0 else 0.0

private fun PartEntity.reorderSuggestion(): Int {
    val target = maxOf(desiredStockLevel, lowStockAt)
    return (target - quantity).coerceAtLeast(0)
}

private fun movementLabel(type: String): String = when (type) {
    StockMovementType.OPENING -> "Opening balance"
    StockMovementType.PURCHASE -> "Kharid / Stock-in"
    StockMovementType.SALE -> "Bikri"
    StockMovementType.CUSTOMER_RETURN -> "Customer return"
    StockMovementType.SUPPLIER_RETURN -> "Supplier return"
    StockMovementType.DAMAGED -> "Damage"
    StockMovementType.MANUAL_ADJUSTMENT -> "Manual adjustment"
    StockMovementType.CORRECTION -> "Correction"
    StockMovementType.REVERSAL -> "Reversal"
    else -> type
}

@Composable
private fun InventorySectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelSurface),
        border = BorderStroke(1.dp, PanelBorder),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = NeonGreen,
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun FilterDropdown(
    label: String,
    selected: String?,
    options: List<String>,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null,
            onClick = { expanded = true },
            label = { Text(selected ?: label) },
            trailingIcon = {
                Icon(Icons.Filled.ArrowDropDown, contentDescription = "$label chuno")
            },
            modifier = Modifier.heightIn(min = 56.dp),
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Sab $label") },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

private fun csvCell(value: Any?): String {
    val text = value?.toString().orEmpty()
    return "\"" + text.replace("\"", "\"\"") + "\""
}

private fun inventoryCsv(parts: List<PartEntity>): String {
    val header = listOf(
        "name", "part_number", "brand", "category", "barcode", "vehicle_company",
        "vehicle_model", "vehicle_variant", "vehicle_year_range", "rack_location",
        "hsn_code", "gst_rate", "cost_price", "price", "quantity", "unit",
        "low_stock_at", "desired_stock_level", "supplier", "description", "notes",
        "created_at", "updated_at",
    )
    val rows = parts.map { part ->
        listOf<Any?>(
            part.name, part.partNumber, part.brand, part.category, part.barcode,
            part.vehicleCompany, part.vehicleModel, part.vehicleVariant,
            part.vehicleYearRange, part.rackLocation, part.hsnCode, part.gstRate,
            part.costPrice, part.price, part.quantity, part.unit, part.lowStockAt,
            part.desiredStockLevel, part.supplier, part.description, part.notes,
            part.createdAt, part.updatedAt,
        ).joinToString(",") { csvCell(it) }
    }
    return (listOf(header.joinToString(",")) + rows).joinToString("\n")
}

/**
 * Inventory 2.0 dashboard + listing.
 * Summary cards tappable hain; search/filter/sort ek saath kaam karte hain.
 * Stock status rang + text dono se dikhta hai, touch target 56dp rakha gaya hai.
 */
@Composable
fun PartsScreen(
    viewModel: PartsViewModel,
    onAddPart: () -> Unit,
    onPartClick: (Long) -> Unit,
    onOpenPurchases: () -> Unit,
    initialFilter: String = "ALL",
) {
    val context = LocalContext.current
    val parts by viewModel.parts.collectAsState()
    val movements by viewModel.movements.collectAsState()
    val summary = remember(parts) { InventoryTools.summarize(parts) }

    var query by remember { mutableStateOf("") }
    var recentSearches by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember(initialFilter) {
        mutableStateOf(
            when (initialFilter.uppercase()) {
                "LOW" -> "LOW"
                "OUT" -> "OUT"
                "IN" -> "IN"
                else -> "ALL"
            }
        )
    }
    var brand by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    var vehicle by remember { mutableStateOf<String?>(null) }
    var rack by remember { mutableStateOf<String?>(null) }
    var recentOnly by remember { mutableStateOf(false) }
    var sortLabel by remember { mutableStateOf("Naam") }
    var adjustmentTarget by remember { mutableStateOf<PartEntity?>(null) }
    var adjustmentPresetDelta by remember { mutableStateOf(1) }
    var showAdjustmentPicker by remember { mutableStateOf(false) }

    val brands = remember(parts) {
        parts.map { it.brand.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }
    val categories = remember(parts) {
        parts.map { it.category.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }
    val vehicles = remember(parts) {
        parts.map { listOf(it.vehicleCompany, it.vehicleModel)
            .filter { value -> value.isNotBlank() }.joinToString(" ") }
            .filter { it.isNotEmpty() }.distinct().sorted()
    }
    val racks = remember(parts) {
        parts.map { it.rackLocation.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }
    val suggestions = remember(parts, query) {
        if (query.isBlank()) {
            recentSearches
        } else {
            parts.flatMap {
                listOf(it.name, it.brand, it.category, it.partNumber, it.fullVehicleLabel())
            }.filter { it.isNotBlank() && it.contains(query, ignoreCase = true) }
                .distinct().take(8)
        }
    }

    val filtered = remember(
        parts, query, status, brand, category, vehicle, rack, recentOnly, sortLabel,
    ) {
        val searched = InventoryTools.searchParts(
            parts = parts,
            query = query,
            category = category,
            vehicle = vehicle,
            onlyLowStock = status == "LOW",
            onlyOutOfStock = status == "OUT",
        ).filter { part ->
            (status != "IN" || part.quantity > 0) &&
                (brand == null || part.brand.equals(brand, ignoreCase = true)) &&
                (rack == null || part.rackLocation.equals(rack, ignoreCase = true)) &&
                (!recentOnly ||
                    maxOf(part.createdAt, part.updatedAt) >=
                    System.currentTimeMillis() - 30L * 86_400_000L)
        }
        when (sortLabel) {
            "Part No." -> searched.sortedBy { it.partNumber.lowercase() }
            "Quantity kam pehle" -> InventoryTools.sortParts(searched, InventorySort.QUANTITY_ASC)
            "Quantity zyada pehle" -> InventoryTools.sortParts(searched, InventorySort.QUANTITY_DESC)
            "Kharid keemat" -> searched.sortedBy { it.costPrice }
            "Bechne ki keemat" -> InventoryTools.sortParts(searched, InventorySort.PRICE_ASC)
            "Munafa %" -> searched.sortedByDescending { it.marginPercent() }
            "Haal me update" -> InventoryTools.sortParts(searched, InventorySort.RECENTLY_UPDATED)
            "Kam stock pehle" -> InventoryTools.sortParts(searched, InventorySort.LOW_STOCK_FIRST)
            else -> InventoryTools.sortParts(searched, InventorySort.NAME_ASC)
        }
    }

    val healthyCount = (summary.totalParts - summary.lowStockCount -
        summary.outOfStockCount).coerceAtLeast(0)
    fun percent(count: Int): Int =
        if (summary.totalParts == 0) 0 else (count * 100 / summary.totalParts)
    val lastUpdated = parts.maxOfOrNull { it.updatedAt } ?: 0L
    val saleEvents = remember(movements) {
        movements.filter { it.type == StockMovementType.SALE && it.delta < 0 }
            .map { SaleEvent(it.partRemoteId, abs(it.delta), it.timestamp) }
    }
    val stats = remember(parts, movements, saleEvents) {
        InventoryTools.movementStats(parts, movements, saleEvents)
    }
    val fastMovers = remember(stats) { InventoryTools.fastMovers(stats, 5) }
    val slowMovers = remember(stats) { InventoryTools.slowMovers(stats, 5) }
    val reorderParts = remember(parts) {
        parts.filter { it.reorderSuggestion() > 0 }
            .sortedWith(compareBy<PartEntity> { it.quantity }.thenBy { it.name.lowercase() })
            .take(5)
    }

    fun clearFilters() {
        query = ""
        status = "ALL"
        brand = null
        category = null
        vehicle = null
        rack = null
        recentOnly = false
        sortLabel = "Naam"
    }

    fun exportInventory() {
        if (filtered.isEmpty()) {
            Toast.makeText(context, "Export ke liye koi part nahi hai", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val file = File(context.cacheDir, "dukan-inventory.csv")
            file.writeText(inventoryCsv(filtered), Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Dukan Manager Inventory")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Inventory CSV share karo"))
        } catch (e: Exception) {
            Toast.makeText(
                context,
                "Export nahi hua: ${e.message ?: "dobara koshish karo"}",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddPart,
                modifier = Modifier.heightIn(min = 64.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Naya part")
                    Text(" Part", fontWeight = FontWeight.Bold)
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Inventory",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "${summary.totalParts} unique parts • ${summary.totalUnits} units • " +
                                "Aakhiri update: " +
                                if (lastUpdated > 0) formatDate(lastUpdated) else "—",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Icon(Icons.Filled.Inventory2, contentDescription = null, tint = NeonGreen)
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InventorySummaryCard(
                        title = "Total Parts",
                        value = summary.totalParts.toString(),
                        subtitle = "${summary.totalUnits} units",
                        accent = NeonGreen,
                        modifier = Modifier.weight(1f),
                    ) { status = "ALL" }
                    InventorySummaryCard(
                        title = "Low Stock",
                        value = summary.lowStockCount.toString(),
                        subtitle = "tap karke dekho",
                        accent = WarnAmber,
                        modifier = Modifier.weight(1f),
                    ) { status = "LOW" }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InventorySummaryCard(
                        title = "Out of Stock",
                        value = summary.outOfStockCount.toString(),
                        subtitle = "tap karke dekho",
                        accent = DangerRed,
                        modifier = Modifier.weight(1f),
                    ) { status = "OUT" }
                    InventorySummaryCard(
                        title = "Inventory Value",
                        value = money(summary.stockValueAtCost),
                        subtitle = "kharid keemat par",
                        accent = InfoCyan,
                        modifier = Modifier.weight(1f),
                    ) { status = "ALL" }
                }
            }

            item {
                InventorySectionCard("Inventory health") {
                    Text(
                        "Healthy ${percent(healthyCount)}% • Kam stock " +
                            "${percent(summary.lowStockCount)}% • Out " +
                            "${percent(summary.outOfStockCount)}%",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceRaised),
                    ) {
                        if (healthyCount > 0) {
                            Box(
                                Modifier
                                    .weight(healthyCount.toFloat())
                                    .fillMaxSize()
                                    .background(NeonGreen)
                            )
                        }
                        if (summary.lowStockCount > 0) {
                            Box(
                                Modifier
                                    .weight(summary.lowStockCount.toFloat())
                                    .fillMaxSize()
                                    .background(WarnAmber)
                            )
                        }
                        if (summary.outOfStockCount > 0) {
                            Box(
                                Modifier
                                    .weight(summary.outOfStockCount.toFloat())
                                    .fillMaxSize()
                                    .background(DangerRed)
                            )
                        }
                    }
                    if (summary.negativeStockCount > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "⚠ ${summary.negativeStockCount} parts negative stock me hain — " +
                                "sale roki nahi gayi, history check karo.",
                            color = WarnAmber,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (fastMovers.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Tez bikne wale: " + fastMovers.joinToString {
                                "${it.part.name} (${it.soldQuantity})"
                            },
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (slowMovers.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Dheere chalne wale: " + slowMovers.joinToString {
                                "${it.part.name} (stock ${it.part.quantity})"
                            },
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Button(onClick = onAddPart, modifier = Modifier.heightIn(min = 56.dp)) {
                            Text("＋ Naya Part")
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = onOpenPurchases,
                            modifier = Modifier.heightIn(min = 56.dp),
                        ) { Text("Stock-in") }
                    }
                    item {
                        OutlinedButton(
                            onClick = { showAdjustmentPicker = true },
                            modifier = Modifier.heightIn(min = 56.dp),
                        ) { Text("Stock Adjustment") }
                    }
                    item {
                        OutlinedButton(
                            onClick = { status = "LOW" },
                            modifier = Modifier.heightIn(min = 56.dp),
                        ) { Text("Kam Stock Dekho") }
                    }
                    item {
                        OutlinedButton(
                            onClick = { exportInventory() },
                            modifier = Modifier.heightIn(min = 56.dp),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Text(" Export")
                        }
                    }
                }
            }

            if (reorderParts.isNotEmpty()) {
                item {
                    InventorySectionCard("Reorder sujhaav") {
                        Text(
                            "Ye sirf hisaab ka sujhaav hai — order apne aap nahi jayega.",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        reorderParts.forEach { part ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPartClick(part.id) }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(part.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "Abhi ${part.quantity} ${part.unit} • " +
                                            "supplier ${part.supplier.ifBlank { "—" }}",
                                        color = TextMuted,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Text(
                                    "+${part.reorderSuggestion()}",
                                    color = WarnAmber,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Part, number, brand, category, gaadi, rack, barcode khojo") },
                    singleLine = true,
                    trailingIcon = { VoiceSearchButton { spoken -> query = spoken } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            val clean = query.trim()
                            if (clean.isNotEmpty()) {
                                recentSearches = (listOf(clean) + recentSearches)
                                    .distinct().take(8)
                            }
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                )
                if (suggestions.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(suggestions) { suggestion ->
                            FilterChip(
                                selected = query == suggestion,
                                onClick = { query = suggestion },
                                label = { Text(suggestion) },
                                modifier = Modifier.heightIn(min = 56.dp),
                            )
                        }
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            "ALL" to "Sab Parts",
                            "IN" to "In Stock",
                            "LOW" to "Kam Stock",
                            "OUT" to "Out of Stock",
                        )
                    ) { (value, label) ->
                        FilterChip(
                            selected = status == value,
                            onClick = { status = value },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = 56.dp),
                        )
                    }
                    item {
                        FilterChip(
                            selected = recentOnly,
                            onClick = { recentOnly = !recentOnly },
                            label = { Text("Haal me jode") },
                            modifier = Modifier.heightIn(min = 56.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterDropdown("Brand", brand, brands) { brand = it } }
                    item { FilterDropdown("Category", category, categories) { category = it } }
                    item { FilterDropdown("Gaadi", vehicle, vehicles) { vehicle = it } }
                    item { FilterDropdown("Rack", rack, racks) { rack = it } }
                    item {
                        FilterDropdown(
                            label = "Sort: $sortLabel",
                            selected = null,
                            options = listOf(
                                "Naam", "Part No.", "Quantity kam pehle",
                                "Quantity zyada pehle", "Kharid keemat",
                                "Bechne ki keemat", "Munafa %", "Haal me update",
                                "Kam stock pehle",
                            ),
                        ) { selected -> if (selected != null) sortLabel = selected }
                    }
                    item {
                        TextButton(
                            onClick = { clearFilters() },
                            modifier = Modifier.heightIn(min = 56.dp),
                        ) { Text("Filters Saaf Karo") }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "${filtered.size} parts dikh rahe hain",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            if (parts.isEmpty()) {
                item {
                    InventorySectionCard("Inventory") {
                        Text("Abhi inventory empty hai.", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onAddPart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp),
                        ) { Text("Pehla Part Jodo") }
                    }
                }
            } else if (filtered.isEmpty()) {
                item {
                    InventorySectionCard("Search") {
                        Text(
                            "Koi matching part nahi mila.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { clearFilters() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp),
                        ) { Text("Filters Saaf Karo") }
                    }
                }
            }

            items(filtered, key = { it.id }) { part ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPartClick(part.id) },
                    colors = CardDefaults.cardColors(containerColor = PanelSurface),
                    border = BorderStroke(1.dp, PanelBorder),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    part.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    listOf(
                                        part.partNumber, part.brand, part.category,
                                        part.rackLocation,
                                    ).filter { it.isNotBlank() }.joinToString(" • "),
                                    color = TextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (part.fullVehicleLabel().isNotBlank()) {
                                    Text(
                                        part.fullVehicleLabel(),
                                        color = InfoCyan,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    money(part.price),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "Kharid ${money(part.costPrice)}",
                                    color = TextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StockStatusChip(part.quantity, part.lowStockAt, part.unit)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        adjustmentPresetDelta = -1
                                        adjustmentTarget = part
                                    },
                                    modifier = Modifier.size(56.dp),
                                ) {
                                    Text("−", style = MaterialTheme.typography.titleLarge)
                                }
                                Text(
                                    part.quantity.toString(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (part.quantity < 0) DangerRed
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                                IconButton(
                                    onClick = {
                                        adjustmentPresetDelta = 1
                                        adjustmentTarget = part
                                    },
                                    modifier = Modifier.size(56.dp),
                                ) {
                                    Text(
                                        "+",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = NeonGreen,
                                    )
                                }
                            }
                        }
                        if (part.reorderSuggestion() > 0) {
                            Text(
                                "Reorder sujhaav: +${part.reorderSuggestion()} ${part.unit}",
                                color = WarnAmber,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(84.dp)) }
        }
    }

    if (showAdjustmentPicker) {
        AlertDialog(
            onDismissRequest = { showAdjustmentPicker = false },
            title = { Text("Stock adjustment ke liye part chuno") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(parts, key = { it.id }) { part ->
                        TextButton(
                            onClick = {
                                adjustmentPresetDelta = 1
                                adjustmentTarget = part
                                showAdjustmentPicker = false
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp),
                        ) {
                            Text("${part.name} — stock ${part.quantity} ${part.unit}")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAdjustmentPicker = false }) { Text("Band Karo") }
            },
        )
    }

    adjustmentTarget?.let { part ->
        StockAdjustmentDialog(
            part = part,
            initialDelta = adjustmentPresetDelta,
            onDismiss = { adjustmentTarget = null },
            onConfirm = { delta, type, reason ->
                viewModel.adjustStock(part, delta, type, reason) { ok, error ->
                    Toast.makeText(
                        context,
                        if (ok) "Stock adjust ho gaya" else (error ?: "Stock adjust nahi hua"),
                        Toast.LENGTH_LONG,
                    ).show()
                    if (ok) adjustmentTarget = null
                }
            },
        )
    }
}

@Composable
fun StockAdjustmentDialog(
    part: PartEntity,
    initialDelta: Int = 1,
    onDismiss: () -> Unit,
    onConfirm: (Int, String, String) -> Unit,
) {
    var deltaText by remember(part.id, initialDelta) {
        mutableStateOf(initialDelta.toString())
    }
    var type by remember(part.id) {
        mutableStateOf(StockMovementType.MANUAL_ADJUSTMENT)
    }
    var reason by remember(part.id) { mutableStateOf("") }
    var error by remember(part.id) { mutableStateOf<String?>(null) }
    val typeOptions = listOf(
        StockMovementType.MANUAL_ADJUSTMENT to "Manual adjustment",
        StockMovementType.CUSTOMER_RETURN to "Customer return",
        StockMovementType.SUPPLIER_RETURN to "Supplier return",
        StockMovementType.DAMAGED to "Damage",
        StockMovementType.CORRECTION to "Correction",
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stock Adjustment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${part.name} — abhi stock ${part.quantity} ${part.unit}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(typeOptions) { (value, label) ->
                        FilterChip(
                            selected = type == value,
                            onClick = { type = value },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = 56.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = deltaText,
                    onValueChange = { deltaText = it },
                    label = { Text("Quantity badlaav (+ jodo, − ghatao)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason *") },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Negative stock allowed hai, par warning aur movement history record hogi.",
                    color = WarnAmber,
                    style = MaterialTheme.typography.bodySmall,
                )
                error?.let {
                    Text(it, color = DangerRed, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val delta = deltaText.trim().toIntOrNull()
                    when {
                        delta == null || delta == 0 ->
                            error = "Quantity badlaav 0 se alag poora number hona chahiye."
                        reason.isBlank() -> error = "Reason lazmi hai."
                        else -> onConfirm(delta, type, reason.trim())
                    }
                },
                modifier = Modifier.heightIn(min = 56.dp),
            ) { Text("Confirm Karo") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 56.dp)) {
                Text("Cancel")
            }
        },
    )
}


/** Part detail — pehchan, keemat/munafa, stock, history, haal ki bikri/kharid. */
@Composable
fun PartDetailScreen(
    viewModel: PartsViewModel,
    partId: Long,
    onEdit: (Long) -> Unit,
    onStockIn: (Long) -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val part by viewModel.partById(partId).collectAsState(initial = null)
    val purchases by viewModel.purchases.collectAsState()
    val bills by viewModel.bills.collectAsState()
    val movements by viewModel.movementsFor(part?.remoteId ?: "")
        .collectAsState(initial = emptyList())
    val billByRemoteId = remember(bills) { bills.associateBy { it.remoteId } }
    var showAdjustment by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val current = part
    if (current == null) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("Part load ho raha hai...", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onDone, modifier = Modifier.heightIn(min = 56.dp)) {
                Text("Wapas")
            }
        }
        return
    }

    val partPurchases = purchases.filter { it.partRemoteId == current.remoteId }.take(8)
    val saleMovements = movements.filter { it.type == StockMovementType.SALE }.take(8)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                current.name,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                listOf(current.partNumber, current.brand, current.category)
                    .filter { it.isNotBlank() }.joinToString(" • "),
                color = TextMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(10.dp))
            StockStatusChip(current.quantity, current.lowStockAt, current.unit)
            if (current.quantity < 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "⚠ Stock negative hai — sale roki nahi gayi thi. Movement history check karo.",
                    color = WarnAmber,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Button(
                        onClick = { onEdit(current.id) },
                        modifier = Modifier.heightIn(min = 56.dp),
                    ) { Text("Edit Part") }
                }
                item {
                    OutlinedButton(
                        onClick = { onStockIn(current.id) },
                        modifier = Modifier.heightIn(min = 56.dp),
                    ) { Text("Stock-in") }
                }
                item {
                    OutlinedButton(
                        onClick = { showAdjustment = true },
                        modifier = Modifier.heightIn(min = 56.dp),
                    ) { Text("Adjust Stock") }
                }
                item {
                    OutlinedButton(
                        onClick = {
                            viewModel.duplicate(current) { ok, error ->
                                Toast.makeText(
                                    context,
                                    if (ok) {
                                        "Duplicate ban gaya — part number/barcode khali rakha hai"
                                    } else {
                                        error ?: "Duplicate nahi bana"
                                    },
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        },
                        modifier = Modifier.heightIn(min = 56.dp),
                    ) { Text("Duplicate") }
                }
                item {
                    OutlinedButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.heightIn(min = 56.dp),
                    ) { Text("Hatao", color = DangerRed) }
                }
            }
        }

        item {
            InventorySectionCard("Stock") {
                Text(
                    "${current.quantity} ${current.unit}",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (current.quantity < 0) DangerRed else NeonGreen,
                )
                Text(
                    "Low-stock level: ${current.lowStockAt} • Desired: " +
                        "${current.desiredStockLevel} • Rack: ${current.rackLocation.ifBlank { "—" }}",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (current.reorderSuggestion() > 0) {
                    Text(
                        "Reorder sujhaav: +${current.reorderSuggestion()} ${current.unit} " +
                            "(sirf sujhaav hai, order nahi)",
                        color = WarnAmber,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        item {
            InventorySectionCard("Keemat aur munafa") {
                Text("Kharid keemat: ${money(current.costPrice)}")
                Text("Bechne ki keemat: ${money(current.price)}")
                Text(
                    "Munafa: ${money(current.price - current.costPrice)} " +
                        "(${String.format("%.1f", current.marginPercent())}%)",
                    color = if (current.price >= current.costPrice) NeonGreen else DangerRed,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "GST: ${current.gstRate}% • HSN: ${current.hsnCode.ifBlank { "—" }}",
                    color = TextMuted,
                )
            }
        }

        item {
            InventorySectionCard("Pehchan aur gaadi") {
                Text("Barcode: ${current.barcode.ifBlank { "—" }}")
                Text("Supplier: ${current.supplier.ifBlank { "—" }}")
                Text(
                    "Gaadi: ${current.fullVehicleLabel().ifBlank { "—" }}",
                    color = InfoCyan,
                )
                if (current.description.isNotBlank()) {
                    Text("Vivaran: ${current.description}")
                }
                if (current.notes.isNotBlank()) {
                    Text("Notes: ${current.notes}", color = TextMuted)
                }
                Text(
                    "Bana: ${if (current.createdAt > 0) formatDate(current.createdAt) else "—"} • " +
                        "Update: ${formatDate(current.updatedAt)}",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        item {
            InventorySectionCard("Stock history") {
                if (movements.isEmpty()) {
                    Text(
                        "Abhi movement history nahi hai. Naya stock badlaav yahan dikhega.",
                        color = TextMuted,
                    )
                } else {
                    movements.take(30).forEach { movement ->
                        MovementRow(movement)
                    }
                }
            }
        }

        item {
            InventorySectionCard("Haal ki bikri") {
                if (saleMovements.isEmpty()) {
                    Text("Abhi bikri movement nahi hai.", color = TextMuted)
                } else {
                    saleMovements.forEach { movement ->
                        val bill = movement.referenceId?.let { billByRemoteId[it] }
                        Text(
                            "${formatDate(movement.timestamp)} • ${abs(movement.delta)} " +
                                "${current.unit} bika" +
                                (bill?.let { " • Bill #${it.billNumber}" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        item {
            InventorySectionCard("Haal ki kharid") {
                if (partPurchases.isEmpty()) {
                    Text("Abhi kharid entry nahi hai.", color = TextMuted)
                } else {
                    partPurchases.forEach { purchase ->
                        Text(
                            "${formatDate(purchase.createdAt)} • ${purchase.supplierName} • " +
                                "${purchase.quantity} × ${money(purchase.purchasePrice)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showAdjustment) {
        StockAdjustmentDialog(
            part = current,
            onDismiss = { showAdjustment = false },
            onConfirm = { delta, type, reason ->
                viewModel.adjustStock(current, delta, type, reason) { ok, error ->
                    Toast.makeText(
                        context,
                        if (ok) "Stock adjust ho gaya" else (error ?: "Stock adjust nahi hua"),
                        Toast.LENGTH_LONG,
                    ).show()
                    if (ok) showAdjustment = false
                }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Part hata dein?") },
            text = {
                Text(
                    "${current.name} inventory list se hat jayega. " +
                        "Stock history surakshit rahegi."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.delete(current) { ok, error ->
                            if (ok) {
                                showDeleteConfirm = false
                                onDone()
                            } else {
                                Toast.makeText(
                                    context,
                                    error ?: "Part delete nahi hua",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text("Haan, Hatao") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirm = false },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun MovementRow(movement: StockMovementEntity) {
    Column(modifier = Modifier.padding(vertical = 7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                movementLabel(movement.type),
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                (if (movement.delta >= 0) "+" else "") + movement.delta.toString(),
                color = if (movement.delta >= 0) NeonGreen else DangerRed,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            "${formatDate(movement.timestamp)} • ${movement.previousQuantity} → " +
                "${movement.newQuantity} • ${movement.actor}",
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall,
        )
        if (movement.reason.isNotBlank()) {
            Text(movement.reason, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PartField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier.heightIn(min = 56.dp),
    )
}

@Composable
private fun SuggestionChips(
    label: String,
    suggestions: List<String>,
    onPick: (String) -> Unit,
) {
    if (suggestions.isEmpty()) return
    Text(label, color = TextMuted, style = MaterialTheme.typography.labelLarge)
    Spacer(Modifier.height(6.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(suggestions.take(10)) { suggestion ->
            FilterChip(
                selected = false,
                onClick = { onPick(suggestion) },
                label = { Text(suggestion) },
                modifier = Modifier.heightIn(min = 56.dp),
            )
        }
    }
    Spacer(Modifier.height(10.dp))
}

/** Part jodne / badalne ka section-wise form. partId = 0 matlab naya part. */
@Composable
fun PartFormScreen(
    viewModel: PartsViewModel,
    partId: Long,
    onDone: () -> Unit,
    onStockIn: (Long) -> Unit,
) {
    val context = LocalContext.current
    val existing by viewModel.partById(partId).collectAsState(initial = null)
    val allParts by viewModel.parts.collectAsState()

    var name by remember(partId) { mutableStateOf("") }
    var partNumber by remember(partId) { mutableStateOf("") }
    var brand by remember(partId) { mutableStateOf("") }
    var category by remember(partId) { mutableStateOf("") }
    var barcode by remember(partId) { mutableStateOf("") }
    var hsnCode by remember(partId) { mutableStateOf("") }
    var vehicleCompany by remember(partId) { mutableStateOf("") }
    var vehicleModel by remember(partId) { mutableStateOf("") }
    var vehicleVariant by remember(partId) { mutableStateOf("") }
    var vehicleYearRange by remember(partId) { mutableStateOf("") }
    var costPrice by remember(partId) { mutableStateOf("") }
    var price by remember(partId) { mutableStateOf("") }
    var gstRate by remember(partId) { mutableStateOf("18") }
    var quantity by remember(partId) { mutableStateOf("0") }
    var lowStockAt by remember(partId) { mutableStateOf("2") }
    var desiredStockLevel by remember(partId) { mutableStateOf("10") }
    var unit by remember(partId) { mutableStateOf("piece") }
    var rackLocation by remember(partId) { mutableStateOf("") }
    var supplier by remember(partId) { mutableStateOf("") }
    var description by remember(partId) { mutableStateOf("") }
    var notes by remember(partId) { mutableStateOf("") }
    var errors by remember(partId) { mutableStateOf<List<String>>(emptyList()) }
    var saving by remember(partId) { mutableStateOf(false) }
    var loaded by remember(partId) { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (partId != 0L && existing != null && !loaded) {
        val p = existing!!
        name = p.name
        partNumber = p.partNumber
        brand = p.brand
        category = p.category
        barcode = p.barcode
        hsnCode = p.hsnCode
        vehicleCompany = p.vehicleCompany
        vehicleModel = p.vehicleModel
        vehicleVariant = p.vehicleVariant
        vehicleYearRange = p.vehicleYearRange
        costPrice = p.costPrice.toString()
        price = p.price.toString()
        gstRate = p.gstRate.toString()
        quantity = p.quantity.toString()
        lowStockAt = p.lowStockAt.toString()
        desiredStockLevel = p.desiredStockLevel.toString()
        unit = p.unit
        rackLocation = p.rackLocation
        supplier = p.supplier
        description = p.description
        notes = p.notes
        loaded = true
    }

    val costValue = costPrice.toDoubleOrNull() ?: 0.0
    val priceValue = price.toDoubleOrNull() ?: 0.0
    val profit = priceValue - costValue
    val margin = if (costValue > 0) profit / costValue * 100.0 else 0.0
    val brandSuggestions = remember(allParts) {
        allParts.map { it.brand.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }
    val categorySuggestions = remember(allParts) {
        allParts.map { it.category.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }
    val supplierSuggestions = remember(allParts) {
        allParts.map { it.supplier.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }
    val vehicleSuggestions = remember(allParts) {
        allParts.map { it.vehicleCompany.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }

    fun save() {
        val foundErrors = mutableListOf<String>()
        val parsedPrice = price.toDoubleOrNull()
        val parsedCost = costPrice.toDoubleOrNull()
        val parsedGst = gstRate.toDoubleOrNull()
        val parsedQuantity = quantity.trim().toIntOrNull()
        val parsedLow = lowStockAt.trim().toIntOrNull()
        val parsedDesired = desiredStockLevel.trim().toIntOrNull()
        if (name.isBlank()) foundErrors += "Part ka naam zaroori hai."
        if (parsedPrice == null || parsedPrice < 0) {
            foundErrors += "Bechne ki keemat sahi aur 0 ya zyada honi chahiye."
        }
        if (parsedCost == null || parsedCost < 0) {
            foundErrors += "Kharid keemat sahi aur 0 ya zyada honi chahiye."
        }
        if (parsedGst == null || !InventoryTools.isSupportedGstRate(parsedGst)) {
            foundErrors += "GST rate 0/5/12/18/28% me se ek chuno."
        }
        if (parsedQuantity == null) foundErrors += "Quantity poora number hona chahiye."
        if (parsedLow == null || parsedLow < 0) {
            foundErrors += "Low-stock level 0 ya zyada hona chahiye."
        }
        if (parsedDesired == null || parsedDesired < 0) {
            foundErrors += "Desired stock level 0 ya zyada hona chahiye."
        }
        if (unit.isBlank()) foundErrors += "Unit zaroori hai (piece/set/pair)."
        errors = foundErrors
        if (foundErrors.isNotEmpty()) return

        val base = existing ?: PartEntity(name = name.trim())
        val toSave = base.copy(
            name = name.trim(),
            partNumber = partNumber.trim(),
            brand = brand.trim(),
            category = category.trim(),
            barcode = barcode.trim(),
            hsnCode = hsnCode.trim(),
            vehicleCompany = vehicleCompany.trim(),
            vehicleModel = vehicleModel.trim(),
            vehicleVariant = vehicleVariant.trim(),
            vehicleYearRange = vehicleYearRange.trim(),
            costPrice = parsedCost!!,
            price = parsedPrice!!,
            gstRate = parsedGst!!,
            quantity = parsedQuantity!!,
            lowStockAt = parsedLow!!,
            desiredStockLevel = parsedDesired!!,
            unit = unit.trim(),
            rackLocation = rackLocation.trim(),
            supplier = supplier.trim(),
            description = description.trim(),
            notes = notes.trim(),
        )
        saving = true
        viewModel.save(toSave) { ok, error ->
            saving = false
            if (ok) {
                Toast.makeText(context, "Part save ho gaya", Toast.LENGTH_SHORT).show()
                onDone()
            } else {
                errors = listOf(error ?: "Part save nahi hua")
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                if (partId == 0L) "Naya Part" else "Part Badlo",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            if (existing != null) {
                Text(
                    "Bana: ${if (existing!!.createdAt > 0) formatDate(existing!!.createdAt) else "—"} • " +
                        "Update: ${formatDate(existing!!.updatedAt)}",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (errors.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = PanelSurface),
                    border = BorderStroke(1.dp, DangerRed),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        errors.forEach { error ->
                            Text("• $error", color = DangerRed)
                        }
                    }
                }
            }
        }

        item {
            InventorySectionCard("A. Pehchan") {
                PartField(name, { name = it }, "Part ka naam *", Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PartField(partNumber, { partNumber = it }, "Part number", Modifier.weight(1f))
                    PartField(brand, { brand = it }, "Brand", Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                SuggestionChips("Haal ke brand", brandSuggestions) { brand = it }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PartField(category, { category = it }, "Category", Modifier.weight(1f))
                    PartField(barcode, { barcode = it }, "Barcode (optional)", Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                SuggestionChips("Category sujhaav", categorySuggestions) { category = it }
                PartField(hsnCode, { hsnCode = it }, "HSN code", Modifier.fillMaxWidth())
            }
        }

        item {
            InventorySectionCard("B. Gaadi compatibility") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PartField(
                        vehicleCompany, { vehicleCompany = it },
                        "Company (Mahindra)", Modifier.weight(1f),
                    )
                    PartField(
                        vehicleModel, { vehicleModel = it },
                        "Model (Bolero)", Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                SuggestionChips("Company sujhaav", vehicleSuggestions) { vehicleCompany = it }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PartField(vehicleVariant, { vehicleVariant = it }, "Variant", Modifier.weight(1f))
                    PartField(
                        vehicleYearRange, { vehicleYearRange = it },
                        "Saal (2018-2022)", Modifier.weight(1f),
                    )
                }
            }
        }

        item {
            InventorySectionCard("C. Keemat") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PartField(
                        costPrice, { costPrice = it }, "Kharid keemat ₹",
                        Modifier.weight(1f), KeyboardType.Decimal,
                    )
                    PartField(
                        price, { price = it }, "Bechne ki keemat ₹",
                        Modifier.weight(1f), KeyboardType.Decimal,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Munafa: ${money(profit)} (${String.format("%.1f", margin)}%)",
                    color = if (profit >= 0) NeonGreen else DangerRed,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(10.dp))
                Text("GST %", color = TextMuted, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(InventoryTools.SUPPORTED_GST_RATES) { rate ->
                        FilterChip(
                            selected = gstRate.toDoubleOrNull() == rate,
                            onClick = { gstRate = rate.toString() },
                            label = { Text("${rate.toInt()}%") },
                            modifier = Modifier.heightIn(min = 56.dp),
                        )
                    }
                }
            }
        }

        item {
            InventorySectionCard("D. Stock") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PartField(
                        quantity, { quantity = it },
                        if (partId == 0L) "Opening quantity" else "Stock quantity",
                        Modifier.weight(1f), KeyboardType.Number,
                    )
                    PartField(unit, { unit = it }, "Unit", Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("piece", "set", "pair", "litre", "kg")) { option ->
                        FilterChip(
                            selected = unit == option,
                            onClick = { unit = option },
                            label = { Text(option) },
                            modifier = Modifier.heightIn(min = 56.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PartField(
                        lowStockAt, { lowStockAt = it }, "Low-stock level",
                        Modifier.weight(1f), KeyboardType.Number,
                    )
                    PartField(
                        desiredStockLevel, { desiredStockLevel = it },
                        "Desired stock", Modifier.weight(1f), KeyboardType.Number,
                    )
                }
                Spacer(Modifier.height(10.dp))
                PartField(rackLocation, { rackLocation = it }, "Rack / jagah", Modifier.fillMaxWidth())
                if (partId != 0L) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Quantity badalne par correction movement history me record hoga.",
                        color = WarnAmber,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        item {
            InventorySectionCard("E. Aur jaankari") {
                PartField(supplier, { supplier = it }, "Supplier", Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                SuggestionChips("Supplier sujhaav", supplierSuggestions) { supplier = it }
                PartField(
                    description, { description = it }, "Vivaran",
                    Modifier.fillMaxWidth(), singleLine = false,
                )
                Spacer(Modifier.height(10.dp))
                PartField(
                    notes, { notes = it }, "Notes",
                    Modifier.fillMaxWidth(), singleLine = false,
                )
            }
        }

        item {
            Button(
                onClick = { save() },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            ) {
                Text(if (saving) "Save ho raha hai..." else "Save Karo")
            }
            if (partId != 0L && existing != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { onStockIn(partId) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text("Supplier se Stock-in Jodo") }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text("Part Hatao", color = DangerRed) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDeleteConfirm && existing != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Part hata dein?") },
            text = { Text("${existing!!.name} inventory se hat jayega. History surakshit rahegi.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.delete(existing!!) { ok, error ->
                            if (ok) {
                                showDeleteConfirm = false
                                onDone()
                            } else {
                                errors = listOf(error ?: "Part delete nahi hua")
                                showDeleteConfirm = false
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text("Haan, Hatao") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirm = false },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text("Cancel") }
            },
        )
    }
}

/** Ek part ke liye supplier se kharid (stock-in) ka form. */
@Composable
fun StockInScreen(
    viewModel: PartsViewModel,
    partId: Long,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val part by viewModel.partById(partId).collectAsState(initial = null)
    val allParts by viewModel.parts.collectAsState()
    var supplier by remember(partId) { mutableStateOf("") }
    var qty by remember(partId) { mutableStateOf("") }
    var purchasePrice by remember(partId) { mutableStateOf("") }
    var gstRateText by remember(partId) { mutableStateOf("") }
    var loaded by remember(partId) { mutableStateOf(false) }
    var error by remember(partId) { mutableStateOf<String?>(null) }
    var saving by remember(partId) { mutableStateOf(false) }

    if (part != null && !loaded) {
        supplier = part!!.supplier
        purchasePrice = part!!.costPrice.toString()
        gstRateText = part!!.gstRate.toString()
        loaded = true
    }
    val supplierSuggestions = remember(allParts) {
        allParts.map { it.supplier.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }
    val qtyValue = qty.toIntOrNull() ?: 0
    val priceValue = purchasePrice.toDoubleOrNull() ?: 0.0
    val gstValue = gstRateText.toDoubleOrNull() ?: 18.0
    val total = qtyValue * priceValue
    val inputGst = total * gstValue / 100.0

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Stock-in / Kharid",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                part?.let { "Part: ${it.name} (abhi stock ${it.quantity} ${it.unit})" }
                    ?: "Part load ho raha hai...",
                color = TextMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        item {
            InventorySectionCard("Kharid ki jaankari") {
                PartField(supplier, { supplier = it }, "Supplier ka naam *", Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                SuggestionChips("Supplier sujhaav", supplierSuggestions) { supplier = it }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PartField(
                        qty, { qty = it }, "Quantity", Modifier.weight(1f),
                        KeyboardType.Number,
                    )
                    PartField(
                        purchasePrice, { purchasePrice = it }, "Kharid keemat / piece ₹",
                        Modifier.weight(1f), KeyboardType.Decimal,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text("GST % (input credit)", color = TextMuted)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(InventoryTools.SUPPORTED_GST_RATES) { rate ->
                        FilterChip(
                            selected = gstRateText.toDoubleOrNull() == rate,
                            onClick = { gstRateText = rate.toString() },
                            label = { Text("${rate.toInt()}%") },
                            modifier = Modifier.heightIn(min = 56.dp),
                        )
                    }
                }
                if (total > 0) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Kul kharid: ${money(total)} + GST ${money(inputGst)} " +
                            "(input credit). Stock me $qtyValue jud jayenge aur " +
                            "movement history banegi.",
                        color = NeonGreen,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = DangerRed)
                }
            }
        }
        item {
            Button(
                onClick = {
                    val current = part
                    when {
                        current == null -> error = "Part abhi load nahi hua."
                        supplier.isBlank() -> error = "Supplier ka naam zaroori hai."
                        qtyValue <= 0 -> error = "Quantity 0 se zyada honi chahiye."
                        priceValue < 0 -> error = "Kharid keemat 0 se kam nahi ho sakti."
                        !InventoryTools.isSupportedGstRate(gstValue) ->
                            error = "GST rate 0/5/12/18/28% me se ek chuno."
                        else -> {
                            saving = true
                            viewModel.recordPurchase(
                                supplierName = supplier.trim(),
                                part = current,
                                quantity = qtyValue,
                                purchasePrice = priceValue,
                                gstRate = gstValue,
                            ) { ok, saveError ->
                                saving = false
                                if (ok) {
                                    Toast.makeText(
                                        context,
                                        "Stock-in save ho gaya",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    onDone()
                                } else {
                                    error = saveError ?: "Stock-in save nahi hua"
                                }
                            }
                        }
                    }
                },
                enabled = !saving && part != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            ) {
                Text(if (saving) "Save ho raha hai..." else "Kharid Save Karo")
            }
        }
    }
}

/** Saari kharid (stock-in) entries ki list. */
@Composable
fun PurchasesScreen(viewModel: PartsViewModel) {
    val context = LocalContext.current
    val purchases by viewModel.purchases.collectAsState()
    var query by remember { mutableStateOf("") }
    var deleteTarget by remember {
        mutableStateOf<com.juber.dukanmanager.data.PurchaseEntity?>(null)
    }
    val filtered = purchases.filter {
        query.isBlank() ||
            it.partName.contains(query, ignoreCase = true) ||
            it.supplierName.contains(query, ignoreCase = true)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                "Kharid / Stock-in",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "Supplier se aaye parts ki history. Nayi kharid part detail se Stock-in karke jodo.",
                color = TextMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Part ya supplier khojo") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            )
        }
        if (filtered.isEmpty()) {
            item { EmptyState("Abhi koi kharid entry nahi hai.") }
        }
        items(filtered, key = { it.id }) { purchase ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = PanelSurface),
                border = BorderStroke(1.dp, PanelBorder),
                shape = RoundedCornerShape(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${purchase.partName} × ${purchase.quantity}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "${purchase.supplierName} • ${formatDate(purchase.createdAt)}",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (purchase.gstAmount > 0) {
                            Text(
                                "GST input: ${money(purchase.gstAmount)}",
                                color = InfoCyan,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(money(purchase.totalCost), fontWeight = FontWeight.Bold)
                        TextButton(
                            onClick = { deleteTarget = purchase },
                            modifier = Modifier.heightIn(min = 56.dp),
                        ) { Text("Hatao", color = DangerRed) }
                    }
                }
            }
        }
    }

    deleteTarget?.let { purchase ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Kharid entry hata dein?") },
            text = {
                Text(
                    "${purchase.partName} ki kharid entry hat jayegi aur stock ka " +
                        "reversal movement record hoga."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deletePurchase(purchase) { ok, error ->
                            Toast.makeText(
                                context,
                                if (ok) "Kharid entry hat gayi"
                                else (error ?: "Kharid delete nahi hui"),
                                Toast.LENGTH_LONG,
                            ).show()
                            if (ok) deleteTarget = null
                        }
                    },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text("Haan, Hatao") }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteTarget = null },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text("Cancel") }
            },
        )
    }
}
