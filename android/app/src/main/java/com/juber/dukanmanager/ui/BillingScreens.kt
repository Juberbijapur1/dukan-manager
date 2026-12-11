package com.juber.dukanmanager.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.juber.dukanmanager.data.DiscountType
import com.juber.dukanmanager.data.GstCalculator
import com.juber.dukanmanager.data.GstLineInput
import com.juber.dukanmanager.data.SaleType
import com.juber.dukanmanager.data.VehicleEntity
import com.juber.dukanmanager.pdf.BillPdfGenerator
import com.juber.dukanmanager.ui.theme.DangerRed
import com.juber.dukanmanager.ui.theme.NeonGreen
import com.juber.dukanmanager.ui.theme.TextMuted
import com.juber.dukanmanager.ui.theme.WarnAmber

/**
 * Naya bill (aur bill EDIT — editingBill set ho to wahi screen edit mode me khulti hai).
 * Part chuno, cart banao, graahak + gaadi link, GST hisaab (discount pehle, tax baad me,
 * CGST+SGST ya IGST), kitna cash mila; baki apne aap udhaar khate me chala jata hai.
 * Bill bante/edit hote hi PDF bhi banta hai (BillPdfGenerator).
 */
@Composable
fun NewBillScreen(
    viewModel: BillingViewModel,
    onOpenBills: () -> Unit,
    onEditDone: () -> Unit = {},
) {
    val parts by viewModel.parts.collectAsState()
    val customers by viewModel.customers.collectAsState()
    val vehicles by viewModel.vehicles.collectAsState()
    val cart by viewModel.cart.collectAsState()
    val editing by viewModel.editingBill.collectAsState()
    val isEdit = editing != null

    var query by remember { mutableStateOf("") }
    var selectedCustomer by remember { mutableStateOf<CustomerEntity?>(null) }
    var selectedVehicle by remember { mutableStateOf<VehicleEntity?>(null) }
    var vehicleNumber by remember { mutableStateOf("") }
    var vehicleModel by remember { mutableStateOf("") }
    var discountText by remember { mutableStateOf("") }
    var discountType by remember { mutableStateOf(DiscountType.FLAT) }
    var saleType by remember { mutableStateOf(SaleType.INTRA) }
    var priceIncludesGst by remember { mutableStateOf(false) }
    var paidText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var editLoaded by remember { mutableStateOf(false) }

    // Edit mode: purane bill ke hisaab form me bhar do (ek baar, graahak list aane ke baad).
    if (isEdit && !editLoaded && (customers.isNotEmpty() || editing!!.customerRemoteId == null)) {
        val b = editing!!
        selectedCustomer = customers.firstOrNull { it.remoteId == b.customerRemoteId }
        selectedVehicle = vehicles.firstOrNull { it.remoteId == b.vehicleRemoteId }
        vehicleNumber = b.vehicleNumber
        vehicleModel = b.vehicleModel
        discountType = b.discountType
        discountText = if (b.discountType == DiscountType.PERCENT && b.taxableValue + b.discount > 0) {
            // Percent wapas ginna mushkil hai (taxable badal chuka) — asal ₹ hi dikhao, type FLAT kar do.
            discountType = DiscountType.FLAT
            b.discount.toString()
        } else {
            b.discount.toString()
        }
        saleType = b.saleType
        priceIncludesGst = b.priceIncludesGst
        paidText = b.paidAmount.toString()
        editLoaded = true
    }

    val filtered = parts.filter { part ->
        query.isBlank() ||
            part.name.contains(query, ignoreCase = true) ||
            part.partNumber.contains(query, ignoreCase = true) ||
            part.brand.contains(query, ignoreCase = true) ||
            part.vehicleLabel.contains(query, ignoreCase = true)
    }

    // Live GST preview — wahi calculator jo save par chalega.
    val calc = if (cart.isEmpty()) {
        null
    } else {
        GstCalculator.calculate(
            lines = cart.map { line ->
                GstLineInput(
                    name = line.part.name,
                    hsnCode = line.part.hsnCode,
                    gstRate = line.part.gstRate,
                    unitPrice = line.part.price,
                    unitCost = line.part.costPrice,
                    quantity = line.quantity,
                )
            },
            discountType = discountType,
            discountValue = discountText.toDoubleOrNull() ?: 0.0,
            saleType = saleType,
            priceIncludesGst = priceIncludesGst,
        )
    }
    val total = calc?.grandTotal ?: 0.0
    val paid = paidText.toDoubleOrNull() ?: total
    val udhaar = (total - paid).coerceAtLeast(0.0)
    val customerVehicles = vehicles.filter { it.customerRemoteId == selectedCustomer?.remoteId }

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
                Text(
                    text = if (isEdit) "Bill badlo #${editing!!.billNumber}" else "Naya Bill",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedButton(onClick = onOpenBills) { Text("Purane bill") }
            }
            message?.let {
                Text(
                    text = it,
                    color = NeonGreen,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            // ---- Graahak chuno ----
            SectionTitle("Graahak")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedCustomer == null,
                        onClick = {
                            selectedCustomer = null
                            selectedVehicle = null
                            vehicleNumber = ""
                            vehicleModel = ""
                        },
                        label = { Text("Walk-in") },
                    )
                }
                items(customers, key = { it.id }) { customer ->
                    FilterChip(
                        selected = selectedCustomer?.id == customer.id,
                        onClick = {
                            selectedCustomer = customer
                            selectedVehicle = null
                            vehicleNumber = customer.vehicleNumber
                            vehicleModel = customer.vehicleModel
                        },
                        label = { Text(customer.name) },
                    )
                }
            }

            // ---- Gaadi link (graahak ki gaadiyan) ----
            if (customerVehicles.isNotEmpty()) {
                SectionTitle("Gaadi (bill is gaadi ke record me jayega)")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedVehicle == null,
                            onClick = { selectedVehicle = null },
                            label = { Text("Bina gaadi link") },
                        )
                    }
                    items(customerVehicles, key = { it.id }) { vehicle ->
                        FilterChip(
                            selected = selectedVehicle?.id == vehicle.id,
                            onClick = {
                                selectedVehicle = vehicle
                                vehicleNumber = vehicle.vehicleNumber
                                vehicleModel = vehicle.label
                            },
                            label = { Text("${vehicle.vehicleNumber} ${vehicle.label}") },
                        )
                    }
                }
            }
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

            // ---- GST settings ----
            SectionTitle("GST hisaab")
            Text("Keemat me GST:", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !priceIncludesGst,
                    onClick = { priceIncludesGst = false },
                    label = { Text("GST ke bina keemat") },
                )
                FilterChip(
                    selected = priceIncludesGst,
                    onClick = { priceIncludesGst = true },
                    label = { Text("GST samet keemat") },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text("Bikri ki jagah:", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = saleType == SaleType.INTRA,
                    onClick = { saleType = SaleType.INTRA },
                    label = { Text("State ke andar (CGST+SGST)") },
                )
                FilterChip(
                    selected = saleType == SaleType.INTER,
                    onClick = { saleType = SaleType.INTER },
                    label = { Text("Dusra state (IGST)") },
                )
            }

            // ---- Part khojo ----
            SectionTitle("Part jodo")
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Part khojo (naam / number / gaadi)") },
                singleLine = true,
                trailingIcon = { VoiceSearchButton { spoken -> query = spoken } },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        items(filtered, key = { it.id }) { part ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.addToCart(part) }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(part.name)
                    Text(
                        text = buildString {
                            append(money(part.price))
                            append(" • Stock ${part.quantity}")
                            append(" • GST ${part.gstRate}%")
                            if (part.vehicleLabel.isNotEmpty()) append(" • ${part.vehicleLabel}")
                        },
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("+ Jodo", color = NeonGreen, fontWeight = FontWeight.SemiBold)
            }
        }

        // ---- Cart ----
        item {
            SectionTitle("Bill ki lines")
            if (cart.isEmpty()) {
                EmptyState("Abhi koi part nahi joda. Upar se part par tap karo.")
            }
        }
        items(cart, key = { it.part.remoteId }) { line ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(line.part.name)
                    Text(
                        text = "${money(line.part.price)} × ${line.quantity} = ${money(line.lineTotal)}" +
                            " • GST ${line.part.gstRate}%" +
                            if (line.part.hsnCode.isNotEmpty()) " • HSN ${line.part.hsnCode}" else "",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row {
                    IconButton(onClick = {
                        viewModel.setLineQuantity(line.part.remoteId, line.quantity - 1)
                    }) {
                        Text("−", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        text = line.quantity.toString(),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    IconButton(onClick = {
                        viewModel.setLineQuantity(line.part.remoteId, line.quantity + 1)
                    }) {
                        Text("+", style = MaterialTheme.typography.titleLarge, color = NeonGreen)
                    }
                }
            }
        }

        // ---- Kul hisaab (GST ke saath) ----
        if (cart.isNotEmpty() && calc != null) {
            item {
                SectionTitle("Hisaab")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = discountType == DiscountType.FLAT,
                        onClick = { discountType = DiscountType.FLAT },
                        label = { Text("Discount ₹") },
                    )
                    FilterChip(
                        selected = discountType == DiscountType.PERCENT,
                        onClick = { discountType = DiscountType.PERCENT },
                        label = { Text("Discount %") },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = discountText,
                        onValueChange = { discountText = it },
                        label = { Text(if (discountType == DiscountType.PERCENT) "Discount %" else "Discount (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = paidText,
                        onValueChange = { paidText = it },
                        label = { Text("Cash mila (₹) — khali = pura") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("Subtotal: ${money(calc.subtotal)}", style = MaterialTheme.typography.bodyLarge)
                if (calc.discountAmount > 0) Text("Discount: − ${money(calc.discountAmount)}")
                Text("Taxable value: ${money(calc.taxableValue)}")
                if (saleType == SaleType.INTER) {
                    Text("IGST: ${money(calc.igstAmount)}")
                } else {
                    Text("CGST: ${money(calc.cgstAmount)}  •  SGST: ${money(calc.sgstAmount)}")
                }
                if (calc.roundOff != 0.0) Text("Round off: ${money(calc.roundOff)}")
                Text(
                    "Grand total: ${money(total)}",
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Bold,
                )
                // Stock kam ho to amber chetaavni — par bill BANEGA (UI spec: sale block nahi).
                val shortLines = cart.filter { it.quantity > it.part.quantity }
                if (shortLines.isNotEmpty()) {
                    Text(
                        text = "Chetaavni: ${shortLines.joinToString(", ") { it.part.name }} ka stock kam hai — " +
                            "bill ban jayega, stock minus me jayega.",
                        color = WarnAmber,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    "Munafa (lagbhag): ${money(calc.profit)}",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (udhaar > 0.0) {
                    Text(
                        text = if (selectedCustomer != null) {
                            "Udhaar jayega: ${money(udhaar)} (${selectedCustomer!!.name} ke khate me)"
                        } else {
                            "Udhaar: ${money(udhaar)} — khate me likhne ke liye graahak chuno!"
                        },
                        color = WarnAmber,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (isEdit) {
                            viewModel.saveEdit(
                                customer = selectedCustomer,
                                discountType = discountType,
                                discountValue = discountText.toDoubleOrNull() ?: 0.0,
                                paidAmount = paid,
                                saleType = saleType,
                                priceIncludesGst = priceIncludesGst,
                                vehicle = selectedVehicle,
                                vehicleNumber = vehicleNumber,
                                vehicleModel = vehicleModel,
                            ) { bill ->
                                message = "Bill #${bill.billNumber} badal gaya — ${money(bill.total)} (PDF bhi naya ban gaya)"
                                discountText = ""
                                paidText = ""
                                onEditDone()
                            }
                        } else {
                            viewModel.checkout(
                                customer = selectedCustomer,
                                discountType = discountType,
                                discountValue = discountText.toDoubleOrNull() ?: 0.0,
                                paidAmount = paid,
                                saleType = saleType,
                                priceIncludesGst = priceIncludesGst,
                                vehicle = selectedVehicle,
                                vehicleNumber = vehicleNumber,
                                vehicleModel = vehicleModel,
                            ) { bill ->
                                message = "Bill #${bill.billNumber} ban gaya — ${money(bill.total)}" +
                                    if (bill.udhaarAmount > 0) " (udhaar ${money(bill.udhaarAmount)})" else "" +
                                    " • PDF save ho gaya"
                                discountText = ""
                                paidText = ""
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                ) {
                    Text(if (isEdit) "Edit save karo" else "Bill banao")
                }
                TextButton(
                    onClick = {
                        if (isEdit) {
                            viewModel.cancelEdit()
                            onEditDone()
                        } else {
                            viewModel.clearCart()
                        }
                    },
                ) {
                    Text(if (isEdit) "Edit cancel karo" else "Cart saaf karo", color = DangerRed)
                }
            }
        }
    }
}

/** Bane hue billon ki list. */
@Composable
fun BillsScreen(
    viewModel: BillingViewModel,
    onBillClick: (String) -> Unit,
) {
    val bills by viewModel.bills.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        item {
            Text(
                text = "Purane Bill (${bills.size})",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            if (bills.isEmpty()) {
                EmptyState("Abhi koi bill nahi bana.")
            }
        }
        items(bills, key = { it.id }) { bill ->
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
                        text = buildString {
                            append(formatDate(bill.createdAt))
                            if (bill.vehicleNumber.isNotEmpty()) append(" • ${bill.vehicleNumber}")
                            if (bill.vehicleModel.isNotEmpty()) append(" • ${bill.vehicleModel}")
                        },
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (bill.udhaarAmount > 0) {
                        Text(
                            text = "Udhaar baki: ${money(bill.udhaarAmount)}",
                            color = WarnAmber,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Text(money(bill.total), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Ek bill ki poori detail — GST breakup, PDF share aur edit ke saath. */
@Composable
fun BillDetailScreen(
    viewModel: BillingViewModel,
    billRemoteId: String,
    onDone: () -> Unit,
    onEdit: () -> Unit = {},
) {
    val context = LocalContext.current
    val bill by viewModel.billByRemoteId(billRemoteId).collectAsState(initial = null)
    val items by viewModel.billItems(billRemoteId).collectAsState(initial = emptyList())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        val b = bill
        if (b == null) {
            EmptyState("Bill load ho raha hai...")
            return@Column
        }
        Text(
            text = "Bill #${b.billNumber}",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text("Graahak: ${b.customerName}")
        if (b.customerGstin.isNotEmpty()) Text("Graahak GSTIN: ${b.customerGstin}")
        if (b.vehicleNumber.isNotEmpty() || b.vehicleModel.isNotEmpty()) {
            Text("Gaadi: ${b.vehicleNumber} ${b.vehicleModel}".trim())
        }
        if (b.shopGstin.isNotEmpty()) Text("Dukaan GSTIN: ${b.shopGstin}")
        Text(
            text = formatDate(b.createdAt),
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall,
        )
        SectionTitle("Lines")
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(items, key = { it.id }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.productName)
                        Text(
                            text = "${money(item.price)} × ${item.quantity}" +
                                if (item.hsnCode.isNotEmpty()) " • HSN ${item.hsnCode}" else "" +
                                " • GST ${item.gstRate}%",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text(money(item.lineTotal), fontWeight = FontWeight.SemiBold)
                }
            }
            item {
                SectionTitle("GST breakup (HSN-wise)")
                GstCalculator.hsnBreakup(items).forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("HSN ${row.hsnCode} @ ${row.gstRate}%", color = TextMuted)
                        Text("Taxable ${money(row.taxableAmount)} • Tax ${money(row.taxAmount)}")
                    }
                }
            }
        }
        Text("Subtotal: ${money(b.subtotal)}")
        if (b.discount > 0) Text("Discount: − ${money(b.discount)}")
        Text("Taxable value: ${money(b.taxableValue)}")
        if (b.saleType == SaleType.INTER) {
            Text("IGST: ${money(b.igstAmount)}")
        } else {
            Text("CGST: ${money(b.cgstAmount)}  •  SGST: ${money(b.sgstAmount)}")
        }
        if (b.roundOff != 0.0) Text("Round off: ${money(b.roundOff)}")
        Text(
            "Grand total: ${money(b.total)}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text("Cash mila: ${money(b.paidAmount)}")
        if (b.udhaarAmount > 0) {
            Text("Udhaar: ${money(b.udhaarAmount)}", color = WarnAmber)
        }
        Text(
            "Munafa: ${money(b.profit)}",
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = {
                viewModel.pdfFileFor(b) { file ->
                    if (file != null) {
                        context.startActivity(BillPdfGenerator.shareIntent(context, file))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("PDF share karo (WhatsApp)")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                viewModel.startEdit(b)
                onEdit()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Bill badlo (edit) — stock/GST dobara ginna jayega")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                viewModel.deleteBill(b)
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Galat bill hatao (soft delete)", color = DangerRed)
        }
    }
}
