package com.jarvis.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jarvis.assistant.accessibility.AppLookup
import com.jarvis.assistant.accessibility.Dispatcher
import com.jarvis.assistant.accessibility.ResolvedApp
import com.jarvis.assistant.audio.RecordResult
import com.jarvis.assistant.data.Prefs
import com.jarvis.assistant.engine.ModelMissingException
import com.jarvis.assistant.engine.ModelOomException
import com.jarvis.assistant.fakes.EventLog
import com.jarvis.assistant.fakes.FakeAccessibilityGateway
import com.jarvis.assistant.fakes.FakeConsentGate
import com.jarvis.assistant.fakes.FakeLlmEngine
import com.jarvis.assistant.fakes.FakeRecorderScript
import com.jarvis.assistant.fakes.FakeTtsEngine
import com.jarvis.assistant.fakes.FakeWhisperEngine
import com.jarvis.assistant.notify.TaskNotifier
import com.jarvis.assistant.session.SessionOrchestrator
import com.jarvis.assistant.session.SessionState
import com.jarvis.assistant.session.SessionTimeouts
import com.jarvis.assistant.session.SessionTrigger
import com.jarvis.assistant.tools.FileToolsApi
import com.jarvis.assistant.tools.SystemToolsApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionFlowTest {
    private lateinit var context: Context
    private lateinit var prefs: Prefs

    private val shortTimeouts = SessionTimeouts(
        noSpeechMs = 200L,
        followUpMs = 200L,
        trailingSilenceMs = 100L,
        maxUtteranceMs = 500L,
        transcribeMs = 300L,
        thinkMs = 300L,
        confirmMs = 300L,
        actMs = 300L
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = Prefs(context)
    }

    private fun buildHarness(
        transcripts: List<String> = emptyList(),
        llmOutputs: List<String> = emptyList(),
        records: List<RecordResult> = emptyList(),
        consentAnswer: Boolean = true,
        consentDelayMs: Long = 0L,
        whisperLoadError: Throwable? = null,
        llmLoadError: Throwable? = null,
        whisperTranscribeDelayMs: Long = 0L,
        llmGenerateDelayMs: Long = 0L,
        recordDelayMs: Long = 0L,
        ttsSpeakDelayMs: Long = 0L
    ): Harness {
        val log = EventLog()
        val whisper = FakeWhisperEngine(log, ArrayDeque(transcripts), whisperLoadError, whisperTranscribeDelayMs)
        val llm = FakeLlmEngine(log, ArrayDeque(llmOutputs), llmLoadError, llmGenerateDelayMs)
        val tts = FakeTtsEngine(log, ttsSpeakDelayMs)
        val recorder = FakeRecorderScript(log, ArrayDeque(records), recordDelayMs)
        val gateway = FakeAccessibilityGateway()
        val consent = FakeConsentGate(consentAnswer, consentDelayMs)
        val appLookup = object : AppLookup {
            override fun resolve(spokenName: String) = ResolvedApp("com.android.settings", "Settings")
        }
        val dispatcher = Dispatcher(
            gateway = gateway,
            consentGate = consent,
            appResolver = appLookup,
            prefs = prefs,
            ownPackage = "com.jarvis.assistant",
            timeouts = shortTimeouts,
            systemTools = object : SystemToolsApi {
                override fun setTorch(on: Boolean) = com.jarvis.assistant.accessibility.DispatchResult("Torch on.", true)
                override fun setVolume(level: Int, stream: String) = com.jarvis.assistant.accessibility.DispatchResult("Volume set.", true)
                override fun setAlarm(hour: Int, minute: Int, label: String) = com.jarvis.assistant.accessibility.DispatchResult("Alarm set.", true)
            },
            fileTools = object : FileToolsApi {
                override fun createFile(name: String, content: String, format: String) = true to "Saved $name."
                override fun createFolder(name: String) = true to "Created $name."
                override fun appendFile(name: String, content: String) = true to "Updated $name."
                override fun overwriteFile(name: String, content: String, format: String) = true to "Saved $name."
                override fun renameFile(oldName: String, newName: String) = true to "Renamed."
                override fun moveFile(name: String, targetFolder: String) = true to "Moved."
                override fun copyFile(name: String, targetName: String) = true to "Copied."
                override fun deleteFile(name: String) = true to "Deleted $name."
                override fun listFiles(folder: String) = true to "Files: notes.txt."
            }
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val orchestrator = SessionOrchestrator(
            context = context,
            prefs = prefs,
            recorder = recorder,
            whisper = whisper,
            llm = llm,
            tts = tts,
            scope = scope,
            timeouts = shortTimeouts,
            dispatcher = dispatcher,
            gateway = gateway,
            uiVisibleProvider = { false },
            taskNotifier = TaskNotifier(context)
        )
        return Harness(log, whisper, llm, tts, gateway, orchestrator)
    }

    private suspend fun awaitIdle(orchestrator: SessionOrchestrator, maxMs: Long = 5000L) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < maxMs) {
            if (orchestrator.state.value is SessionState.Idle) return
            delay(20L)
        }
    }

    @Test
    fun speakFlowAndCleanupOrder() = runBlocking {
        val h = buildHarness(
            transcripts = listOf("what is two plus two"),
            llmOutputs = listOf("""{"tool":"speak","args":{"text":"Four."}}"""),
            records = listOf(RecordResult.Speech(shortArrayOf(1, 2, 3)), RecordResult.NoSpeech)
        )
        val states = mutableListOf<SessionState>()
        val collectJob = launch { h.orchestrator.state.toList(states) }

        h.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(h.orchestrator)
        collectJob.cancel()

        assertTrue(states.contains(SessionState.Listening))
        assertTrue(states.contains(SessionState.Transcribing))
        assertTrue(states.contains(SessionState.Thinking))
        assertTrue(states.contains(SessionState.Speaking))
        assertEquals(SessionState.Idle, h.orchestrator.state.value)
        assertEquals("", h.orchestrator.liveTranscript.value)
        assertEquals("", h.orchestrator.lastReply.value)

        val events = h.log.snapshot()
        assertTrue(events.contains("tts.stop"))
        assertTrue(events.contains("llm.abort"))
        assertTrue(events.contains("whisper.abort"))
        assertTrue(h.llm.isLoaded)
        assertTrue(h.whisper.isLoaded)
    }

    @Test
    fun followUpReusesEnginesAndCapsHistoryAtThree() = runBlocking {
        val h = buildHarness(
            transcripts = listOf("q1", "q2", "q3", "q4"),
            llmOutputs = listOf(
                """{"tool":"speak","args":{"text":"a1"}}""",
                """{"tool":"speak","args":{"text":"a2"}}""",
                """{"tool":"speak","args":{"text":"a3"}}""",
                """{"tool":"speak","args":{"text":"a4"}}"""
            ),
            records = listOf(
                RecordResult.Speech(shortArrayOf(1)),
                RecordResult.Speech(shortArrayOf(1)),
                RecordResult.Speech(shortArrayOf(1)),
                RecordResult.Speech(shortArrayOf(1)),
                RecordResult.NoSpeech
            )
        )
        h.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(h.orchestrator)

        assertEquals(1, h.log.snapshot().count { it == "whisper.load" })
        assertEquals(1, h.log.snapshot().count { it == "llm.load" })
        assertEquals(listOf(0, 1, 2, 3), h.llm.historySizesSeen)
    }

    @Test
    fun openAppAllowDeclineAndTimeout() = runBlocking {
        val allow = buildHarness(
            transcripts = listOf("remove file notes.txt"),
            llmOutputs = listOf("""{"tool":"file_op","args":{"op":"delete","name":"notes.txt"}}"""),
            records = listOf(RecordResult.Speech(shortArrayOf(1))),
            consentAnswer = true
        )
        allow.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(allow.orchestrator)
        assertTrue(allow.tts.spokenTexts.contains("Deleted notes.txt."))

        val deny = buildHarness(
            transcripts = listOf("remove file notes.txt"),
            llmOutputs = listOf("""{"tool":"file_op","args":{"op":"delete","name":"notes.txt"}}"""),
            records = listOf(RecordResult.Speech(shortArrayOf(1))),
            consentAnswer = false
        )
        deny.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(deny.orchestrator)
        assertTrue(deny.tts.spokenTexts.contains("Cancelled."))

        val timeout = buildHarness(
            transcripts = listOf("remove file notes.txt"),
            llmOutputs = listOf("""{"tool":"file_op","args":{"op":"delete","name":"notes.txt"}}"""),
            records = listOf(RecordResult.Speech(shortArrayOf(1))),
            consentAnswer = false,
            consentDelayMs = 150L
        )
        timeout.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(timeout.orchestrator)
        assertTrue(timeout.tts.spokenTexts.contains("Cancelled."))
    }

    @Test
    fun invalidLlmModelMissingOomAndMicDenied() = runBlocking {
        val badLlm = buildHarness(
            transcripts = listOf("hello"),
            llmOutputs = listOf("not json"),
            records = listOf(RecordResult.Speech(shortArrayOf(1)))
        )
        badLlm.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(badLlm.orchestrator)
        assertTrue(badLlm.tts.spokenTexts.contains("I didn't understand that."))

        val missing = buildHarness(
            transcripts = listOf("hello"),
            records = listOf(RecordResult.Speech(shortArrayOf(1))),
            llmLoadError = ModelMissingException("missing")
        )
        missing.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(missing.orchestrator)
        assertTrue(missing.tts.spokenTexts.contains("I'm not ready yet."))

        val oom = buildHarness(
            transcripts = listOf("hello"),
            records = listOf(RecordResult.Speech(shortArrayOf(1))),
            llmLoadError = ModelOomException("oom")
        )
        oom.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(oom.orchestrator)
        assertTrue(oom.tts.spokenTexts.contains("I need more memory. Close some apps."))

        val denied = buildHarness(records = listOf(RecordResult.PermissionDenied))
        denied.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(denied.orchestrator)
        assertTrue(denied.tts.spokenTexts.contains("I need microphone access."))
    }

    @Test
    fun silenceShortTranscriptAndReadGuard() = runBlocking {
        val silence = buildHarness(records = listOf(RecordResult.NoSpeech))
        silence.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(silence.orchestrator)
        assertTrue(silence.tts.spokenTexts.isEmpty())

        val shortText = buildHarness(
            transcripts = listOf("[BLANK_AUDIO] a"),
            records = listOf(RecordResult.Speech(shortArrayOf(1)))
        )
        shortText.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(shortText.orchestrator)
        assertTrue(shortText.tts.spokenTexts.isEmpty())

        val guard = buildHarness(
            transcripts = listOf("read my messages"),
            records = listOf(RecordResult.Speech(shortArrayOf(1)))
        )
        guard.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(guard.orchestrator)
        assertEquals(0, guard.llm.generateCount)
        assertTrue(guard.tts.spokenTexts.contains("I can't read messages."))
    }

    @Test
    fun overlapEndSessionIdempotencyAndAbort() = runBlocking {
        val overlap = buildHarness(
            transcripts = listOf("hi"),
            llmOutputs = listOf("""{"tool":"speak","args":{"text":"ok"}}"""),
            records = listOf(RecordResult.Speech(shortArrayOf(1)), RecordResult.NoSpeech),
            recordDelayMs = 120L
        )
        overlap.orchestrator.startSession(SessionTrigger.PushToTalk)
        overlap.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(overlap.orchestrator)
        assertEquals(0, overlap.log.snapshot().count { it == "tts.release" })

        val idempotent = buildHarness(
            transcripts = listOf("hi"),
            llmOutputs = listOf("""{"tool":"speak","args":{"text":"ok"}}"""),
            records = listOf(RecordResult.Speech(shortArrayOf(1))),
            llmGenerateDelayMs = 800L
        )
        idempotent.orchestrator.startSession(SessionTrigger.PushToTalk)
        delay(250L)
        listOf(
            async(Dispatchers.Default) { idempotent.orchestrator.endSession() },
            async(Dispatchers.IO) { idempotent.orchestrator.endSession() }
        ).awaitAll()
        awaitIdle(idempotent.orchestrator)
        assertEquals(SessionState.Idle, idempotent.orchestrator.state.value)
        val events = idempotent.log.snapshot()
        assertTrue(events.contains("llm.abort"))

        // Fresh session allowed after cleanup
        idempotent.orchestrator.startSession(SessionTrigger.PushToTalk)
        delay(50L)
        idempotent.orchestrator.endSession()
        awaitIdle(idempotent.orchestrator)
        assertEquals(SessionState.Idle, idempotent.orchestrator.state.value)
    }

    @Test
    fun timeoutsAndNotificationWordFilter() = runBlocking {
        val thinkTimeout = buildHarness(
            transcripts = listOf("hi"),
            llmOutputs = listOf("""{"tool":"speak","args":{"text":"ok"}}"""),
            records = listOf(RecordResult.Speech(shortArrayOf(1))),
            llmGenerateDelayMs = 800L
        )
        thinkTimeout.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(thinkTimeout.orchestrator)
        assertTrue(thinkTimeout.tts.spokenTexts.contains("I'm having trouble."))
        assertTrue(thinkTimeout.log.snapshot().contains("llm.abort"))

        val transcribeTimeout = buildHarness(
            transcripts = listOf("hi"),
            records = listOf(RecordResult.Speech(shortArrayOf(1))),
            whisperTranscribeDelayMs = 800L
        )
        transcribeTimeout.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(transcribeTimeout.orchestrator)
        assertTrue(transcribeTimeout.tts.spokenTexts.contains("I'm having trouble."))

        val filtered = buildHarness(
            transcripts = listOf("hi"),
            llmOutputs = listOf("""{"tool":"speak","args":{"text":"You have a notification."}}"""),
            records = listOf(RecordResult.Speech(shortArrayOf(1)), RecordResult.NoSpeech)
        )
        filtered.orchestrator.startSession(SessionTrigger.PushToTalk)
        awaitIdle(filtered.orchestrator)
        assertTrue(filtered.tts.spokenTexts.contains("I can't do that."))
    }

    private class Harness(
        val log: EventLog,
        val whisper: FakeWhisperEngine,
        val llm: FakeLlmEngine,
        val tts: FakeTtsEngine,
        val gateway: FakeAccessibilityGateway,
        val orchestrator: SessionOrchestrator
    )
}
