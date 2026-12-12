package com.jarvis.assistant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.engine.MemorySnapshot
import com.jarvis.assistant.engine.ModelStatus
import com.jarvis.assistant.error.DiagnosticsStore
import com.jarvis.assistant.error.ErrorEntry
import com.jarvis.assistant.error.TurnLatency
import com.jarvis.assistant.permissions.PermissionState
import com.jarvis.assistant.wake.WakeStatus

@Composable
fun DiagnosticsScreen(
    permState: PermissionState,
    modelStatus: ModelStatus,
    memory: MemorySnapshot,
    bigCores: Int,
    latency: TurnLatency,
    errors: List<ErrorEntry>,
    wakeStatus: WakeStatus,
    onClearErrors: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Diagnostics (In-Memory)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Button(onClick = onClose) {
                Text("Close")
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                DiagCard(title = "Models & Memory") {
                    val statusLabel = when (modelStatus) {
                        ModelStatus.Unloaded -> "Unloaded"
                        ModelStatus.Loading -> "Loading"
                        ModelStatus.Ready -> "Ready"
                        is ModelStatus.Error -> "Error: ${modelStatus.message}"
                    }
                    Text("Model Status: $statusLabel", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "RAM: ${memory.availRamMb} MB free / ${"%.1f".format(memory.totalRamGb)} GB total (low=${memory.lowMemory})",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Big Cores: $bigCores", style = MaterialTheme.typography.bodySmall)
                    Text("Native: ${DiagnosticsStore.nativeBuildInfo.value}", style = MaterialTheme.typography.bodySmall)
                    Text("Wake Engine: ${wakeStatus.name}", style = MaterialTheme.typography.bodySmall)
                }
            }

            item {
                DiagCard(title = "Last Turn Latency") {
                    Text(
                        "Wake->Listen: ${latency.wakeToListeningMs} ms | Record: ${latency.recordMs} ms",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "STT: ${latency.sttMs} ms | LLM Load: ${latency.llmLoadMs} ms | LLM Gen: ${latency.llmMs} ms",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Dispatch: ${latency.dispatchMs} ms | TTS 1st Audio: ${latency.ttsFirstAudioMs} ms | TTS Total: ${latency.ttsMs} ms",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            item {
                DiagCard(title = "Permissions & Access") {
                    Text("Microphone: ${permState.microphone}", style = MaterialTheme.typography.bodySmall)
                    Text("Notifications: ${permState.notifications}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Accessibility: connected=${permState.accessibilityConnected}, settings=${permState.accessibilityEnabledInSettings}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Overlay: ${permState.overlay}", style = MaterialTheme.typography.bodySmall)
                    Text("Battery Exempt: ${permState.batteryOptimizationExempt}", style = MaterialTheme.typography.bodySmall)
                    Text("Write Settings: ${permState.writeSettings}", style = MaterialTheme.typography.bodySmall)
                    Text("DND Policy: ${permState.notificationPolicyAccess}", style = MaterialTheme.typography.bodySmall)
                    Text("All Files: ${permState.allFilesAccess}", style = MaterialTheme.typography.bodySmall)
                    Text("Contacts: ${permState.contacts}, Call: ${permState.callPhone}, SMS: ${permState.sendSms}, Answer: ${permState.answerCalls}", style = MaterialTheme.typography.bodySmall)
                    Text("Models Ready: ${permState.modelsReady}", style = MaterialTheme.typography.bodySmall)
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Last ${errors.size} Error Codes",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    TextButton(onClick = onClearErrors) {
                        Text("Clear")
                    }
                }
            }

            items(errors) { err ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = "${err.code} (${err.type})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}
