package com.juber.dukanmanager.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.juber.dukanmanager.ui.theme.NeonGreen
import com.juber.dukanmanager.ui.theme.PanelBorder
import com.juber.dukanmanager.ui.theme.PanelSurface
import com.juber.dukanmanager.ui.theme.TextMuted
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** ₹ format — Indian digit grouping ke saath, decimal sirf zarurat par. */
fun money(value: Double): String {
    val locale = Locale("en", "IN")
    return if (value == value.toLong().toDouble()) {
        String.format(locale, "₹%,d", value.toLong())
    } else {
        String.format(locale, "₹%,.2f", value)
    }
}

fun formatDate(millis: Long): String =
    SimpleDateFormat("dd MMM, hh:mm a", Locale("en", "IN")).format(Date(millis))

fun formatDay(millis: Long): String =
    SimpleDateFormat("dd MMM yyyy", Locale("en", "IN")).format(Date(millis))

/** Monthly GST summary ke liye — "December 2026". */
fun formatMonth(millis: Long): String =
    SimpleDateFormat("MMMM yyyy", Locale("en", "IN")).format(Date(millis))

/** Dashboard/report ke chhote hisaab wale card. */
@Composable
fun StatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = PanelSurface),
        border = BorderStroke(1.dp, PanelBorder),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                color = TextMuted,
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(top = 18.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = NeonGreen,
    )
}

/** Chhota rang-biranga label (jaise "LOW STOCK", "UDHAAR"). */
@Composable
fun TagChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.15f))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Khali list ke liye saada sandesh. */
@Composable
fun EmptyState(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
    ) {
        Text(
            text = message,
            color = TextMuted,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/**
 * Voice search ka mic button (UI_SPEC: search bar me mic — tel/grease wale haathon ke liye).
 * System ka speech recognizer (Hindi/English) kholta hai; pehchana text [onResult] me milta hai.
 * Device par recognizer na ho to saaf toast — crash kabhi nahi.
 */
@Composable
fun VoiceSearchButton(onResult: (String) -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) onResult(spoken)
        }
    }
    IconButton(
        onClick = {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Part ka naam bolo...")
            }
            try {
                launcher.launch(intent)
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    "Voice search is device par uplabdh nahi hai",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
        modifier = Modifier.size(56.dp),
    ) {
        Icon(
            Icons.Filled.Mic,
            contentDescription = "Bol kar khojo",
            tint = NeonGreen,
            modifier = Modifier.size(28.dp),
        )
    }
}

/** Inventory 2.0 summary card — poora card tappable, 56dp se bada touch target. */
@Composable
fun InventorySummaryCard(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier
            .height(104.dp)
            .clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = PanelSurface),
        border = BorderStroke(1.dp, PanelBorder),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = TextMuted, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                value,
                color = accent,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(subtitle, color = TextMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Stock status hamesha rang + text dono se — sirf rang par bharosa nahi. */
@Composable
fun StockStatusChip(quantity: Int, lowStockAt: Int, unit: String = "pcs") {
    val (label, color) = when {
        quantity <= 0 -> "● Out of Stock" to com.juber.dukanmanager.ui.theme.DangerRed
        quantity <= lowStockAt -> "● Kam Stock" to com.juber.dukanmanager.ui.theme.WarnAmber
        else -> "● Healthy" to NeonGreen
    }
    TagChip("$label • $quantity $unit", color)
}
