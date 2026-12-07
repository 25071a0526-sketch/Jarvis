package com.jarvis.assistant.accessibility

import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale

data class ScreenNode(
    val text: String? = null,
    val contentDescription: String? = null,
    val hintText: String? = null,
    val viewIdResourceName: String? = null,
    val isPassword: Boolean = false,
    val children: List<ScreenNode> = emptyList()
)

data class ScreenSnapshot(
    val isFlagSecure: Boolean = false,
    val root: ScreenNode? = null
)

sealed interface ScreenGuardResult {
    data object Safe : ScreenGuardResult
    data class Blocked(val code: String) : ScreenGuardResult
}

/**
 * Inspects the live window node tree and window flags before ANY accessibility action.
 * Never logs or persists screen text.
 */
object ScreenGuard {
    private const val MAX_TRAVERSAL_DEPTH = 24
    private const val MAX_TRAVERSAL_NODES = 600

    private val BLOCKED_PHRASES = listOf(
        "proceed to pay",
        "send money",
        "confirm payment",
        "buy now",
        "place order",
        "enter upi pin",
        "upi pin",
        "enter pin",
        "enter otp",
        "one time password",
        "card number",
        "cvv",
        "expiry date"
    )

    private val BLOCKED_WORD_REGEX = Regex(
        "\\b(pay|otp|pin|password|passcode|cvv)\\b",
        RegexOption.IGNORE_CASE
    )

    private val CARD_ID_REGEX = Regex(
        "(card_?number|cc_?number|cvv|otp|pin_?entry|upi_?pin|password)",
        RegexOption.IGNORE_CASE
    )

    fun inspect(snapshot: ScreenSnapshot): ScreenGuardResult {
        if (snapshot.isFlagSecure) {
            return ScreenGuardResult.Blocked("SG_FLAG_SECURE")
        }
        val root = snapshot.root ?: return ScreenGuardResult.Safe

        var visited = 0
        val stack = ArrayDeque<Pair<ScreenNode, Int>>()
        stack.addLast(root to 0)

        while (stack.isNotEmpty() && visited < MAX_TRAVERSAL_NODES) {
            val (node, depth) = stack.removeLast()
            visited++

            if (node.isPassword) {
                return ScreenGuardResult.Blocked("SG_PASSWORD_FIELD")
            }

            if (matchesSensitiveText(node.text) ||
                matchesSensitiveText(node.contentDescription) ||
                matchesSensitiveText(node.hintText)
            ) {
                return ScreenGuardResult.Blocked("SG_SENSITIVE_CONTENT")
            }

            val id = node.viewIdResourceName
            if (!id.isNullOrBlank() && CARD_ID_REGEX.containsMatchIn(id)) {
                return ScreenGuardResult.Blocked("SG_SENSITIVE_ID")
            }

            if (depth < MAX_TRAVERSAL_DEPTH) {
                for (child in node.children) {
                    stack.addLast(child to depth + 1)
                }
            }
        }

        return ScreenGuardResult.Safe
    }

    private fun matchesSensitiveText(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val lower = raw.lowercase(Locale.US)
        if (BLOCKED_PHRASES.any { lower.contains(it) }) {
            return true
        }
        return BLOCKED_WORD_REGEX.containsMatchIn(lower)
    }

    fun snapshotFromWindow(
        root: AccessibilityNodeInfo?,
        windows: List<AccessibilityWindowInfo>?
    ): ScreenSnapshot {
        val isSecure = windows?.any { w ->
            try {
                w.isActive && (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) &&
                    ((w.root?.isPassword == true) || hasFlagSecure(w))
            } catch (_: Throwable) {
                false
            }
        } == true

        val tree = if (root != null) captureNode(root, 0, intArrayOf(0)) else null
        return ScreenSnapshot(isFlagSecure = isSecure, root = tree)
    }

    private fun hasFlagSecure(window: AccessibilityWindowInfo): Boolean {
        // AccessibilityWindowInfo does not always expose WindowManager.LayoutParams.FLAG_SECURE directly
        // on all API levels; check via reflection-free safe fallback if available or false.
        return try {
            val method = window.javaClass.getMethod("getFlags")
            val flags = (method.invoke(window) as? Int) ?: 0
            (flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        } catch (_: Throwable) {
            false
        }
    }

    private fun captureNode(
        node: AccessibilityNodeInfo,
        depth: Int,
        counter: IntArray
    ): ScreenNode? {
        if (depth > MAX_TRAVERSAL_DEPTH || counter[0] >= MAX_TRAVERSAL_NODES) {
            return null
        }
        counter[0]++
        val children = ArrayList<ScreenNode>(node.childCount.coerceIn(0, 32))
        if (depth < MAX_TRAVERSAL_DEPTH) {
            for (i in 0 until node.childCount) {
                if (counter[0] >= MAX_TRAVERSAL_NODES) break
                val child = try {
                    node.getChild(i)
                } catch (_: Throwable) {
                    null
                } ?: continue
                val captured = captureNode(child, depth + 1, counter)
                if (captured != null) {
                    children.add(captured)
                }
            }
        }
        return ScreenNode(
            text = node.text?.toString(),
            contentDescription = node.contentDescription?.toString(),
            hintText = node.hintText?.toString(),
            viewIdResourceName = node.viewIdResourceName,
            isPassword = node.isPassword,
            children = children
        )
    }
}
