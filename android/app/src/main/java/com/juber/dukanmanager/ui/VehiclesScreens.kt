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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.juber.dukanmanager.data.VehicleEntity
import com.juber.dukanmanager.ui.theme.DangerRed
import com.juber.dukanmanager.ui.theme.TextMuted

/**
 * Gaadiyon ke record — har gaadi: number, company/model, malik.
 * Bill gaadi se link hota hai, isiliye detail par us gaadi ka poora record
 * (kaun se parts, kab, kitne ke) dikhta hai.
 */

@Composable
fun VehiclesScreen(
    viewModel: VehiclesViewModel,
    onAddVehicle: () -> Unit,
    onVehicleClick: (Long) -> Unit,
) {
    val vehicles by viewModel.vehicles.collectAsState()
    var query by remember { mutableStateOf("") }
    val filtered = vehicles.filter {
        query.isBlank() ||
            it.vehicleNumber.contains(query, ignoreCase = true) ||
            it.label.contains(query, ignoreCase = true) ||
            it.customerName.contains(query, ignoreCase = true)
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = onAddVehicle) {
                Icon(Icons.Filled.Add, contentDescription = "Nayi gaadi")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            Text(
                text = "Gaadiyan (${vehicles.size})",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Number plate, model ya malik khojo") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            if (filtered.isEmpty()) {
                EmptyState("Koi gaadi nahi mili. + dabakar pehli gaadi jodo.")
            }
            LazyColumn {
                items(filtered, key = { it.id }) { vehicle ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onVehicleClick(vehicle.id) }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vehicle.vehicleNumber, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = buildString {
                                    if (vehicle.label.isNotEmpty()) append(vehicle.label)
                                    if (vehicle.customerName.isNotEmpty()) {
                                        if (isNotEmpty()) append(" • Malik: ")
                                        append(vehicle.customerName)
                                    }
                                },
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Gaadi jodne / badalne ka form. vehicleId = 0 matlab nayi gaadi. */
@Composable
fun VehicleFormScreen(
    viewModel: VehiclesViewModel,
    vehicleId: Long,
    onDone: () -> Unit,
) {
    val existing by viewModel.vehicleById(vehicleId).collectAsState(initial = null)
    val customers by viewModel.customers.collectAsState()

    var vehicleNumber by remember(vehicleId) { mutableStateOf("") }
    var company by remember(vehicleId) { mutableStateOf("") }
    var model by remember(vehicleId) { mutableStateOf("") }
    var notes by remember(vehicleId) { mutableStateOf("") }
    var ownerId by remember(vehicleId) { mutableStateOf<String?>(null) }
    var loaded by remember(vehicleId) { mutableStateOf(false) }

    if (vehicleId != 0L && existing != null && !loaded) {
        val v = existing!!
        vehicleNumber = v.vehicleNumber
        company = v.company
        model = v.model
        notes = v.notes
        ownerId = v.customerRemoteId
        loaded = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Text(
            text = if (vehicleId == 0L) "Nayi gaadi" else "Gaadi badlo",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = vehicleNumber,
            onValueChange = { vehicleNumber = it },
            label = { Text("Number plate * (MH 12 AB 1234)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = company,
                onValueChange = { company = it },
                label = { Text("Company (Mahindra)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("Model (Bolero)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text("Malik (graahak)", color = TextMuted, style = MaterialTheme.typography.bodySmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = ownerId == null,
                    onClick = { ownerId = null },
                    label = { Text("Koi nahi") },
                )
            }
            items(customers, key = { it.id }) { customer ->
                FilterChip(
                    selected = ownerId == customer.remoteId,
                    onClick = { ownerId = customer.remoteId },
                    label = { Text(customer.name) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text("Note") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                if (vehicleNumber.isBlank()) return@Button
                val owner = customers.firstOrNull { it.remoteId == ownerId }
                val base = existing ?: VehicleEntity(vehicleNumber = vehicleNumber)
                viewModel.save(
                    base.copy(
                        vehicleNumber = vehicleNumber.trim(),
                        company = company.trim(),
                        model = model.trim(),
                        customerRemoteId = owner?.remoteId,
                        customerName = owner?.name ?: "",
                        notes = notes.trim(),
                    )
                )
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Save karo")
        }
        if (vehicleId != 0L && existing != null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    viewModel.delete(existing!!)
                    onDone()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Gaadi hatao (soft delete)", color = DangerRed)
            }
        }
    }
}

/** Ek gaadi ka poora record — uske saare bills aur unme lage parts. */
@Composable
fun VehicleDetailScreen(
    viewModel: VehiclesViewModel,
    vehicleId: Long,
    onEdit: (Long) -> Unit,
    onBillClick: (String) -> Unit,
) {
    val vehicle by viewModel.vehicleById(vehicleId).collectAsState(initial = null)
    val v = vehicle

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        if (v == null) {
            EmptyState("Gaadi load ho rahi hai...")
            return@Column
        }
        Text(
            text = v.vehicleNumber,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = buildString {
                if (v.label.isNotEmpty()) append(v.label)
                if (v.customerName.isNotEmpty()) {
                    if (isNotEmpty()) append(" • ")
                    append("Malik: ${v.customerName}")
                }
            },
            color = TextMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (v.notes.isNotEmpty()) {
            Text(v.notes, color = TextMuted, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { onEdit(v.id) }) { Text("Gaadi badlo") }

        val bills by viewModel.billsForVehicle(v.remoteId).collectAsState(initial = emptyList())
        SectionTitle("Is gaadi ke bill (${bills.size}) — kul ${money(bills.sumOf { it.total })}")
        if (bills.isEmpty()) {
            EmptyState("Abhi is gaadi ka koi bill nahi bana. Bill banate waqt ye gaadi link karo.")
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(bills, key = { it.id }) { bill ->
                val items by viewModel.billItems(bill.remoteId).collectAsState(initial = emptyList())
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onBillClick(bill.remoteId) }
                        .padding(vertical = 8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Bill #${bill.billNumber} — ${formatDate(bill.createdAt)}")
                        Text(money(bill.total), fontWeight = FontWeight.SemiBold)
                    }
                    items.forEach { item ->
                        Text(
                            text = "• ${item.productName} ×${item.quantity} — ${money(item.lineTotal)}",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}
