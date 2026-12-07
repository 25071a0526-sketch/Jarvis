package com.jarvis.assistant.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

data class DigestNode(
    val index: Int,
    val role: String,
    val text: String? = null,
    val contentDescription: String? = null,
    val viewId: String? = null,
    val bounds: String = "",
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checked: Boolean? = null,
    val focused: Boolean = false
)

data class ScreenDigest(
    val packageName: String?,
    val nodes: List<DigestNode>,
    val fingerprint: String,
    val truncated: Boolean = false,
    val blockedReason: String? = null
) {
    val isBlocked: Boolean get() = blockedReason != null

    fun toPromptText(): String {
        if (isBlocked) return "[SCREEN_BLOCKED:$blockedReason]"
        if (nodes.isEmpty()) return "[SCREEN_EMPTY]"
        val sb = StringBuilder(nodes.size * 48)
        sb.append("pkg=").append(packageName ?: "unknown").append('\n')
        for (n in nodes) {
            sb.append('[').append(n.index).append("] ").append(n.role)
            if (!n.text.isNullOrBlank()) sb.append(" \"").append(n.text.take(60)).append('"')
            if (!n.contentDescription.isNullOrBlank() && n.contentDescription != n.text) {
                sb.append(" desc=\"").append(n.contentDescription.take(40)).append('"')
            }
            if (!n.viewId.isNullOrBlank()) sb.append(" id=").append(n.viewId)
            val flags = buildString {
                if (n.focused) append('F')
                if (n.editable) append('E')
                if (n.clickable) append('C')
                if (n.scrollable) append('S')
                if (n.checked == true) append('X')
            }
            if (flags.isNotEmpty()) sb.append(" (").append(flags).append(')')
            sb.append('\n')
        }
        return sb.toString().trimEnd()
    }
}

/**
 * In-memory, deduplicated, token-budgeted screen observation builder.
 * Always runs ScreenGuard before producing any digest; blocked screens yield empty nodes.
 */
object ScreenDigestBuilder {
    private const val CHARS_PER_TOKEN = 4

    data class RawNode(
        val role: String,
        val text: String?,
        val contentDescription: String?,
        val hintText: String?,
        val viewId: String?,
        val bounds: String,
        val visibleToUser: Boolean,
        val clickable: Boolean,
        val editable: Boolean,
        val scrollable: Boolean,
        val isPassword: Boolean,
        val checkable: Boolean,
        val checked: Boolean,
        val focused: Boolean,
        val children: List<RawNode> = emptyList()
    )

    fun buildFromSnapshot(
        packageName: String?,
        snapshot: ScreenSnapshot,
        rawRoot: RawNode?,
        tokenCap: Int = 1200
    ): ScreenDigest {
        val guard = ScreenGuard.inspect(snapshot)
        if (guard is ScreenGuardResult.Blocked) {
            return ScreenDigest(
                packageName = packageName,
                nodes = emptyList(),
                fingerprint = "BLOCKED:${guard.code}",
                blockedReason = guard.code
            )
        }
        if (rawRoot == null) {
            return ScreenDigest(
                packageName = packageName,
                nodes = emptyList(),
                fingerprint = "${packageName ?: ""}:empty"
            )
        }

        val collected = mutableListOf<RawNode>()
        flatten(rawRoot, 0, collected)

        // Prioritize focused, then editable/clickable, then visible text nodes.
        val prioritized = collected
            .filter { it.visibleToUser && (it.clickable || it.editable || it.scrollable || !it.text.isNullOrBlank() || !it.contentDescription.isNullOrBlank()) }
            .sortedByDescending { node ->
                var score = 0
                if (node.focused) score += 100
                if (node.editable) score += 50
                if (node.clickable) score += 30
                if (node.scrollable) score += 10
                if (!node.text.isNullOrBlank()) score += 5
                score
            }

        val charBudget = (tokenCap * CHARS_PER_TOKEN).coerceAtLeast(400)
        var usedChars = (packageName?.length ?: 7) + 8
        val seenKeys = HashSet<String>()
        val resultNodes = ArrayList<DigestNode>()
        var truncated = false

        for (raw in prioritized) {
            val cleanText = raw.text?.trim()?.takeIf { it.isNotEmpty() }?.take(80)
            val cleanDesc = raw.contentDescription?.trim()?.takeIf { it.isNotEmpty() }?.take(60)
            val shortId = raw.viewId?.substringAfterLast('/')?.take(32)
            val dedupKey = "${raw.role}|${cleanText ?: ""}|${cleanDesc ?: ""}|${shortId ?: ""}|${raw.bounds}"
            if (!seenKeys.add(dedupKey)) continue

            val estCost = 24 + (cleanText?.length ?: 0) + (cleanDesc?.length ?: 0) + (shortId?.length ?: 0)
            if (usedChars + estCost > charBudget) {
                truncated = true
                break
            }
            usedChars += estCost

            resultNodes.add(
                DigestNode(
                    index = resultNodes.size,
                    role = raw.role,
                    text = cleanText,
                    contentDescription = cleanDesc,
                    viewId = shortId,
                    bounds = raw.bounds,
                    clickable = raw.clickable,
                    editable = raw.editable,
                    scrollable = raw.scrollable,
                    checked = if (raw.checkable) raw.checked else null,
                    focused = raw.focused
                )
            )
        }

        val fp = buildString {
            append(packageName ?: "")
            append(':')
            append(resultNodes.size)
            for (n in resultNodes.take(12)) {
                append('|').append(n.role).append(':').append(n.text ?: n.contentDescription ?: n.viewId ?: "")
            }
        }

        return ScreenDigest(
            packageName = packageName,
            nodes = resultNodes,
            fingerprint = fp,
            truncated = truncated
        )
    }

    private fun flatten(node: RawNode, depth: Int, out: MutableList<RawNode>) {
        if (depth > 20 || out.size >= 300) return
        out.add(node)
        for (child in node.children) {
            flatten(child, depth + 1, out)
        }
    }

    fun buildFromAccessibility(
        root: AccessibilityNodeInfo?,
        windows: List<AccessibilityWindowInfo>?,
        tokenCap: Int = 1200
    ): ScreenDigest {
        val pkg = root?.packageName?.toString()
        val snapshot = ScreenGuard.snapshotFromWindow(root, windows)
        val raw = if (root != null) toRawNode(root, 0, intArrayOf(0)) else null
        return buildFromSnapshot(pkg, snapshot, raw, tokenCap)
    }

    private fun toRawNode(node: AccessibilityNodeInfo, depth: Int, counter: IntArray): RawNode? {
        if (depth > 20 || counter[0] >= 300) return null
        counter[0]++
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val children = ArrayList<RawNode>(node.childCount.coerceIn(0, 24))
        if (depth < 20) {
            for (i in 0 until node.childCount) {
                if (counter[0] >= 300) break
                val c = try {
                    node.getChild(i)
                } catch (_: Throwable) {
                    null
                } ?: continue
                toRawNode(c, depth + 1, counter)?.let { children.add(it) }
            }
        }
        val simpleRole = node.className?.toString()?.substringAfterLast('.') ?: "View"
        return RawNode(
            role = simpleRole,
            text = node.text?.toString(),
            contentDescription = node.contentDescription?.toString(),
            hintText = node.hintText?.toString(),
            viewId = node.viewIdResourceName,
            bounds = "${rect.left},${rect.top},${rect.right},${rect.bottom}",
            visibleToUser = node.isVisibleToUser,
            clickable = node.isClickable,
            editable = node.isEditable,
            scrollable = node.isScrollable,
            isPassword = node.isPassword,
            checkable = node.isCheckable,
            checked = node.isChecked,
            focused = node.isFocused,
            children = children
        )
    }
}
