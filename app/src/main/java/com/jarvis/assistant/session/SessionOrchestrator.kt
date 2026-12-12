package com.jarvis.assistant.session

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.jarvis.assistant.accessibility.AccessibilityGateway
import com.jarvis.assistant.accessibility.ActionDispatcher
import com.jarvis.assistant.accessibility.DispatchListener
import com.jarvis.assistant.audio.AudioFocusHelper
import com.jarvis.assistant.audio.AudioInput
import com.jarvis.assistant.audio.Earcon
import com.jarvis.assistant.audio.RecordResult
import com.jarvis.assistant.data.Prefs
import com.jarvis.assistant.engine.ArgumentGrounding
import com.jarvis.assistant.engine.ChatTurn
import com.jarvis.assistant.engine.DeviceProfile
import com.jarvis.assistant.engine.FastPathRouter
import com.jarvis.assistant.engine.LlmEngine
import com.jarvis.assistant.engine.ModelCorruptException
import com.jarvis.assistant.engine.ModelMissingException
import com.jarvis.assistant.engine.ModelOomException
import com.jarvis.assistant.engine.NoopFastPathRouter
import com.jarvis.assistant.engine.ReadRequestGuard
import com.jarvis.assistant.engine.ToolCall
import com.jarvis.assistant.engine.TtsEngine
import com.jarvis.assistant.engine.WarmModelManager
import com.jarvis.assistant.engine.WhisperEngine
import com.jarvis.assistant.error.DiagnosticsStore
import com.jarvis.assistant.error.ErrorReporter
import com.jarvis.assistant.notify.ActionLabels
import com.jarvis.assistant.notify.TaskNotifier
import com.jarvis.assistant.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

data class SessionChatBubble(val isUser: Boolean, val text: String)

class SessionOrchestrator(
    context: Context,
    private val prefs: Prefs,
    private val recorder: AudioInput,
    private val whisper: WhisperEngine,
    private val llm: LlmEngine,
    private val tts: TtsEngine,
    private val scope: CoroutineScope,
    private val timeouts: SessionTimeouts = SessionTimeouts(),
    private val dispatcher: ActionDispatcher,
    private val gateway: AccessibilityGateway,
    private val uiVisibleProvider: () -> Boolean,
    private val taskNotifier: TaskNotifier,
    private val warmModelManager: WarmModelManager = WarmModelManager(
        whisper = whisper,
        llm = llm,
        tts = tts,
        scope = scope,
        idleTimeoutMsProvider = { prefs.warmIdleTimeoutMs }
    ),
    private val fastPathRouter: FastPathRouter = NoopFastPathRouter,
    private val audioFocusHelper: AudioFocusHelper? = AudioFocusHelper(context),
    private val deviceProfile: DeviceProfile? = null
) {
    private val appContext = context.applicationContext
    private val ownPackage = appContext.packageName

    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _liveTranscript = MutableStateFlow("")
    val liveTranscript: StateFlow<String> = _liveTranscript.asStateFlow()

    private val _lastReply = MutableStateFlow("")
    val lastReply: StateFlow<String> = _lastReply.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _chatBubbles = MutableStateFlow<List<SessionChatBubble>>(emptyList())
    val chatBubbles: StateFlow<List<SessionChatBubble>> = _chatBubbles.asStateFlow()

    private val _timeline = MutableStateFlow<List<TimelineStep>>(emptyList())
    val timeline: StateFlow<List<TimelineStep>> = _timeline.asStateFlow()

    private val _effects = MutableSharedFlow<SessionEffect>(
        replay = 0,
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val effects: SharedFlow<SessionEffect> = _effects.asSharedFlow()

    private val sessionLock = Any()
    private val history = ArrayList<ChatTurn>(MAX_HISTORY_TURNS + 1)

    @Volatile
    private var isActiveSession: Boolean = false

    @Volatile
    private var sessionJob: Job? = null

    @Volatile
    internal var lastTrigger: SessionTrigger? = null
        private set

    @Volatile
    private var launchedWakeUi: Boolean = false

    @Volatile
    private var sessionStartElapsedMs: Long = 0L

    fun isSessionActive(): Boolean = isActiveSession

    fun startSession(trigger: SessionTrigger) {
        synchronized(sessionLock) {
            if (isActiveSession) {
                return
            }
            sessionStartElapsedMs = SystemClock.elapsedRealtime()
            isActiveSession = true
            lastTrigger = trigger
            warmModelManager.onSessionStarted()
            audioFocusHelper?.requestTransientFocus()
            setState(SessionState.Listening)

            sessionJob = scope.launch(Dispatchers.Default) {
                try {
                    runSessionLoop()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: ModelCorruptException) {
                    ErrorReporter.e("E02_MODEL_CORRUPT", e)
                    handleSessionError(e, "A model file is corrupt. Please re-import it.")
                } catch (e: ModelMissingException) {
                    ErrorReporter.e("E03_MODEL_MISSING", e)
                    handleSessionError(e, "I'm not ready yet.")
                } catch (e: ModelOomException) {
                    ErrorReporter.e("E04_MODEL_OOM", e)
                    handleSessionError(e, "I need more memory. Close some apps.")
                } catch (e: OutOfMemoryError) {
                    ErrorReporter.e("E04_OOM", e)
                    handleSessionError(e, "I need more memory. Close some apps.")
                } catch (t: Throwable) {
                    ErrorReporter.e("E10_SESSION_ERR", t)
                    handleSessionError(t, "I didn't understand that.")
                } finally {
                    withContext(NonCancellable) {
                        cleanup()
                    }
                }
            }
        }
    }

    /**
     * Global kill switch: cancels any running task, aborts native inference,
     * stops TTS, and resets to Idle within 300ms.
     */
    fun killSwitch(): Boolean {
        val jobToCancel: Job?
        synchronized(sessionLock) {
            if (!isActiveSession) {
                tts.stop()
                return false
            }
            jobToCancel = sessionJob
        }
        tts.stop()
        llm.abort()
        whisper.abort()
        jobToCancel?.cancel()
        if (jobToCancel == null) {
            cleanup()
        }
        return true
    }

    fun endSession() {
        killSwitch()
    }

    private suspend fun runSessionLoop() = coroutineScope {
        val mem = deviceProfile?.memorySnapshot()
        if (mem != null && !DeviceProfile.hasEnoughMemoryToStart(mem.availRamMb, mem.lowMemory)) {
            ErrorReporter.w("E04_LOW_MEMORY_GUARD")
            speakErrorText("Memory is too low right now. Please close some apps.")
            return@coroutineScope
        }

        val constrained = mem != null && DeviceProfile.isConstrainedRam(mem.totalRamGb)
        // Keep Whisper + TTS warm without loading LLM upfront; LLM is loaded lazily only when Layer A misses.
        val preloadJob = async {
            if (constrained) {
                whisper.load()
                tts.load()
            } else {
                warmModelManager.ensureSttAndTtsLoaded()
            }
        }

        if (lastTrigger == SessionTrigger.WakeWord) {
            Earcon.play()
            if (gateway.isConnected && !uiVisibleProvider()) {
                val launchIntent = Intent(appContext, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(MainActivity.EXTRA_FROM_WAKE, true)
                }
                if (gateway.startActivityFromService(launchIntent)) {
                    val deadline = SystemClock.elapsedRealtime() + WAKE_UI_WAIT_MS
                    while (SystemClock.elapsedRealtime() < deadline && !uiVisibleProvider()) {
                        delay(50L)
                    }
                    if (uiVisibleProvider()) {
                        launchedWakeUi = true
                    }
                }
            }
            delay(WAKE_EARCON_DELAY_MS)
        }
        var isFollowUp = false

        while (true) {
            if (isFollowUp) {
                setState(SessionState.Listening)
            }

            if (tts.isSpeaking.value) {
                tts.isSpeaking.first { !it }
            }
            delay(PRE_RECORD_DELAY_MS)
            val wakeToListeningMs = if (!isFollowUp) {
                (SystemClock.elapsedRealtime() - sessionStartElapsedMs).coerceAtLeast(0L)
            } else {
                0L
            }

            val noSpeechTimeout = if (isFollowUp) timeouts.followUpMs else timeouts.noSpeechMs
            val recordStartMs = SystemClock.elapsedRealtime()
            val recordResult = recorder.recordUtterance(
                noSpeechTimeoutMs = noSpeechTimeout,
                trailingSilenceMs = timeouts.trailingSilenceMs,
                maxMs = timeouts.maxUtteranceMs,
                onAmplitude = { amp -> _amplitude.value = amp }
            )
            val recordMs = SystemClock.elapsedRealtime() - recordStartMs

            val pcm = when (recordResult) {
                is RecordResult.Speech -> recordResult.pcm
                RecordResult.NoSpeech -> return@coroutineScope
                RecordResult.PermissionDenied -> {
                    ErrorReporter.w("E20_MIC_DENIED")
                    speakErrorText("I need microphone access.")
                    return@coroutineScope
                }
                is RecordResult.Failure -> {
                    throw IllegalStateException(recordResult.reason)
                }
            }

            setState(SessionState.Transcribing)
            preloadJob.await()

            val sttStart = SystemClock.elapsedRealtime()
            val rawTranscript = withTimeoutOrNull(timeouts.transcribeMs) {
                whisper.transcribe(pcm)
            }
            val sttMs = SystemClock.elapsedRealtime() - sttStart
            if (rawTranscript == null) {
                whisper.abort()
                ErrorReporter.w("E11_STT_TIMEOUT")
                speakErrorText("I'm having trouble.")
                return@coroutineScope
            }

            val transcript = sanitizeTranscript(rawTranscript)
            if (transcript.count { !it.isWhitespace() } < 2) {
                return@coroutineScope
            }
            _liveTranscript.value = transcript
            _chatBubbles.value = (_chatBubbles.value + SessionChatBubble(true, transcript)).takeLast(12)

            if (isSpokenKillCommand(transcript)) {
                return@coroutineScope
            }

            if (ReadRequestGuard.isReadRequest(transcript)) {
                speakReply("I can't read messages.", sttMs = sttMs, llmMs = 0L)
                return@coroutineScope
            }

            // Deterministic LLM-free fast-path hook (Layer A)
            val fastCall = fastPathRouter.route(transcript)
            if (fastCall is ToolCall.Speak) {
                val replyText = filterOutput(fastCall.text)
                _chatBubbles.value = (_chatBubbles.value + SessionChatBubble(false, replyText)).takeLast(12)
                speakReply(
                    text = replyText,
                    sttMs = sttMs,
                    llmMs = 0L,
                    wakeToListeningMs = wakeToListeningMs,
                    recordMs = recordMs
                )
                isFollowUp = true
                continue
            }

            val maxSteps = mem?.let { DeviceProfile.effectiveMaxAgentSteps(it.totalRamGb) } ?: 8
            val digestCap = mem?.let { DeviceProfile.effectiveDigestTokenCap(it.totalRamGb) } ?: 600

            var llmLoadMs = 0L
            if (fastCall == null) {
                setState(SessionState.Thinking)
                if (!llm.isLoaded) {
                    val loadStart = SystemClock.elapsedRealtime()
                    llm.load()
                    llmLoadMs = SystemClock.elapsedRealtime() - loadStart
                }
            }

            val agentLoop = AgentLoop(
                llm = llm,
                gateway = gateway,
                dispatcher = dispatcher,
                maxSteps = maxSteps,
                maxDurationMs = 90_000L,
                digestTokenCap = digestCap,
                stepThinkTimeoutMs = timeouts.thinkMs
            )

            val timelineJob = scope.launch(Dispatchers.Default) {
                agentLoop.timeline.collect { steps ->
                    _timeline.value = steps
                }
            }

            val outcome = try {
                val needsMinimize = fastCall is ToolCall.TapText ||
                    fastCall is ToolCall.TypeText ||
                    fastCall is ToolCall.Swipe ||
                    fastCall is ToolCall.Navigate

                if (needsMinimize && uiVisibleProvider()) {
                    _effects.tryEmit(SessionEffect.MoveAppToBack)
                    val deadline = SystemClock.elapsedRealtime() + MINIMIZE_WAIT_MS
                    while (SystemClock.elapsedRealtime() < deadline) {
                        val fg = gateway.foregroundPackage()
                        if (fg != null && fg != ownPackage) {
                            break
                        }
                        delay(50L)
                    }
                }

                val actionLabel = fastCall?.let { ActionLabels.forCall(it) }
                val dispatchStartMs = SystemClock.elapsedRealtime()
                val resOutcome = agentLoop.run(
                    userGoal = transcript,
                    initialCall = fastCall?.let { ArgumentGrounding.ground(it, transcript) },
                    history = history.toList(),
                    listener = object : DispatchListener {
                        override fun onConfirming() {
                            setState(SessionState.Confirming)
                        }

                        override fun onActing(call: ToolCall) {
                            setState(SessionState.Acting)
                            val lbl = ActionLabels.forCall(call) ?: actionLabel
                            if (lbl != null) {
                                taskNotifier.running(lbl)
                            }
                        }
                    }
                )
                val dispatchTotalMs = (SystemClock.elapsedRealtime() - dispatchStartMs - resOutcome.totalLlmMs).coerceAtLeast(0L)
                resOutcome to dispatchTotalMs
            } finally {
                timelineJob.cancel()
            }

            val (agentOutcome, dispatchMs) = outcome
            val replyText = filterOutput(agentOutcome.spoken)
            _chatBubbles.value = (_chatBubbles.value + SessionChatBubble(false, replyText)).takeLast(12)
            if (agentOutcome.isConversationalReply) {
                recordHistoryTurn(transcript, agentOutcome.spoken)
                speakReply(
                    text = replyText,
                    sttMs = sttMs,
                    llmMs = agentOutcome.totalLlmMs,
                    wakeToListeningMs = wakeToListeningMs,
                    recordMs = recordMs,
                    llmLoadMs = llmLoadMs,
                    dispatchMs = dispatchMs
                )
                isFollowUp = true
            } else {
                speakReply(
                    text = replyText,
                    sttMs = sttMs,
                    llmMs = agentOutcome.totalLlmMs,
                    wakeToListeningMs = wakeToListeningMs,
                    recordMs = recordMs,
                    llmLoadMs = llmLoadMs,
                    dispatchMs = dispatchMs
                )
                return@coroutineScope
            }
        }
    }

    private suspend fun speakReply(
        text: String,
        sttMs: Long = 0L,
        llmMs: Long = 0L,
        wakeToListeningMs: Long = 0L,
        recordMs: Long = 0L,
        llmLoadMs: Long = 0L,
        dispatchMs: Long = 0L
    ) {
        setState(SessionState.Speaking)
        _lastReply.value = text
        tts.load()
        val ampJob = scope.launch(Dispatchers.Default) {
            tts.amplitude.collect { amp ->
                _amplitude.value = amp
            }
        }
        val ttsStart = SystemClock.elapsedRealtime()
        try {
            tts.speak(text)
        } finally {
            ampJob.cancel()
            val ttsMs = SystemClock.elapsedRealtime() - ttsStart
            DiagnosticsStore.recordLatency(
                sttMs = sttMs,
                llmMs = llmMs,
                ttsMs = ttsMs,
                wakeToListeningMs = wakeToListeningMs,
                recordMs = recordMs,
                llmLoadMs = llmLoadMs,
                dispatchMs = dispatchMs,
                ttsFirstAudioMs = tts.lastFirstAudioMs
            )
        }
    }

    private suspend fun handleSessionError(error: Throwable, spokenMessage: String) {
        Log.i("JARVIS", "error=${error::class.simpleName}")
        setState(SessionState.Error(spokenMessage))
        try {
            speakErrorText(spokenMessage)
        } catch (ttsError: Throwable) {
            if (ttsError is CancellationException) throw ttsError
            ErrorReporter.e("E01_TTS_UNAVAILABLE", ttsError)
        }
    }

    private suspend fun speakErrorText(text: String) {
        _lastReply.value = text
        tts.load()
        val ampJob = scope.launch(Dispatchers.Default) {
            tts.amplitude.collect { amp ->
                _amplitude.value = amp
            }
        }
        try {
            tts.speak(text)
        } finally {
            ampJob.cancel()
        }
    }

    private fun cleanup() {
        synchronized(sessionLock) {
            if (!isActiveSession) {
                return
            }
            tts.stop()
            llm.abort()
            whisper.abort()
            audioFocusHelper?.abandonFocus()

            _liveTranscript.value = ""
            _lastReply.value = ""
            _amplitude.value = 0f
            _chatBubbles.value = emptyList()
            _timeline.value = emptyList()
            history.clear()
            lastTrigger = null
            sessionJob = null

            if (launchedWakeUi) {
                launchedWakeUi = false
                _effects.tryEmit(SessionEffect.FinishLaunchedUi)
            }

            taskNotifier.cancelAll()
            setState(SessionState.Idle)
            isActiveSession = false
            warmModelManager.onSessionEnded()
        }
    }

    private fun setState(newState: SessionState) {
        _state.value = newState
        val label = when (newState) {
            SessionState.Idle -> "Idle"
            SessionState.Listening -> "Listening"
            SessionState.Transcribing -> "Transcribing"
            SessionState.Thinking -> "Thinking"
            SessionState.Confirming -> "Confirming"
            SessionState.Acting -> "Acting"
            SessionState.Speaking -> "Speaking"
            is SessionState.Error -> "Error"
        }
        Log.i("JARVIS", "state=$label")
    }

    private fun sanitizeTranscript(raw: String): String {
        return raw
            .replace(BRACKET_TOKEN_REGEX, " ")
            .replace(PAREN_TOKEN_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    private fun filterOutput(text: String): String {
        return if (NOTIFICATION_WORD_REGEX.containsMatchIn(text)) {
            "I can't do that."
        } else {
            text
        }
    }

    private fun recordHistoryTurn(user: String, assistantRaw: String) {
        if (history.size >= MAX_HISTORY_TURNS) {
            history.removeAt(0)
        }
        history.add(ChatTurn(user, assistantRaw))
    }

    companion object {
        private const val PRE_RECORD_DELAY_MS = 150L
        private const val WAKE_EARCON_DELAY_MS = 250L
        private const val WAKE_UI_WAIT_MS = 500L
        private const val MINIMIZE_WAIT_MS = 800L
        private const val MAX_HISTORY_TURNS = 3
        private val BRACKET_TOKEN_REGEX = Regex("\\[[^\\]]*\\]")
        private val PAREN_TOKEN_REGEX = Regex("\\([^)]*\\)")
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val NOTIFICATION_WORD_REGEX = Regex("\\bnotifications?\\b", RegexOption.IGNORE_CASE)
        private val KILL_WORDS = setOf("stop", "cancel", "never mind", "nevermind", "stop jarvis")

        fun isSpokenKillCommand(transcript: String): Boolean {
            val norm = transcript.lowercase(Locale.US)
                .replace(Regex("[^a-z\\s]"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            return norm in KILL_WORDS
        }
    }
}
