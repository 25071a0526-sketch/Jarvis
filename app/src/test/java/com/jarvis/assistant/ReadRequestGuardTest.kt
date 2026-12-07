package com.jarvis.assistant

import com.jarvis.assistant.engine.ReadRequestGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadRequestGuardTest {

    @Test
    fun readRequestsMatchAndNonReadDoNot() {
        assertTrue(ReadRequestGuard.isReadRequest("read my messages"))
        assertTrue(ReadRequestGuard.isReadRequest("check my notifications"))
        assertTrue(ReadRequestGuard.isReadRequest("show my emails"))
        assertTrue(ReadRequestGuard.isReadRequest("what are my texts"))

        assertFalse(ReadRequestGuard.isReadRequest("message Mom"))
        assertFalse(ReadRequestGuard.isReadRequest("send a message to Dad"))
        assertFalse(ReadRequestGuard.isReadRequest("open WhatsApp"))
        assertFalse(ReadRequestGuard.isReadRequest("what is two plus two"))
    }
}
