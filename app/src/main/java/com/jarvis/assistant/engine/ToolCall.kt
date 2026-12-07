package com.jarvis.assistant.engine

enum class SwipeDirection { UP, DOWN, LEFT, RIGHT }
enum class NavTarget { BACK, HOME, RECENTS }

sealed interface ToolCall {
    data class OpenApp(val appName: String) : ToolCall
    data class TapText(val text: String) : ToolCall
    data class TypeText(val text: String) : ToolCall
    data class Swipe(val direction: SwipeDirection) : ToolCall
    data class Navigate(val target: NavTarget) : ToolCall
    data class SetTorch(val on: Boolean) : ToolCall
    data class SetAlarm(val hour: Int, val minute: Int, val label: String) : ToolCall
    data class SetVolume(val level: Int) : ToolCall
    data class Speak(val text: String) : ToolCall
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

            "tap_text" -> validateArgs(args, setOf("text")) {
                val text = args.getValue("text").trim()
                if (text.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_text")
                ParseResult.Success(ToolCall.TapText(text))
            }

            "type_text" -> validateArgs(args, setOf("text")) {
                val text = args.getValue("text").trim()
                if (text.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_text")
                ParseResult.Success(ToolCall.TypeText(text))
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
                    else -> return@validateArgs ParseResult.Failure("invalid_target")
                }
                ParseResult.Success(ToolCall.Navigate(target))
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

            "set_volume" -> validateArgs(args, setOf("level")) {
                val rawLevel = args.getValue("level")
                if (!DIGITS_REGEX.matches(rawLevel)) {
                    return@validateArgs ParseResult.Failure("invalid_level")
                }
                val level = rawLevel.toIntOrNull()
                if (level == null || level !in 0..100) {
                    return@validateArgs ParseResult.Failure("invalid_level")
                }
                ParseResult.Success(ToolCall.SetVolume(level))
            }

            "speak" -> validateArgs(args, setOf("text")) {
                val text = args.getValue("text").trim()
                if (text.length !in 1..200) return@validateArgs ParseResult.Failure("invalid_text")
                ParseResult.Success(ToolCall.Speak(text))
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
