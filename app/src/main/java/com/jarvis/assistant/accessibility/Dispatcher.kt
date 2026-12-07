package com.jarvis.assistant.accessibility

import com.jarvis.assistant.data.Prefs
import com.jarvis.assistant.engine.NavTarget
import com.jarvis.assistant.engine.ToolCall
import com.jarvis.assistant.engine.ToolResult
import com.jarvis.assistant.session.SessionTimeouts
import com.jarvis.assistant.tools.CommsToolsApi
import com.jarvis.assistant.tools.ContactMatch
import com.jarvis.assistant.tools.FileToolsApi
import com.jarvis.assistant.tools.SessionFileMemory
import com.jarvis.assistant.tools.SystemToolsApi
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

data class DispatchResult(val spoken: String, val ok: Boolean)

interface DispatchListener {
    fun onConfirming()
    fun onActing(call: ToolCall)
}

interface ActionDispatcher {
    suspend fun dispatch(call: ToolCall, listener: DispatchListener): DispatchResult
    suspend fun dispatchTool(call: ToolCall, listener: DispatchListener): ToolResult {
        val res = dispatch(call, listener)
        return if (res.ok) ToolResult.Success(res.spoken) else ToolResult.Failed(res.spoken, "failed")
    }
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
    private val riskSource: DynamicPackageRiskSource = EmptyRiskSource,
    private val commsTools: CommsToolsApi? = null,
    private val fileTools: FileToolsApi? = null,
    private val sessionFileMemory: SessionFileMemory = SessionFileMemory()
) : ActionDispatcher {

    override suspend fun dispatch(call: ToolCall, listener: DispatchListener): DispatchResult {
        return when (val r = dispatchTool(call, listener)) {
            is ToolResult.Success -> DispatchResult(r.spoken, true)
            is ToolResult.Failed -> DispatchResult(r.spoken, false)
            is ToolResult.Blocked -> DispatchResult(r.spoken, false)
            is ToolResult.NeedsConfirmation -> DispatchResult(r.spoken, false)
        }
    }

    override suspend fun dispatchTool(call: ToolCall, listener: DispatchListener): ToolResult {
        val pkg = gateway.foregroundPackage()
        if (pkg != null && SecurePolicy.isBlocked(
                packageName = pkg,
                blocklist = prefs.secureBlocklist,
                appLabel = riskSource.appLabelFor(pkg),
                dynamicUpiPackages = riskSource.upiPackages()
            )
        ) {
            return ToolResult.Blocked("This screen is protected.", "secure_foreground")
        }

        val tier = ActionPolicy.classify(call)
        if (tier == ActionTier.BLOCKED) {
            return ToolResult.Blocked("That action is blocked.", "action_policy_blocked")
        }

        val isScreenTool = call is ToolCall.OpenApp ||
            call is ToolCall.TapText ||
            call is ToolCall.TapDesc ||
            call is ToolCall.TapId ||
            call is ToolCall.TapIndex ||
            call is ToolCall.LongPress ||
            call is ToolCall.TapXy ||
            call is ToolCall.TypeText ||
            call is ToolCall.ClearText ||
            call is ToolCall.PressEnter ||
            call is ToolCall.ScrollUntilVisible ||
            call is ToolCall.Swipe ||
            call is ToolCall.Navigate ||
            call is ToolCall.ReadScreen

        if (isScreenTool && !gateway.isConnected) {
            return ToolResult.Failed("Please enable the accessibility service.", "a11y_disconnected")
        }

        if (isScreenTool && gateway.isDeviceLocked()) {
            return ToolResult.Failed("Unlock your phone first.", "device_locked")
        }

        val isUiInteractionTool = isScreenTool && call !is ToolCall.OpenApp

        if (isUiInteractionTool && pkg == ownPackage) {
            return ToolResult.Failed("Nothing to act on.", "own_package")
        }

        val isNodeTool = call is ToolCall.TapText ||
            call is ToolCall.TapDesc ||
            call is ToolCall.TapId ||
            call is ToolCall.TapIndex ||
            call is ToolCall.LongPress ||
            call is ToolCall.TypeText ||
            call is ToolCall.ClearText ||
            call is ToolCall.PressEnter ||
            call is ToolCall.ScrollUntilVisible ||
            call is ToolCall.ReadScreen

        if (isNodeTool && gateway.hasProtectedRoot()) {
            return ToolResult.Blocked("This screen is protected.", "protected_root")
        }

        // ScreenGuard: inspect live window before ANY accessibility action or screen read.
        if (isUiInteractionTool) {
            val guardResult = gateway.inspectScreenGuard()
            if (guardResult is ScreenGuardResult.Blocked) {
                return ToolResult.Blocked("This screen is protected.", guardResult.code)
            }
        }

        // Handle CONFIRM-tier UI taps/types
        if (tier == ActionTier.CONFIRM && (call is ToolCall.TapText || call is ToolCall.TapDesc || call is ToolCall.TapId || call is ToolCall.LongPress || call is ToolCall.TypeText || call is ToolCall.ScrollUntilVisible)) {
            listener.onConfirming()
            val label = when (call) {
                is ToolCall.TapText -> "tap ${call.text}"
                is ToolCall.TapDesc -> "tap ${call.desc}"
                is ToolCall.TapId -> "tap ${call.viewId}"
                is ToolCall.LongPress -> "long press ${call.text}"
                is ToolCall.TypeText -> "type that text"
                is ToolCall.ScrollUntilVisible -> "find ${call.text}"
                else -> "perform this action"
            }
            if (!consentGate.requestConsent(label)) {
                return ToolResult.Failed("Cancelled.", "user_cancelled")
            }
        }

        return when (call) {
            is ToolCall.OpenApp -> {
                val resolved = appResolver.resolve(call.appName)
                    ?: return ToolResult.Failed("I couldn't find that app.", "app_not_found")
                if (SecurePolicy.isBlocked(
                        packageName = resolved.packageName,
                        blocklist = prefs.secureBlocklist,
                        appLabel = resolved.label,
                        dynamicUpiPackages = riskSource.upiPackages()
                    )
                ) {
                    return ToolResult.Blocked("That app is blocked.", "secure_target_app")
                }
                listener.onActing(call)
                val launched = withTimeoutOrNull(timeouts.actMs) {
                    gateway.launchPackage(resolved.packageName)
                } ?: return ToolResult.Failed("That took too long.", "timeout")
                if (launched) {
                    ToolResult.Success("Opening ${resolved.label}.")
                } else {
                    ToolResult.Failed("I couldn't find that app.", "launch_failed")
                }
            }

            is ToolCall.TapText -> execBool(call, listener, "Tapped.", "I couldn't find that.") {
                gateway.clickNodeWithText(call.text)
            }

            is ToolCall.TapDesc -> execBool(call, listener, "Tapped.", "I couldn't find that.") {
                gateway.clickNodeByDesc(call.desc)
            }

            is ToolCall.TapId -> execBool(call, listener, "Tapped.", "I couldn't find that.") {
                gateway.clickNodeById(call.viewId)
            }

            is ToolCall.TapIndex -> execBool(call, listener, "Tapped.", "I couldn't tap that item.") {
                gateway.clickNodeByIndex(call.index)
            }

            is ToolCall.LongPress -> execBool(call, listener, "Done.", "I couldn't long press that.") {
                gateway.longPressNodeWithText(call.text)
            }

            is ToolCall.TapXy -> execBool(call, listener, "Tapped.", "I couldn't tap there.") {
                gateway.tapXy(call.x, call.y)
            }

            is ToolCall.TypeText -> execBool(call, listener, "Typed.", "No text field focused.") {
                gateway.setFocusedInputText(call.text)
            }

            is ToolCall.ClearText -> execBool(call, listener, "Cleared.", "No text field focused.") {
                gateway.clearFocusedInputText()
            }

            is ToolCall.PressEnter -> execBool(call, listener, "Submitted.", "Couldn't submit.") {
                gateway.pressImeAction()
            }

            is ToolCall.ScrollUntilVisible -> execBool(call, listener, "Found ${call.text}.", "I couldn't find ${call.text}.") {
                gateway.scrollUntilTextVisible(call.text, call.direction)
            }

            is ToolCall.Swipe -> execBool(call, listener, "Done.", "I couldn't do that.") {
                gateway.swipe(call.direction)
            }

            is ToolCall.Navigate -> {
                listener.onActing(call)
                val nav = withTimeoutOrNull(timeouts.actMs) {
                    gateway.performGlobal(call.target)
                } ?: return ToolResult.Failed("That took too long.", "timeout")
                if (nav) {
                    val msg = when (call.target) {
                        NavTarget.SCREENSHOT -> "Screenshot taken."
                        NavTarget.LOCK_SCREEN -> "Screen locked."
                        else -> "Done."
                    }
                    ToolResult.Success(msg)
                } else {
                    ToolResult.Failed("I couldn't do that.", "global_action_failed")
                }
            }

            is ToolCall.ReadScreen -> {
                listener.onActing(call)
                val digest = gateway.observeScreenDigest(600)
                if (digest.isBlocked) {
                    return ToolResult.Blocked("This screen is protected.", digest.blockedReason ?: "blocked")
                }
                val snippets = digest.nodes
                    .mapNotNull { it.text ?: it.contentDescription }
                    .distinct()
                    .take(6)
                if (snippets.isEmpty()) {
                    ToolResult.Success("Nothing readable on screen.")
                } else {
                    ToolResult.Success(snippets.joinToString(", ").take(240))
                }
            }

            is ToolCall.OpenUrl -> {
                listener.onActing(call)
                val res = systemTools.openUrl(call.url)
                if (res.ok) ToolResult.Success(res.spoken) else ToolResult.Failed(res.spoken, "open_url_failed")
            }

            is ToolCall.OpenSettings -> {
                listener.onActing(call)
                val res = systemTools.openSettingsPage(call.page)
                if (res.ok) ToolResult.Success(res.spoken) else ToolResult.Failed(res.spoken, "open_settings_failed")
            }

            is ToolCall.CallContact -> handleCallContact(call, listener)
            is ToolCall.DialNumber -> {
                val comms = commsTools ?: return ToolResult.Failed("Calling unavailable.", "no_comms")
                listener.onActing(call)
                val (ok, msg) = comms.dialNumber(call.number)
                if (ok) ToolResult.Success(msg) else ToolResult.Failed(msg, "dial_failed")
            }
            is ToolCall.AnswerCall -> {
                val comms = commsTools ?: return ToolResult.Failed("Calling unavailable.", "no_comms")
                listener.onActing(call)
                val (ok, msg) = comms.answerCall()
                if (ok) ToolResult.Success(msg) else ToolResult.Failed(msg, "answer_failed")
            }
            is ToolCall.EndCall -> {
                val comms = commsTools ?: return ToolResult.Failed("Calling unavailable.", "no_comms")
                listener.onActing(call)
                val (ok, msg) = comms.endCall()
                if (ok) ToolResult.Success(msg) else ToolResult.Failed(msg, "end_call_failed")
            }
            is ToolCall.SendSms -> handleSendSms(call, listener)
            is ToolCall.WhatsAppMessage -> handleWhatsAppMessage(call, listener)
            is ToolCall.WhatsAppCall -> handleWhatsAppCall(call, listener)
            is ToolCall.FileOp -> handleFileOp(call, listener)

            is ToolCall.SetTorch -> {
                listener.onActing(call)
                val r = withTimeoutOrNull(timeouts.actMs) { systemTools.setTorch(call.on) }
                    ?: return ToolResult.Failed("That took too long.", "timeout")
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "torch_failed")
            }

            is ToolCall.SetVolume -> {
                listener.onActing(call)
                val r = withTimeoutOrNull(timeouts.actMs) { systemTools.setVolume(call.level, call.stream) }
                    ?: return ToolResult.Failed("That took too long.", "timeout")
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "volume_failed")
            }

            is ToolCall.SetBrightness -> {
                listener.onActing(call)
                val r = systemTools.setBrightness(call.level)
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "brightness_failed")
            }

            is ToolCall.SetRinger -> {
                listener.onActing(call)
                val r = systemTools.setRinger(call.mode)
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "ringer_failed")
            }

            is ToolCall.SetAlarm -> {
                listener.onActing(call)
                val r = withTimeoutOrNull(timeouts.actMs) { systemTools.setAlarm(call.hour, call.minute, call.label) }
                    ?: return ToolResult.Failed("That took too long.", "timeout")
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "alarm_failed")
            }

            is ToolCall.CancelAlarm -> {
                listener.onActing(call)
                val r = systemTools.cancelAlarm(call.label)
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "cancel_alarm_failed")
            }

            is ToolCall.SetTimer -> {
                listener.onActing(call)
                val r = systemTools.setTimer(call.seconds, call.label)
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "timer_failed")
            }

            is ToolCall.CalendarInsert -> {
                listener.onActing(call)
                val r = systemTools.calendarInsert(call.title, call.startMillis, call.durationMin)
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "calendar_failed")
            }

            is ToolCall.MediaControl -> {
                listener.onActing(call)
                val r = systemTools.mediaControl(call.command)
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "media_failed")
            }

            is ToolCall.DeviceInfo -> {
                listener.onActing(call)
                val r = systemTools.deviceInfo(call.kind)
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "info_failed")
            }

            is ToolCall.ToggleConnectivity -> {
                listener.onConfirming()
                val verb = if (call.enable) "turn on" else "turn off"
                if (!consentGate.requestConsent("$verb ${call.target}")) {
                    return ToolResult.Failed("Cancelled.", "user_cancelled")
                }
                listener.onActing(call)
                val r = systemTools.openSettingsPage(call.target)
                if (r.ok) ToolResult.Success(r.spoken) else ToolResult.Failed(r.spoken, "connectivity_failed")
            }

            is ToolCall.Speak -> ToolResult.Success(call.text)
            is ToolCall.Done -> ToolResult.Success(call.summary)
        }
    }

    private suspend fun execBool(
        call: ToolCall,
        listener: DispatchListener,
        okMsg: String,
        failMsg: String,
        block: suspend () -> Boolean
    ): ToolResult {
        listener.onActing(call)
        val ok = withTimeoutOrNull(timeouts.actMs) { block() }
            ?: return ToolResult.Failed("That took too long.", "timeout")
        return if (ok) ToolResult.Success(okMsg) else ToolResult.Failed(failMsg, "action_failed")
    }

    private suspend fun handleCallContact(call: ToolCall.CallContact, listener: DispatchListener): ToolResult {
        val comms = commsTools ?: return ToolResult.Failed("Calling unavailable.", "no_comms")
        return when (val match = comms.resolveContact(call.name)) {
            ContactMatch.PermissionMissing -> ToolResult.Failed("I need contacts permission.", "contacts_denied")
            ContactMatch.NotFound -> ToolResult.Failed("I couldn't find ${call.name} in your contacts.", "contact_not_found")
            is ContactMatch.Ambiguous -> {
                val names = match.candidates.joinToString(", ") { it.displayName }
                ToolResult.Failed("I found multiple contacts: $names. Which one should I call?", "ambiguous_contact")
            }
            is ContactMatch.ExactOrSingle -> {
                listener.onConfirming()
                val prompt = "Call ${match.entry.displayName} (${match.entry.phoneNumber})"
                if (!consentGate.requestConsent(prompt)) {
                    return ToolResult.Failed("Cancelled.", "user_cancelled")
                }
                listener.onActing(call)
                val (ok, msg) = comms.placeCall(match.entry.phoneNumber)
                if (ok) ToolResult.Success(msg) else ToolResult.Failed(msg, "call_failed")
            }
        }
    }

    private suspend fun handleSendSms(call: ToolCall.SendSms, listener: DispatchListener): ToolResult {
        val comms = commsTools ?: return ToolResult.Failed("SMS unavailable.", "no_comms")
        val targetNumber: String
        val targetLabel: String
        if (call.recipient.count { it.isDigit() } >= 7) {
            targetNumber = call.recipient
            targetLabel = call.recipient
        } else {
            when (val match = comms.resolveContact(call.recipient)) {
                ContactMatch.PermissionMissing -> return ToolResult.Failed("I need contacts permission.", "contacts_denied")
                ContactMatch.NotFound -> return ToolResult.Failed("I couldn't find ${call.recipient} in contacts.", "contact_not_found")
                is ContactMatch.Ambiguous -> {
                    val names = match.candidates.joinToString(", ") { it.displayName }
                    return ToolResult.Failed("Multiple matches: $names. Please be more specific.", "ambiguous_contact")
                }
                is ContactMatch.ExactOrSingle -> {
                    targetNumber = match.entry.phoneNumber
                    targetLabel = match.entry.displayName
                }
            }
        }

        listener.onConfirming()
        val prompt = "Send SMS to $targetLabel: \"${call.body.take(80)}\""
        if (!consentGate.requestConsent(prompt)) {
            return ToolResult.Failed("Cancelled.", "user_cancelled")
        }
        listener.onActing(call)
        val (ok, msg) = comms.sendSms(targetNumber, call.body)
        return if (ok) ToolResult.Success(msg) else ToolResult.Failed(msg, "sms_failed")
    }

    private suspend fun handleWhatsAppMessage(call: ToolCall.WhatsAppMessage, listener: DispatchListener): ToolResult {
        val comms = commsTools ?: return ToolResult.Failed("WhatsApp unavailable.", "no_comms")
        val target = when (val match = comms.resolveContact(call.recipient)) {
            is ContactMatch.ExactOrSingle -> match.entry.phoneNumber to match.entry.displayName
            else -> call.recipient to call.recipient
        }
        listener.onConfirming()
        val prompt = "Send WhatsApp to ${target.second}: \"${call.body.take(80)}\""
        if (!consentGate.requestConsent(prompt)) {
            return ToolResult.Failed("Cancelled.", "user_cancelled")
        }
        listener.onActing(call)
        val (ok, msg) = comms.openWhatsAppChat(target.first, call.body)
        if (!ok) return ToolResult.Failed(msg, "wa_open_failed")
        if (gateway.isConnected) {
            gateway.waitForWindowChange(2500L)
            gateway.clickNodeByDesc("Send")
        }
        return ToolResult.Success("WhatsApp message prepared for ${target.second}.")
    }

    private suspend fun handleWhatsAppCall(call: ToolCall.WhatsAppCall, listener: DispatchListener): ToolResult {
        val comms = commsTools ?: return ToolResult.Failed("WhatsApp unavailable.", "no_comms")
        val target = when (val match = comms.resolveContact(call.recipient)) {
            is ContactMatch.ExactOrSingle -> match.entry.phoneNumber to match.entry.displayName
            else -> call.recipient to call.recipient
        }
        listener.onConfirming()
        if (!consentGate.requestConsent("WhatsApp call ${target.second}")) {
            return ToolResult.Failed("Cancelled.", "user_cancelled")
        }
        listener.onActing(call)
        val (ok, msg) = comms.openWhatsAppChat(target.first, null)
        if (!ok) return ToolResult.Failed(msg, "wa_open_failed")
        if (gateway.isConnected) {
            gateway.waitForWindowChange(2500L)
            gateway.clickNodeByDesc("Voice call")
        }
        return ToolResult.Success("Calling ${target.second} on WhatsApp.")
    }

    private suspend fun handleFileOp(call: ToolCall.FileOp, listener: DispatchListener): ToolResult {
        val files = fileTools ?: return ToolResult.Failed("File tools unavailable.", "no_files")
        val op = call.op.lowercase(Locale.US)
        val resolvedName = sessionFileMemory.resolveName(call.name)
            ?: if (op == "list") "" else return ToolResult.Failed("Which file do you mean?", "missing_file_name")

        if (op == "delete" || op == "overwrite" || op == "move") {
            listener.onConfirming()
            val prompt = when (op) {
                "delete" -> "Delete file $resolvedName"
                "overwrite" -> "Overwrite file $resolvedName"
                else -> "Move file $resolvedName to ${call.targetName}"
            }
            if (!consentGate.requestConsent(prompt)) {
                return ToolResult.Failed("Cancelled.", "user_cancelled")
            }
        }

        listener.onActing(call)
        val (ok, msg) = when (op) {
            "create_file" -> files.createFile(resolvedName, call.content, call.format)
            "create_folder" -> files.createFolder(resolvedName)
            "append" -> files.appendFile(resolvedName, call.content)
            "overwrite" -> files.overwriteFile(resolvedName, call.content, call.format)
            "rename" -> files.renameFile(resolvedName, call.targetName)
            "move" -> files.moveFile(resolvedName, call.targetName)
            "copy" -> files.copyFile(resolvedName, call.targetName)
            "delete" -> files.deleteFile(resolvedName)
            "list" -> files.listFiles(resolvedName)
            else -> false to "Unknown file operation."
        }
        if (ok && op in setOf("create_file", "append", "overwrite", "rename", "copy")) {
            val tracked = if (op == "rename" || op == "copy") call.targetName else resolvedName
            if (tracked.isNotBlank()) sessionFileMemory.record(tracked)
        }
        return if (ok) ToolResult.Success(msg) else ToolResult.Failed(msg, "file_op_failed")
    }
}
