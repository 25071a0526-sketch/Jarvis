package com.jarvis.assistant

import android.content.ComponentCallbacks2
import com.jarvis.assistant.engine.ModelStatus
import com.jarvis.assistant.engine.WarmModelManager
import com.jarvis.assistant.fakes.EventLog
import com.jarvis.assistant.fakes.FakeLlmEngine
import com.jarvis.assistant.fakes.FakeTtsEngine
import com.jarvis.assistant.fakes.FakeWhisperEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WarmModelManagerTest {

    @Test
    fun keepsModelsWarmForIdleTimeoutThenReleases() = runTest {
        val log = EventLog()
        val whisper = FakeWhisperEngine(log)
        val llm = FakeLlmEngine(log)
        val tts = FakeTtsEngine(log)

        val manager = WarmModelManager(
            whisper = whisper,
            llm = llm,
            tts = tts,
            scope = backgroundScope,
            idleTimeoutMsProvider = { 90_000L }
        )

        assertEquals(ModelStatus.Unloaded, manager.status.value)
        manager.ensureAllLoaded()
        assertEquals(ModelStatus.Ready, manager.status.value)
        assertTrue(whisper.isLoaded)
        assertTrue(llm.isLoaded)

        manager.onSessionEnded()
        advanceTimeBy(89_000L)
        runCurrent()
        assertEquals(ModelStatus.Ready, manager.status.value)
        assertTrue(llm.isLoaded)

        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(ModelStatus.Unloaded, manager.status.value)
        assertFalse(llm.isLoaded)
        assertFalse(whisper.isLoaded)
    }

    @Test
    fun releasesImmediatelyOnTrimMemoryRunningCritical() = runTest {
        val log = EventLog()
        val whisper = FakeWhisperEngine(log)
        val llm = FakeLlmEngine(log)
        val tts = FakeTtsEngine(log)

        val manager = WarmModelManager(
            whisper = whisper,
            llm = llm,
            tts = tts,
            scope = backgroundScope
        )

        manager.ensureAllLoaded()
        assertEquals(ModelStatus.Ready, manager.status.value)

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(ModelStatus.Unloaded, manager.status.value)
        assertFalse(llm.isLoaded)
        assertFalse(whisper.isLoaded)
    }
}
