package com.jarvis.assistant

import com.jarvis.assistant.engine.GrammarRegistry
import com.jarvis.assistant.engine.ToolGrammarSpec
import com.jarvis.assistant.session.SessionOrchestrator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KillSwitchAndGrammarTest {

    @Test
    fun spokenKillCommandsMatchStopCancelNeverMind() {
        assertTrue(SessionOrchestrator.isSpokenKillCommand("stop"))
        assertTrue(SessionOrchestrator.isSpokenKillCommand("Stop."))
        assertTrue(SessionOrchestrator.isSpokenKillCommand("cancel"))
        assertTrue(SessionOrchestrator.isSpokenKillCommand("never mind"))
        assertTrue(SessionOrchestrator.isSpokenKillCommand("Nevermind!"))
        assertTrue(SessionOrchestrator.isSpokenKillCommand("stop jarvis"))

        assertFalse(SessionOrchestrator.isSpokenKillCommand("open Chrome"))
        assertFalse(SessionOrchestrator.isSpokenKillCommand("stop the timer at 5"))
    }

    @Test
    fun grammarRegistryExcludesWebSearchAndAllowsExtension() {
        val registry = GrammarRegistry()
        val initial = registry.buildGbnf()
        assertFalse(initial.contains("web_search"))
        assertTrue(initial.contains("open_app"))
        assertTrue(initial.contains("speak"))

        registry.register(
            ToolGrammarSpec(
                toolName = "send_sms",
                ruleName = "sendsms",
                ruleBody = "\"{\\\"tool\\\":\\\"send_sms\\\",\\\"args\\\":{\\\"to\\\":\" str \"}}\""
            )
        )
        val extended = registry.buildGbnf()
        assertTrue(extended.contains("sendsms"))
        assertTrue(extended.contains("send_sms"))
    }
}
