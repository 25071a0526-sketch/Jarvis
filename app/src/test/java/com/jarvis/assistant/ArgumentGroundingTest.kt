package com.jarvis.assistant

import com.jarvis.assistant.engine.ArgumentGrounding
import com.jarvis.assistant.engine.ToolCall
import org.junit.Assert.assertEquals
import org.junit.Test

class ArgumentGroundingTest {

    @Test
    fun alarmGroundingCases() {
        val base = ToolCall.SetAlarm(hour = 9, minute = 15, label = "gym")
        assertEquals(
            ToolCall.SetAlarm(7, 0, "gym"),
            ArgumentGrounding.ground(base, "set an alarm for 7 AM")
        )
        assertEquals(
            ToolCall.SetAlarm(19, 30, "gym"),
            ArgumentGrounding.ground(base, "7:30 pm")
        )
        assertEquals(
            ToolCall.SetAlarm(0, 0, "gym"),
            ArgumentGrounding.ground(base, "12 am")
        )
        assertEquals(
            ToolCall.SetAlarm(12, 0, "gym"),
            ArgumentGrounding.ground(base, "12 pm")
        )
        assertEquals(
            ToolCall.SetAlarm(18, 45, "gym"),
            ArgumentGrounding.ground(base, "at 18:45")
        )
        assertEquals(
            base,
            ArgumentGrounding.ground(base, "wake me up")
        )
    }

    @Test
    fun volumeAndUnrelatedCases() {
        val vol = ToolCall.SetVolume(level = 50)
        assertEquals(
            ToolCall.SetVolume(30),
            ArgumentGrounding.ground(vol, "set volume to 30 percent")
        )
        assertEquals(
            ToolCall.SetVolume(100),
            ArgumentGrounding.ground(vol, "volume max")
        )
        assertEquals(
            ToolCall.SetVolume(0),
            ArgumentGrounding.ground(vol, "mute")
        )
        val speak = ToolCall.Speak("thirty")
        assertEquals(
            speak,
            ArgumentGrounding.ground(speak, "what is 30 plus 5")
        )
    }
}
