package com.jarvis.assistant

import com.jarvis.assistant.accessibility.ConsentDecision
import com.jarvis.assistant.accessibility.ConsentParser
import org.junit.Assert.assertEquals
import org.junit.Test

class ConsentParserTest {

    @Test
    fun consentCases() {
        val cases = listOf(
            "allow" to ConsentDecision.Allow,
            "yes please" to ConsentDecision.Allow,
            "go ahead" to ConsentDecision.Allow,
            "okay" to ConsentDecision.Allow,
            "I don't allow" to ConsentDecision.Deny,
            "do not" to ConsentDecision.Deny,
            "no" to ConsentDecision.Deny,
            "I know" to ConsentDecision.Unresolved,
            "no, allow it" to ConsentDecision.Deny,
            "" to ConsentDecision.Unresolved,
            "thank you" to ConsentDecision.Unresolved
        )

        for ((transcript, expected) in cases) {
            assertEquals("Failed for '$transcript'", expected, ConsentParser.parse(transcript))
        }
    }
}
