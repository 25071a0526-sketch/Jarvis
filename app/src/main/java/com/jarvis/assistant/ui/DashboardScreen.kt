package com.jarvis.assistant.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.engine.ModelInstallProgress
import com.jarvis.assistant.engine.ModelStatus
import com.jarvis.assistant.permissions.PermissionState
import com.jarvis.assistant.session.SessionState
import com.jarvis.assistant.wake.WakeStatus

@Composable
fun DashboardScreen(
    state: SessionState,
    liveTranscript: String,
    lastReply: String,
    permState: PermissionState,
    modelProgress: ModelInstallProgress,
    modelStatus: ModelStatus,
    wakeStatus: WakeStatus,
    wakeServiceEnabled: Boolean,
    blockedCount: Int,
    wakeNames: List<String>,
    primaryWakeName: String,
    sttLanguage: String,
    llmTierOverride: String,
    isDebuggable: Boolean,
    onToggleWake: (Boolean) -> Unit,
    onPushToTalk: () -> Unit,
    onRequestMic: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onOpenDndSettings: () -> Unit,
    onOpenAllFilesSettings: () -> Unit,
    onImportModel: () -> Unit,
    onSelectSttLanguage: (String) -> Unit,
    onSelectLlmTier: (String) -> Unit,
    onAddBlockedPackage: (String) -> Unit,
    onAddWakeName: (String) -> Unit,
    onOpenDiagnostics: () -> Unit,
    wakeAssetMissingFor: Set<String>,
    modifier: Modifier = Modifier
) {
    var safetyExpanded by rememberSaveable { mutableStateOf(false) }
    var showOemGuide by rememberSaveable { mutableStateOf(false) }
    var showRestrictedGuide by rememberSaveable { mutableStateOf(false) }
    var newWakeInput by remember { mutableStateOf("") }
    var newBlockedPkgInput by remember { mutableStateOf("") }

    val primaryAmber = MaterialTheme.colorScheme.primary
    val isIdle = state is SessionState.Idle
    val isPreparingModels = modelProgress.isBusy
    val talkEnabled = (!isIdle) || (permState.modelsReady && !isPreparingModels)

    val glowAlpha = if (isIdle && talkEnabled) {
        val transition = rememberInfiniteTransition(label = "ptt_glow")
        val animated by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.8f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2500),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ptt_glow_alpha"
        )
        animated
    } else {
        0f
    }

    val pttInteractionSource = remember { MutableInteractionSource() }
    val pttPressed by pttInteractionSource.collectIsPressedAsState()
    val pttScale = if (pttPressed && talkEnabled) 0.96f else 1f

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Zone 1: Top thin strip
        val dotColor = if ((wakeStatus == WakeStatus.Active || wakeStatus == WakeStatus.Paused) &&
            wakeServiceEnabled
        ) {
            primaryAmber
        } else {
            Color(0xFF8E8E93)
        }
        val zone1Text = if (wakeStatus == WakeStatus.Error) {
            "Wake word unavailable"
        } else {
            "Listening for '$primaryWakeName'"
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = zone1Text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = wakeServiceEnabled,
                    onCheckedChange = onToggleWake
                )
            }
        }

        // Zone 2: Centre dominant Push-To-Talk button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val showTranscript = state is SessionState.Listening || state is SessionState.Transcribing
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                contentAlignment = Alignment.Center
            ) {
                if (showTranscript && liveTranscript.isNotBlank()) {
                    Text(
                        text = liveTranscript,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (isPreparingModels) {
                    Text(
                        text = "Preparing models… ${modelProgress.percent}%",
                        style = MaterialTheme.typography.bodyMedium,
                        color = primaryAmber,
                        textAlign = TextAlign.Center
                    )
                } else if (!permState.modelsReady) {
                    Text(
                        text = modelProgress.errorText ?: "Push or import GGUF & Whisper models to start",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val borderColor = if (talkEnabled) primaryAmber else Color(0xFF55555C)
            Surface(
                modifier = Modifier
                    .size(168.dp)
                    .scale(pttScale)
                    .then(
                        if (isIdle && talkEnabled) {
                            Modifier.shadow(
                                elevation = 18.dp,
                                shape = CircleShape,
                                ambientColor = primaryAmber.copy(alpha = glowAlpha),
                                spotColor = primaryAmber.copy(alpha = glowAlpha)
                            )
                        } else {
                            Modifier
                        }
                    ),
                shape = CircleShape,
                color = if (isIdle) {
                    MaterialTheme.colorScheme.surface
                } else {
                    primaryAmber.copy(alpha = 0.18f)
                },
                border = BorderStroke(4.dp, borderColor),
                interactionSource = pttInteractionSource,
                enabled = talkEnabled,
                onClick = {
                    if (!permState.microphone) {
                        onRequestMic()
                    } else {
                        onPushToTalk()
                    }
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isIdle) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = when {
                                    isPreparingModels -> "${modelProgress.percent}%"
                                    !permState.modelsReady -> "NO MODEL"
                                    else -> "TALK"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = borderColor
                            )
                            if (isPreparingModels) {
                                Text(
                                    text = "Preparing…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .background(primaryAmber, RoundedCornerShape(4.dp))
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stateLabel(state),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (!permState.modelsReady && !isPreparingModels) {
                OutlinedButton(onClick = onImportModel) {
                    Text("Import model (.gguf / .bin)")
                }
            } else {
                val showReply = state is SessionState.Speaking
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (showReply && lastReply.isNotBlank()) {
                        Text(
                            text = lastReply,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Zone 3: Bottom collapsed Access & Safety row
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { safetyExpanded = !safetyExpanded }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (safetyExpanded) "▾ Access & Safety" else "▸ Access & Safety",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Blocked: $blockedCount",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(
                    visible = safetyExpanded,
                    enter = expandVertically(animationSpec = tween(durationMillis = 200)),
                    exit = shrinkVertically(animationSpec = tween(durationMillis = 200))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val a11yText = when {
                            permState.accessibilityConnected -> "Accessibility Service: Connected"
                            permState.accessibilityEnabledButNotConnected ->
                                "Accessibility: Enabled in Settings, NOT connected (tap to toggle off/on)"
                            else -> "Accessibility Service: Not enabled (tap to enable)"
                        }
                        Text(
                            text = a11yText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (permState.accessibilityConnected) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                primaryAmber
                            },
                            modifier = Modifier.clickable { onOpenAccessibilitySettings() }
                        )

                        if (!permState.accessibilityConnected) {
                            Text(
                                text = "Restricted settings? Tap for Android 13+ step guide",
                                style = MaterialTheme.typography.labelSmall,
                                color = primaryAmber,
                                modifier = Modifier.clickable { showRestrictedGuide = true }
                            )
                        }

                        Text(
                            text = "Microphone: ${if (permState.microphone) "Granted" else "Denied (tap)"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (permState.microphone) MaterialTheme.colorScheme.onSurfaceVariant else primaryAmber,
                            modifier = Modifier.clickable { onRequestMic() }
                        )
                        Text(
                            text = "Overlay: ${if (permState.overlay) "Granted" else "Tap to allow"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (permState.overlay) MaterialTheme.colorScheme.onSurfaceVariant else primaryAmber,
                            modifier = Modifier.clickable { onOpenOverlaySettings() }
                        )
                        Text(
                            text = "Battery Exempt: ${if (permState.batteryOptimizationExempt) "Exempt" else "Tap to exempt"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (permState.batteryOptimizationExempt) MaterialTheme.colorScheme.onSurfaceVariant else primaryAmber,
                            modifier = Modifier.clickable { onOpenBatterySettings() }
                        )
                        Text(
                            text = "Write Settings: ${if (permState.writeSettings) "Granted" else "Tap"} | DND Policy: ${if (permState.notificationPolicyAccess) "Granted" else "Tap"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable {
                                if (!permState.writeSettings) onOpenWriteSettings() else onOpenDndSettings()
                            }
                        )
                        Text(
                            text = "All Files Access: ${if (permState.allFilesAccess) "Granted" else "Tap to grant"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable { onOpenAllFilesSettings() }
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onImportModel) {
                                Text("Import Model", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = { showOemGuide = true }) {
                                Text("OEM Guide", style = MaterialTheme.typography.labelSmall)
                            }
                            if (isDebuggable) {
                                OutlinedButton(onClick = onOpenDiagnostics) {
                                    Text("Diagnostics", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        Text(
                            text = "STT Language: $sttLanguage (tap to cycle en/hi/auto)",
                            style = MaterialTheme.typography.bodySmall,
                            color = primaryAmber,
                            modifier = Modifier.clickable {
                                val next = when (sttLanguage) {
                                    "en" -> "hi"
                                    "hi" -> "auto"
                                    else -> "en"
                                }
                                onSelectSttLanguage(next)
                            }
                        )

                        Text(
                            text = "LLM Tier: $llmTierOverride (tap to cycle auto/3B/1.5B/0.5B)",
                            style = MaterialTheme.typography.bodySmall,
                            color = primaryAmber,
                            modifier = Modifier.clickable {
                                val next = when (llmTierOverride) {
                                    "auto" -> "qwen2.5-3b"
                                    "qwen2.5-3b" -> "qwen2.5-1.5b"
                                    "qwen2.5-1.5b" -> "qwen2.5-0.5b"
                                    else -> "auto"
                                }
                                onSelectLlmTier(next)
                            }
                        )

                        Text(
                            text = "Model Engine: ${
                                when (modelStatus) {
                                    ModelStatus.Unloaded -> "Idle (Unloaded)"
                                    ModelStatus.Loading -> "Loading…"
                                    ModelStatus.Ready -> "Warm & Ready"
                                    is ModelStatus.Error -> "Error"
                                }
                            }",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = newBlockedPkgInput,
                                onValueChange = { newBlockedPkgInput = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                placeholder = { Text("Block package (e.g. com.example.pay)", style = MaterialTheme.typography.bodySmall) },
                                textStyle = MaterialTheme.typography.bodySmall
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val trimmed = newBlockedPkgInput.trim()
                                    if (trimmed.isNotEmpty()) {
                                        onAddBlockedPackage(trimmed)
                                        newBlockedPkgInput = ""
                                    }
                                }
                            ) {
                                Text("Block")
                            }
                        }

                        Text(
                            text = "Wake words: ${wakeNames.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = newWakeInput,
                                onValueChange = { newWakeInput = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                placeholder = { Text("Add wake word", style = MaterialTheme.typography.bodySmall) },
                                textStyle = MaterialTheme.typography.bodySmall
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val trimmed = newWakeInput.trim()
                                    if (trimmed.isNotEmpty()) {
                                        onAddWakeName(trimmed)
                                        newWakeInput = ""
                                    }
                                }
                            ) {
                                Text("Add")
                            }
                        }
                        if (wakeAssetMissingFor.isNotEmpty()) {
                            Text(
                                text = "Add a .onnx file to assets/wakewords/ to activate this name.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRestrictedGuide) {
        AlertDialog(
            onDismissRequest = { showRestrictedGuide = false },
            title = { Text("Android 13+ Restricted Settings") },
            text = {
                Text(
                    "If JARVIS is greyed out in Accessibility settings (sideloaded APK):\n\n" +
                        "1. Tap 'Open App Info' below.\n" +
                        "2. Tap the ⋮ menu (top-right corner).\n" +
                        "3. Tap 'Allow restricted settings' and authenticate.\n" +
                        "4. Return to Accessibility Settings and enable JARVIS."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showRestrictedGuide = false
                    onOpenAppInfoSettings()
                }) {
                    Text("Open App Info")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestrictedGuide = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showOemGuide) {
        AlertDialog(
            onDismissRequest = { showOemGuide = false },
            title = { Text("OEM Battery & Autostart Guide") },
            text = {
                Text(
                    "To keep wake-word listening reliable in the background:\n\n" +
                        "• Xiaomi (MIUI/HyperOS): App info → Autostart (ON) + Battery saver → No restrictions.\n" +
                        "• Oppo / Realme (ColorOS): App info → Battery usage → Allow background activity + Auto launch.\n" +
                        "• Vivo / iQOO (FuntouchOS): Settings → Battery → High background power consumption → Allow JARVIS.\n" +
                        "• Samsung (One UI): App info → Battery → Unrestricted.\n" +
                        "• OnePlus (OxygenOS): App info → Battery usage → Allow foreground & background activity."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showOemGuide = false
                    onOpenBatterySettings()
                }) {
                    Text("Battery Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showOemGuide = false }) {
                    Text("Close")
                }
            }
        )
    }
}

private fun stateLabel(state: SessionState): String = when (state) {
    SessionState.Idle -> "Idle"
    SessionState.Listening -> "Listening"
    SessionState.Transcribing -> "Transcribing"
    SessionState.Thinking -> "Thinking"
    SessionState.Confirming -> "Confirming"
    SessionState.Acting -> "Acting"
    SessionState.Speaking -> "Speaking"
    is SessionState.Error -> "Error"
}
