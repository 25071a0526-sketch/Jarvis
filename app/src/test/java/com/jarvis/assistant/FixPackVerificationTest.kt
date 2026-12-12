package com.jarvis.assistant

import com.jarvis.assistant.engine.DeviceProfile
import com.jarvis.assistant.engine.LlmTier
import com.jarvis.assistant.engine.ModelStatus
import com.jarvis.assistant.engine.WarmModelManager
import com.jarvis.assistant.error.DiagnosticsStore
import com.jarvis.assistant.fakes.EventLog
import com.jarvis.assistant.fakes.FakeLlmEngine
import com.jarvis.assistant.fakes.FakeTtsEngine
import com.jarvis.assistant.fakes.FakeWhisperEngine
import com.jarvis.assistant.wake.WakeStatus
import com.jarvis.assistant.wake.WakeWordBus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FixPackVerificationTest {

    @Test
    fun warmModelManagerKeepsSttAndTtsWarmWhileUnloadingLlm() = runTest {
        val log = EventLog()
        val whisper = FakeWhisperEngine(log)
        val llm = FakeLlmEngine(log)
        val tts = FakeTtsEngine(log)

        val manager = WarmModelManager(
            whisper = whisper,
            llm = llm,
            tts = tts,
            scope = backgroundScope,
            idleTimeoutMsProvider = { 90_000L },
            keepSttAndTtsWarmProvider = { true }
        )

        manager.ensureSttAndTtsLoaded()
        assertTrue(whisper.isLoaded)
        assertTrue(tts.isLoaded)
        assertFalse(llm.isLoaded)
        assertEquals(ModelStatus.Ready, manager.status.value)

        // Simulate fallback to LLM, then idle timeout
        llm.load()
        assertTrue(llm.isLoaded)
        manager.onSessionEnded()
        advanceTimeBy(91_000L)
        runCurrent()

        // LLM unloaded, Whisper & TTS remain warm while wake service is enabled
        assertFalse(llm.isLoaded)
        assertTrue(whisper.isLoaded)
        assertTrue(tts.isLoaded)
    }

    @Test
    fun deviceProfileScalesFor4GbNarzo() {
        assertTrue(DeviceProfile.isConstrainedRam(3.5))
        assertEquals(2048, DeviceProfile.effectiveNCtx(3.5, 4096))
        assertEquals(600, DeviceProfile.effectiveDigestTokenCap(3.5))
        assertEquals(8, DeviceProfile.effectiveMaxAgentSteps(3.5))
        assertEquals(LlmTier.QWEN_0_5B, DeviceProfile.selectLlmTier(3.5, 1500L).selected)
        assertFalse(DeviceProfile.hasEnoughMemoryToStart(300L, lowMemory = false))
        assertFalse(DeviceProfile.hasEnoughMemoryToStart(1500L, lowMemory = true))
        assertTrue(DeviceProfile.hasEnoughMemoryToStart(1500L, lowMemory = false))
    }

    @Test
    fun wakeWordBusPublishesRealStatesAndReasons() {
        WakeWordBus.setStatus(WakeStatus.Active)
        assertEquals(WakeStatus.Active, WakeWordBus.status.value)
        assertTrue(WakeWordBus.statusReason.value.contains("Listening", ignoreCase = true))

        WakeWordBus.setStatus(WakeStatus.KilledBySystem)
        assertEquals(WakeStatus.KilledBySystem, WakeWordBus.status.value)
        assertTrue(WakeWordBus.statusReason.value.contains("Killed", ignoreCase = true))

        WakeWordBus.setStatus(WakeStatus.Stopped)
        assertEquals(WakeStatus.Stopped, WakeWordBus.status.value)
    }

    @Test
    fun diagnosticsStoreRecordsFullStageLatencies() {
        DiagnosticsStore.clear()
        DiagnosticsStore.setNativeBuildInfo("llama:NDEBUG:armv8.2a+fp16+dotprod")
        DiagnosticsStore.recordLatency(
            sttMs = 420L,
            llmMs = 0L,
            ttsMs = 650L,
            wakeToListeningMs = 180L,
            recordMs = 1100L,
            llmLoadMs = 0L,
            dispatchMs = 25L,
            ttsFirstAudioMs = 140L
        )
        val lat = DiagnosticsStore.latency.value
        assertEquals(180L, lat.wakeToListeningMs)
        assertEquals(1100L, lat.recordMs)
        assertEquals(420L, lat.sttMs)
        assertEquals(25L, lat.dispatchMs)
        assertEquals(140L, lat.ttsFirstAudioMs)
        assertEquals("llama:NDEBUG:armv8.2a+fp16+dotprod", DiagnosticsStore.nativeBuildInfo.value)
    }
}
