package com.jarvis.assistant.permissions

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jarvis.assistant.accessibility.JarvisAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Snapshot of all runtime, special, service, and model-readiness states.
 */
data class PermissionState(
    val microphone: Boolean = false,
    val notifications: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val accessibilityEnabledInSettings: Boolean = false,
    val overlay: Boolean = false,
    val batteryOptimizationExempt: Boolean = false,
    val writeSettings: Boolean = false,
    val notificationPolicyAccess: Boolean = false,
    val allFilesAccess: Boolean = false,
    val contacts: Boolean = false,
    val callPhone: Boolean = false,
    val sendSms: Boolean = false,
    val answerCalls: Boolean = false,
    val modelsReady: Boolean = false
) {
    val accessibilityEnabledButNotConnected: Boolean
        get() = accessibilityEnabledInSettings && !accessibilityConnected
}

/**
 * Abstraction over Android permission/system-setting queries for JVM unit testing.
 */
interface PermissionProbe {
    fun hasPermission(permission: String): Boolean
    fun isNotificationsGranted(): Boolean
    fun isAccessibilityEnabledInSettings(): Boolean
    fun isAccessibilityConnected(): Boolean
    fun canDrawOverlays(): Boolean
    fun isBatteryOptimizationExempt(): Boolean
    fun canWriteSettings(): Boolean
    fun isNotificationPolicyAccessGranted(): Boolean
    fun hasAllFilesAccess(): Boolean
}

class AndroidPermissionProbe(context: Context) : PermissionProbe {
    private val appContext = context.applicationContext

    override fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(appContext, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    override fun isNotificationsGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
    }

    override fun isAccessibilityEnabledInSettings(): Boolean {
        val expected = ComponentName(appContext, JarvisAccessibilityService::class.java).flattenToString()
        val enabled = try {
            Settings.Secure.getString(
                appContext.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        } catch (_: Throwable) {
            null
        } ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    override fun isAccessibilityConnected(): Boolean {
        return JarvisAccessibilityService.isConnectedFlow.value
    }

    override fun canDrawOverlays(): Boolean {
        return try {
            Settings.canDrawOverlays(appContext)
        } catch (_: Throwable) {
            false
        }
    }

    override fun isBatteryOptimizationExempt(): Boolean {
        return try {
            val pm = appContext.getSystemService(PowerManager::class.java)
            pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        } catch (_: Throwable) {
            false
        }
    }

    override fun canWriteSettings(): Boolean {
        return try {
            Settings.System.canWrite(appContext)
        } catch (_: Throwable) {
            false
        }
    }

    override fun isNotificationPolicyAccessGranted(): Boolean {
        return try {
            val nm = appContext.getSystemService(NotificationManager::class.java)
            nm?.isNotificationPolicyAccessGranted == true
        } catch (_: Throwable) {
            false
        }
    }

    override fun hasAllFilesAccess(): Boolean {
        return try {
            Environment.isExternalStorageManager()
        } catch (_: Throwable) {
            false
        }
    }
}

/**
 * Single source of truth for all permissions, special accesses, accessibility connection,
 * and model readiness. Re-evaluates on ON_RESUME, permission callbacks, and service connect/disconnect.
 */
class PermissionStateRepository(
    private val probe: PermissionProbe,
    accessibilityConnectedFlow: StateFlow<Boolean>,
    modelsReadyFlow: StateFlow<Boolean>,
    scope: CoroutineScope
) {
    constructor(
        context: Context,
        modelsReadyFlow: StateFlow<Boolean>,
        scope: CoroutineScope
    ) : this(
        probe = AndroidPermissionProbe(context),
        accessibilityConnectedFlow = JarvisAccessibilityService.isConnectedFlow,
        modelsReadyFlow = modelsReadyFlow,
        scope = scope
    )

    private val _state = MutableStateFlow(snapshot(accessibilityConnectedFlow.value, modelsReadyFlow.value))
    val state: StateFlow<PermissionState> = _state.asStateFlow()

    @Volatile
    private var latestConnected: Boolean = accessibilityConnectedFlow.value

    @Volatile
    private var latestModelsReady: Boolean = modelsReadyFlow.value

    init {
        scope.launch {
            accessibilityConnectedFlow.collect { connected ->
                latestConnected = connected
                refresh()
            }
        }
        scope.launch {
            modelsReadyFlow.collect { ready ->
                latestModelsReady = ready
                refresh()
            }
        }
    }

    fun refresh() {
        _state.value = snapshot(latestConnected, latestModelsReady)
    }

    private fun snapshot(connectedOverride: Boolean, modelsReady: Boolean): PermissionState {
        return PermissionState(
            microphone = probe.hasPermission(Manifest.permission.RECORD_AUDIO),
            notifications = probe.isNotificationsGranted(),
            accessibilityConnected = connectedOverride || probe.isAccessibilityConnected(),
            accessibilityEnabledInSettings = probe.isAccessibilityEnabledInSettings(),
            overlay = probe.canDrawOverlays(),
            batteryOptimizationExempt = probe.isBatteryOptimizationExempt(),
            writeSettings = probe.canWriteSettings(),
            notificationPolicyAccess = probe.isNotificationPolicyAccessGranted(),
            allFilesAccess = probe.hasAllFilesAccess(),
            contacts = probe.hasPermission(Manifest.permission.READ_CONTACTS),
            callPhone = probe.hasPermission(Manifest.permission.CALL_PHONE),
            sendSms = probe.hasPermission(Manifest.permission.SEND_SMS),
            answerCalls = probe.hasPermission(Manifest.permission.ANSWER_PHONE_CALLS),
            modelsReady = modelsReady
        )
    }
}
