package com.jarvis.assistant

import com.jarvis.assistant.accessibility.ScreenDigestBuilder
import com.jarvis.assistant.accessibility.ScreenNode
import com.jarvis.assistant.accessibility.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenDigestTest {

    @Test
    fun deduplicatesPrioritizesAndCapsByTokenBudget() {
        val children = (1..80).map { i ->
            ScreenDigestBuilder.RawNode(
                role = "Button",
                text = "Action Item Number $i with extra description",
                contentDescription = null,
                hintText = null,
                viewId = "btn_$i",
                bounds = "0,${i * 10},100,${i * 10 + 10}",
                visibleToUser = true,
                clickable = true,
                editable = false,
                scrollable = false,
                isPassword = false,
                checkable = false,
                checked = false,
                focused = (i == 50)
            )
        }
        val dup = children.first().copy()
        val root = ScreenDigestBuilder.RawNode(
            role = "FrameLayout",
            text = null,
            contentDescription = null,
            hintText = null,
            viewId = null,
            bounds = "0,0,1080,2400",
            visibleToUser = true,
            clickable = false,
            editable = false,
            scrollable = false,
            isPassword = false,
            checkable = false,
            checked = false,
            focused = false,
            children = children + dup
        )

        val digest = ScreenDigestBuilder.buildFromSnapshot(
            packageName = "com.example.app",
            snapshot = ScreenSnapshot(isFlagSecure = false, root = ScreenNode(text = "Safe")),
            rawRoot = root,
            tokenCap = 600
        )

        assertFalse(digest.isBlocked)
        assertTrue(digest.truncated)
        assertTrue(digest.nodes.isNotEmpty())
        // Focused node #50 must be prioritized first
        assertEquals("btn_50", digest.nodes.first().viewId)
    }

    @Test
    fun blockedScreenYieldsEmptyDigest() {
        val digest = ScreenDigestBuilder.buildFromSnapshot(
            packageName = "com.example.bank",
            snapshot = ScreenSnapshot(isFlagSecure = true, root = ScreenNode(text = "Enter PIN")),
            rawRoot = null,
            tokenCap = 600
        )
        assertTrue(digest.isBlocked)
        assertTrue(digest.nodes.isEmpty())
    }
}
