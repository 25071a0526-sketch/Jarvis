package com.jarvis.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class JarvisAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var consentOverlayView: View? = null

    @Volatile
    private var consentTimer: CountDownTimer? = null

    private val uiEvents = MutableSharedFlow<Int>(
        replay = 0,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    @Volatile
    private var lastEventTimeMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnectedFlow.value = true
        Log.i("JARVIS", "accessibility=connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // JARVIS is reactive and never retains event text.
        if (event != null) {
            lastEventTimeMs = SystemClock.elapsedRealtime()
            uiEvents.tryEmit(event.eventType)
        }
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

    fun observeScreenDigest(tokenCap: Int): ScreenDigest {
        return try {
            val root = rootInActiveWindow
            val windowList = windows
            ScreenDigestBuilder.buildFromAccessibility(root, windowList, tokenCap)
        } catch (_: Throwable) {
            ScreenDigest(null, emptyList(), "ERROR", blockedReason = "SG_INSPECT_ERROR")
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

        return clickClosestClickable(target)
    }

    suspend fun clickNodeByDesc(desc: String): Boolean {
        val root = safeRoot() ?: return false
        val target = findNodeBFS(root) { node ->
            val d = node.contentDescription?.toString() ?: return@findNodeBFS false
            d.equals(desc, ignoreCase = true) || d.contains(desc, ignoreCase = true)
        } ?: return false
        return clickClosestClickable(target)
    }

    suspend fun clickNodeById(viewId: String): Boolean {
        val root = safeRoot() ?: return false
        val matches = try {
            root.findAccessibilityNodeInfosByViewId(viewId)
        } catch (_: Throwable) {
            null
        }
        val target = matches?.firstOrNull() ?: findNodeBFS(root) { node ->
            val id = node.viewIdResourceName ?: return@findNodeBFS false
            id.equals(viewId, ignoreCase = true) || id.endsWith("/$viewId", ignoreCase = true)
        } ?: return false
        return clickClosestClickable(target)
    }

    suspend fun clickNodeByIndex(index: Int, tokenCap: Int): Boolean {
        val root = safeRoot() ?: return false
        val digest = observeScreenDigest(tokenCap)
        if (digest.isBlocked) return false
        val nodeSpec = digest.nodes.firstOrNull { it.index == index } ?: return false
        val target = findNodeBFS(root) { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val bounds = "${rect.left},${rect.top},${rect.right},${rect.bottom}"
            bounds == nodeSpec.bounds &&
                (nodeSpec.text == null || node.text?.toString()?.trim()?.startsWith(nodeSpec.text) == true)
        } ?: return false
        return clickClosestClickable(target)
    }

    suspend fun longPressNodeWithText(text: String): Boolean {
        val root = safeRoot() ?: return false
        val matches = root.findAccessibilityNodeInfosByText(text)
        if (matches.isNullOrEmpty()) return false
        val target = matches.firstOrNull {
            it.text?.toString()?.equals(text, ignoreCase = true) == true
        } ?: matches.first()
        var current: AccessibilityNodeInfo? = target
        var depth = 0
        while (current != null && depth <= 6) {
            if (current.isEnabled && current.isLongClickable) {
                return current.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
            }
            current = current.parent
            depth++
        }
        val rect = Rect()
        target.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return dispatchTapGesture(rect.exactCenterX(), rect.exactCenterY(), durationMs = 600L)
    }

    suspend fun tapXy(x: Float, y: Float): Boolean {
        if (x < 0f || y < 0f) return false
        return dispatchTapGesture(x, y, durationMs = 60L)
    }

    private suspend fun dispatchTapGesture(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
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
            if (!dispatched && cont.isActive) cont.resume(false)
        }
    }

    private fun safeRoot(): AccessibilityNodeInfo? = try {
        rootInActiveWindow
    } catch (_: Throwable) {
        null
    }

    private fun clickClosestClickable(target: AccessibilityNodeInfo): Boolean {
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

    private fun findNodeBFS(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 400) {
            val n = queue.removeFirst()
            visited++
            if (predicate(n)) return n
            for (i in 0 until n.childCount) {
                val c = try {
                    n.getChild(i)
                } catch (_: Throwable) {
                    null
                }
                if (c != null) queue.addLast(c)
            }
        }
        return null
    }

    suspend fun setFocusedInputText(text: String): Boolean {
        val root = safeRoot() ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findNodeBFS(root) { it.isEditable && it.isVisibleToUser }?.also {
                it.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } ?: return false
        if (focused.isPassword) {
            return false
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun clearFocusedInputText(): Boolean {
        val root = safeRoot() ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (focused.isPassword) return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun pressImeAction(): Boolean {
        val root = safeRoot() ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return false
    }

    suspend fun scrollUntilTextVisible(
        text: String,
        direction: SwipeDirection,
        maxScrolls: Int
    ): Boolean {
        repeat(maxScrolls.coerceIn(1, 10)) {
            val root = safeRoot() ?: return false
            val matches = root.findAccessibilityNodeInfosByText(text)
            if (!matches.isNullOrEmpty() && matches.any { it.isVisibleToUser }) {
                return true
            }
            if (!swipe(direction)) return false
            waitForIdle(250L, 1000L)
        }
        val root = safeRoot() ?: return false
        return root.findAccessibilityNodeInfosByText(text)?.any { it.isVisibleToUser } == true
    }

    suspend fun waitForText(text: String, timeoutMs: Long): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val root = safeRoot()
            if (root != null) {
                val matches = root.findAccessibilityNodeInfosByText(text)
                if (!matches.isNullOrEmpty() && matches.any { it.isVisibleToUser }) {
                    return true
                }
            }
            val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
            withTimeoutOrNull(minOf(remaining, 250L)) {
                uiEvents.first()
            }
        }
        return false
    }

    suspend fun waitForWindowChange(timeoutMs: Long): Boolean {
        return withTimeoutOrNull(timeoutMs) {
            uiEvents.first { it == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED }
            true
        } ?: false
    }

    suspend fun waitForIdle(quietMs: Long, timeoutMs: Long): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val sinceLast = SystemClock.elapsedRealtime() - lastEventTimeMs
            if (sinceLast >= quietMs) return true
            delay(minOf(quietMs - sinceLast, 100L).coerceAtLeast(25L))
        }
        return false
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
            NavTarget.NOTIFICATIONS -> GLOBAL_ACTION_NOTIFICATIONS
            NavTarget.QUICK_SETTINGS -> GLOBAL_ACTION_QUICK_SETTINGS
            NavTarget.SCREENSHOT -> GLOBAL_ACTION_TAKE_SCREENSHOT
            NavTarget.LOCK_SCREEN -> GLOBAL_ACTION_LOCK_SCREEN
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

    fun showConsentOverlay(
        appLabel: String,
        timeoutMs: Long = 8000L,
        onAllow: () -> Unit,
        onDecline: () -> Unit
    ): Boolean {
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
                    text = appLabel
                    setTextColor(Color.parseColor("#F2F2F2"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    setPadding(0, 0, 0, dp(6))
                }
                container.addView(
                    promptText,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )

                val countdownText = TextView(this).apply {
                    val secs = (timeoutMs / 1000L).coerceAtLeast(1L)
                    text = "Cancels in ${secs}s"
                    setTextColor(Color.parseColor("#F5A623"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, 0, 0, dp(14))
                }
                container.addView(
                    countdownText,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )

                val timer = object : CountDownTimer(timeoutMs.coerceAtLeast(1000L), 1000L) {
                    override fun onTick(millisUntilFinished: Long) {
                        val s = ((millisUntilFinished + 999L) / 1000L).coerceAtLeast(1L)
                        countdownText.text = "Cancels in ${s}s"
                    }

                    override fun onFinish() {
                        countdownText.text = "Cancelled"
                    }
                }
                consentTimer = timer
                timer.start()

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
        consentTimer?.cancel()
        consentTimer = null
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
