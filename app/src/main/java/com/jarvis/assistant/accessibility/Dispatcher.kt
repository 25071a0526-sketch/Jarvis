package com.jarvis.assistant.accessibility

import com.jarvis.assistant.data.Prefs
import com.jarvis.assistant.engine.ToolCall
import com.jarvis.assistant.session.SessionTimeouts
import com.jarvis.assistant.tools.SystemToolsApi
import kotlinx.coroutines.withTimeoutOrNull

data class DispatchResult(val spoken: String, val ok: Boolean)

interface DispatchListener {
    fun onConfirming()
    fun onActing(call: ToolCall)
}

interface ActionDispatcher {
    suspend fun dispatch(call: ToolCall, listener: DispatchListener): DispatchResult
}

private object EmptyRiskSource : DynamicPackageRiskSource {
    override fun upiPackages(): Set<String> = emptySet()
    override fun appLabelFor(packageName: String): String? = null
}

class Dispatcher(
    private val gateway: AccessibilityGateway,
    private val consentGate: ConsentGate,
    private val appResolver: AppLookup,
    private val prefs: Prefs,
    private val ownPackage: String,
    private val timeouts: SessionTimeouts,
    private val systemTools: SystemToolsApi,
    private val riskSource: DynamicPackageRiskSource = EmptyRiskSource
) : ActionDispatcher {

    override suspend fun dispatch(call: ToolCall, listener: DispatchListener): DispatchResult {
        val pkg = gateway.foregroundPackage()
        if (pkg != null && SecurePolicy.isBlocked(
                packageName = pkg,
                blocklist = prefs.secureBlocklist,
                appLabel = riskSource.appLabelFor(pkg),
                dynamicUpiPackages = riskSource.upiPackages()
            )
        ) {
            return DispatchResult("This screen is protected.", false)
        }

        val tier = ActionPolicy.classify(call)
        if (tier == ActionTier.BLOCKED) {
            return DispatchResult("That action is blocked.", false)
        }

        val isScreenTool = call is ToolCall.OpenApp ||
            call is ToolCall.TapText ||
            call is ToolCall.TypeText ||
            call is ToolCall.Swipe ||
            call is ToolCall.Navigate

        if (isScreenTool && !gateway.isConnected) {
            return DispatchResult("Please enable the accessibility service.", false)
        }

        if (isScreenTool && gateway.isDeviceLocked()) {
            return DispatchResult("Unlock your phone first.", false)
        }

        val isUiInteractionTool = call is ToolCall.TapText ||
            call is ToolCall.TypeText ||
            call is ToolCall.Swipe ||
            call is ToolCall.Navigate

        if (isUiInteractionTool && pkg == ownPackage) {
            return DispatchResult("Nothing to act on.", false)
        }

        val isNodeTool = call is ToolCall.TapText || call is ToolCall.TypeText
        if (isNodeTool && gateway.hasProtectedRoot()) {
            return DispatchResult("This screen is protected.", false)
        }

        // ScreenGuard: inspect live window before ANY accessibility action inside ANY app.
        if (isUiInteractionTool) {
            val guardResult = gateway.inspectScreenGuard()
            if (guardResult is ScreenGuardResult.Blocked) {
                return DispatchResult("This screen is protected.", false)
            }
        }

        if (tier == ActionTier.CONFIRM && call !is ToolCall.OpenApp) {
            listener.onConfirming()
            val label = when (call) {
                is ToolCall.TapText -> "tap ${call.text}"
                is ToolCall.TypeText -> "type that text"
                else -> "perform this action"
            }
            if (!consentGate.requestConsent(label)) {
                return DispatchResult("Cancelled.", false)
            }
        }

        return when (call) {
            is ToolCall.OpenApp -> {
                val resolved = appResolver.resolve(call.appName)
                    ?: return DispatchResult("I couldn't find that app.", false)
                if (SecurePolicy.isBlocked(
                        packageName = resolved.packageName,
                        blocklist = prefs.secureBlocklist,
                        appLabel = resolved.label,
                        dynamicUpiPackages = riskSource.upiPackages()
                    )
                ) {
                    return DispatchResult("That app is blocked.", false)
                }
                listener.onActing(call)
                val launched = withTimeoutOrNull(timeouts.actMs) {
                    gateway.launchPackage(resolved.packageName)
                } ?: return DispatchResult("That took too long.", false)
                if (launched) {
                    DispatchResult("Opening ${resolved.label}.", true)
                } else {
                    DispatchResult("I couldn't find that app.", false)
                }
            }

            is ToolCall.TapText -> {
                listener.onActing(call)
                val clicked = withTimeoutOrNull(timeouts.actMs) {
                    gateway.clickNodeWithText(call.text)
                } ?: return DispatchResult("That took too long.", false)
                if (clicked) {
                    DispatchResult("Tapped.", true)
                } else {
                    DispatchResult("I couldn't find that.", false)
                }
            }

            is ToolCall.TypeText -> {
                listener.onActing(call)
                val typed = withTimeoutOrNull(timeouts.actMs) {
                    gateway.setFocusedInputText(call.text)
                } ?: return DispatchResult("That took too long.", false)
                if (typed) {
                    DispatchResult("Typed.", true)
                } else {
                    DispatchResult("No text field focused.", false)
                }
            }

            is ToolCall.Swipe -> {
                listener.onActing(call)
                val swiped = withTimeoutOrNull(timeouts.actMs) {
                    gateway.swipe(call.direction)
                } ?: return DispatchResult("That took too long.", false)
                if (swiped) {
                    DispatchResult("Done.", true)
                } else {
                    DispatchResult("I couldn't do that.", false)
                }
            }

            is ToolCall.Navigate -> {
                listener.onActing(call)
                val nav = withTimeoutOrNull(timeouts.actMs) {
                    gateway.performGlobal(call.target)
                } ?: return DispatchResult("That took too long.", false)
                if (nav) {
                    DispatchResult("Done.", true)
                } else {
                    DispatchResult("I couldn't do that.", false)
                }
            }

            is ToolCall.SetTorch -> {
                listener.onActing(call)
                withTimeoutOrNull(timeouts.actMs) {
                    systemTools.setTorch(call.on)
                } ?: DispatchResult("That took too long.", false)
            }

            is ToolCall.SetVolume -> {
                listener.onActing(call)
                withTimeoutOrNull(timeouts.actMs) {
                    systemTools.setVolume(call.level)
                } ?: DispatchResult("That took too long.", false)
            }

            is ToolCall.SetAlarm -> {
                listener.onActing(call)
                withTimeoutOrNull(timeouts.actMs) {
                    systemTools.setAlarm(call.hour, call.minute, call.label)
                } ?: DispatchResult("That took too long.", false)
            }

            is ToolCall.Speak -> DispatchResult(call.text, true)
        }
    }
}
