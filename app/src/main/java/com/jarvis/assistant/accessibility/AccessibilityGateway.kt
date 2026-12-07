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
    suspend fun observeScreenDigest(tokenCap: Int = 1200): ScreenDigest =
        ScreenDigest(foregroundPackage(), emptyList(), "empty")

    suspend fun clickNodeWithText(text: String): Boolean
    suspend fun clickNodeByDesc(desc: String): Boolean = false
    suspend fun clickNodeById(viewId: String): Boolean = false
    suspend fun clickNodeByIndex(index: Int, tokenCap: Int = 1200): Boolean = false
    suspend fun longPressNodeWithText(text: String): Boolean = false
    suspend fun tapXy(x: Float, y: Float): Boolean = false
    suspend fun setFocusedInputText(text: String): Boolean
    suspend fun clearFocusedInputText(): Boolean = false
    suspend fun pressImeAction(): Boolean = false
    suspend fun scrollUntilTextVisible(text: String, direction: SwipeDirection = SwipeDirection.UP, maxScrolls: Int = 6): Boolean = false
    suspend fun swipe(direction: SwipeDirection): Boolean
    fun performGlobal(target: NavTarget): Boolean
    fun launchPackage(packageName: String): Boolean
    fun startActivityFromService(intent: Intent): Boolean

    suspend fun waitForText(text: String, timeoutMs: Long = 3000L): Boolean = false
    suspend fun waitForWindowChange(timeoutMs: Long = 3000L): Boolean = false
    suspend fun waitForIdle(quietMs: Long = 400L, timeoutMs: Long = 3000L): Boolean = true

    fun showConsentOverlay(
        appLabel: String,
        timeoutMs: Long = 8000L,
        onAllow: () -> Unit,
        onDecline: () -> Unit
    ): Boolean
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

    override suspend fun observeScreenDigest(tokenCap: Int): ScreenDigest {
        val svc = JarvisAccessibilityService.instance
            ?: return ScreenDigest(null, emptyList(), "DISCONNECTED", blockedReason = "SG_DISCONNECTED")
        return svc.observeScreenDigest(tokenCap)
    }

    override suspend fun clickNodeWithText(text: String): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.clickNodeWithText(text)
    }

    override suspend fun clickNodeByDesc(desc: String): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.clickNodeByDesc(desc)
    }

    override suspend fun clickNodeById(viewId: String): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.clickNodeById(viewId)
    }

    override suspend fun clickNodeByIndex(index: Int, tokenCap: Int): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.clickNodeByIndex(index, tokenCap)
    }

    override suspend fun longPressNodeWithText(text: String): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.longPressNodeWithText(text)
    }

    override suspend fun tapXy(x: Float, y: Float): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.tapXy(x, y)
    }

    override suspend fun setFocusedInputText(text: String): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.setFocusedInputText(text)
    }

    override suspend fun clearFocusedInputText(): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.clearFocusedInputText()
    }

    override suspend fun pressImeAction(): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.pressImeAction()
    }

    override suspend fun scrollUntilTextVisible(
        text: String,
        direction: SwipeDirection,
        maxScrolls: Int
    ): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.scrollUntilTextVisible(text, direction, maxScrolls)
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

    override suspend fun waitForText(text: String, timeoutMs: Long): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.waitForText(text, timeoutMs)
    }

    override suspend fun waitForWindowChange(timeoutMs: Long): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.waitForWindowChange(timeoutMs)
    }

    override suspend fun waitForIdle(quietMs: Long, timeoutMs: Long): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.waitForIdle(quietMs, timeoutMs)
    }

    override fun showConsentOverlay(
        appLabel: String,
        timeoutMs: Long,
        onAllow: () -> Unit,
        onDecline: () -> Unit
    ): Boolean {
        val svc = JarvisAccessibilityService.instance ?: return false
        return svc.showConsentOverlay(appLabel, timeoutMs, onAllow, onDecline)
    }

    override fun hideConsentOverlay() {
        JarvisAccessibilityService.instance?.hideConsentOverlay()
    }
}
