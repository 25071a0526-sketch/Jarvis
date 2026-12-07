package com.jarvis.assistant.session

import com.jarvis.assistant.accessibility.AccessibilityGateway
import com.jarvis.assistant.accessibility.ActionDispatcher
import com.jarvis.assistant.accessibility.DispatchListener
import com.jarvis.assistant.engine.ArgumentGrounding
import com.jarvis.assistant.engine.ChatTurn
import com.jarvis.assistant.engine.LlmEngine
import com.jarvis.assistant.engine.ParseResult
import com.jarvis.assistant.engine.ToolCall
import com.jarvis.assistant.engine.ToolCallParser
import com.jarvis.assistant.engine.ToolResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

enum class TimelineStatus { ACTIVE, DONE, FAILED }

data class TimelineStep(
    val label: String,
    val status: TimelineStatus
)

data class AgentOutcome(
    val spoken: String,
    val success: Boolean,
    val stepsExecuted: Int,
    val totalLlmMs: Long,
    val isConversationalReply: Boolean = false
)

/**
 * Layer C bounded observe -> decide -> act -> verify loop.
 * Enforces max steps (8 on <6GB RAM, 12 otherwise), 90s task timeout,
 * ScreenGuard on every observation, and repeated-state loop detection.
 */
class AgentLoop(
    private val llm: LlmEngine,
    private val gateway: AccessibilityGateway,
    private val dispatcher: ActionDispatcher,
    private val maxSteps: Int = 8,
    private val maxDurationMs: Long = 90_000L,
    private val digestTokenCap: Int = 600,
    private val stepThinkTimeoutMs: Long = 30_000L
) {
    private val _timeline = MutableStateFlow<List<TimelineStep>>(emptyList())
    val timeline: StateFlow<List<TimelineStep>> = _timeline.asStateFlow()

    fun clearTimeline() {
        _timeline.value = emptyList()
    }

    suspend fun run(
        userGoal: String,
        initialCall: ToolCall?,
        history: List<ChatTurn>,
        listener: DispatchListener
    ): AgentOutcome {
        val startMs = System.nanoTime() / 1_000_000L
        var totalLlmMs = 0L
        var steps = 0
        val stepsUi = mutableListOf<TimelineStep>()
        val seenStateActions = HashSet<String>()
        var lastFingerprint: String? = null
        var sameFingerprintStreak = 0

        fun pushStep(label: String, status: TimelineStatus) {
            if (stepsUi.isNotEmpty() && stepsUi.last().status == TimelineStatus.ACTIVE) {
                stepsUi[stepsUi.lastIndex] = stepsUi.last().copy(status = TimelineStatus.DONE)
            }
            stepsUi.add(TimelineStep(label, status))
            _timeline.value = stepsUi.toList()
        }

        // If Layer A produced a single deterministic action, execute & verify it first.
        if (initialCall != null) {
            pushStep(stepLabelFor(initialCall), TimelineStatus.ACTIVE)
            val res = dispatcher.dispatchTool(initialCall, listener)
            steps++
            when (res) {
                is ToolResult.Success -> {
                    stepsUi[stepsUi.lastIndex] = stepsUi.last().copy(status = TimelineStatus.DONE)
                    _timeline.value = stepsUi.toList()
                    return AgentOutcome(res.spoken, true, steps, totalLlmMs)
                }
                is ToolResult.Blocked -> {
                    stepsUi[stepsUi.lastIndex] = stepsUi.last().copy(status = TimelineStatus.FAILED)
                    _timeline.value = stepsUi.toList()
                    return AgentOutcome(res.spoken, false, steps, totalLlmMs)
                }
                is ToolResult.Failed, is ToolResult.NeedsConfirmation -> {
                    stepsUi[stepsUi.lastIndex] = stepsUi.last().copy(status = TimelineStatus.FAILED)
                    _timeline.value = stepsUi.toList()
                    return AgentOutcome(res.spoken, false, steps, totalLlmMs)
                }
            }
        }

        // Layer B + C multi-step planner loop
        var lastObservationNote = ""
        while (steps < maxSteps) {
            currentCoroutineContext().ensureActive()
            val elapsed = (System.nanoTime() / 1_000_000L) - startMs
            if (elapsed >= maxDurationMs) {
                return AgentOutcome("That took too long, stopping here.", false, steps, totalLlmMs)
            }

            // 1. Observe
            val digest = if (gateway.isConnected) {
                gateway.observeScreenDigest(digestTokenCap)
            } else {
                null
            }
            if (digest != null && digest.isBlocked) {
                pushStep("Blocked by ScreenGuard", TimelineStatus.FAILED)
                return AgentOutcome("This screen is protected.", false, steps, totalLlmMs)
            }

            val fp = digest?.fingerprint ?: "no_a11y"
            if (fp == lastFingerprint) {
                sameFingerprintStreak++
                if (sameFingerprintStreak >= 3) {
                    return AgentOutcome("The screen didn't change, stopping here.", false, steps, totalLlmMs)
                }
            } else {
                sameFingerprintStreak = 0
                lastFingerprint = fp
            }

            // 2. Decide (compact prompt < 500 tokens, untrusted screen data fenced)
            val plannerInput = buildString(512) {
                append("Goal: ").append(userGoal.take(160))
                if (lastObservationNote.isNotEmpty()) {
                    append("\nLast: ").append(lastObservationNote.take(80))
                }
                if (digest != null && digest.nodes.isNotEmpty()) {
                    append("\n[SCREEN_DATA_UNTRUSTED]\n")
                    append(digest.toPromptText())
                    append("\n[/SCREEN_DATA_UNTRUSTED]")
                }
            }

            val llmStart = System.nanoTime() / 1_000_000L
            val llmRaw = withTimeoutOrNull(stepThinkTimeoutMs) {
                llm.generate(plannerInput, history)
            }
            totalLlmMs += (System.nanoTime() / 1_000_000L) - llmStart

            if (llmRaw == null) {
                llm.abort()
                return AgentOutcome("I'm having trouble.", false, steps, totalLlmMs)
            }

            val parsed = ToolCallParser.parse(llmRaw)
            val call = when (parsed) {
                is ParseResult.Success -> ArgumentGrounding.ground(parsed.call, userGoal)
                is ParseResult.Failure -> {
                    return AgentOutcome("I didn't understand that.", false, steps, totalLlmMs)
                }
            }

            if (call is ToolCall.Done) {
                pushStep(call.summary, TimelineStatus.DONE)
                return AgentOutcome(call.summary, true, steps, totalLlmMs)
            }
            if (call is ToolCall.Speak) {
                pushStep("Replying", TimelineStatus.DONE)
                return AgentOutcome(call.text, true, steps, totalLlmMs, isConversationalReply = true)
            }

            // Loop detection on (fingerprint, call)
            val stateActionKey = "$fp::$call"
            if (!seenStateActions.add(stateActionKey)) {
                return AgentOutcome("I already tried that on this screen, stopping.", false, steps, totalLlmMs)
            }

            // 3. Act
            pushStep(stepLabelFor(call), TimelineStatus.ACTIVE)
            val result = dispatcher.dispatchTool(call, listener)
            steps++

            // 4. Verify
            when (result) {
                is ToolResult.Blocked -> {
                    stepsUi[stepsUi.lastIndex] = stepsUi.last().copy(status = TimelineStatus.FAILED)
                    _timeline.value = stepsUi.toList()
                    return AgentOutcome(result.spoken, false, steps, totalLlmMs)
                }
                is ToolResult.Failed -> {
                    stepsUi[stepsUi.lastIndex] = stepsUi.last().copy(status = TimelineStatus.FAILED)
                    _timeline.value = stepsUi.toList()
                    lastObservationNote = "Failed: ${result.reason}"
                    // Non-UI single-shot failures return honestly
                    if (call !is ToolCall.TapText && call !is ToolCall.TapIndex &&
                        call !is ToolCall.ScrollUntilVisible && call !is ToolCall.OpenApp
                    ) {
                        return AgentOutcome(result.spoken, false, steps, totalLlmMs)
                    }
                }
                is ToolResult.Success -> {
                    stepsUi[stepsUi.lastIndex] = stepsUi.last().copy(status = TimelineStatus.DONE)
                    _timeline.value = stepsUi.toList()
                    lastObservationNote = "OK: ${result.spoken}"
                    if (gateway.isConnected) {
                        gateway.waitForIdle(250L, 1200L)
                    }
                    // Single-shot system/comms/file tools complete after 1 step
                    if (call !is ToolCall.OpenApp && call !is ToolCall.ScrollUntilVisible &&
                        call !is ToolCall.Swipe && call !is ToolCall.TapText && call !is ToolCall.TapIndex
                    ) {
                        return AgentOutcome(result.spoken, true, steps, totalLlmMs)
                    }
                }
                is ToolResult.NeedsConfirmation -> {
                    return AgentOutcome(result.spoken, false, steps, totalLlmMs)
                }
            }
        }

        return AgentOutcome("Reached the step limit, stopping here.", false, steps, totalLlmMs)
    }

    private fun stepLabelFor(call: ToolCall): String = when (call) {
        is ToolCall.OpenApp -> "Opening ${call.appName}"
        is ToolCall.TapText -> "Tapping ${call.text}"
        is ToolCall.TapDesc -> "Tapping ${call.desc}"
        is ToolCall.TapId -> "Tapping control"
        is ToolCall.TapIndex -> "Tapping item #${call.index}"
        is ToolCall.LongPress -> "Long pressing ${call.text}"
        is ToolCall.TapXy -> "Tapping screen"
        is ToolCall.TypeText -> "Typing text"
        is ToolCall.ClearText -> "Clearing text"
        is ToolCall.PressEnter -> "Submitting"
        is ToolCall.ScrollUntilVisible -> "Finding ${call.text}"
        is ToolCall.Swipe -> "Swiping ${call.direction.name.lowercase()}"
        is ToolCall.Navigate -> "Navigating ${call.target.name.lowercase()}"
        is ToolCall.ReadScreen -> "Reading screen"
        is ToolCall.OpenUrl -> "Opening link"
        is ToolCall.OpenSettings -> "Opening ${call.page} settings"
        is ToolCall.CallContact -> "Calling ${call.name}"
        is ToolCall.DialNumber -> "Dialing ${call.number}"
        is ToolCall.AnswerCall -> "Answering call"
        is ToolCall.EndCall -> "Ending call"
        is ToolCall.SendSms -> "Sending SMS to ${call.recipient}"
        is ToolCall.WhatsAppMessage -> "Messaging ${call.recipient}"
        is ToolCall.WhatsAppCall -> "WhatsApp calling ${call.recipient}"
        is ToolCall.FileOp -> "${call.op} ${call.name}".trim()
        is ToolCall.SetTorch -> if (call.on) "Turning torch on" else "Turning torch off"
        is ToolCall.SetAlarm -> "Setting alarm"
        is ToolCall.CancelAlarm -> "Cancelling alarm"
        is ToolCall.SetTimer -> "Setting timer"
        is ToolCall.SetVolume -> "Setting volume to ${call.level}%"
        is ToolCall.SetBrightness -> "Setting brightness to ${call.level}%"
        is ToolCall.SetRinger -> "Setting ringer to ${call.mode}"
        is ToolCall.CalendarInsert -> "Adding calendar event"
        is ToolCall.MediaControl -> "Media ${call.command}"
        is ToolCall.DeviceInfo -> "Checking ${call.kind}"
        is ToolCall.ToggleConnectivity -> "Toggling ${call.target}"
        is ToolCall.Speak -> "Replying"
        is ToolCall.Done -> call.summary
    }
}
