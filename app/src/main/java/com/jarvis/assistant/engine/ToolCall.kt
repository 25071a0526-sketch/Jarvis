package com.jarvis.assistant.engine

enum class SwipeDirection { UP, DOWN, LEFT, RIGHT }
enum class NavTarget { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, SCREENSHOT, LOCK_SCREEN }

sealed interface ToolResult {
    val spoken: String
    data class Success(override val spoken: String, val data: String = "") : ToolResult
    data class Failed(override val spoken: String, val reason: String) : ToolResult
    data class Blocked(override val spoken: String, val reason: String) : ToolResult
    data class NeedsConfirmation(override val spoken: String, val call: ToolCall) : ToolResult
}

sealed interface ToolCall {
    // UI
    data class OpenApp(val appName: String) : ToolCall
    data class TapText(val text: String) : ToolCall
    data class TapDesc(val desc: String) : ToolCall
    data class TapId(val viewId: String) : ToolCall
    data class TapIndex(val index: Int) : ToolCall
    data class LongPress(val text: String) : ToolCall
    data class TapXy(val x: Float, val y: Float) : ToolCall
    data class TypeText(val text: String) : ToolCall
    data object ClearText : ToolCall
    data object PressEnter : ToolCall
    data class ScrollUntilVisible(val text: String, val direction: SwipeDirection = SwipeDirection.UP) : ToolCall
    data class Swipe(val direction: SwipeDirection) : ToolCall
    data class Navigate(val target: NavTarget) : ToolCall
    data object ReadScreen : ToolCall

    // Apps & Settings
    data class OpenUrl(val url: String) : ToolCall
    data class OpenSettings(val page: String) : ToolCall

    // Comms
    data class CallContact(val name: String) : ToolCall
    data class DialNumber(val number: String) : ToolCall
    data object AnswerCall : ToolCall
    data object EndCall : ToolCall
    data class SendSms(val recipient: String, val body: String) : ToolCall
    data class WhatsAppMessage(val recipient: String, val body: String) : ToolCall
    data class WhatsAppCall(val recipient: String) : ToolCall

    // Files & Docs
    data class FileOp(
        val op: String,
        val name: String = "",
        val content: String = "",
        val targetName: String = "",
        val format: String = "txt"
    ) : ToolCall

    // System
    data class SetTorch(val on: Boolean) : ToolCall
    data class SetAlarm(val hour: Int, val minute: Int, val label: String) : ToolCall
    data class CancelAlarm(val label: String = "") : ToolCall
    data class SetTimer(val seconds: Int, val label: String = "") : ToolCall
    data class SetVolume(val level: Int, val stream: String = "music") : ToolCall
    data class SetBrightness(val level: Int) : ToolCall
    data class SetRinger(val mode: String) : ToolCall
    data class CalendarInsert(val title: String, val startMillis: Long, val durationMin: Int = 60) : ToolCall
    data class MediaControl(val command: String) : ToolCall
    data class DeviceInfo(val kind: String) : ToolCall
    data class ToggleConnectivity(val target: String, val enable: Boolean) : ToolCall

    // Knowledge / Agent terminal
    data class Speak(val text: String) : ToolCall
    data class Done(val summary: String) : ToolCall
}

sealed interface ParseResult {
    data class Success(val call: ToolCall) : ParseResult
    data class Failure(val reason: String) : ParseResult
}

object ToolCallParser {
    private val TIME_REGEX = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$")
    private val DIGITS_REGEX = Regex("^\\d+$")

    fun parse(raw: String): ParseResult {
        val scanner = StrictJsonScanner(raw)
        scanner.skipWhitespace()
        val rootObj = scanner.parseStringObject(allowNestedObjectKey = "args")
            ?: return ParseResult.Failure(scanner.errorReason ?: "invalid_json")
        scanner.skipWhitespace()
        if (!scanner.isAtEnd()) {
            return ParseResult.Failure("trailing_content")
        }

        if (rootObj.keys != setOf("tool", "args")) {
            return ParseResult.Failure("invalid_root_keys")
        }

        val toolVal = rootObj["tool"] as? JsonStringValue
            ?: return ParseResult.Failure("tool_not_string")
        val argsVal = rootObj["args"] as? JsonObjectValue
            ?: return ParseResult.Failure("args_not_object")

        val args = LinkedHashMap<String, String>(argsVal.entries.size)
        for ((k, v) in argsVal.entries) {
            val strVal = v as? JsonStringValue
                ?: return ParseResult.Failure("arg_not_string")
            args[k] = strVal.value
        }

        return when (toolVal.value) {
            "open_app" -> validateArgs(args, setOf("app_name")) {
                val appName = args.getValue("app_name").trim()
                if (appName.length !in 1..60) return@validateArgs ParseResult.Failure("invalid_app_name")
                ParseResult.Success(ToolCall.OpenApp(appName))
            }

            "tap_text", "tap_by_text" -> validateArgs(args, setOf("text")) {
                val text = args.getValue("text").trim()
                if (text.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_text")
                ParseResult.Success(ToolCall.TapText(text))
            }

            "tap_by_desc" -> validateArgs(args, setOf("desc")) {
                val desc = args.getValue("desc").trim()
                if (desc.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_desc")
                ParseResult.Success(ToolCall.TapDesc(desc))
            }

            "tap_by_id" -> validateArgs(args, setOf("id")) {
                val id = args.getValue("id").trim()
                if (id.length !in 1..120) return@validateArgs ParseResult.Failure("invalid_id")
                ParseResult.Success(ToolCall.TapId(id))
            }

            "tap_index" -> validateArgs(args, setOf("index")) {
                val idx = args.getValue("index").toIntOrNull()
                    ?: return@validateArgs ParseResult.Failure("invalid_index")
                if (idx < 0) return@validateArgs ParseResult.Failure("invalid_index")
                ParseResult.Success(ToolCall.TapIndex(idx))
            }

            "long_press" -> validateArgs(args, setOf("text")) {
                val text = args.getValue("text").trim()
                if (text.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_text")
                ParseResult.Success(ToolCall.LongPress(text))
            }

            "tap_xy" -> validateArgs(args, setOf("x", "y")) {
                val x = args.getValue("x").toFloatOrNull() ?: return@validateArgs ParseResult.Failure("invalid_xy")
                val y = args.getValue("y").toFloatOrNull() ?: return@validateArgs ParseResult.Failure("invalid_xy")
                if (x < 0f || y < 0f) return@validateArgs ParseResult.Failure("invalid_xy")
                ParseResult.Success(ToolCall.TapXy(x, y))
            }

            "type_text" -> validateArgs(args, setOf("text")) {
                val text = args.getValue("text").trim()
                if (text.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_text")
                ParseResult.Success(ToolCall.TypeText(text))
            }

            "clear_text" -> ParseResult.Success(ToolCall.ClearText)
            "press_enter" -> ParseResult.Success(ToolCall.PressEnter)
            "read_screen" -> ParseResult.Success(ToolCall.ReadScreen)

            "scroll_until_text_visible" -> validateArgs(args, setOf("text")) {
                val text = args.getValue("text").trim()
                if (text.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_text")
                ParseResult.Success(ToolCall.ScrollUntilVisible(text))
            }

            "swipe" -> validateArgs(args, setOf("direction")) {
                val dir = when (args.getValue("direction")) {
                    "up" -> SwipeDirection.UP
                    "down" -> SwipeDirection.DOWN
                    "left" -> SwipeDirection.LEFT
                    "right" -> SwipeDirection.RIGHT
                    else -> return@validateArgs ParseResult.Failure("invalid_direction")
                }
                ParseResult.Success(ToolCall.Swipe(dir))
            }

            "navigate" -> validateArgs(args, setOf("target")) {
                val target = when (args.getValue("target")) {
                    "back" -> NavTarget.BACK
                    "home" -> NavTarget.HOME
                    "recents" -> NavTarget.RECENTS
                    "notifications" -> NavTarget.NOTIFICATIONS
                    "quick_settings" -> NavTarget.QUICK_SETTINGS
                    "screenshot" -> NavTarget.SCREENSHOT
                    "lock_screen" -> NavTarget.LOCK_SCREEN
                    else -> return@validateArgs ParseResult.Failure("invalid_target")
                }
                ParseResult.Success(ToolCall.Navigate(target))
            }

            "open_url" -> validateArgs(args, setOf("url")) {
                val url = args.getValue("url").trim()
                if (url.length !in 4..500) return@validateArgs ParseResult.Failure("invalid_url")
                ParseResult.Success(ToolCall.OpenUrl(url))
            }

            "open_settings" -> validateArgs(args, setOf("page")) {
                val page = args.getValue("page").trim()
                if (page.isEmpty()) return@validateArgs ParseResult.Failure("invalid_page")
                ParseResult.Success(ToolCall.OpenSettings(page))
            }

            "call_contact" -> validateArgs(args, setOf("name")) {
                val name = args.getValue("name").trim()
                if (name.length !in 1..80) return@validateArgs ParseResult.Failure("invalid_name")
                ParseResult.Success(ToolCall.CallContact(name))
            }

            "dial_number" -> validateArgs(args, setOf("number")) {
                val num = args.getValue("number").trim()
                if (num.length !in 2..32) return@validateArgs ParseResult.Failure("invalid_number")
                ParseResult.Success(ToolCall.DialNumber(num))
            }

            "answer_call" -> ParseResult.Success(ToolCall.AnswerCall)
            "end_call" -> ParseResult.Success(ToolCall.EndCall)

            "send_sms" -> validateArgs(args, setOf("recipient", "body")) {
                val r = args.getValue("recipient").trim()
                val b = args.getValue("body").trim()
                if (r.isEmpty() || b.isEmpty()) return@validateArgs ParseResult.Failure("invalid_sms")
                ParseResult.Success(ToolCall.SendSms(r, b))
            }

            "whatsapp_message" -> validateArgs(args, setOf("recipient", "body")) {
                val r = args.getValue("recipient").trim()
                val b = args.getValue("body").trim()
                if (r.isEmpty() || b.isEmpty()) return@validateArgs ParseResult.Failure("invalid_wa")
                ParseResult.Success(ToolCall.WhatsAppMessage(r, b))
            }

            "whatsapp_call" -> validateArgs(args, setOf("recipient")) {
                val r = args.getValue("recipient").trim()
                if (r.isEmpty()) return@validateArgs ParseResult.Failure("invalid_wa_call")
                ParseResult.Success(ToolCall.WhatsAppCall(r))
            }

            "file_op" -> {
                val op = args["op"]?.trim() ?: return ParseResult.Failure("invalid_file_op")
                val name = args["name"]?.trim() ?: ""
                val content = args["content"] ?: ""
                val targetName = args["target_name"]?.trim() ?: ""
                val format = args["format"]?.trim()?.ifEmpty { "txt" } ?: "txt"
                ParseResult.Success(ToolCall.FileOp(op, name, content, targetName, format))
            }

            "set_torch" -> validateArgs(args, setOf("on")) {
                val on = when (args.getValue("on")) {
                    "true" -> true
                    "false" -> false
                    else -> return@validateArgs ParseResult.Failure("invalid_on")
                }
                ParseResult.Success(ToolCall.SetTorch(on))
            }

            "set_alarm" -> validateArgs(args, setOf("time", "label")) {
                val match = TIME_REGEX.matchEntire(args.getValue("time"))
                    ?: return@validateArgs ParseResult.Failure("invalid_time")
                val hour = match.groupValues[1].toInt()
                val minute = match.groupValues[2].toInt()
                val label = args.getValue("label").trim()
                if (label.length > 60) return@validateArgs ParseResult.Failure("invalid_label")
                ParseResult.Success(ToolCall.SetAlarm(hour, minute, label))
            }

            "cancel_alarm" -> ParseResult.Success(ToolCall.CancelAlarm(args["label"]?.trim() ?: ""))

            "set_timer" -> validateArgs(args, setOf("seconds", "label")) {
                val secs = args.getValue("seconds").toIntOrNull()
                    ?: return@validateArgs ParseResult.Failure("invalid_seconds")
                if (secs !in 1..86400) return@validateArgs ParseResult.Failure("invalid_seconds")
                ParseResult.Success(ToolCall.SetTimer(secs, args.getValue("label").trim()))
            }

            "set_volume" -> {
                val rawLevel = args["level"] ?: return ParseResult.Failure("invalid_args_keys")
                if (!DIGITS_REGEX.matches(rawLevel)) {
                    return ParseResult.Failure("invalid_level")
                }
                val level = rawLevel.toIntOrNull()
                if (level == null || level !in 0..100) {
                    return ParseResult.Failure("invalid_level")
                }
                val stream = args["stream"]?.trim()?.ifEmpty { "music" } ?: "music"
                if (!args.keys.all { it == "level" || it == "stream" }) {
                    return ParseResult.Failure("invalid_args_keys")
                }
                ParseResult.Success(ToolCall.SetVolume(level, stream))
            }

            "set_brightness" -> validateArgs(args, setOf("level")) {
                val level = args.getValue("level").toIntOrNull()
                    ?: return@validateArgs ParseResult.Failure("invalid_level")
                if (level !in 0..100) return@validateArgs ParseResult.Failure("invalid_level")
                ParseResult.Success(ToolCall.SetBrightness(level))
            }

            "set_ringer" -> validateArgs(args, setOf("mode")) {
                val mode = args.getValue("mode").trim()
                if (mode.isEmpty()) return@validateArgs ParseResult.Failure("invalid_mode")
                ParseResult.Success(ToolCall.SetRinger(mode))
            }

            "media_control" -> validateArgs(args, setOf("command")) {
                val cmd = args.getValue("command").trim()
                if (cmd.isEmpty()) return@validateArgs ParseResult.Failure("invalid_command")
                ParseResult.Success(ToolCall.MediaControl(cmd))
            }

            "device_info" -> validateArgs(args, setOf("kind")) {
                val kind = args.getValue("kind").trim()
                if (kind.isEmpty()) return@validateArgs ParseResult.Failure("invalid_kind")
                ParseResult.Success(ToolCall.DeviceInfo(kind))
            }

            "toggle_connectivity" -> validateArgs(args, setOf("target", "enable")) {
                val target = args.getValue("target").trim()
                val enable = args.getValue("enable") == "true"
                if (target.isEmpty()) return@validateArgs ParseResult.Failure("invalid_target")
                ParseResult.Success(ToolCall.ToggleConnectivity(target, enable))
            }

            "speak" -> validateArgs(args, setOf("text")) {
                val text = args.getValue("text").trim()
                if (text.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_text")
                ParseResult.Success(ToolCall.Speak(text))
            }

            "done" -> validateArgs(args, setOf("summary")) {
                val summary = args.getValue("summary").trim()
                if (summary.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_summary")
                ParseResult.Success(ToolCall.Done(summary))
            }

            else -> ParseResult.Failure("unknown_tool")
        }
    }

    private inline fun validateArgs(
        args: Map<String, String>,
        requiredKeys: Set<String>,
        block: () -> ParseResult
    ): ParseResult {
        if (args.keys != requiredKeys) {
            return ParseResult.Failure("invalid_args_keys")
        }
        return block()
    }

    private sealed interface JsonValue
    private class JsonStringValue(val value: String) : JsonValue
    private class JsonObjectValue(val entries: Map<String, JsonValue>) : JsonValue

    private class StrictJsonScanner(private val src: String) {
        private var pos = 0
        var errorReason: String? = null
            private set

        fun isAtEnd(): Boolean = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length) {
                when (src[pos]) {
                    ' ', '\t', '\r', '\n' -> pos++
                    else -> return
                }
            }
        }

        fun parseStringObject(allowNestedObjectKey: String?): Map<String, JsonValue>? {
            skipWhitespace()
            if (pos >= src.length || src[pos] != '{') {
                return fail("expected_object")
            }
            pos++
            skipWhitespace()

            val result = LinkedHashMap<String, JsonValue>()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return result
            }

            while (true) {
                skipWhitespace()
                val key = parseString() ?: return null
                if (result.containsKey(key)) {
                    return fail("duplicate_key")
                }
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') {
                    return fail("expected_colon")
                }
                pos++
                skipWhitespace()

                val value: JsonValue = if (allowNestedObjectKey != null && key == allowNestedObjectKey) {
                    val nested = parseStringObject(allowNestedObjectKey = null) ?: return null
                    JsonObjectValue(nested)
                } else {
                    if (pos < src.length && src[pos] != '"') {
                        return fail("expected_string_value")
                    }
                    val str = parseString() ?: return null
                    JsonStringValue(str)
                }

                result[key] = value
                skipWhitespace()
                if (pos >= src.length) {
                    return fail("unterminated_object")
                }
                when (src[pos]) {
                    ',' -> {
                        pos++
                        skipWhitespace()
                        if (pos < src.length && src[pos] == '}') {
                            return fail("trailing_comma")
                        }
                    }
                    '}' -> {
                        pos++
                        return result
                    }
                    else -> return fail("expected_comma_or_brace")
                }
            }
        }

        private fun parseString(): String? {
            if (pos >= src.length || src[pos] != '"') {
                return fail("expected_string")
            }
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (pos >= src.length) return fail("unterminated_escape")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) return fail("invalid_unicode_escape")
                                val hex = src.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: return fail("invalid_unicode_escape")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> return fail("invalid_escape")
                        }
                    }
                    c.code < 0x20 -> return fail("unescaped_control_char")
                    else -> sb.append(c)
                }
            }
            return fail("unterminated_string")
        }

        private fun <T> fail(reason: String): T? {
            if (errorReason == null) {
                errorReason = reason
            }
            return null
        }
    }
}

object ReadRequestGuard {
    private val VERB_PHRASES = listOf(
        listOf("tell", "me"),
        listOf("what", "are"),
        listOf("read"),
        listOf("check"),
        listOf("show"),
        listOf("list")
    )

    private val OBJECT_PHRASES = listOf(
        listOf("whatsapp", "messages"),
        listOf("messages"),
        listOf("message"),
        listOf("sms"),
        listOf("texts"),
        listOf("notifications"),
        listOf("notification"),
        listOf("emails"),
        listOf("email")
    )

    private val SCREEN_READ_REGEX = Regex(
        "\\b(what'?s on (my|the) screen|read (my|the)?\\s*screen|describe (my|the) screen|what is on screen)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isScreenReadRequest(transcript: String): Boolean =
        SCREEN_READ_REGEX.containsMatchIn(transcript)

    fun isReadRequest(transcript: String): Boolean {
        val tokens = transcript
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false

        for (i in tokens.indices) {
            val verbLen = matchPhraseAt(tokens, i, VERB_PHRASES) ?: continue
            val searchStart = i + verbLen
            val searchEnd = minOf(tokens.size - 1, searchStart + 4)
            for (j in searchStart..searchEnd) {
                if (matchPhraseAt(tokens, j, OBJECT_PHRASES) != null) {
                    return true
                }
            }
        }
        return false
    }

    private fun matchPhraseAt(
        tokens: List<String>,
        index: Int,
        phrases: List<List<String>>
    ): Int? {
        for (phrase in phrases) {
            if (index + phrase.size <= tokens.size) {
                var matched = true
                for (k in phrase.indices) {
                    if (tokens[index + k] != phrase[k]) {
                        matched = false
                        break
                    }
                }
                if (matched) return phrase.size
            }
        }
        return null
    }
}
