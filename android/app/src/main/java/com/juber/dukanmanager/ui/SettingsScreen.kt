package com.juber.dukanmanager.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.juber.dukanmanager.data.ShopProfileEntity
import com.juber.dukanmanager.ui.theme.NeonGreen
import com.juber.dukanmanager.ui.theme.TextMuted
import com.juber.dukanmanager.ui.theme.ThemeState

/**
 * Settings — dukaan ki profile. Naam + GSTIN har bill (aur PDF) par print hota hai,
 * aur AI sahayak ko bhi yahi profile pata hoti hai. Profile baaki data ki tarah
 * sync hoti hai (shops/{uid}/shopProfile/profile).
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onDone: () -> Unit,
) {
    val profile by viewModel.profile.collectAsState()

    var shopName by remember { mutableStateOf("") }
    var ownerName by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var gstin by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var savedMessage by remember { mutableStateOf(false) }

    if (profile != null && !loaded) {
        val p = profile!!
        shopName = p.shopName
        ownerName = p.ownerName
        address = p.address
        phone = p.phone
        gstin = p.gstin
        loaded = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Text(
            text = "Dukaan ki Profile",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Ye naam aur GSTIN har bill par print hoga. AI sahayak ko bhi yahi dukaan pata hai.",
            color = TextMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = shopName,
            onValueChange = { shopName = it },
            label = { Text("Dukaan ka naam *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = ownerName,
            onValueChange = { ownerName = it },
            label = { Text("Malik ka naam") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it },
            label = { Text("Dukaan ka phone") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = gstin,
            onValueChange = { gstin = it },
            label = { Text("GSTIN (bill par print hoga)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text("Dukaan ka pata") },
            modifier = Modifier.fillMaxWidth(),
        )
        if (savedMessage) {
            Spacer(Modifier.height(10.dp))
            Text("Profile save ho gayi.", color = NeonGreen)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                if (shopName.isBlank()) return@Button
                val base = profile ?: ShopProfileEntity()
                viewModel.save(
                    base.copy(
                        shopName = shopName.trim(),
                        ownerName = ownerName.trim(),
                        address = address.trim(),
                        phone = phone.trim(),
                        gstin = gstin.trim(),
                    )
                )
                savedMessage = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Save karo")
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onDone,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Wapas")
        }

        // ---- Display: Sunlight mode (UI_SPEC 4.11) ----
        val context = LocalContext.current
        val sunlight by ThemeState.sunlight.collectAsState()
        SectionTitle("Display")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Sunlight mode", style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = "Bahar dhoop me kaam karte ho to halki theme zyada saaf dikhegi. Default Dark hi rehta hai.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Switch(
                checked = sunlight,
                onCheckedChange = { ThemeState.setSunlight(context, it) },
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Baaki Settings (bill prefix, printer, backup, staff) aane wale version me — " +
                "abhi ke liye profile hi bill par print hoti hai.",
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
