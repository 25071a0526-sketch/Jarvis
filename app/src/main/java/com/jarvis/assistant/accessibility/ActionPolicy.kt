package com.jarvis.assistant.accessibility

import com.jarvis.assistant.engine.ToolCall
import java.util.Locale

enum class ActionTier {
    SAFE,
    CONFIRM,
    BLOCKED
}

/**
 * Three-tier action policy:
 * - SAFE: auto-run (scroll/swipe, navigate, open non-sensitive app, torch, volume, alarms, speak)
 * - CONFIRM: spoken/overlay confirmation (send SMS/message, place call, delete/overwrite/move file,
 *            toggle connectivity, install-like flows)
 * - BLOCKED: payments, purchases, uninstall, factory reset, disabling accessibility/Play Protect/
 *            device admin, changing security settings
 */
object ActionPolicy {
    private val BLOCKED_KEYWORDS = listOf(
        "uninstall",
        "factory reset",
        "erase all data",
        "reset phone",
        "play protect",
        "device admin",
        "deactivate",
        "disable accessibility",
        "security settings",
        "proceed to pay",
        "confirm payment",
        "send money",
        "buy now",
        "place order",
        "purchase",
        "checkout",
        "upi pin"
    )

    private val CONFIRM_KEYWORDS = listOf(
        "send",
        "sms",
        "message",
        "call",
        "dial",
        "delete",
        "remove",
        "overwrite",
        "move file",
        "install",
        "wi-fi",
        "wifi",
        "bluetooth",
        "mobile data",
        "airplane mode",
        "hotspot"
    )

    private val BLOCKED_ACTIONS = setOf(
        "payment", "pay", "purchase", "uninstall", "factory_reset",
        "disable_accessibility", "disable_play_protect", "device_admin", "security_settings"
    )

    private val CONFIRM_ACTIONS = setOf(
        "send_sms", "send_message", "place_call", "make_call",
        "delete_file", "overwrite_file", "move_file",
        "toggle_connectivity", "install_app"
    )

    fun classify(call: ToolCall): ActionTier {
        return when (call) {
            is ToolCall.OpenApp -> ActionTier.SAFE
            is ToolCall.Swipe -> ActionTier.SAFE
            is ToolCall.Navigate -> ActionTier.SAFE
            is ToolCall.SetTorch -> ActionTier.SAFE
            is ToolCall.SetVolume -> ActionTier.SAFE
            is ToolCall.SetAlarm -> ActionTier.SAFE
            is ToolCall.Speak -> ActionTier.SAFE
            is ToolCall.TapText -> classifyText(call.text)
            is ToolCall.TypeText -> classifyText(call.text)
        }
    }

    fun classifyActionName(actionName: String, targetText: String = ""): ActionTier {
        val normAction = actionName.lowercase(Locale.US).trim()
        if (normAction in BLOCKED_ACTIONS) return ActionTier.BLOCKED
        if (normAction in CONFIRM_ACTIONS) return ActionTier.CONFIRM
        val textTier = classifyText(targetText)
        return textTier
    }

    private fun classifyText(raw: String): ActionTier {
        val lower = raw.lowercase(Locale.US).trim()
        if (lower.isEmpty()) return ActionTier.SAFE
        if (BLOCKED_KEYWORDS.any { lower.contains(it) }) {
            return ActionTier.BLOCKED
        }
        if (CONFIRM_KEYWORDS.any { lower.contains(it) }) {
            return ActionTier.CONFIRM
        }
        return ActionTier.SAFE
    }
}
