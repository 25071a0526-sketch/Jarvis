package com.jarvis.assistant.engine

import java.util.Locale

object ArgumentGrounding {
    private val TIME_AM_PM_REGEX = Regex(
        "\\b(1[0-2]|0?[1-9])(?::([0-5]\\d))?\\s*(a\\.?m\\.?|p\\.?m\\.?)\\b",
        RegexOption.IGNORE_CASE
    )
    private val TIME_OCLOCK_REGEX = Regex(
        "\\b(1[0-2]|0?[1-9])\\s+o'?clock\\b",
        RegexOption.IGNORE_CASE
    )
    private val TIME_24H_REGEX = Regex(
        "\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b"
    )
    private val VOLUME_INT_REGEX = Regex(
        "\\b(100|[1-9]?\\d)(?:\\s*(?:%|percent))?\\b",
        RegexOption.IGNORE_CASE
    )
    private val MAX_WORDS_REGEX = Regex("\\b(max|maximum|full)\\b", RegexOption.IGNORE_CASE)
    private val ZERO_WORDS_REGEX = Regex("\\b(mute|zero)\\b", RegexOption.IGNORE_CASE)

    fun ground(call: ToolCall, transcript: String): ToolCall {
        return when (call) {
            is ToolCall.SetAlarm -> groundAlarm(call, transcript)
            is ToolCall.SetVolume -> groundVolume(call, transcript)
            else -> call
        }
    }

    private fun groundAlarm(call: ToolCall.SetAlarm, transcript: String): ToolCall.SetAlarm {
        val amPmMatch = TIME_AM_PM_REGEX.find(transcript)
        if (amPmMatch != null) {
            val rawHour = amPmMatch.groupValues[1].toInt()
            val minute = amPmMatch.groupValues[2].toIntOrNull() ?: 0
            val suffix = amPmMatch.groupValues[3].lowercase(Locale.US).replace(".", "")
            val hour24 = when {
                suffix == "am" && rawHour == 12 -> 0
                suffix == "am" -> rawHour
                suffix == "pm" && rawHour == 12 -> 12
                else -> rawHour + 12
            }
            return call.copy(hour = hour24, minute = minute)
        }

        val oclockMatch = TIME_OCLOCK_REGEX.find(transcript)
        if (oclockMatch != null) {
            val rawHour = oclockMatch.groupValues[1].toInt()
            return call.copy(hour = rawHour, minute = 0)
        }

        val h24Match = TIME_24H_REGEX.find(transcript)
        if (h24Match != null) {
            val hour = h24Match.groupValues[1].toInt()
            val minute = h24Match.groupValues[2].toInt()
            return call.copy(hour = hour, minute = minute)
        }

        return call
    }

    private fun groundVolume(call: ToolCall.SetVolume, transcript: String): ToolCall.SetVolume {
        if (MAX_WORDS_REGEX.containsMatchIn(transcript)) {
            return call.copy(level = 100)
        }
        if (ZERO_WORDS_REGEX.containsMatchIn(transcript)) {
            return call.copy(level = 0)
        }
        val numMatch = VOLUME_INT_REGEX.find(transcript)
        if (numMatch != null) {
            val level = numMatch.groupValues[1].toIntOrNull()
            if (level != null && level in 0..100) {
                return call.copy(level = level)
            }
        }
        return call
    }
}
