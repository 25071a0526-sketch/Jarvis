package com.jarvis.assistant

import android.app.Application
import android.util.Log
import com.jarvis.assistant.accessibility.AccessibilityGateway
import com.jarvis.assistant.accessibility.AndroidAccessibilityGateway
import com.jarvis.assistant.accessibility.AndroidPackageRiskSource
import com.jarvis.assistant.accessibility.AppResolver
import com.jarvis.assistant.accessibility.ConsentGate
import com.jarvis.assistant.accessibility.Dispatcher
import com.jarvis.assistant.accessibility.DynamicPackageRiskSource
import com.jarvis.assistant.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.accessibility.VoiceConsentGate
import com.jarvis.assistant.audio.AudioFocusHelper
import com.jarvis.assistant.audio.AudioRecorder
import com.jarvis.assistant.data.Prefs
import com.jarvis.assistant.engine.DeterministicFastPathRouter
import com.jarvis.assistant.engine.DeviceProfile
import com.jarvis.assistant.engine.FastPathRouter
import com.jarvis.assistant.engine.GrammarRegistry
import com.jarvis.assistant.engine.LlamaCppEngine
import com.jarvis.assistant.engine.LlmEngine
import com.jarvis.assistant.engine.ModelInstaller
import com.jarvis.assistant.engine.ModelMissingException
import com.jarvis.assistant.engine.ModelStore
import com.jarvis.assistant.engine.SherpaPiperTtsEngine
import com.jarvis.assistant.engine.TtsEngine
import com.jarvis.assistant.engine.WarmModelManager
import com.jarvis.assistant.engine.WhisperCppEngine
import com.jarvis.assistant.engine.WhisperEngine
import com.jarvis.assistant.error.CrashHandler
import com.jarvis.assistant.error.DiagnosticsStore
import com.jarvis.assistant.error.ErrorReporter
import com.jarvis.assistant.notify.TaskNotifier
import com.jarvis.assistant.permissions.PermissionStateRepository
import com.jarvis.assistant.session.SessionOrchestrator
import com.jarvis.assistant.session.SessionTimeouts
import com.jarvis.assistant.session.SessionTrigger
import com.jarvis.assistant.tools.CommsTools
import com.jarvis.assistant.tools.CommsToolsApi
import com.jarvis.assistant.tools.FileTools
import com.jarvis.assistant.tools.FileToolsApi
import com.jarvis.assistant.tools.SessionFileMemory
import com.jarvis.assistant.tools.SystemTools
import com.jarvis.assistant.wake.WakeWordBus
import com.jarvis.llama.LlamaNative
import com.jarvis.whisper.WhisperNative
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class JarvisApp : Application() {
    lateinit var graph: AppGraph
        private set

    @Volatile
    var uiVisible: Boolean = false

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this) { uiVisible }

        CrashHandler.install(this) {
            graph.orchestrator.killSwitch()
        }

        JarvisAccessibilityService.onVolumeDownKillSwitch = {
            graph.orchestrator.killSwitch()
        }

        graph.appScope.launch(Dispatchers.IO) {
            try {
                val buildInfo = "${LlamaNative().nativeBuildInfo()} | ${WhisperNative().nativeBuildInfo()}"
                DiagnosticsStore.setNativeBuildInfo(buildInfo)
                Log.i("JARVIS", "native=$buildInfo")
            } catch (t: Throwable) {
                ErrorReporter.e("E00_NATIVE_LOAD", t)
            }
            try {
                graph.installer.ensureInstalled()
            } catch (e: ModelMissingException) {
                ErrorReporter.e("E03_ASSETS_MISSING", e)
            }
            graph.modelStore.refreshReadiness()
        }

        graph.appScope.launch(Dispatchers.Default) {
            WakeWordBus.events.collect {
                graph.orchestrator.startSession(SessionTrigger.WakeWord)
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::graph.isInitialized) {
            graph.warmModelManager.onTrimMemory(level)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::graph.isInitialized) {
            graph.warmModelManager.onLowMemory()
        }
    }
}

class AppGraph(
    context: ContextCompatWrapper,
    private val uiVisibleProvider: () -> Boolean = { false }
) {
    constructor(
        context: android.content.Context,
        uiVisibleProvider: () -> Boolean = { false }
    ) : this(ContextCompatWrapper(context.applicationContext), uiVisibleProvider)

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val prefs: Prefs by lazy { Prefs(context.appContext) }
    val installer: ModelInstaller by lazy { ModelInstaller(context.appContext) }
    val modelStore: ModelStore by lazy { ModelStore(context.appContext) }
    val deviceProfile: DeviceProfile by lazy { DeviceProfile(context.appContext) }
    val grammarRegistry: GrammarRegistry by lazy { GrammarRegistry() }
    val fastPathRouter: FastPathRouter by lazy { DeterministicFastPathRouter() }
    val audioFocusHelper: AudioFocusHelper by lazy { AudioFocusHelper(context.appContext) }
    val recorder: AudioRecorder by lazy { AudioRecorder(context.appContext, audioFocusHelper) }
    val whisper: WhisperEngine by lazy {
        WhisperCppEngine(context.appContext, modelStore, prefs, deviceProfile)
    }
    val llm: LlmEngine by lazy {
        LlamaCppEngine(context.appContext, modelStore, prefs, deviceProfile, grammarRegistry)
    }
    val tts: TtsEngine by lazy { SherpaPiperTtsEngine(context.appContext, installer) }
    val warmModelManager: WarmModelManager by lazy {
        WarmModelManager(
            whisper = whisper,
            llm = llm,
            tts = tts,
            scope = appScope,
            idleTimeoutMsProvider = { prefs.warmIdleTimeoutMs },
            keepSttAndTtsWarmProvider = { prefs.wakeServiceEnabled }
        )
    }

    val allModelsReadyFlow: StateFlow<Boolean> by lazy {
        combine(installer.isReady, modelStore.modelsReady) { assetsOk, storeOk ->
            assetsOk && storeOk
        }.stateIn(appScope, SharingStarted.Eagerly, false)
    }

    val permissionRepo: PermissionStateRepository by lazy {
        PermissionStateRepository(
            context = context.appContext,
            modelsReadyFlow = allModelsReadyFlow,
            scope = appScope
        )
    }

    val timeouts: SessionTimeouts = SessionTimeouts()
    val gateway: AccessibilityGateway by lazy { AndroidAccessibilityGateway(context.appContext) }
    val appResolver: AppResolver by lazy { AppResolver(context.appContext) }
    val riskSource: DynamicPackageRiskSource by lazy { AndroidPackageRiskSource(context.appContext) }
    val systemTools: SystemTools by lazy { SystemTools(context.appContext, gateway) }
    val commsTools: CommsToolsApi by lazy { CommsTools(context.appContext, gateway) }
    val fileTools: FileToolsApi by lazy { FileTools(context.appContext) }
    val sessionFileMemory: SessionFileMemory by lazy { SessionFileMemory() }
    val taskNotifier: TaskNotifier by lazy { TaskNotifier(context.appContext) }
    val consentGate: ConsentGate by lazy {
        VoiceConsentGate(
            gateway = gateway,
            recorder = recorder,
            whisper = whisper,
            tts = tts,
            timeouts = timeouts
        )
    }
    val dispatcher: Dispatcher by lazy {
        Dispatcher(
            gateway = gateway,
            consentGate = consentGate,
            appResolver = appResolver,
            prefs = prefs,
            ownPackage = context.appContext.packageName,
            timeouts = timeouts,
            systemTools = systemTools,
            riskSource = riskSource,
            commsTools = commsTools,
            fileTools = fileTools,
            sessionFileMemory = sessionFileMemory
        )
    }
    val orchestrator: SessionOrchestrator by lazy {
        SessionOrchestrator(
            context = context.appContext,
            prefs = prefs,
            recorder = recorder,
            whisper = whisper,
            llm = llm,
            tts = tts,
            scope = appScope,
            timeouts = timeouts,
            dispatcher = dispatcher,
            gateway = gateway,
            uiVisibleProvider = uiVisibleProvider,
            taskNotifier = taskNotifier,
            warmModelManager = warmModelManager,
            fastPathRouter = fastPathRouter,
            audioFocusHelper = audioFocusHelper,
            deviceProfile = deviceProfile
        )
    }
}

class ContextCompatWrapper(val appContext: android.content.Context)
