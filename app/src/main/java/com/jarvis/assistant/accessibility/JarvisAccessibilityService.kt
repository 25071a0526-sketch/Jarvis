package com.jarvis.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.assistant.R
import com.jarvis.assistant.engine.NavTarget
import com.jarvis.assistant.engine.SwipeDirection
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class JarvisAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var consentOverlayView: View? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnectedFlow.value = true
        Log.i("JARVIS", "accessibility=connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // JARVIS is reactive and never consumes events.
    }

    override fun onInterrupt() {
        _isConnectedFlow.value = false
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hideConsentOverlay()
        _isConnectedFlow.value = false
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        hideConsentOverlay()
        _isConnectedFlow.value = false
        instance = null
        super.onDestroy()
    }

    fun foregroundPackage(): String? {
        return try {
            rootInActiveWindow?.packageName?.toString()
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun hasProtectedRoot(): Boolean {
        repeat(3) { attempt ->
            val root = try {
                rootInActiveWindow
            } catch (_: Throwable) {
                null
            }
            if (root != null && root.childCount > 0) {
                return false
            }
            if (attempt < 2) {
                delay(150L)
            }
        }
        return true
    }

    fun inspectScreenGuard(): ScreenGuardResult {
        return try {
            val root = rootInActiveWindow
            val windowList = windows
            val snapshot = ScreenGuard.snapshotFromWindow(root, windowList)
            ScreenGuard.inspect(snapshot)
        } catch (_: Throwable) {
            ScreenGuardResult.Blocked("SG_INSPECT_ERROR")
        }
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN &&
            event.action == KeyEvent.ACTION_DOWN &&
            (event.isLongPress || (event.repeatCount >= 1 && event.eventTime - event.downTime >= 500L))
        ) {
            val handler = onVolumeDownKillSwitch
            if (handler != null && handler.invoke()) {
                return true
            }
        }
        return super.onKeyEvent(event)
    }

    suspend fun clickNodeWithText(text: String): Boolean {
        val root = try {
            rootInActiveWindow
        } catch (_: Throwable) {
            null
        } ?: return false

        val matches = root.findAccessibilityNodeInfosByText(text)
        if (matches.isNullOrEmpty()) {
            return false
        }

        val target = matches.firstOrNull { node ->
            node.text?.toString()?.equals(text, ignoreCase = true) == true
        } ?: matches.first()

        var current: AccessibilityNodeInfo? = target
        var depth = 0
        while (current != null && depth <= 6) {
            if (current.isEnabled && current.isClickable) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
            depth++
        }
        return false
    }

    suspend fun setFocusedInputText(text: String): Boolean {
        val root = try {
            rootInActiveWindow
        } catch (_: Throwable) {
            null
        } ?: return false

        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (focused.isPassword) {
            return false
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun swipe(direction: SwipeDirection): Boolean {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        val midX = w * 0.5f
        val midY = h * 0.5f

        val path = Path()
        when (direction) {
            SwipeDirection.UP -> {
                path.moveTo(midX, h * 0.7f)
                path.lineTo(midX, h * 0.3f)
            }
            SwipeDirection.DOWN -> {
                path.moveTo(midX, h * 0.3f)
                path.lineTo(midX, h * 0.7f)
            }
            SwipeDirection.LEFT -> {
                path.moveTo(w * 0.7f, midY)
                path.lineTo(w * 0.3f, midY)
            }
            SwipeDirection.RIGHT -> {
                path.moveTo(w * 0.3f, midY)
                path.lineTo(w * 0.7f, midY)
            }
        }

        val stroke = GestureDescription.StrokeDescription(path, 0L, 300L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        return suspendCancellableCoroutine { cont ->
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                mainHandler
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }
    }

    fun performGlobal(target: NavTarget): Boolean {
        val action = when (target) {
            NavTarget.BACK -> GLOBAL_ACTION_BACK
            NavTarget.HOME -> GLOBAL_ACTION_HOME
            NavTarget.RECENTS -> GLOBAL_ACTION_RECENTS
        }
        return performGlobalAction(action)
    }

    fun launchPackage(packageName: String): Boolean {
        return try {
            val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun startActivityFromService(intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun showConsentOverlay(appLabel: String, onAllow: () -> Unit, onDecline: () -> Unit): Boolean {
        var result = false
        val latch = CountDownLatch(1)
        val runnable = Runnable {
            try {
                removeOverlayInternal()
                val wm = getSystemService(WINDOW_SERVICE) as? WindowManager
                if (wm == null) {
                    result = false
                    return@Runnable
                }

                val dp = { v: Int ->
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        v.toFloat(),
                        resources.displayMetrics
                    ).toInt()
                }

                val container = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Color.parseColor("#EE17171A"))
                    setPadding(dp(20), dp(18), dp(20), dp(24))
                }

                val promptText = TextView(this).apply {
                    text = getString(R.string.consent_prompt_format, appLabel)
                    setTextColor(Color.parseColor("#F2F2F2"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    setPadding(0, 0, 0, dp(16))
                }
                container.addView(
                    promptText,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )

                val buttonRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }

                val declineBtn = Button(this).apply {
                    text = getString(R.string.consent_decline)
                    setBackgroundColor(Color.parseColor("#2E2E34"))
                    setTextColor(Color.parseColor("#F2F2F2"))
                    minHeight = dp(56)
                    setOnClickListener {
                        onDecline()
                    }
                }
                val allowBtn = Button(this).apply {
                    text = getString(R.string.consent_allow)
                    setBackgroundColor(Color.parseColor("#F5A623"))
                    setTextColor(Color.parseColor("#1A1200"))
                    minHeight = dp(56)
                    setOnClickListener {
                        onAllow()
                    }
                }

                val declineParams = LinearLayout.LayoutParams(0, dp(56), 1f).apply {
                    marginEnd = dp(10)
                }
                val allowParams = LinearLayout.LayoutParams(0, dp(56), 1f).apply {
                    marginStart = dp(10)
                }
                buttonRow.addView(declineBtn, declineParams)
                buttonRow.addView(allowBtn, allowParams)
                container.addView(
                    buttonRow,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.BOTTOM
                }

                wm.addView(container, params)
                consentOverlayView = container
                result = true
            } catch (_: Exception) {
                consentOverlayView = null
                result = false
            } finally {
                latch.countDown()
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run()
        } else {
            mainHandler.post(runnable)
            latch.await(1, TimeUnit.SECONDS)
        }
        return result
    }

    fun hideConsentOverlay() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            removeOverlayInternal()
        } else {
            mainHandler.post { removeOverlayInternal() }
        }
    }

    private fun removeOverlayInternal() {
        val view = consentOverlayView ?: return
        consentOverlayView = null
        try {
            val wm = getSystemService(WINDOW_SERVICE) as? WindowManager
            wm?.removeViewImmediate(view)
        } catch (_: Exception) {
        }
    }

    companion object {
        @Volatile
        var instance: JarvisAccessibilityService? = null
            private set

        @Volatile
        var onVolumeDownKillSwitch: (() -> Boolean)? = null

        private val _isConnectedFlow = MutableStateFlow(false)
        val isConnectedFlow: StateFlow<Boolean> = _isConnectedFlow.asStateFlow()
    }
}
