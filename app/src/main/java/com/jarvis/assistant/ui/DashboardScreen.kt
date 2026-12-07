package com.jarvis.assistant.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.engine.ModelInstallProgress
import com.jarvis.assistant.engine.ModelStatus
import com.jarvis.assistant.permissions.PermissionState
import com.jarvis.assistant.session.SessionState
import com.jarvis.assistant.wake.WakeStatus

@OptIn(ExperimentalMaterial3Api::class)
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
    hasMultilingualStt: Boolean,
    llmTierOverride: String,
    idleUnloadSec: Long,
    hapticsEnabled: Boolean,
    themeMode: String,
    isDebuggable: Boolean,
    onToggleWake: (Boolean) -> Unit,
    onPushToTalk: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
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
    onCycleIdleUnload: () -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onCycleTheme: () -> Unit,
    onAddBlockedPackage: (String) -> Unit,
    onAddWakeName: (String) -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    wakeAssetMissingFor: Set<String>,
    modifier: Modifier = Modifier
) {
    var safetyExpanded by rememberSaveable { mutableStateOf(false) }
    var showOemGuide by rememberSaveable { mutableStateOf(false) }
    var showRestrictedGuide by rememberSaveable { mutableStateOf(false) }
    var showCapabilitiesSheet by rememberSaveable { mutableStateOf(false) }
    var newWakeInput by remember { mutableStateOf("") }
    var newBlockedPkgInput by remember { mutableStateOf("") }

    val haptic = LocalHapticFeedback.current
    val primaryAmber = MaterialTheme.colorScheme.primary
    val isIdle = state is SessionState.Idle
    val isPreparingModels = modelProgress.isBusy
    val talkEnabled = (!isIdle) || (permState.modelsReady && !isPreparingModels)

    val pttInteractionSource = remember { MutableInteractionSource() }
    val pttPressed by pttInteractionSource.collectIsPressedAsState()
    val pttScale = if (pttPressed && talkEnabled) 0.96f else 1f

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Zone: Wake strip + Live 6-pill Status Card
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                "Wake: '$primaryWakeName'"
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
                        .padding(horizontal = 16.dp, vertical = 8.dp),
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
                        onCheckedChange = onToggleWake,
                        modifier = Modifier.semantics { contentDescription = "Toggle wake word service" }
                    )
                }
            }

            // Live Status Card (Accessibility, Mic, Notifications, Overlay, Battery, Models)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill(
                        label = "A11y",
                        color = when {
                            permState.accessibilityConnected -> JarvisTokens.StatusGreen
                            permState.accessibilityEnabledButNotConnected -> JarvisTokens.StatusAmber
                            else -> JarvisTokens.StatusRed
                        },
                        onClick = onOpenAccessibilitySettings
                    )
                    StatusPill(
                        label = "Mic",
                        color = if (permState.microphone) JarvisTokens.StatusGreen else JarvisTokens.StatusRed,
                        onClick = onRequestMic
                    )
                    StatusPill(
                        label = "Notif",
                        color = if (permState.notifications) JarvisTokens.StatusGreen else JarvisTokens.StatusAmber,
                        onClick = onRequestNotifications
                    )
                    StatusPill(
                        label = "Overlay",
                        color = if (permState.overlay) JarvisTokens.StatusGreen else JarvisTokens.StatusAmber,
                        onClick = onOpenOverlaySettings
                    )
                    StatusPill(
                        label = "Battery",
                        color = if (permState.batteryOptimizationExempt) JarvisTokens.StatusGreen else JarvisTokens.StatusAmber,
                        onClick = onOpenBatterySettings
                    )
                    StatusPill(
                        label = "Models",
                        color = when {
                            permState.modelsReady -> JarvisTokens.StatusGreen
                            isPreparingModels -> JarvisTokens.StatusAmber
                            else -> JarvisTokens.StatusRed
                        },
                        onClick = onImportModel
                    )
                }
            }
        }

        // Centre Zone: TALK control + Last command + Quick chips
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (isPreparingModels) {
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
            } else if (lastReply.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(0.92f)
                ) {
                    Text(
                        text = lastReply,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            val borderColor = if (talkEnabled) primaryAmber else Color(0xFF55555C)
            Surface(
                modifier = Modifier
                    .size(164.dp)
                    .scale(pttScale)
                    .semantics { contentDescription = "Talk to JARVIS" },
                shape = CircleShape,
                color = if (isIdle) MaterialTheme.colorScheme.surface else primaryAmber.copy(alpha = 0.18f),
                border = BorderStroke(4.dp, borderColor),
                interactionSource = pttInteractionSource,
                enabled = talkEnabled,
                onClick = {
                    if (hapticsEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    if (!permState.microphone) {
                        onRequestMic()
                    } else {
                        onPushToTalk()
                    }
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = when {
                                isPreparingModels -> "${modelProgress.percent}%"
                                !permState.modelsReady -> "NO MODEL"
                                isIdle -> "TALK"
                                else -> "STOP"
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
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (!permState.modelsReady && !isPreparingModels) {
                OutlinedButton(
                    onClick = onImportModel,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Import model (.gguf / .bin)")
                }
            } else {
                // Quick-command chips + "What can I say?"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Torch on", "Battery?", "What's on screen?", "Open Chrome").forEach { chip ->
                        AssistChip(
                            onClick = { onQuickCommand(chip) },
                            label = { Text(chip, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                TextButton(
                    onClick = { showCapabilitiesSheet = true },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("What can I say?")
                }
            }
        }

        // Bottom Zone: Access, Safety & Settings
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
                        .heightIn(min = 48.dp)
                        .clickable { safetyExpanded = !safetyExpanded }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (safetyExpanded) "▾ Access, Safety & Settings" else "▸ Access, Safety & Settings",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Blocked: $blockedCount",
                        style = MaterialTheme.typography.bodySmall,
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
                            permState.accessibilityConnected -> "Accessibility Service: Connected ✓"
                            permState.accessibilityEnabledButNotConnected ->
                                "Accessibility: Enabled in Settings, NOT connected (tap to toggle off/on)"
                            else -> "Accessibility Service: Not enabled (tap to enable)"
                        }
                        Text(
                            text = a11yText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (permState.accessibilityConnected) MaterialTheme.colorScheme.onSurfaceVariant else primaryAmber,
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clickable { onOpenAccessibilitySettings() }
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
                            OutlinedButton(onClick = onOpenOnboarding) {
                                Text("Setup Wizard", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        if (isDebuggable) {
                            OutlinedButton(onClick = onOpenDiagnostics) {
                                Text("Diagnostics (In-Memory)", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        val langLabel = if (hasMultilingualStt) {
                            "STT Language: $sttLanguage (tap to cycle en/hi/auto)"
                        } else {
                            "STT Language: en (push ggml-base-q5_1.bin for Hindi/Hinglish)"
                        }
                        Text(
                            text = langLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasMultilingualStt) primaryAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable(enabled = hasMultilingualStt) {
                                val next = when (sttLanguage) {
                                    "en" -> "hi"
                                    "hi" -> "auto"
                                    else -> "en"
                                }
                                onSelectSttLanguage(next)
                            }
                        )

                        Text(
                            text = "LLM Tier: $llmTierOverride (tap to cycle auto/0.5B/1.5B/3B)",
                            style = MaterialTheme.typography.bodySmall,
                            color = primaryAmber,
                            modifier = Modifier.clickable {
                                val next = when (llmTierOverride) {
                                    "auto" -> "qwen2.5-0.5b"
                                    "qwen2.5-0.5b" -> "qwen2.5-1.5b"
                                    "qwen2.5-1.5b" -> "qwen2.5-3b"
                                    else -> "auto"
                                }
                                onSelectLlmTier(next)
                            }
                        )

                        Text(
                            text = "Idle model unload: ${idleUnloadSec}s (tap to cycle) | Theme: $themeMode (tap)",
                            style = MaterialTheme.typography.bodySmall,
                            color = primaryAmber,
                            modifier = Modifier.clickable { onCycleIdleUnload() }
                        )
                        Text(
                            text = "Theme: $themeMode (tap to cycle dark/light/system)",
                            style = MaterialTheme.typography.bodySmall,
                            color = primaryAmber,
                            modifier = Modifier.clickable { onCycleTheme() }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Haptic feedback", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = hapticsEnabled, onCheckedChange = onToggleHaptics)
                        }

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
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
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
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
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

    if (showCapabilitiesSheet) {
        ModalBottomSheet(onDismissRequest = { showCapabilitiesSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("What can I say?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                CapabilityGroup("UI & Navigation", "Go back • Go home • Recents • Screenshot • Lock screen • Scroll down • Tap Submit • Type hello • What's on my screen?")
                CapabilityGroup("Apps & Settings", "Open Chrome • Open Wi-Fi settings • Open Bluetooth settings")
                CapabilityGroup("Calls & Messaging", "Call Ravi • Dial 9876543210 • Answer call • End call • Send SMS to Ravi saying I'm on my way • WhatsApp to Ravi saying Hi")
                CapabilityGroup("Files & Docs (txt, md, csv, pdf)", "Create file notes.txt with ... • Rename notes.txt to plan.txt • Delete file notes.txt • List files")
                CapabilityGroup("System & Media", "Turn on the torch • Volume 50 • Brightness 80 • DND on • Vibrate mode • Set alarm 7:30 AM • Set timer 5 minutes • Battery? • Time? • Play/Pause/Next")
                Spacer(modifier = Modifier.height(16.dp))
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
                        "• Realme / Oppo (Realme UI / ColorOS): App Info → Battery usage → Allow background activity + Enable Auto-launch + Lock JARVIS in Recents + App Info → ⋮ → Allow restricted settings.\n" +
                        "• Xiaomi (MIUI/HyperOS): App info → Autostart (ON) + Battery saver → No restrictions.\n" +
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

@Composable
private fun StatusPill(
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.6f)),
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "$label status" }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun CapabilityGroup(title: String, examples: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(examples, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
