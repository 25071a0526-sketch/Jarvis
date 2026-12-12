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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    state: SessionState,
    liveTranscript: String,
    lastReply: String,
    permState: PermissionState,
    modelProgress: ModelInstallProgress,
    modelStatus: ModelStatus,
    wakeStatus: WakeStatus,
    wakeStatusReason: String = "",
    wakeServiceEnabled: Boolean,
    startOnBootEnabled: Boolean = false,
    showAlwaysListeningPrompt: Boolean = false,
    testVoiceResult: String? = null,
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
    onDismissAlwaysListeningPrompt: (enable: Boolean) -> Unit = {},
    onToggleStartOnBoot: (Boolean) -> Unit = {},
    onTestVoice: () -> Unit = {},
    onRequestDefaultAssistant: () -> Unit = {},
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
        // Top Zone: Real Wake Status Card + Wrapping 6-Pill Status Card with Legend
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val wakeStateLabel = when (wakeStatus) {
                WakeStatus.Active -> "Listening"
                WakeStatus.Paused -> "Paused"
                WakeStatus.Stopped -> "Stopped"
                WakeStatus.KilledBySystem -> "Killed by system"
                WakeStatus.Error -> "Unavailable"
            }
            val wakeColor = when (wakeStatus) {
                WakeStatus.Active -> JarvisTokens.StatusGreen
                WakeStatus.Paused -> JarvisTokens.StatusAmber
                WakeStatus.KilledBySystem, WakeStatus.Error -> JarvisTokens.StatusRed
                WakeStatus.Stopped -> Color(0xFF8E8E93)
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
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = wakeStatus == WakeStatus.KilledBySystem) {
                                showOemGuide = true
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(wakeColor)
                        )
                        Column {
                            Text(
                                text = "Wake: $wakeStateLabel ('$primaryWakeName')",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = wakeStatusReason.ifBlank {
                                if (wakeStatus == WakeStatus.Active) "Listening in background" else "Tap switch to enable"
                            }
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (wakeStatus == WakeStatus.KilledBySystem) JarvisTokens.StatusRed else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Switch(
                        checked = wakeServiceEnabled,
                        onCheckedChange = onToggleWake,
                        modifier = Modifier.semantics { contentDescription = "Toggle wake word service" }
                    )
                }
            }

            // Live Status Card with FlowRow wrapping + legend
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LegendDot(JarvisTokens.StatusGreen, "Ready")
                        LegendDot(JarvisTokens.StatusAmber, "Recommended")
                        LegendDot(JarvisTokens.StatusRed, "Missing")
                    }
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
                    .size(160.dp)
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

        // Bottom Zone: Grouped Settings (Permissions, Voice, Models, Safety, About)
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
                        text = if (safetyExpanded) "▾ Settings & Controls" else "▸ Settings & Controls",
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
                            .height(380.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 1. PERMISSIONS
                        SettingsGroupHeader("Permissions")
                        SettingsActionRow(
                            icon = Icons.Default.Settings,
                            title = "Accessibility Service",
                            value = when {
                                permState.accessibilityConnected -> "Connected"
                                permState.accessibilityEnabledButNotConnected -> "Enabled, not connected"
                                else -> "Not enabled"
                            },
                            buttonLabel = if (permState.accessibilityConnected) "Open" else "Enable",
                            onClick = onOpenAccessibilitySettings
                        )
                        if (!permState.accessibilityConnected) {
                            TextButton(
                                onClick = { showRestrictedGuide = true },
                                modifier = Modifier.heightIn(min = 40.dp)
                            ) {
                                Text("Android 13+ Restricted settings guide")
                            }
                        }
                        SettingsActionRow(
                            icon = Icons.Default.Build,
                            title = "Write Settings",
                            value = if (permState.writeSettings) "Granted" else "Needed for brightness",
                            buttonLabel = if (permState.writeSettings) "Granted ✓" else "Grant",
                            onClick = onOpenWriteSettings
                        )
                        SettingsActionRow(
                            icon = Icons.Default.Notifications,
                            title = "Do Not Disturb Policy",
                            value = if (permState.notificationPolicyAccess) "Granted" else "Needed for DND/Silent",
                            buttonLabel = if (permState.notificationPolicyAccess) "Granted ✓" else "Grant",
                            onClick = onOpenDndSettings
                        )
                        SettingsActionRow(
                            icon = Icons.Default.Check,
                            title = "All Files Access",
                            value = if (permState.allFilesAccess) "Granted" else "Optional for shared docs",
                            buttonLabel = if (permState.allFilesAccess) "Granted ✓" else "Grant",
                            onClick = onOpenAllFilesSettings
                        )
                        SettingsActionRow(
                            icon = Icons.Default.Phone,
                            title = "Default Digital Assistant",
                            value = "Launch via power-button long press",
                            buttonLabel = "Configure",
                            onClick = onRequestDefaultAssistant
                        )

                        HorizontalDivider()

                        // 2. VOICE
                        SettingsGroupHeader("Voice")
                        SettingsActionRow(
                            icon = Icons.Default.PlayArrow,
                            title = "Test Voice Output",
                            value = testVoiceResult ?: "Speak a sample sentence",
                            buttonLabel = "Test voice",
                            onClick = onTestVoice
                        )
                        SettingsSwitchRow(
                            icon = Icons.Default.Refresh,
                            title = "Start on boot (opt-in)",
                            value = "Auto-start wake listener after reboot",
                            checked = startOnBootEnabled,
                            onCheckedChange = onToggleStartOnBoot
                        )
                        SettingsChevronRow(
                            icon = Icons.Default.Settings,
                            title = "Speech Language",
                            value = if (hasMultilingualStt) sttLanguage else "en (push ggml-base-q5_1.bin for Hindi/Hinglish)",
                            onClick = {
                                if (hasMultilingualStt) {
                                    val next = when (sttLanguage) {
                                        "en" -> "hi"
                                        "hi" -> "auto"
                                        else -> "en"
                                    }
                                    onSelectSttLanguage(next)
                                }
                            }
                        )
                        SettingsSwitchRow(
                            icon = Icons.Default.Settings,
                            title = "Haptic feedback",
                            value = "Vibrate on Talk / Stop",
                            checked = hapticsEnabled,
                            onCheckedChange = onToggleHaptics
                        )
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

                        HorizontalDivider()

                        // 3. MODELS
                        SettingsGroupHeader("Models")
                        SettingsChevronRow(
                            icon = Icons.Default.Build,
                            title = "Model Engine",
                            value = when (modelStatus) {
                                ModelStatus.Unloaded -> "Idle (Unloaded)"
                                ModelStatus.Loading -> "Loading…"
                                ModelStatus.Ready -> "Warm & Ready"
                                is ModelStatus.Error -> "Error: ${modelStatus.message}"
                            },
                            onClick = onImportModel
                        )
                        SettingsChevronRow(
                            icon = Icons.Default.Settings,
                            title = "LLM Tier",
                            value = llmTierOverride,
                            onClick = {
                                val next = when (llmTierOverride) {
                                    "auto" -> "qwen2.5-0.5b"
                                    "qwen2.5-0.5b" -> "qwen2.5-1.5b"
                                    "qwen2.5-1.5b" -> "qwen2.5-3b"
                                    else -> "auto"
                                }
                                onSelectLlmTier(next)
                            }
                        )
                        SettingsChevronRow(
                            icon = Icons.Default.Refresh,
                            title = "Idle LLM Unload",
                            value = "${idleUnloadSec}s",
                            onClick = onCycleIdleUnload
                        )
                        OutlinedButton(
                            onClick = onImportModel,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Import Model (.gguf / .bin)")
                        }

                        HorizontalDivider()

                        // 4. SAFETY
                        SettingsGroupHeader("Safety")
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
                        SettingsActionRow(
                            icon = Icons.Default.Lock,
                            title = "OEM Background Guide",
                            value = "Realme / Oppo / Xiaomi / Samsung",
                            buttonLabel = "View",
                            onClick = { showOemGuide = true }
                        )

                        HorizontalDivider()

                        // 5. ABOUT
                        SettingsGroupHeader("About")
                        SettingsChevronRow(
                            icon = Icons.Default.Settings,
                            title = "Theme",
                            value = themeMode,
                            onClick = onCycleTheme
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenOnboarding,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Setup Wizard", maxLines = 1)
                            }
                            if (isDebuggable) {
                                OutlinedButton(
                                    onClick = onOpenDiagnostics,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Diagnostics", maxLines = 1)
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "100% Offline • Stateless • Zero Network",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAlwaysListeningPrompt) {
        AlertDialog(
            onDismissRequest = { onDismissAlwaysListeningPrompt(false) },
            title = { Text("Enable always-listening?") },
            text = {
                Text(
                    "Allow JARVIS to listen for '$primaryWakeName' in the background so you can trigger commands hands-free."
                )
            },
            confirmButton = {
                Button(onClick = { onDismissAlwaysListeningPrompt(true) }) {
                    Text("Enable")
                }
            },
            dismissButton = {
                TextButton(onClick = { onDismissAlwaysListeningPrompt(false) }) {
                    Text("Not now")
                }
            }
        )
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
private fun SettingsGroupHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    value: String,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Text(
                    value,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(onClick = onClick, modifier = Modifier.heightIn(min = 40.dp)) {
            Text(buttonLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun SettingsChevronRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Text(
                    value,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    value: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Text(value, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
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
private fun LegendDot(color: Color, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CapabilityGroup(title: String, examples: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(examples, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
