package com.juber.dukanmanager.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.juber.dukanmanager.data.CustomerEntity
import com.juber.dukanmanager.data.LedgerType
import com.juber.dukanmanager.ui.theme.DangerRed
import com.juber.dukanmanager.ui.theme.NeonGreen
import com.juber.dukanmanager.ui.theme.TextMuted
import com.juber.dukanmanager.ui.theme.WarnAmber

/** Graahakon ki list — har ek ke saamne uska bakaya. */
@Composable
fun CustomersScreen(
    viewModel: CustomersViewModel,
    onAddCustomer: () -> Unit,
    onCustomerClick: (Long) -> Unit,
    onOpenVehicles: () -> Unit = {},
) {
    val customers by viewModel.customers.collectAsState()
    val balances by viewModel.balances.collectAsState()
    var query by remember { mutableStateOf("") }
    val filtered = customers.filter {
        query.isBlank() ||
            it.name.contains(query, ignoreCase = true) ||
            it.phone.contains(query) ||
            it.vehicleNumber.contains(query, ignoreCase = true)
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = onAddCustomer) {
                Icon(Icons.Filled.Add, contentDescription = "Naya graahak")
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
                    text = "Graahak (${customers.size})",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedButton(onClick = onOpenVehicles) { Text("Gaadiyan") }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Naam, phone ya gaadi number khojo") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            if (filtered.isEmpty()) {
                EmptyState("Koi graahak nahi mila. + dabakar pehla graahak jodo.")
            }
            LazyColumn {
                items(filtered, key = { it.id }) { customer ->
                    val balance = balances[customer.remoteId] ?: 0.0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCustomerClick(customer.id) }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(customer.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = buildString {
                                    if (customer.vehicleModel.isNotEmpty()) append(customer.vehicleModel)
                                    if (customer.vehicleNumber.isNotEmpty()) {
                                        if (isNotEmpty()) append(" • ")
                                        append(customer.vehicleNumber)
                                    }
                                    if (customer.phone.isNotEmpty()) {
                                        if (isNotEmpty()) append(" • ")
                                        append(customer.phone)
                                    }
                                },
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (balance > 0) {
                            Column {
                                Text(
                                    text = money(balance),
                                    color = WarnAmber,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "bakaya",
                                    color = TextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        } else {
                            Text("Saaf khata", color = NeonGreen, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

/** Graahak jodne / badalne ka form. customerId = 0 matlab naya graahak. */
@Composable
fun CustomerFormScreen(
    viewModel: CustomersViewModel,
    customerId: Long,
    onDone: () -> Unit,
) {
    val existing by viewModel.customerById(customerId)
        .collectAsState(initial = null)

    var name by remember(customerId) { mutableStateOf("") }
    var phone by remember(customerId) { mutableStateOf("") }
    var gstin by remember(customerId) { mutableStateOf("") }
    var vehicleNumber by remember(customerId) { mutableStateOf("") }
    var vehicleModel by remember(customerId) { mutableStateOf("") }
    var address by remember(customerId) { mutableStateOf("") }
    var notes by remember(customerId) { mutableStateOf("") }
    var loaded by remember(customerId) { mutableStateOf(false) }

    if (customerId != 0L && existing != null && !loaded) {
        val c = existing!!
        name = c.name
        phone = c.phone
        gstin = c.gstin
        vehicleNumber = c.vehicleNumber
        vehicleModel = c.vehicleModel
        address = c.address
        notes = c.notes
        loaded = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Text(
            text = if (customerId == 0L) "Naya graahak" else "Graahak badlo",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Graahak ka naam *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it },
            label = { Text("Mobile number") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = gstin,
            onValueChange = { gstin = it },
            label = { Text("Graahak GSTIN (ho to — bill par print hoga)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = vehicleNumber,
                onValueChange = { vehicleNumber = it },
                label = { Text("Gaadi number") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = vehicleModel,
                onValueChange = { vehicleModel = it },
                label = { Text("Gaadi (company/model)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text("Pata") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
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
                if (name.isBlank()) return@Button
                val base = existing ?: CustomerEntity(name = name)
                viewModel.save(
                    base.copy(
                        name = name.trim(),
                        phone = phone.trim(),
                        gstin = gstin.trim(),
                        vehicleNumber = vehicleNumber.trim(),
                        vehicleModel = vehicleModel.trim(),
                        address = address.trim(),
                        notes = notes.trim(),
                    )
                )
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Save karo")
        }
        if (customerId != 0L && existing != null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    viewModel.delete(existing!!)
                    onDone()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Graahak hatao (soft delete)", color = DangerRed)
            }
        }
    }
}

/** Graahak ki detail — bakaya, call, vasuli/udhaar form aur pura khata (ledger). */
@Composable
fun CustomerDetailScreen(
    viewModel: CustomersViewModel,
    customerId: Long,
    onEdit: (Long) -> Unit,
) {
    val context = LocalContext.current
    val customer by viewModel.customerById(customerId)
        .collectAsState(initial = null)

    val c = customer
    if (c == null) {
        EmptyState("Graahak load ho raha hai...", Modifier.padding(16.dp))
        return
    }

    val balance by viewModel.balanceFor(c.remoteId).collectAsState(initial = 0.0)
    val ledger by viewModel.ledgerFor(c.remoteId).collectAsState(initial = emptyList())

    var showPayment by remember { mutableStateOf(false) }
    var showUdhaar by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = c.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (c.vehicleModel.isNotEmpty() || c.vehicleNumber.isNotEmpty()) {
                        Text(
                            text = "${c.vehicleModel} • ${c.vehicleNumber}".trim(' ', '•'),
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (c.phone.isNotEmpty()) {
                        Text(
                            text = c.phone,
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Row {
                    if (c.phone.isNotEmpty()) {
                        IconButton(onClick = {
                            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${c.phone}"))
                            context.startActivity(intent)
                        }) {
                            Icon(Icons.Filled.Call, contentDescription = "Call karo", tint = NeonGreen)
                        }
                    }
                    TextButton(onClick = { onEdit(c.id) }) { Text("Badlo") }
                }
            }

            SectionTitle("Udhaar khata")
            Text(
                text = if (balance > 0) "Bakaya: ${money(balance)}" else "Khata saaf hai — koi bakaya nahi",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (balance > 0) WarnAmber else NeonGreen,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    showPayment = !showPayment
                    showUdhaar = false
                    amountText = ""
                }) {
                    Text("Vasuli jodo")
                }
                OutlinedButton(onClick = {
                    showUdhaar = !showUdhaar
                    showPayment = false
                    amountText = ""
                    noteText = ""
                }) {
                    Text("Udhaar jodo")
                }
            }

            if (showPayment || showUdhaar) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Rakam (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showUdhaar) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Note (kis cheez ka udhaar)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        val amount = amountText.toDoubleOrNull() ?: 0.0
                        if (amount <= 0) return@Button
                        if (showPayment) {
                            viewModel.recordPayment(c, amount)
                        } else {
                            viewModel.addUdhaar(c, amount, noteText.ifBlank { "Haath udhaar" })
                        }
                        showPayment = false
                        showUdhaar = false
                        amountText = ""
                        noteText = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save karo")
                }
            }

            SectionTitle("Khata (history)")
            if (ledger.isEmpty()) {
                EmptyState("Abhi koi entry nahi hai.")
            }
        }
        items(ledger, key = { it.id }) { entry ->
            val isUdhaar = entry.type == LedgerType.UDHAAR
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(entry.note.ifBlank { entry.type })
                    Text(
                        text = formatDate(entry.createdAt),
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Column {
                    Text(
                        text = (if (isUdhaar) "+ " else "− ") + money(entry.amount),
                        color = if (isUdhaar) WarnAmber else NeonGreen,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = { viewModel.deleteLedgerEntry(entry) }) {
                        Text("Hatao", color = DangerRed)
                    }
                }
            }
        }
    }
}
