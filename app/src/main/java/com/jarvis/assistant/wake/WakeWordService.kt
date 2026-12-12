package com.jarvis.assistant.wake

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.data.Prefs
import com.jarvis.assistant.engine.DeviceProfile
import com.jarvis.assistant.error.ErrorReporter
import com.jarvis.assistant.session.SessionState
import com.rementia.openwakeword.lib.ParallelWakeWordEngine
import com.rementia.openwakeword.lib.model.DetectionMode
import com.rementia.openwakeword.lib.model.WakeWordModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

class WakeWordService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engineLock = Any()

    @Volatile
    private var engine: ParallelWakeWordEngine? = null

    @Volatile
    private var detectionJob: Job? = null

    @Volatile
    private var stateObserverJob: Job? = null

    private var activeModels: List<DiscoveredModel> = emptyList()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_JARVIS) {
            (application as JarvisApp).graph.orchestrator.killSwitch()
            if (!isRunning) {
                stopSelf()
                return START_NOT_STICKY
            }
            return START_STICKY
        }

        if (intent?.action == ACTION_USER_STOP_SERVICE) {
            (application as JarvisApp).graph.prefs.wakeWasRunning = false
            WakeWordBus.setStatus(WakeStatus.Stopped)
            stopSelf()
            return START_NOT_STICKY
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            WakeWordBus.setStatus(WakeStatus.Error)
            stopSelf()
            return START_NOT_STICKY
        }

        val prefs = (application as JarvisApp).graph.prefs
        ensureNotificationChannel()
        val notification = buildNotification(prefs.primaryWakeName)

        try {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } catch (e: SecurityException) {
            ErrorReporter.e("E19_WAKE_START", e)
            prefs.wakeServiceEnabled = false
            WakeWordBus.setStatus(WakeStatus.Error)
            stopSelf()
            return START_NOT_STICKY
        } catch (e: RuntimeException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                ErrorReporter.e("E19_WAKE_START", e)
                prefs.wakeServiceEnabled = false
                WakeWordBus.setStatus(WakeStatus.Error)
                stopSelf()
                return START_NOT_STICKY
            }
            throw e
        }

        isRunning = true
        prefs.wakeWasRunning = true

        val discovered = discoverAndCopyModels(prefs)
        if (discovered.isEmpty()) {
            WakeWordBus.setStatus(WakeStatus.Error, "Wake-word ONNX assets missing")
            stopSelf()
            return START_NOT_STICKY
        }

        activeModels = discovered
        startWakeEngine()
        observeOrchestratorIdle()

        // Pre-warm Whisper + TTS (never LLM) when wake service is active and RAM permits.
        val graph = (application as JarvisApp).graph
        serviceScope.launch(Dispatchers.IO) {
            try {
                val mem = graph.deviceProfile.memorySnapshot()
                if (DeviceProfile.hasEnoughMemoryToStart(mem.availRamMb, mem.lowMemory)) {
                    graph.warmModelManager.ensureSttAndTtsLoaded()
                }
            } catch (_: Throwable) {
            }
        }

        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as JarvisApp
        val prefs = app.graph.prefs
        if (prefs.wakeServiceEnabled &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            try {
                ensureNotificationChannel()
                startForeground(
                    NOTIF_ID,
                    buildNotification(prefs.primaryWakeName),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } catch (_: Throwable) {
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        stateObserverJob?.cancel()
        stateObserverJob = null
        stopAndReleaseEngine()
        serviceScope.cancel()
        val prefs = (application as JarvisApp).graph.prefs
        if (prefs.wakeServiceEnabled && prefs.wakeWasRunning) {
            WakeWordBus.setStatus(WakeStatus.KilledBySystem)
        } else {
            WakeWordBus.setStatus(WakeStatus.Stopped)
        }
        isRunning = false
        super.onDestroy()
    }

    private fun discoverAndCopyModels(prefs: Prefs): List<DiscoveredModel> {
        val assetFiles = try {
            assets.list(WAKEWORDS_ASSET_DIR)?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }

        val onnxFiles = assetFiles.filter { it.endsWith(".onnx", ignoreCase = true) }

        var supportMissing = false
        for (supportFile in SUPPORT_MODELS) {
            if (!assetFiles.contains(supportFile)) {
                ErrorReporter.w("E30_WAKE_ASSET_MISSING $supportFile")
                supportMissing = true
            }
        }
        if (supportMissing) {
            return emptyList()
        }

        val wakeFiles = onnxFiles.filter { it !in SUPPORT_MODELS }
        if (wakeFiles.isEmpty()) {
            ErrorReporter.w("E30_WAKE_ASSET_MISSING $DEFAULT_WAKE_FILE")
            return emptyList()
        }

        val allModels = wakeFiles.map { fileName ->
            val modelName = fileName.removeSuffix(".onnx")
            DiscoveredModel(
                name = modelName,
                displayName = toDisplayName(modelName),
                assetPath = "$WAKEWORDS_ASSET_DIR/$fileName"
            )
        }
        Log.i("JARVIS", "discovered_models=${allModels.joinToString(",") { it.name }}")

        val prefNames = prefs.wakeNames
        for (prefName in prefNames) {
            val snake = toSnakeCase(prefName)
            if (allModels.none { it.name.equals(snake, ignoreCase = true) }) {
                ErrorReporter.w("E30_WAKE_ASSET_MISSING $snake.onnx")
            }
        }

        val prefSnakes = prefNames.map { toSnakeCase(it).lowercase(Locale.US) }.toSet()
        for (model in allModels) {
            if (model.name.lowercase(Locale.US) !in prefSnakes) {
                ErrorReporter.w("E33_WAKE_DISCOVERED_NOT_IN_PREFS ${model.name}")
            }
        }
        val intersected = if (prefSnakes.isNotEmpty()) {
            allModels.filter { it.name.lowercase(Locale.US) in prefSnakes }
        } else {
            emptyList()
        }

        if (prefSnakes.isNotEmpty() && intersected.isEmpty()) {
            ErrorReporter.w("E32_WAKE_PREFS_NO_MATCH")
        }

        val selected = if (intersected.isNotEmpty()) intersected else allModels
        Log.i("JARVIS", "wake_models=${selected.joinToString(",") { it.name }}")
        return selected
    }

    private fun startWakeEngine() {
        if (activeModels.isEmpty()) return
        stopAndReleaseEngine()

        val wakeModels = activeModels.map {
            WakeWordModel(
                name = it.name,
                modelPath = it.assetPath,
                threshold = DEFAULT_THRESHOLD
            )
        }

        try {
            val newEngine = ParallelWakeWordEngine(
                context = applicationContext,
                models = wakeModels,
                detectionMode = DetectionMode.SINGLE_BEST,
                detectionCooldownMs = 2000L,
                scope = serviceScope
            )
            synchronized(engineLock) {
                engine = newEngine
            }
            newEngine.start()
            WakeWordBus.setStatus(WakeStatus.Active)
            Log.i("JARVIS", "engine.start")

            detectionJob = serviceScope.launch {
                try {
                    val detection = newEngine.detections.first()
                    Log.i("JARVIS", "wake detected")
                    stopAndReleaseEngine()
                    Log.i("JARVIS", "engine.stop")
                    WakeWordBus.setStatus(WakeStatus.Paused)
                    val displayName = activeModels
                        .firstOrNull { it.name == detection.model.name }
                        ?.displayName
                        ?: toDisplayName(detection.model.name)
                    WakeWordBus.emit(WakeEvent(displayName))
                } catch (t: Throwable) {
                    if (t !is kotlinx.coroutines.CancellationException) {
                        ErrorReporter.e("E31_WAKE_ENGINE", t)
                        stopAndReleaseEngine()
                        WakeWordBus.setStatus(WakeStatus.Error)
                        stopSelf()
                    }
                }
            }
        } catch (t: Throwable) {
            ErrorReporter.e("E31_WAKE_ENGINE", t)
            stopAndReleaseEngine()
            WakeWordBus.setStatus(WakeStatus.Error)
            stopSelf()
        }
    }

    private fun stopAndReleaseEngine() {
        detectionJob?.cancel()
        detectionJob = null
        val current = synchronized(engineLock) {
            val e = engine
            engine = null
            e
        }
        if (current != null) {
            try {
                current.stop()
            } catch (_: Throwable) {
            }
            try {
                current.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun observeOrchestratorIdle() {
        stateObserverJob?.cancel()
        val orchestrator = (application as JarvisApp).graph.orchestrator
        stateObserverJob = serviceScope.launch {
            orchestrator.state.collect { state ->
                if (state is SessionState.Idle &&
                    WakeWordBus.status.value == WakeStatus.Paused &&
                    isRunning
                ) {
                    startWakeEngine()
                }
            }
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.wake_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(primaryWakeName: String): Notification {
        val stopIntent = Intent(this, WakeWordService::class.java).apply {
            action = ACTION_STOP_JARVIS
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("JARVIS is listening for '$primaryWakeName'")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop JARVIS", stopPending)
            .build()
    }

    private data class DiscoveredModel(
        val name: String,
        val displayName: String,
        val assetPath: String
    )

    companion object {
        const val ACTION_STOP_JARVIS = "com.jarvis.assistant.ACTION_STOP_JARVIS"
        const val ACTION_USER_STOP_SERVICE = "com.jarvis.assistant.ACTION_USER_STOP_SERVICE"
        private const val CHANNEL_ID = "jarvis_wake"
        private const val NOTIF_ID = 1001
        private const val WAKEWORDS_ASSET_DIR = "wakewords"
        private const val DEFAULT_WAKE_FILE = "hey_jarvis.onnx"
        private const val DEFAULT_THRESHOLD = 0.5f
        private val SUPPORT_MODELS = setOf("melspectrogram.onnx", "embedding_model.onnx")

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, WakeWordService::class.java)
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun stop(context: Context) {
            Prefs(context.applicationContext).wakeWasRunning = false
            val intent = Intent(context.applicationContext, WakeWordService::class.java)
            context.applicationContext.stopService(intent)
        }

        fun toSnakeCase(name: String): String {
            return name.trim()
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
        }

        fun toDisplayName(modelName: String): String {
            return modelName.split('_')
                .filter { it.isNotEmpty() }
                .joinToString(" ") { part ->
                    part.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                    }
                }
        }
    }
}
