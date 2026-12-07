package com.jarvis.assistant

import com.jarvis.assistant.tools.CommsTools
import com.jarvis.assistant.tools.ContactEntry
import com.jarvis.assistant.tools.ContactMatch
import com.jarvis.assistant.tools.SessionFileMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommsAndFileMemoryTest {

    @Test
    fun contactMatchingHandlesExactFuzzyPhoneticAndAmbiguous() {
        val entries = listOf(
            ContactEntry("Ravi Kumar", "+919876543210"),
            ContactEntry("Priya Sharma", "+919876543211"),
            ContactEntry("Amit Patel", "+919876543212"),
            ContactEntry("Amit Verma", "+919876543213")
        )

        val exact = CommsTools.matchContact("Priya Sharma", entries)
        assertTrue(exact is ContactMatch.ExactOrSingle)

        val fuzzy = CommsTools.matchContact("Raavi", entries)
        assertTrue(fuzzy is ContactMatch.ExactOrSingle)
        assertEquals("Ravi Kumar", (fuzzy as ContactMatch.ExactOrSingle).entry.displayName)

        val ambiguous = CommsTools.matchContact("Amit", entries)
        assertTrue(ambiguous is ContactMatch.Ambiguous)
        assertEquals(2, (ambiguous as ContactMatch.Ambiguous).candidates.size)

        val missing = CommsTools.matchContact("Zorgon", entries)
        assertTrue(missing is ContactMatch.NotFound)
    }

    @Test
    fun sessionFileMemoryResolvesThatDocInRamAndClears() {
        val mem = SessionFileMemory()
        assertNull(mem.resolveName("that doc"))
        mem.record("notes.txt")
        assertEquals("notes.txt", mem.resolveName("that doc"))
        assertEquals("other.md", mem.resolveName("other.md"))
        mem.clear()
        assertNull(mem.resolveName("that doc"))
    }
}
