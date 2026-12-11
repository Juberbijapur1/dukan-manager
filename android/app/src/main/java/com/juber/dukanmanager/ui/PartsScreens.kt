package com.juber.dukanmanager.ui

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.juber.dukanmanager.data.PartEntity
import com.juber.dukanmanager.ui.theme.DangerRed
import com.juber.dukanmanager.ui.theme.NeonGreen
import com.juber.dukanmanager.ui.theme.TextMuted
import com.juber.dukanmanager.ui.theme.WarnAmber

/** Parts ki list — naam / part number / brand / gaadi se khoj, +/− stock, low-stock nishan. */
@Composable
fun PartsScreen(
    viewModel: PartsViewModel,
    onAddPart: () -> Unit,
    onPartClick: (Long) -> Unit,
    onOpenPurchases: () -> Unit,
) {
    val parts by viewModel.parts.collectAsState()
    var query by remember { mutableStateOf("") }
    var stockFilter by remember { mutableStateOf("SAB") }
    val filtered = parts.filter { part ->
        val matchesQuery = query.isBlank() ||
            part.name.contains(query, ignoreCase = true) ||
            part.partNumber.contains(query, ignoreCase = true) ||
            part.brand.contains(query, ignoreCase = true) ||
            part.vehicleLabel.contains(query, ignoreCase = true)
        val matchesFilter = when (stockFilter) {
            "LOW" -> part.isLowStock && part.quantity > 0
            "OUT" -> part.quantity <= 0
            else -> true
        }
        matchesQuery && matchesFilter
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = onAddPart) {
                Icon(Icons.Filled.Add, contentDescription = "Naya part")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Parts Stock (${parts.size})",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedButton(onClick = onOpenPurchases) { Text("Kharid / Stock-in") }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Part, number, brand ya gaadi khojo") },
                singleLine = true,
                trailingIcon = { VoiceSearchButton { spoken -> query = spoken } },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = stockFilter == "SAB",
                    onClick = { stockFilter = "SAB" },
                    label = { Text("Sab") },
                )
                FilterChip(
                    selected = stockFilter == "LOW",
                    onClick = { stockFilter = "LOW" },
                    label = { Text("Kam Stock") },
                )
                FilterChip(
                    selected = stockFilter == "OUT",
                    onClick = { stockFilter = "OUT" },
                    label = { Text("Out of Stock") },
                )
            }
            Spacer(Modifier.height(8.dp))
            if (filtered.isEmpty()) {
                EmptyState("Koi part nahi mila. + dabakar pehla part jodo.")
            }
            LazyColumn {
                items(filtered, key = { it.id }) { part ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPartClick(part.id) }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(part.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = buildString {
                                    if (part.partNumber.isNotEmpty()) append(part.partNumber)
                                    if (part.brand.isNotEmpty()) {
                                        if (isNotEmpty()) append(" • ")
                                        append(part.brand)
                                    }
                                    if (part.vehicleLabel.isNotEmpty()) {
                                        if (isNotEmpty()) append(" • ")
                                        append(part.vehicleLabel)
                                    }
                                },
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = buildString {
                                    append(money(part.price))
                                    if (part.rackLocation.isNotEmpty()) append(" • ${part.rackLocation}")
                                },
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (part.isLowStock) {
                                Text(
                                    text = "Low stock!",
                                    color = if (part.quantity == 0) DangerRed else WarnAmber,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Row {
                            IconButton(onClick = { viewModel.adjustStock(part, -1) }) {
                                Text("−", style = MaterialTheme.typography.titleLarge)
                            }
                            Text(
                                text = part.quantity.toString(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (part.quantity < 0) DangerRed else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(top = 10.dp),
                            )
                            IconButton(onClick = { viewModel.adjustStock(part, 1) }) {
                                Text("+", style = MaterialTheme.typography.titleLarge, color = NeonGreen)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Part jodne / badalne ka form. partId = 0 matlab naya part. */
@Composable
fun PartFormScreen(
    viewModel: PartsViewModel,
    partId: Long,
    onDone: () -> Unit,
    onStockIn: (Long) -> Unit,
) {
    val existing by viewModel.partById(partId)
        .collectAsState(initial = null)

    var name by remember(partId) { mutableStateOf("") }
    var partNumber by remember(partId) { mutableStateOf("") }
    var brand by remember(partId) { mutableStateOf("") }
    var vehicleCompany by remember(partId) { mutableStateOf("") }
    var vehicleModel by remember(partId) { mutableStateOf("") }
    var rackLocation by remember(partId) { mutableStateOf("") }
    var hsnCode by remember(partId) { mutableStateOf("") }
    var gstRate by remember(partId) { mutableStateOf("") }
    var price by remember(partId) { mutableStateOf("") }
    var costPrice by remember(partId) { mutableStateOf("") }
    var quantity by remember(partId) { mutableStateOf("") }
    var lowStockAt by remember(partId) { mutableStateOf("") }
    var loaded by remember(partId) { mutableStateOf(false) }

    // Edit mode: record load hote hi form bhar do (ek baar).
    if (partId != 0L && existing != null && !loaded) {
        val p = existing!!
        name = p.name
        partNumber = p.partNumber
        brand = p.brand
        vehicleCompany = p.vehicleCompany
        vehicleModel = p.vehicleModel
        rackLocation = p.rackLocation
        hsnCode = p.hsnCode
        gstRate = p.gstRate.toString()
        price = p.price.toString()
        costPrice = p.costPrice.toString()
        quantity = p.quantity.toString()
        lowStockAt = p.lowStockAt.toString()
        loaded = true
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        item {
            Text(
                text = if (partId == 0L) "Naya part" else "Part badlo",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Part ka naam *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = partNumber,
                    onValueChange = { partNumber = it },
                    label = { Text("Part number / code") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = brand,
                    onValueChange = { brand = it },
                    label = { Text("Brand") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = vehicleCompany,
                    onValueChange = { vehicleCompany = it },
                    label = { Text("Gaadi company (Mahindra)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = vehicleModel,
                    onValueChange = { vehicleModel = it },
                    label = { Text("Gaadi model (Bolero)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it },
                    label = { Text("Bechne ki keemat (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = costPrice,
                    onValueChange = { costPrice = it },
                    label = { Text("Kharid keemat (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = quantity,
                    onValueChange = { quantity = it },
                    label = { Text("Stock quantity") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = rackLocation,
                    onValueChange = { rackLocation = it },
                    label = { Text("Rack / jagah (A-2)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = hsnCode,
                    onValueChange = { hsnCode = it },
                    label = { Text("HSN code (jaise 8708)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = gstRate,
                    onValueChange = { gstRate = it },
                    label = { Text("GST % (default 18)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = lowStockAt,
                onValueChange = { lowStockAt = it },
                label = { Text("Low-stock chetaavni is quantity par") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    if (name.isBlank()) return@Button
                    val base = existing ?: PartEntity(name = name)
                    viewModel.save(
                        base.copy(
                            name = name.trim(),
                            partNumber = partNumber.trim(),
                            brand = brand.trim(),
                            vehicleCompany = vehicleCompany.trim(),
                            vehicleModel = vehicleModel.trim(),
                            rackLocation = rackLocation.trim(),
                            hsnCode = hsnCode.trim(),
                            gstRate = gstRate.toDoubleOrNull() ?: 18.0,
                            price = price.toDoubleOrNull() ?: 0.0,
                            costPrice = costPrice.toDoubleOrNull() ?: 0.0,
                            quantity = quantity.toIntOrNull() ?: 0,
                            lowStockAt = lowStockAt.toIntOrNull() ?: 2,
                        )
                    )
                    onDone()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Save karo")
            }
            if (partId != 0L && existing != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { onStockIn(partId) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Supplier se stock-in (kharid) jodo")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        viewModel.delete(existing!!)
                        onDone()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Part hatao (soft delete)", color = DangerRed)
                }
            }
        }
    }
}

/** Ek part ke liye supplier se kharid (stock-in) ka form. */
@Composable
fun StockInScreen(
    viewModel: PartsViewModel,
    partId: Long,
    onDone: () -> Unit,
) {
    val part by viewModel.partById(partId).collectAsState(initial = null)
    var supplier by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("") }
    var purchasePrice by remember { mutableStateOf("") }
    var gstRateText by remember(partId) { mutableStateOf("") }
    var gstLoaded by remember(partId) { mutableStateOf(false) }
    if (part != null && !gstLoaded) {
        gstRateText = part!!.gstRate.toString()
        gstLoaded = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Text(
            text = "Stock-in / Kharid",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = part?.let { "Part: ${it.name} (abhi stock ${it.quantity})" } ?: "Part load ho raha hai...",
            color = TextMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = supplier,
            onValueChange = { supplier = it },
            label = { Text("Supplier ka naam *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = qty,
                onValueChange = { qty = it },
                label = { Text("Quantity (piece)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = purchasePrice,
                onValueChange = { purchasePrice = it },
                label = { Text("Kharid keemat / piece (₹)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
        }
        val total = (qty.toIntOrNull() ?: 0) * (purchasePrice.toDoubleOrNull() ?: 0.0)
        val gstRateValue = gstRateText.toDoubleOrNull() ?: (part?.gstRate ?: 18.0)
        val inputGst = total * gstRateValue / 100.0
        if (total > 0) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Kul kharid: ${money(total)} + GST ${money(inputGst)} (input credit) — stock me itne piece jud jayenge.",
                color = NeonGreen,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = gstRateText,
            onValueChange = { gstRateText = it },
            label = { Text("Is kharid par GST % (input credit)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                val p = part ?: return@Button
                if (supplier.isBlank()) return@Button
                val q = qty.toIntOrNull() ?: 0
                if (q <= 0) return@Button
                viewModel.recordPurchase(supplier, p, q, purchasePrice.toDoubleOrNull() ?: 0.0, gstRateValue)
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Kharid save karo")
        }
    }
}

/** Saari kharid (stock-in) entries ki list. */
@Composable
fun PurchasesScreen(viewModel: PartsViewModel) {
    val purchases by viewModel.purchases.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        item {
            Text(
                text = "Kharid / Stock-in",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Supplier se aaye parts ki history. Nayi kharid kisi part ko khol kar \"Stock-in\" se jodo.",
                color = TextMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(10.dp))
            if (purchases.isEmpty()) {
                EmptyState("Abhi koi kharid entry nahi hai.")
            }
        }
        items(purchases, key = { it.id }) { purchase ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${purchase.partName} × ${purchase.quantity}")
                    Text(
                        text = "${purchase.supplierName} • ${formatDate(purchase.createdAt)}",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Column {
                    Text(money(purchase.totalCost), fontWeight = FontWeight.SemiBold)
                    if (purchase.gstAmount > 0) {
                        Text(
                            text = "GST (input): ${money(purchase.gstAmount)}",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = { viewModel.deletePurchase(purchase) }) {
                        Text("Hatao", color = DangerRed)
                    }
                }
            }
        }
    }
}
