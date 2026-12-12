package com.jarvis.assistant.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.accessibility.DispatchListener
import com.jarvis.assistant.engine.ModelInstallProgress
import com.jarvis.assistant.engine.ModelRole
import com.jarvis.assistant.engine.ModelVerifyResult
import com.jarvis.assistant.engine.SttModelTier
import com.jarvis.assistant.engine.ToolCall
import com.jarvis.assistant.error.DiagnosticsStore
import com.jarvis.assistant.session.SessionEffect
import com.jarvis.assistant.session.SessionState
import com.jarvis.assistant.session.SessionTrigger
import com.jarvis.assistant.session.SessionViewModel
import com.jarvis.assistant.ui.session.SessionScreen
import com.jarvis.assistant.wake.WakeStatus
import com.jarvis.assistant.wake.WakeWordBus
import com.jarvis.assistant.wake.WakeWordService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: SessionViewModel by viewModels()

    @Volatile
    private var launchedFromWake: Boolean = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchedFromWake = intent.getBooleanExtra(EXTRA_FROM_WAKE, false)
        if (intent.action == Intent.ACTION_ASSIST) {
            (application as JarvisApp).graph.orchestrator.startSession(SessionTrigger.PushToTalk)
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as JarvisApp
        app.uiVisible = true
        val prefs = app.graph.prefs
        if (prefs.wakeServiceEnabled && !WakeWordService.isRunning) {
            if (prefs.wakeWasRunning) {
                WakeWordBus.setStatus(WakeStatus.KilledBySystem)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                WakeWordService.start(this)
            }
        }
    }

    override fun onStop() {
        (application as JarvisApp).uiVisible = false
        super.onStop()
    }

    override fun onDestroy() {
        (application as JarvisApp).graph.taskNotifier.cancelAll()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        launchedFromWake = intent?.getBooleanExtra(EXTRA_FROM_WAKE, false) == true

        val app = application as JarvisApp
        val graph = app.graph
        val prefs = graph.prefs
        val permRepo = graph.permissionRepo
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

        if (intent?.action == Intent.ACTION_ASSIST) {
            graph.orchestrator.startSession(SessionTrigger.PushToTalk)
        }

        setContent {
            val context = LocalContext.current
            val lifecycleOwner = LocalLifecycleOwner.current
            val uiScope = rememberCoroutineScope()

            var wakeServiceEnabled by remember { mutableStateOf(prefs.wakeServiceEnabled) }
            var startOnBootEnabled by remember { mutableStateOf(prefs.startOnBootEnabled) }
            var showAlwaysListeningPrompt by remember {
                mutableStateOf(
                    prefs.onboardingCompleted && !prefs.alwaysListeningPromptShown && !prefs.wakeServiceEnabled
                )
            }
            var testVoiceResult by remember { mutableStateOf<String?>(null) }
            var wakeNames by remember { mutableStateOf(prefs.wakeNames.sorted()) }
            var blockedCount by remember { mutableStateOf(prefs.secureBlocklist.size) }
            var sttLanguage by remember { mutableStateOf(prefs.sttLanguage) }
            var llmTierOverride by remember { mutableStateOf(prefs.llmModelTier) }
            var idleUnloadSec by remember { mutableStateOf(prefs.warmIdleTimeoutMs / 1000L) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            var showOnboarding by rememberSaveable { mutableStateOf(!prefs.onboardingCompleted) }
            var hasMultilingualStt by remember {
                mutableStateOf(checkMultilingualStt(graph.modelStore))
            }
            var quickReplyText by remember { mutableStateOf("") }
            var wakeAssetMissingFor by remember {
                mutableStateOf(computeMissingWakeAssets(context, wakeNames))
            }
            var showDiagnostics by rememberSaveable { mutableStateOf(false) }

            val reducedMotion = remember {
                try {
                    Settings.Global.getFloat(
                        context.contentResolver,
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f
                    ) == 0f
                } catch (_: Throwable) {
                    false
                }
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        permRepo.refresh()
                        uiScope.launch {
                            graph.modelStore.refreshReadiness()
                            hasMultilingualStt = checkMultilingualStt(graph.modelStore)
                            if (!hasMultilingualStt && prefs.sttLanguage != "en") {
                                prefs.sttLanguage = "en"
                                sttLanguage = "en"
                            }
                        }
                        wakeServiceEnabled = prefs.wakeServiceEnabled
                        startOnBootEnabled = prefs.startOnBootEnabled
                        val currentNames = prefs.wakeNames.sorted()
                        wakeNames = currentNames
                        blockedCount = prefs.secureBlocklist.size
                        sttLanguage = prefs.sttLanguage
                        llmTierOverride = prefs.llmModelTier
                        idleUnloadSec = prefs.warmIdleTimeoutMs / 1000L
                        hapticsEnabled = prefs.hapticsEnabled
                        themeMode = prefs.themeMode
                        wakeAssetMissingFor = computeMissingWakeAssets(context, currentNames)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            val settingsReturnLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) {
                permRepo.refresh()
            }

            val micLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) {
                permRepo.refresh()
            }

            val notifLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) {
                permRepo.refresh()
                if (ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    prefs.wakeServiceEnabled = true
                    wakeServiceEnabled = true
                    WakeWordService.start(context)
                }
            }

            val toggleMicAndNotifLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                permRepo.refresh()
                if (granted) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        prefs.wakeServiceEnabled = true
                        wakeServiceEnabled = true
                        WakeWordService.start(context)
                    }
                }
            }

            val importModelLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri != null) {
                    val (fileName, sizeBytes) = queryUriMetadata(context, uri)
                    uiScope.launch {
                        graph.modelStore.importFromUri(uri, fileName, sizeBytes)
                        permRepo.refresh()
                    }
                }
            }

            LaunchedEffect(Unit) {
                viewModel.effects.collect { effect ->
                    when (effect) {
                        SessionEffect.MoveAppToBack -> moveTaskToBack(true)
                        SessionEffect.FinishLaunchedUi -> {
                            if (launchedFromWake) {
                                launchedFromWake = false
                                finishAndRemoveTask()
                            }
                        }
                    }
                }
            }

            val state by viewModel.state.collectAsStateWithLifecycle()
            val liveTranscript by viewModel.liveTranscript.collectAsStateWithLifecycle()
            val lastReply by viewModel.lastReply.collectAsStateWithLifecycle()
            val amplitude by viewModel.amplitude.collectAsStateWithLifecycle()
            val chatBubbles by viewModel.chatBubbles.collectAsStateWithLifecycle()
            val timeline by viewModel.timeline.collectAsStateWithLifecycle()
            val wakeStatus by WakeWordBus.status.collectAsStateWithLifecycle()
            val wakeStatusReason by WakeWordBus.statusReason.collectAsStateWithLifecycle()
            val permState by permRepo.state.collectAsStateWithLifecycle()
            val installerProgress by graph.installer.progress.collectAsStateWithLifecycle()
            val storeProgress by graph.modelStore.progress.collectAsStateWithLifecycle()
            val modelStatus by graph.warmModelManager.status.collectAsStateWithLifecycle()
            val diagErrors by DiagnosticsStore.errors.collectAsStateWithLifecycle()
            val diagLatency by DiagnosticsStore.latency.collectAsStateWithLifecycle()

            val combinedProgress: ModelInstallProgress = when {
                storeProgress.isBusy -> storeProgress
                installerProgress.isBusy -> installerProgress
                storeProgress.errorText != null -> storeProgress
                else -> installerProgress
            }

            JarvisTheme(themeMode = themeMode) {
                if (showDiagnostics && isDebuggable) {
                    DiagnosticsScreen(
                        permState = permState,
                        modelStatus = modelStatus,
                        memory = graph.deviceProfile.memorySnapshot(),
                        bigCores = graph.deviceProfile.bigCoreCount(),
                        latency = diagLatency,
                        errors = diagErrors,
                        wakeStatus = wakeStatus,
                        onClearErrors = { DiagnosticsStore.clear() },
                        onClose = { showDiagnostics = false }
                    )
                } else if (showOnboarding && state is SessionState.Idle) {
                    OnboardingScreen(
                        permState = permState,
                        onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                micLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onOpenAccessibilitySettings = {
                            settingsReturnLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                        onOpenAppInfoSettings = {
                            settingsReturnLauncher.launch(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", packageName, null)
                                )
                            )
                        },
                        onOpenOverlaySettings = {
                            settingsReturnLauncher.launch(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        },
                        onOpenBatterySettings = {
                            val reqIntent = Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:$packageName")
                            )
                            try {
                                settingsReturnLauncher.launch(reqIntent)
                            } catch (_: Throwable) {
                                settingsReturnLauncher.launch(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                )
                            }
                        },
                        onImportModel = { importModelLauncher.launch(arrayOf("*/*")) },
                        onFinish = {
                            prefs.onboardingCompleted = true
                            showOnboarding = false
                        }
                    )
                } else if (state is SessionState.Idle) {
                    DashboardScreen(
                        state = state,
                        liveTranscript = liveTranscript,
                        lastReply = lastReply.ifBlank { quickReplyText },
                        permState = permState,
                        modelProgress = combinedProgress,
                        modelStatus = modelStatus,
                        wakeStatus = wakeStatus,
                        wakeStatusReason = wakeStatusReason,
                        wakeServiceEnabled = wakeServiceEnabled,
                        startOnBootEnabled = startOnBootEnabled,
                        showAlwaysListeningPrompt = showAlwaysListeningPrompt,
                        testVoiceResult = testVoiceResult,
                        blockedCount = blockedCount,
                        wakeNames = wakeNames,
                        primaryWakeName = prefs.primaryWakeName,
                        sttLanguage = sttLanguage,
                        hasMultilingualStt = hasMultilingualStt,
                        llmTierOverride = llmTierOverride,
                        idleUnloadSec = idleUnloadSec,
                        hapticsEnabled = hapticsEnabled,
                        themeMode = themeMode,
                        isDebuggable = isDebuggable,
                        onToggleWake = { enabled ->
                            if (enabled) {
                                if (ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    toggleMicAndNotifLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    prefs.wakeServiceEnabled = true
                                    wakeServiceEnabled = true
                                    WakeWordService.start(context)
                                }
                            } else {
                                prefs.wakeServiceEnabled = false
                                wakeServiceEnabled = false
                                WakeWordService.stop(context)
                            }
                        },
                        onDismissAlwaysListeningPrompt = { enable ->
                            prefs.alwaysListeningPromptShown = true
                            showAlwaysListeningPrompt = false
                            if (enable) {
                                if (ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    toggleMicAndNotifLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    prefs.wakeServiceEnabled = true
                                    wakeServiceEnabled = true
                                    WakeWordService.start(context)
                                }
                            }
                        },
                        onToggleStartOnBoot = { enabled ->
                            prefs.startOnBootEnabled = enabled
                            startOnBootEnabled = enabled
                        },
                        onTestVoice = {
                            testVoiceResult = "Testing voice…"
                            uiScope.launch(Dispatchers.Default) {
                                val (_, msg) = graph.tts.selfTest()
                                testVoiceResult = msg
                            }
                        },
                        onRequestDefaultAssistant = {
                            try {
                                val rm = getSystemService(RoleManager::class.java)
                                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                                    !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                                ) {
                                    settingsReturnLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
                                } else {
                                    settingsReturnLauncher.launch(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                                }
                            } catch (_: Throwable) {
                                settingsReturnLauncher.launch(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                            }
                        },
                        onPushToTalk = viewModel::onPushToTalk,
                        onQuickCommand = { cmd ->
                            val call = graph.fastPathRouter.route(cmd)
                            if (call != null) {
                                uiScope.launch(Dispatchers.Default) {
                                    val res = graph.dispatcher.dispatchTool(
                                        call = call,
                                        listener = object : DispatchListener {
                                            override fun onConfirming() {}
                                            override fun onActing(call: ToolCall) {}
                                        }
                                    )
                                    quickReplyText = res.spoken
                                }
                            }
                        },
                        onRequestMic = {
                            if (!permState.microphone) {
                                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                settingsReturnLauncher.launch(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", packageName, null)
                                    )
                                )
                            }
                        },
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permState.notifications) {
                                micLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                settingsReturnLauncher.launch(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                                    }
                                )
                            }
                        },
                        onOpenAccessibilitySettings = {
                            settingsReturnLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                        onOpenAppInfoSettings = {
                            settingsReturnLauncher.launch(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", packageName, null)
                                )
                            )
                        },
                        onOpenBatterySettings = {
                            val reqIntent = Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:$packageName")
                            )
                            try {
                                settingsReturnLauncher.launch(reqIntent)
                            } catch (_: Throwable) {
                                settingsReturnLauncher.launch(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                )
                            }
                        },
                        onOpenOverlaySettings = {
                            settingsReturnLauncher.launch(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        },
                        onOpenWriteSettings = {
                            settingsReturnLauncher.launch(
                                Intent(
                                    Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        },
                        onOpenDndSettings = {
                            settingsReturnLauncher.launch(
                                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                            )
                        },
                        onOpenAllFilesSettings = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                            try {
                                settingsReturnLauncher.launch(intent)
                            } catch (_: Throwable) {
                                settingsReturnLauncher.launch(
                                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                )
                            }
                        },
                        onImportModel = {
                            importModelLauncher.launch(arrayOf("*/*"))
                        },
                        onSelectSttLanguage = { lang ->
                            prefs.sttLanguage = lang
                            sttLanguage = lang
                        },
                        onSelectLlmTier = { tier ->
                            prefs.llmModelTier = tier
                            llmTierOverride = tier
                        },
                        onCycleIdleUnload = {
                            val nextSec = when (idleUnloadSec) {
                                60L -> 90L
                                90L -> 180L
                                else -> 60L
                            }
                            prefs.warmIdleTimeoutMs = nextSec * 1000L
                            idleUnloadSec = nextSec
                        },
                        onToggleHaptics = { enabled ->
                            prefs.hapticsEnabled = enabled
                            hapticsEnabled = enabled
                        },
                        onCycleTheme = {
                            val next = when (themeMode) {
                                "dark" -> "light"
                                "light" -> "system"
                                else -> "dark"
                            }
                            prefs.themeMode = next
                            themeMode = next
                        },
                        onAddBlockedPackage = { pkg ->
                            val updated = prefs.secureBlocklist.toMutableSet().apply { add(pkg) }
                            prefs.secureBlocklist = updated
                            blockedCount = updated.size
                        },
                        onAddWakeName = { raw ->
                            val titleCased = toTitleCase(raw)
                            if (titleCased.isNotEmpty()) {
                                val updated = prefs.wakeNames.toMutableSet().apply { add(titleCased) }
                                prefs.wakeNames = updated
                                val sorted = updated.sorted()
                                wakeNames = sorted
                                wakeAssetMissingFor = computeMissingWakeAssets(context, sorted)
                            }
                        },
                        onOpenOnboarding = { showOnboarding = true },
                        onOpenDiagnostics = { showDiagnostics = true },
                        wakeAssetMissingFor = wakeAssetMissingFor
                    )
                } else {
                    SessionScreen(
                        state = state,
                        amplitude = amplitude,
                        chatBubbles = chatBubbles,
                        timeline = timeline,
                        hapticsEnabled = hapticsEnabled,
                        reducedMotion = reducedMotion,
                        onCancel = viewModel::onCancel
                    )
                }
            }
        }
    }

    private fun checkMultilingualStt(store: com.jarvis.assistant.engine.ModelStore): Boolean {
        return store.verifyFile(SttModelTier.BASE_Q5_1.defaultFileName, ModelRole.STT) is ModelVerifyResult.Valid ||
            store.verifyFile(SttModelTier.SMALL_Q5_1.defaultFileName, ModelRole.STT) is ModelVerifyResult.Valid
    }

    private fun queryUriMetadata(context: Context, uri: Uri): Pair<String, Long> {
        var name = "imported_model.gguf"
        var size = -1L
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return name to size
    }

    private fun computeMissingWakeAssets(context: Context, names: List<String>): Set<String> {
        val assetFiles = try {
            context.assets.list("wakewords")?.toSet().orEmpty()
        } catch (_: Exception) {
            emptySet()
        }
        return names.filter { name ->
            val file = "${WakeWordService.toSnakeCase(name)}.onnx"
            file !in assetFiles
        }.toSet()
    }

    private fun toTitleCase(raw: String): String {
        return raw.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word ->
                word.lowercase(Locale.US).replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                }
            }
    }

    companion object {
        const val EXTRA_FROM_WAKE = "from_wake"
    }
}
