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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.permissions.PermissionState

@Composable
fun OnboardingScreen(
    permState: PermissionState,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onImportModel: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val totalSteps = 5

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Setup (${step + 1}/$totalSteps)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton(onClick = onFinish) {
                Text("Skip")
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 12.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (step) {
                    0 -> {
                        Text(
                            "Welcome to JARVIS",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "JARVIS is a 100% offline, stateless voice phone-agent:\n" +
                                "• No internet permission — nothing leaves your device.\n" +
                                "• No saved transcripts, messages, or screen history.\n" +
                                "• Never touches payment, banking, UPI, or password screens.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    1 -> {
                        Text(
                            "Microphone & Notifications",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Microphone: ${if (permState.microphone) "Granted ✓" else "Required"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (permState.microphone) JarvisTokens.StatusGreen else MaterialTheme.colorScheme.primary
                        )
                        Button(
                            onClick = onRequestMic,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Grant Microphone")
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            "Notifications: ${if (permState.notifications) "Granted ✓" else "Recommended for background wake"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (permState.notifications) JarvisTokens.StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onRequestNotifications,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Grant Notifications")
                        }
                    }
                    2 -> {
                        Text(
                            "Accessibility & Restricted Settings",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            when {
                                permState.accessibilityConnected -> "Accessibility Service: Connected ✓"
                                permState.accessibilityEnabledButNotConnected ->
                                    "Enabled in Settings, NOT connected — toggle JARVIS off and back on."
                                else -> "Accessibility Service: Not enabled"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (permState.accessibilityConnected) JarvisTokens.StatusGreen else MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Sideloaded on Android 13–15 (Realme UI / OxygenOS / One UI)?\n" +
                                "1. Tap 'Open App Info' → tap ⋮ (top right) → 'Allow restricted settings'.\n" +
                                "2. Tap 'Open Accessibility' and enable JARVIS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onOpenAppInfoSettings,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Open App Info")
                            }
                            Button(
                                onClick = onOpenAccessibilitySettings,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Open Accessibility")
                            }
                        }
                    }
                    3 -> {
                        Text(
                            "Overlay, Battery & Realme / ColorOS",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Overlay: ${if (permState.overlay) "Granted ✓" else "Needed for confirmation card"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (permState.overlay) JarvisTokens.StatusGreen else MaterialTheme.colorScheme.primary
                        )
                        OutlinedButton(
                            onClick = onOpenOverlaySettings,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Allow Display Over Apps")
                        }

                        Text(
                            "Battery Exemption: ${if (permState.batteryOptimizationExempt) "Exempt ✓" else "Recommended"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (permState.batteryOptimizationExempt) JarvisTokens.StatusGreen else MaterialTheme.colorScheme.primary
                        )
                        OutlinedButton(
                            onClick = onOpenBatterySettings,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Exempt from Battery Optimization")
                        }

                        Text(
                            "Realme Narzo / ColorOS Tips:\n" +
                                "• App Info → Battery usage → Allow background activity.\n" +
                                "• App Info → Auto-launch → Enable for JARVIS.\n" +
                                "• Open Recents → tap ⋮ on JARVIS → Lock (keeps wake-word alive).\n" +
                                "• App Info → ⋮ → Allow restricted settings (for Accessibility).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    4 -> {
                        Text(
                            "Offline Models & Test Command",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Models: ${if (permState.modelsReady) "Ready ✓" else "Not found yet"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (permState.modelsReady) JarvisTokens.StatusGreen else MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Import your GGUF (Qwen2.5-0.5B recommended for 4 GB RAM) and Whisper (.bin) models, or push them via adb.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onImportModel,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Import Model (.gguf / .bin)")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Guided first command after setup:\nTap TALK and say \"Turn on the torch\" or \"What is the battery?\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (step > 0) {
                OutlinedButton(
                    onClick = { step-- },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Back")
                }
            } else {
                Spacer(modifier = Modifier.height(48.dp))
            }

            Button(
                onClick = {
                    if (step < totalSteps - 1) step++ else onFinish()
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(if (step < totalSteps - 1) "Next" else "Finish Setup")
            }
        }
    }
}
