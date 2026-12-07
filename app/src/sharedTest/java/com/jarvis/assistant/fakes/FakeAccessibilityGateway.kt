package com.jarvis.assistant.fakes

import android.content.Intent
import com.jarvis.assistant.accessibility.AccessibilityGateway
import com.jarvis.assistant.accessibility.ScreenDigest
import com.jarvis.assistant.accessibility.ScreenGuardResult
import com.jarvis.assistant.engine.NavTarget
import com.jarvis.assistant.engine.SwipeDirection

class FakeAccessibilityGateway(
    var connected: Boolean = true,
    var foreground: String? = "com.android.launcher",
    var locked: Boolean = false,
    var protectedRoot: Boolean = false,
    var screenGuardResult: ScreenGuardResult = ScreenGuardResult.Safe,
    var digestOverride: ScreenDigest? = null,
    var digestProvider: (() -> ScreenDigest)? = null,
    var clickResult: Boolean = true,
    var setTextResult: Boolean = true,
    var swipeResult: Boolean = true,
    var globalResult: Boolean = true,
    var launchResult: Boolean = true,
    var overlayResult: Boolean = true
) : AccessibilityGateway {
    var nodeAccessCount: Int = 0
    var launchCount: Int = 0
    var overlayShowCount: Int = 0
    val calls: MutableList<String> = mutableListOf()

    override val isConnected: Boolean
        get() {
            calls.add("isConnected")
            return connected
        }

    override fun foregroundPackage(): String? {
        calls.add("foregroundPackage")
        return foreground
    }

    override fun isDeviceLocked(): Boolean {
        calls.add("isDeviceLocked")
        return locked
    }

    override suspend fun hasProtectedRoot(): Boolean {
        calls.add("hasProtectedRoot")
        nodeAccessCount++
        return protectedRoot
    }

    override suspend fun inspectScreenGuard(): ScreenGuardResult {
        calls.add("inspectScreenGuard")
        return screenGuardResult
    }

    override suspend fun observeScreenDigest(tokenCap: Int): ScreenDigest {
        calls.add("observeScreenDigest")
        return digestProvider?.invoke() ?: digestOverride ?: ScreenDigest(foreground, emptyList(), "fake:$foreground")
    }

    override suspend fun clickNodeWithText(text: String): Boolean {
        calls.add("clickNodeWithText")
        nodeAccessCount++
        return clickResult
    }

    override suspend fun setFocusedInputText(text: String): Boolean {
        calls.add("setFocusedInputText")
        nodeAccessCount++
        return setTextResult
    }

    override suspend fun swipe(direction: SwipeDirection): Boolean {
        calls.add("swipe")
        return swipeResult
    }

    override fun performGlobal(target: NavTarget): Boolean {
        calls.add("performGlobal")
        return globalResult
    }

    override fun launchPackage(packageName: String): Boolean {
        calls.add("launchPackage")
        launchCount++
        return launchResult
    }

    override fun startActivityFromService(intent: Intent): Boolean {
        calls.add("startActivityFromService")
        return launchResult
    }

    override fun showConsentOverlay(
        appLabel: String,
        timeoutMs: Long,
        onAllow: () -> Unit,
        onDecline: () -> Unit
    ): Boolean {
        calls.add("showConsentOverlay")
        overlayShowCount++
        return overlayResult
    }

    override fun hideConsentOverlay() {
        calls.add("hideConsentOverlay")
    }
}
