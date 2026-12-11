package com.juber.dukanmanager.ui

import android.app.Application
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.juber.dukanmanager.ai.AiAssistant
import com.juber.dukanmanager.ai.AiContextBuilder
import com.juber.dukanmanager.ai.BundledLlamaEngine
import com.juber.dukanmanager.ai.InventoryAiTools
import com.juber.dukanmanager.ai.ModelBundle
import com.juber.dukanmanager.ai.UnavailableLlamaEngine
import com.juber.dukanmanager.data.AiAuditLogEntity
import com.juber.dukanmanager.data.DukanDatabase
import com.juber.dukanmanager.data.ShopRepository
import com.juber.dukanmanager.ui.theme.DangerRed
import com.juber.dukanmanager.ui.theme.InfoCyan
import com.juber.dukanmanager.ui.theme.PanelSurface
import com.juber.dukanmanager.ui.theme.NeonGreen
import com.juber.dukanmanager.ui.theme.TextMuted
import com.juber.dukanmanager.ui.theme.WarnAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ek chat message — kisne kaha aur kya. */
data class AiChatMessage(
    val fromUser: Boolean,
    val text: String,
    /** Jawab bundled model se aaya (true) ya data se seedha (false); user msg par null. */
    val fromModel: Boolean? = null,
)

/**
 * AI sahayak ka ViewModel. Model app ke saath bundled hai (koi download nahi) —
 * asli GGUF assets me ho aur native llama.cpp lib judi ho to model jawab deta hai,
 * warna AiAssistant data se seedha jawab deta hai (UI me saaf likha aata hai).
 */
class AiViewModel(app: Application) : AndroidViewModel(app) {

    private val db = DukanDatabase.get(app)
    private val contextBuilder = AiContextBuilder(db)
    private val inventoryTools = InventoryAiTools(db, ShopRepository(app))

    private val modelFile = ModelBundle.prepareModelFile(app)
    private val bundledEngine = modelFile?.let { BundledLlamaEngine(it) }
    private val assistant = AiAssistant(
        contextBuilder = contextBuilder,
        engine = bundledEngine ?: UnavailableLlamaEngine,
        inventoryTools = inventoryTools,
    )

    /** Asli GGUF app ke saath aaya hai? (placeholder ho to false) */
    val modelBundled: Boolean = modelFile != null

    private val _modelReady = MutableStateFlow(false)
    val modelReady: StateFlow<Boolean> = _modelReady

    private val _messages = MutableStateFlow<List<AiChatMessage>>(
        listOf(
            AiChatMessage(
                fromUser = false,
                text = "Namaste! Main aapki dukaan ka sahayak hoon. Aaj ki sale, stock, kisi graahak ka udhaar, " +
                    "ya kisi gaadi ka record — jo puchhna hai puchho. Main jawab sirf app ke data se dunga.",
            )
        )
    )
    val messages: StateFlow<List<AiChatMessage>> = _messages

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _pendingAction =
        MutableStateFlow<InventoryAiTools.PreparedInventoryAction?>(null)
    val pendingAction: StateFlow<InventoryAiTools.PreparedInventoryAction?> =
        _pendingAction

    private val _auditLogs = MutableStateFlow<List<AiAuditLogEntity>>(emptyList())
    val auditLogs: StateFlow<List<AiAuditLogEntity>> = _auditLogs

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _modelReady.value = bundledEngine?.load() == true
        }
        viewModelScope.launch {
            db.aiAuditLogDao().recent(30).collect { _auditLogs.value = it }
        }
    }

    fun ask(question: String) {
        val q = question.trim()
        if (q.isEmpty() || _busy.value) return
        _messages.value = _messages.value + AiChatMessage(fromUser = true, text = q)
        _busy.value = true
        viewModelScope.launch {
            val answer = withContext(Dispatchers.IO) { assistant.ask(q) }
            _messages.value = _messages.value + AiChatMessage(
                fromUser = false,
                text = answer.text,
                fromModel = answer.fromModel,
            )
            if (answer.preparedAction != null) {
                _pendingAction.value = answer.preparedAction
            }
            _busy.value = false
        }
    }
    fun confirmPendingAction() {
        val action = _pendingAction.value ?: return
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                assistant.confirmPreparedAction(action.id)
            }
            _pendingAction.value = null
            _messages.value = _messages.value + AiChatMessage(
                fromUser = false, text = result.message, fromModel = false,
            )
            _busy.value = false
        }
    }

    fun rejectPendingAction() {
        val action = _pendingAction.value ?: return
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                assistant.rejectPreparedAction(action.id)
            }
            _pendingAction.value = null
            _messages.value = _messages.value + AiChatMessage(
                fromUser = false, text = result.message, fromModel = false,
            )
            _busy.value = false
        }
    }
}

/** AI sahayak ki screen — dukaan ke data se sawal-jawab. */
@Composable
fun AiScreen(viewModel: AiViewModel) {
    val messages by viewModel.messages.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val modelReady by viewModel.modelReady.collectAsState()
    val pendingAction by viewModel.pendingAction.collectAsState()
    val auditLogs by viewModel.auditLogs.collectAsState()
    var input by remember { mutableStateOf("") }
    var showAudit by remember { mutableStateOf(false) }

    val quickQuestions = listOf(
        "Aaj ki sale kitni hai?",
        "Kam stock kya hai?",
        "Udhaar wale log",
        "Is mahine GST kitna?",
        "Hamari dukaan ka naam kya hai?",
        "Sabse zyada udhaar kiske paas hai?",
        "Stock value kitni hai?",
        "Tez bikne wale parts",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Shop Sahayak",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Aapke data se jawab — numbers app ke record se aate hain",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TagChip("ON-DEVICE", InfoCyan)
        }
        Text(
            text = when {
                modelReady -> "Bundled AI model taiyaar hai — jawab model + dukaan ke data se aata hai."
                viewModel.modelBundled -> "Model file bundled hai, par llama.cpp native lib abhi nahi judi — jawab data se seedha aa raha hai."
                else -> "Abhi jawab data se seedha aa raha hai (bundled model file ke steps README me hain)."
            },
            color = if (modelReady) NeonGreen else WarnAmber,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(quickQuestions) { q ->
                FilterChip(
                    selected = false,
                    onClick = { viewModel.ask(q) },
                    label = { Text(q) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = showAudit,
                onClick = { showAudit = !showAudit },
                label = { Text("AI action history") },
            )
            Text(
                text = "Badlav ke liye: \"stock badhao <part> <quantity>\"",
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        if (pendingAction != null) {
            val action = pendingAction!!
            Card(
                colors = CardDefaults.cardColors(containerColor = PanelSurface),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Pushti chahiye — abhi kuch badla nahi hai",
                        color = WarnAmber,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(action.summary, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        action.details,
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = { viewModel.confirmPendingAction() },
                            enabled = !busy,
                            modifier = Modifier.weight(1f).height(56.dp),
                        ) { Text("Pushti karo") }
                        OutlinedButton(
                            onClick = { viewModel.rejectPendingAction() },
                            enabled = !busy,
                            modifier = Modifier.weight(1f).height(56.dp),
                        ) { Text("Radd karo", color = DangerRed) }
                    }
                }
            }
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(messages) { message ->
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    Text(
                        text = if (message.fromUser) "Tum" else "Sahayak",
                        color = if (message.fromUser) NeonGreen else InfoCyan,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(message.text, style = MaterialTheme.typography.bodyMedium)
                    if (message.fromModel == false) {
                        Text(
                            text = "(data se seedha jawab)",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (busy) {
                item {
                    Text("Soch raha hoon...", color = TextMuted)
                }
            }
            if (showAudit) {
                item {
                    SectionTitle("AI action history")
                    if (auditLogs.isEmpty()) {
                        Text(
                            "Abhi koi AI action history nahi hai.",
                            color = TextMuted,
                        )
                    }
                }
                items(auditLogs) { log ->
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        Text(
                            "${formatDate(log.timestamp)} • ${log.action} • ${log.status}",
                            color = InfoCyan,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(log.summary, style = MaterialTheme.typography.bodyMedium)
                        if (log.details.isNotBlank()) {
                            Text(
                                log.details,
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Bolo ya likho...") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            // Mic = bol kar seedha sawal (greasy haathon ke liye sabse tez raasta)
            VoiceSearchButton { spoken -> viewModel.ask(spoken) }
            Button(
                onClick = {
                    viewModel.ask(input)
                    input = ""
                },
                enabled = !busy,
            ) {
                Text("Bhejo")
            }
        }
    }
}
