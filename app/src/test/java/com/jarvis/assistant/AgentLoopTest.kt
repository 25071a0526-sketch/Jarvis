package com.jarvis.assistant

import com.jarvis.assistant.accessibility.ActionDispatcher
import com.jarvis.assistant.accessibility.DispatchListener
import com.jarvis.assistant.accessibility.DispatchResult
import com.jarvis.assistant.accessibility.ScreenDigest
import com.jarvis.assistant.engine.ToolCall
import com.jarvis.assistant.engine.ToolResult
import com.jarvis.assistant.fakes.EventLog
import com.jarvis.assistant.fakes.FakeAccessibilityGateway
import com.jarvis.assistant.fakes.FakeLlmEngine
import com.jarvis.assistant.session.AgentLoop
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLoopTest {
    private val noopListener = object : DispatchListener {
        override fun onConfirming() {}
        override fun onActing(call: ToolCall) {}
    }

    @Test
    fun detectsRepeatedStateActionLoopAndTerminates() = runTest {
        val log = EventLog()
        val llm = FakeLlmEngine(
            log = log,
            outputs = ArrayDeque(
                listOf(
                    """{"tool":"tap_text","args":{"text":"Next"}}""",
                    """{"tool":"tap_text","args":{"text":"Next"}}"""
                )
            )
        )
        val gw = FakeAccessibilityGateway()
        val dispatcher = object : ActionDispatcher {
            override suspend fun dispatch(call: ToolCall, listener: DispatchListener) =
                DispatchResult("Tapped.", true)
        }
        val loop = AgentLoop(llm = llm, gateway = gw, dispatcher = dispatcher, maxSteps = 8)
        val outcome = loop.run("click next", initialCall = null, history = emptyList(), listener = noopListener)

        assertFalse(outcome.success)
        assertTrue(outcome.spoken.contains("already tried", ignoreCase = true))
        assertEquals(1, outcome.stepsExecuted)
    }

    @Test
    fun enforcesMaxStepsBudget() = runTest {
        val log = EventLog()
        val outputs = (1..12).map { i -> """{"tool":"tap_text","args":{"text":"Item $i"}}""" }
        val llm = FakeLlmEngine(log = log, outputs = ArrayDeque(outputs))
        var stepCount = 0
        val gw = FakeAccessibilityGateway().apply {
            digestProvider = {
                stepCount++
                ScreenDigest("com.example.app", emptyList(), "fp:$stepCount")
            }
        }
        val dispatcher = object : ActionDispatcher {
            override suspend fun dispatch(call: ToolCall, listener: DispatchListener) =
                DispatchResult("Tapped.", true)
        }
        val loop = AgentLoop(llm = llm, gateway = gw, dispatcher = dispatcher, maxSteps = 8)
        val outcome = loop.run("find item", initialCall = null, history = emptyList(), listener = noopListener)

        assertFalse(outcome.success)
        assertEquals(8, outcome.stepsExecuted)
    }

    @Test
    fun abortsImmediatelyOnScreenGuardBlock() = runTest {
        val log = EventLog()
        val llm = FakeLlmEngine(log = log)
        val gw = FakeAccessibilityGateway().apply {
            digestOverride = ScreenDigest("com.shop", emptyList(), "BLOCKED:SG_PASSWORD_FIELD", blockedReason = "SG_PASSWORD_FIELD")
        }
        val dispatcher = object : ActionDispatcher {
            override suspend fun dispatch(call: ToolCall, listener: DispatchListener) =
                DispatchResult("ok", true)
        }
        val loop = AgentLoop(llm = llm, gateway = gw, dispatcher = dispatcher, maxSteps = 8)
        val outcome = loop.run("tap login", initialCall = null, history = emptyList(), listener = noopListener)

        assertFalse(outcome.success)
        assertEquals("This screen is protected.", outcome.spoken)
        assertEquals(0, llm.generateCount)
    }

    @Test
    fun soak50ConsecutiveFastPathRunsHaveZeroLeaks() = runTest {
        val log = EventLog()
        val llm = FakeLlmEngine(log = log)
        val gw = FakeAccessibilityGateway()
        val dispatcher = object : ActionDispatcher {
            override suspend fun dispatch(call: ToolCall, listener: DispatchListener) =
                DispatchResult("Torch on.", true)
            override suspend fun dispatchTool(call: ToolCall, listener: DispatchListener) =
                ToolResult.Success("Torch on.")
        }
        val loop = AgentLoop(llm = llm, gateway = gw, dispatcher = dispatcher, maxSteps = 8)
        repeat(50) {
            val out = loop.run("torch on", initialCall = ToolCall.SetTorch(true), history = emptyList(), listener = noopListener)
            assertTrue(out.success)
            loop.clearTimeline()
        }
        assertEquals(0, llm.generateCount)
        assertTrue(loop.timeline.value.isEmpty())
    }
}
