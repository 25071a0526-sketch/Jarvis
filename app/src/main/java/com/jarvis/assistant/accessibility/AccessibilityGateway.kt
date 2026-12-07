package com.jarvis.assistant.accessibility

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import com.jarvis.assistant.engine.NavTarget
import com.jarvis.assistant.engine.SwipeDirection

interface AccessibilityGateway {
    val isConnected: Boolean
    fun foregroundPackage(): String?
    fun isDeviceLocked(): Boolean
    suspend fun hasProtectedRoot(): Boolean
    suspend fun inspectScreenGuard(): ScreenGuardResult = ScreenGuardResult.Safe
    suspend fun clickNodeWithText(text: String): Boolean
    suspend fun setFocusedInputText(text: String): Boolean
    suspend fun swipe(direction: SwipeDirection): Boolean
    fun performGlobal(target: NavTarget): Boolean
    fun launchPackage(packageName: String): Boolean
    fun startActivityFromService(intent: Intent): Boolean
    fun showConsentOverlay(appLabel: String, onAllow: () -> Unit, onDecline: () -> Unit): Boolean
    fun hideConsentOverlay()
}

class AndroidAccessibilityGateway(context: Context) : AccessibilityGateway {
    private val appContext = context.applicationContext

    override val isConnected: Boolean
        get() = JarvisAccessibilityService.isConnectedFlow.value &&
            JarvisAccessibilityService.instance != null

    override fun foregroundPackage(): String? {
        return JarvisAccessibilityService.instance?.foregroundPackage()
    }

    override fun isDeviceLocked(): Boolean {
        val km = appContext.getSystemService(KeyguardManager::class.java)
        return km?.isKeyguardLocked == true
    }

    override suspend fun hasProtectedRoot(): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return true
        return svc.hasProtectedRoot()
    }

    override suspend fun inspectScreenGuard(): ScreenGuardResult {
        val svc = JarvisAccessibilityService.instance ?: return ScreenGuardResult.Blocked("SG_DISCONNECTED")
        return svc.inspectScreenGuard()
    }

    override suspend fun clickNodeWithText(text: String): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.clickNodeWithText(text)
    }

    override suspend fun setFocusedInputText(text: String): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.setFocusedInputText(text)
    }

    override suspend fun swipe(direction: SwipeDirection): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.swipe(direction)
    }

    override fun performGlobal(target: NavTarget): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.performGlobal(target)
    }

    override fun launchPackage(packageName: String): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.launchPackage(packageName)
    }

    override fun startActivityFromService(intent: Intent): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.startActivityFromService(intent)
    }

    override fun showConsentOverlay(
        appLabel: String,
        onAllow: () -> Unit,
        onDecline: () -> Unit
    ): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.showConsentOverlay(appLabel, onAllow, onDecline)
    }

    override fun hideConsentOverlay() {
        JarvisAccessibilityService.instance?.hideConsentOverlay()
    }
}
