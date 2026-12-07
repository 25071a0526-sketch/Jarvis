package com.jarvis.assistant

import com.jarvis.assistant.engine.NavTarget
import com.jarvis.assistant.engine.ParseResult
import com.jarvis.assistant.engine.SwipeDirection
import com.jarvis.assistant.engine.ToolCall
import com.jarvis.assistant.engine.ToolCallParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallParserTest {

    @Test
    fun validCases() {
        val max60 = "a".repeat(60)
        val max200 = "b".repeat(200)
        val cases = listOf(
            """{"tool":"open_app","args":{"app_name":"Chrome"}}""" to ToolCall.OpenApp("Chrome"),
            """{"tool":"tap_text","args":{"text":"Submit"}}""" to ToolCall.TapText("Submit"),
            """{"tool":"type_text","args":{"text":"hello world"}}""" to ToolCall.TypeText("hello world"),
            """{"tool":"swipe","args":{"direction":"up"}}""" to ToolCall.Swipe(SwipeDirection.UP),
            """{"tool":"swipe","args":{"direction":"down"}}""" to ToolCall.Swipe(SwipeDirection.DOWN),
            """{"tool":"swipe","args":{"direction":"left"}}""" to ToolCall.Swipe(SwipeDirection.LEFT),
            """{"tool":"swipe","args":{"direction":"right"}}""" to ToolCall.Swipe(SwipeDirection.RIGHT),
            """{"tool":"navigate","args":{"target":"back"}}""" to ToolCall.Navigate(NavTarget.BACK),
            """{"tool":"navigate","args":{"target":"home"}}""" to ToolCall.Navigate(NavTarget.HOME),
            """{"tool":"navigate","args":{"target":"recents"}}""" to ToolCall.Navigate(NavTarget.RECENTS),
            """{"tool":"set_torch","args":{"on":"true"}}""" to ToolCall.SetTorch(true),
            """{"tool":"set_torch","args":{"on":"false"}}""" to ToolCall.SetTorch(false),
            """{"tool":"set_alarm","args":{"time":"07:30","label":"gym"}}""" to ToolCall.SetAlarm(7, 30, "gym"),
            """{"tool":"set_alarm","args":{"time":"00:00","label":""}}""" to ToolCall.SetAlarm(0, 0, ""),
            """{"tool":"set_alarm","args":{"time":"23:59","label":"sleep"}}""" to ToolCall.SetAlarm(23, 59, "sleep"),
            """{"tool":"set_volume","args":{"level":"0"}}""" to ToolCall.SetVolume(0),
            """{"tool":"set_volume","args":{"level":"100"}}""" to ToolCall.SetVolume(100),
            """{"tool":"speak","args":{"text":"Four."}}""" to ToolCall.Speak("Four."),
            " \n\t {\"tool\":\"speak\",\"args\":{\"text\":\"hi\"}} \r\n " to ToolCall.Speak("hi"),
            """{"tool":"speak","args":{"text":"a\"b\\c\nd\u0041"}}""" to ToolCall.Speak("a\"b\\c\ndA"),
            """{"tool":"open_app","args":{"app_name":"$max60"}}""" to ToolCall.OpenApp(max60),
            """{"tool":"speak","args":{"text":"$max200"}}""" to ToolCall.Speak(max200)
        )

        for ((raw, expected) in cases) {
            val result = ToolCallParser.parse(raw)
            assertTrue("Expected Success for $raw, got $result", result is ParseResult.Success)
            assertEquals(expected, (result as ParseResult.Success).call)
        }
    }

    @Test
    fun invalidCases() {
        val over60 = "a".repeat(61)
        val over200 = "b".repeat(201)
        val invalidInputs = listOf(
            "",
            "   ",
            "null",
            "just some plain prose",
            "Sure: {\"tool\":\"speak\",\"args\":{\"text\":\"hi\"}}",
            "{\"tool\":\"speak\",\"args\":{\"text\":\"hi\"}} extra",
            "```json\n{\"tool\":\"speak\",\"args\":{\"text\":\"hi\"}}\n```",
            "{\"tool\":\"speak\",\"args\":{\"text\":\"a\"}}{\"tool\":\"speak\",\"args\":{\"text\":\"b\"}}",
            """{"tool":"unknown_tool","args":{}}""",
            """{"tool":"web_search","args":{"query":"photosynthesis"}}""",
            """{"args":{"text":"hi"}}""",
            """{"tool":"speak"}""",
            """{"tool":"open_app","args":{}}""",
            """{"tool":"open_app","args":{"app_name":"Chrome","extra":"1"}}""",
            """{"tool":"speak","args":{"text":"hi"},"extra":"1"}""",
            """{"tool":"speak","tool":"speak","args":{"text":"hi"}}""",
            """{"tool":"speak","args":{"text":"a","text":"b"}}""",
            """{"tool":"speak","args":"not_an_object"}""",
            """{"tool":"set_volume","args":{"level":50}}""",
            """{"tool":"set_torch","args":{"on":true}}""",
            """{"tool":"speak","args":{"text":null}}""",
            """{"tool":"speak","args":{"text":["hi"]}}""",
            """{"tool":"speak","args":{"text":{"nested":"hi"}}}""",
            """{"tool":"speak","args":{"text":"hi",}}""",
            """{'tool':'speak','args':{'text':'hi'}}""",
            """{tool:"speak",args:{text:"hi"}}""",
            """{"tool":"speak",/*comment*/"args":{"text":"hi"}}""",
            """{"tool":"swipe","args":{"direction":"diagonal"}}""",
            """{"tool":"navigate","args":{"target":"settings"}}""",
            """{"tool":"set_torch","args":{"on":"yes"}}""",
            """{"tool":"set_alarm","args":{"time":"24:00","label":""}}""",
            """{"tool":"set_alarm","args":{"time":"7:00","label":""}}""",
            """{"tool":"set_alarm","args":{"time":"07:60","label":""}}""",
            """{"tool":"set_alarm","args":{"time":"0700","label":""}}""",
            """{"tool":"set_volume","args":{"level":"-1"}}""",
            """{"tool":"set_volume","args":{"level":"101"}}""",
            """{"tool":"set_volume","args":{"level":"abc"}}""",
            """{"tool":"set_volume","args":{"level":"50.5"}}""",
            """{"tool":"set_volume","args":{"level":""}}""",
            """{"tool":"speak","args":{"text":"   "}}""",
            """{"tool":"open_app","args":{"app_name":"$over60"}}""",
            """{"tool":"speak","args":{"text":"$over200"}}""",
            """{"tool":"speak","args":{"text":"unterminated"""
        )

        assertTrue(invalidInputs.size >= 40)
        for (raw in invalidInputs) {
            val result = ToolCallParser.parse(raw)
            assertTrue("Expected Failure for: $raw", result is ParseResult.Failure)
        }
    }
}
