package com.jarvis.assistant.engine

import java.util.Locale

/**
 * Deterministic, LLM-free fast-path hook consulted before invoking the LLM.
 */
interface FastPathRouter {
    fun route(transcript: String): ToolCall?
}

object NoopFastPathRouter : FastPathRouter {
    override fun route(transcript: String): ToolCall? = null
}

/**
 * Layer A deterministic NLU router (English + common Hinglish phrasings + spoken numbers).
 * Handles >= 85% of common phone commands without invoking the LLM.
 */
class DeterministicFastPathRouter : FastPathRouter {

    override fun route(transcript: String): ToolCall? {
        val raw = transcript.trim()
        if (raw.isEmpty()) return null
        val lower = normalizeSpokenNumbers(raw.lowercase(Locale.US))
            .replace(Regex("\\s+"), " ")
            .trim()

        // 1. Navigation & Global actions
        when {
            matchesAny(lower, "go back", "back", "navigate back", "wapas jao", "peeche jao", "piche jao") ->
                return ToolCall.Navigate(NavTarget.BACK)
            matchesAny(lower, "go home", "home screen", "home", "home jao", "ghare jao") ->
                return ToolCall.Navigate(NavTarget.HOME)
            matchesAny(lower, "recents", "recent apps", "open recents", "show recent apps", "recent dikhao") ->
                return ToolCall.Navigate(NavTarget.RECENTS)
            matchesAny(lower, "open notifications", "show notifications", "notification shade", "pull down notifications", "notifications dikhao") ->
                return ToolCall.Navigate(NavTarget.NOTIFICATIONS)
            matchesAny(lower, "quick settings", "open quick settings", "control center") ->
                return ToolCall.Navigate(NavTarget.QUICK_SETTINGS)
            matchesAny(lower, "take a screenshot", "take screenshot", "screenshot", "capture screen", "screenshot lo", "screenshot lelo") ->
                return ToolCall.Navigate(NavTarget.SCREENSHOT)
            matchesAny(lower, "lock screen", "lock the screen", "lock phone", "lock my phone", "screen lock karo", "phone lock karo") ->
                return ToolCall.Navigate(NavTarget.LOCK_SCREEN)
        }

        // 2. Read screen (explicit request only)
        if (ReadRequestGuard.isScreenReadRequest(raw) ||
            lower in setOf("kya hai screen pe", "screen pe kya hai", "screen padho")
        ) {
            return ToolCall.ReadScreen
        }

        // 3. Call answer / end
        if (matchesAny(lower, "answer call", "answer the call", "pick up", "pick up the call", "phone uthao", "call uthao")) {
            return ToolCall.AnswerCall
        }
        if (matchesAny(lower, "end call", "hang up", "disconnect call", "cut the call", "call kato", "phone kato")) {
            return ToolCall.EndCall
        }

        // 4. Torch / Flashlight (English + Hinglish)
        if (TORCH_ON_REGEX.containsMatchIn(lower)) return ToolCall.SetTorch(true)
        if (TORCH_OFF_REGEX.containsMatchIn(lower)) return ToolCall.SetTorch(false)

        // 5. Ringer / DND
        if (DND_ON_REGEX.containsMatchIn(lower)) return ToolCall.SetRinger("dnd_on")
        if (DND_OFF_REGEX.containsMatchIn(lower)) return ToolCall.SetRinger("dnd_off")
        if (VIBRATE_REGEX.containsMatchIn(lower)) return ToolCall.SetRinger("vibrate")
        if (SILENT_REGEX.containsMatchIn(lower)) return ToolCall.SetRinger("silent")
        if (NORMAL_RINGER_REGEX.containsMatchIn(lower)) return ToolCall.SetRinger("normal")

        // 6. Media controls
        when {
            matchesAny(lower, "pause music", "pause media", "pause", "gana roko", "music roko") ->
                return ToolCall.MediaControl("pause")
            matchesAny(lower, "play music", "resume music", "play media", "gana chalao", "music chalao") ->
                return ToolCall.MediaControl("play")
            matchesAny(lower, "next song", "next track", "skip song", "skip track", "agla gana") ->
                return ToolCall.MediaControl("next")
            matchesAny(lower, "previous song", "previous track", "last song", "pichla gana") ->
                return ToolCall.MediaControl("previous")
            matchesAny(lower, "stop music", "stop media", "music band karo") ->
                return ToolCall.MediaControl("stop")
        }

        // 7. Connectivity / Settings (check before device info so "open battery settings" routes to settings)
        parseConnectivityOrSettings(lower)?.let { return it }

        // 8. Device Info (battery, storage, time, date)
        when {
            BATTERY_REGEX.containsMatchIn(lower) -> return ToolCall.DeviceInfo("battery")
            STORAGE_REGEX.containsMatchIn(lower) -> return ToolCall.DeviceInfo("storage")
            TIME_INFO_REGEX.containsMatchIn(lower) -> return ToolCall.DeviceInfo("time")
            DATE_INFO_REGEX.containsMatchIn(lower) -> return ToolCall.DeviceInfo("date")
        }

        // 9. Volume & Brightness
        parseVolume(lower)?.let { return it }
        parseBrightness(lower)?.let { return it }

        // 10. Alarm & Timer
        if (CANCEL_ALARM_REGEX.containsMatchIn(lower)) {
            return ToolCall.CancelAlarm()
        }
        parseTimer(lower)?.let { return it }
        parseAlarm(lower)?.let { return it }

        // 11. Scroll / Swipe
        when {
            matchesAny(lower, "scroll down", "swipe up", "neeche scroll karo") ->
                return ToolCall.Swipe(SwipeDirection.UP)
            matchesAny(lower, "scroll up", "swipe down", "upar scroll karo") ->
                return ToolCall.Swipe(SwipeDirection.DOWN)
            matchesAny(lower, "swipe left") ->
                return ToolCall.Swipe(SwipeDirection.LEFT)
            matchesAny(lower, "swipe right") ->
                return ToolCall.Swipe(SwipeDirection.RIGHT)
        }

        // 12. WhatsApp / SMS / Call / Dial
        parseWhatsApp(raw, lower)?.let { return it }
        parseSms(raw, lower)?.let { return it }
        parseCallOrDial(raw, lower)?.let { return it }

        // 13. File ops
        parseFileOp(raw, lower)?.let { return it }

        // 14. Clear / Enter / Tap / Type
        if (matchesAny(lower, "clear text", "clear field", "clear input")) return ToolCall.ClearText
        if (matchesAny(lower, "press enter", "hit enter", "submit")) return ToolCall.PressEnter
        TAP_REGEX.find(raw)?.let { m ->
            val target = m.groupValues[2].trim()
            if (target.isNotEmpty()) return ToolCall.TapText(target)
        }
        TYPE_REGEX.find(raw)?.let { m ->
            val text = m.groupValues[2].trim()
            if (text.isNotEmpty()) return ToolCall.TypeText(text)
        }

        // 15. Open App
        OPEN_APP_REGEX.find(raw)?.let { m ->
            val app = m.groupValues[2].trim().trimEnd('.', '!', '?')
            if (app.isNotEmpty() && app.lowercase(Locale.US) !in SETTINGS_PAGES) {
                return ToolCall.OpenApp(app)
            }
        }
        OPEN_APP_HINGLISH_REGEX.find(raw)?.let { m ->
            val app = m.groupValues[1].trim()
            if (app.isNotEmpty()) return ToolCall.OpenApp(app)
        }

        // 16. Offline live-info refusal
        if (LIVE_INFO_REGEX.containsMatchIn(lower)) {
            return ToolCall.Speak("I'm offline, so I can't check live information.")
        }

        return null
    }

    private fun parseVolume(lower: String): ToolCall.SetVolume? {
        val stream = when {
            lower.contains("ring") -> "ring"
            lower.contains("alarm") -> "alarm"
            lower.contains("notification") -> "notification"
            lower.contains("call") -> "call"
            else -> "music"
        }
        if (lower.contains("volume") || lower.contains("awaaz") || lower.contains("sound")) {
            if (lower.contains("max") || lower.contains("full") || lower.contains("100")) {
                return ToolCall.SetVolume(100, stream)
            }
            if (lower.contains("mute") || lower.contains("zero")) {
                return ToolCall.SetVolume(0, stream)
            }
            if (lower.contains("half")) {
                return ToolCall.SetVolume(50, stream)
            }
            if (lower.contains("up") || lower.contains("increase") || lower.contains("badhao") || lower.contains("zyada")) {
                return ToolCall.SetVolume(80, stream)
            }
            if (lower.contains("down") || lower.contains("decrease") || lower.contains("kam karo") || lower.contains("low")) {
                return ToolCall.SetVolume(30, stream)
            }
            val num = Regex("\\b(100|[1-9]?\\d)\\b").find(lower)?.groupValues?.get(1)?.toIntOrNull()
            if (num != null) return ToolCall.SetVolume(num, stream)
        }
        return null
    }

    private fun parseBrightness(lower: String): ToolCall.SetBrightness? {
        if (!lower.contains("brightness") && !lower.contains("roshni")) return null
        return when {
            lower.contains("max") || lower.contains("full") -> ToolCall.SetBrightness(100)
            lower.contains("half") -> ToolCall.SetBrightness(50)
            lower.contains("min") || lower.contains("low") || lower.contains("kam") -> ToolCall.SetBrightness(20)
            lower.contains("up") || lower.contains("increase") || lower.contains("badhao") -> ToolCall.SetBrightness(80)
            else -> {
                val num = Regex("\\b(100|[1-9]?\\d)\\b").find(lower)?.groupValues?.get(1)?.toIntOrNull()
                num?.let { ToolCall.SetBrightness(it) }
            }
        }
    }

    private fun parseTimer(lower: String): ToolCall.SetTimer? {
        if (!lower.contains("timer")) return null
        val m = Regex("(\\d+)\\s*(second|seconds|sec|minute|minutes|min|hour|hours|hr)").find(lower)
            ?: return null
        val value = m.groupValues[1].toIntOrNull() ?: return null
        val unit = m.groupValues[2]
        val secs = when {
            unit.startsWith("hour") || unit == "hr" -> value * 3600
            unit.startsWith("min") -> value * 60
            else -> value
        }
        return ToolCall.SetTimer(secs.coerceIn(1, 86400), "")
    }

    private fun parseAlarm(lower: String): ToolCall.SetAlarm? {
        if (!lower.contains("alarm") && !lower.contains("wake me")) return null
        val grounded = ArgumentGrounding.ground(ToolCall.SetAlarm(7, 0, "Alarm"), lower) as ToolCall.SetAlarm
        if (grounded.hour != 7 || grounded.minute != 0 || lower.contains("7")) {
            return grounded
        }
        val baje = Regex("\\b(1[0-2]|0?[1-9])\\s*baje\\b").find(lower)
        if (baje != null) {
            val h = baje.groupValues[1].toInt()
            return ToolCall.SetAlarm(h, 0, "Alarm")
        }
        return null
    }

    private fun parseConnectivityOrSettings(lower: String): ToolCall? {
        val target = when {
            lower.contains("wi-fi") || lower.contains("wifi") -> "wifi"
            lower.contains("bluetooth") -> "bluetooth"
            lower.contains("airplane") || lower.contains("flight mode") -> "airplane"
            else -> null
        }
        if (target != null) {
            return when {
                lower.contains("turn on") || lower.contains("enable") || lower.contains("chalu") || lower.contains("on karo") ->
                    ToolCall.ToggleConnectivity(target, true)
                lower.contains("turn off") || lower.contains("disable") || lower.contains("band") || lower.contains("off karo") ->
                    ToolCall.ToggleConnectivity(target, false)
                else -> ToolCall.OpenSettings(target)
            }
        }
        SETTINGS_REGEX.find(lower)?.let { m ->
            val page = m.groupValues[1].trim()
            if (page.isNotEmpty()) return ToolCall.OpenSettings(page)
        }
        return null
    }

    private fun parseWhatsApp(raw: String, lower: String): ToolCall? {
        if (!lower.contains("whatsapp")) return null
        WA_CALL_REGEX.find(raw)?.let { m ->
            val who = m.groupValues[1].trim()
            if (who.isNotEmpty()) return ToolCall.WhatsAppCall(who)
        }
        WA_MSG_REGEX.find(raw)?.let { m ->
            val who = m.groupValues[1].trim()
            val body = m.groupValues[2].trim()
            if (who.isNotEmpty() && body.isNotEmpty()) return ToolCall.WhatsAppMessage(who, body)
        }
        WA_MSG_HINGLISH_REGEX.find(raw)?.let { m ->
            val who = m.groupValues[1].trim()
            val body = m.groupValues[2].trim()
            if (who.isNotEmpty() && body.isNotEmpty()) return ToolCall.WhatsAppMessage(who, body)
        }
        return null
    }

    private fun parseSms(raw: String, lower: String): ToolCall? {
        SMS_REGEX.find(raw)?.let { m ->
            val who = m.groupValues[2].trim()
            val body = m.groupValues[3].trim()
            if (who.isNotEmpty() && body.isNotEmpty()) return ToolCall.SendSms(who, body)
        }
        return null
    }

    private fun parseCallOrDial(raw: String, lower: String): ToolCall? {
        DIAL_REGEX.find(lower)?.let { m ->
            val num = m.groupValues[1].replace(Regex("[^0-9+*#]"), "")
            if (num.length >= 3) return ToolCall.DialNumber(num)
        }
        CALL_HINGLISH_REGEX.find(raw)?.let { m ->
            val who = m.groupValues[1].trim()
            if (who.isNotEmpty()) return ToolCall.CallContact(who)
        }
        CALL_REGEX.find(raw)?.let { m ->
            val who = m.groupValues[1].trim().trimEnd('.', '!', '?')
            if (who.isNotEmpty() && !who.equals("emergency", ignoreCase = true)) {
                val digits = who.filter { it.isDigit() }
                return if (digits.length >= 7 && who.all { it.isDigit() || it == ' ' || it == '+' || it == '-' }) {
                    ToolCall.DialNumber(digits)
                } else {
                    ToolCall.CallContact(who)
                }
            }
        }
        return null
    }

    private fun parseFileOp(raw: String, lower: String): ToolCall.FileOp? {
        CREATE_FILE_REGEX.find(raw)?.let { m ->
            val name = m.groupValues[2].trim()
            val content = m.groupValues.getOrNull(3)?.trim() ?: ""
            val fmt = when {
                lower.contains("pdf") -> "pdf"
                lower.contains("csv") -> "csv"
                lower.contains("markdown") || lower.contains(".md") -> "md"
                else -> "txt"
            }
            if (name.isNotEmpty()) {
                return ToolCall.FileOp(op = "create_file", name = name, content = content, format = fmt)
            }
        }
        CREATE_FOLDER_REGEX.find(raw)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.isNotEmpty()) return ToolCall.FileOp(op = "create_folder", name = name)
        }
        DELETE_FILE_REGEX.find(raw)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.isNotEmpty()) return ToolCall.FileOp(op = "delete", name = name)
        }
        RENAME_FILE_REGEX.find(raw)?.let { m ->
            val oldName = m.groupValues[1].trim()
            val newName = m.groupValues[2].trim()
            if (oldName.isNotEmpty() && newName.isNotEmpty()) {
                return ToolCall.FileOp(op = "rename", name = oldName, targetName = newName)
            }
        }
        if (matchesAny(lower, "list files", "show my files", "list documents")) {
            return ToolCall.FileOp(op = "list")
        }
        return null
    }

    private fun matchesAny(lower: String, vararg candidates: String): Boolean =
        candidates.any { lower == it }

    companion object {
        private val NUMBER_WORDS = mapOf(
            "zero" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4",
            "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9",
            "ten" to "10", "eleven" to "11", "twelve" to "12", "fifteen" to "15",
            "twenty" to "20", "thirty" to "30", "forty" to "40", "fifty" to "50",
            "sixty" to "60", "seventy" to "70", "eighty" to "80", "ninety" to "90",
            "hundred" to "100"
        )

        fun normalizeSpokenNumbers(text: String): String {
            return text.split(' ').joinToString(" ") { tok ->
                NUMBER_WORDS[tok] ?: tok
            }
        }

        private val TORCH_ON_REGEX = Regex("\\b(turn on|switch on|enable|chalu karo|on karo)\\b.*\\b(torch|flashlight|flash)\\b|\\b(torch|flashlight)\\s+(on|chalu)\\b")
        private val TORCH_OFF_REGEX = Regex("\\b(turn off|switch off|disable|band karo|off karo)\\b.*\\b(torch|flashlight|flash)\\b|\\b(torch|flashlight)\\s+(off|band)\\b")
        private val DND_ON_REGEX = Regex("\\b(turn on|enable|start)\\b.*\\b(do not disturb|dnd)\\b|\\bdnd\\s+on\\b")
        private val DND_OFF_REGEX = Regex("\\b(turn off|disable|stop)\\b.*\\b(do not disturb|dnd)\\b|\\bdnd\\s+off\\b")
        private val VIBRATE_REGEX = Regex("\\b(vibrate mode|set ringer to vibrate|put phone on vibrate)\\b")
        private val SILENT_REGEX = Regex("\\b(silent mode|set ringer to silent|put phone on silent)\\b")
        private val NORMAL_RINGER_REGEX = Regex("\\b(normal mode|ring mode|set ringer to normal|sound on)\\b")
        private val BATTERY_REGEX = Regex("\\b(battery|charge|charging|battery kitni)\\b")
        private val STORAGE_REGEX = Regex("\\b(storage|free space|disk space)\\b")
        private val TIME_INFO_REGEX = Regex("\\b(what time is it|what is the time|tell me the time|time kya hua)\\b")
        private val DATE_INFO_REGEX = Regex("\\b(what date is it|what is today'?s date|tell me the date|aaj ki date|date kya hai)\\b")
        private val CANCEL_ALARM_REGEX = Regex("\\b(cancel|dismiss|delete|turn off)\\b.*\\balarm\\b")
        private val SETTINGS_PAGES = setOf("wifi", "wi-fi", "bluetooth", "display", "sound", "battery", "apps", "accessibility")
        private val SETTINGS_REGEX = Regex("\\bopen\\s+(wifi|wi-fi|bluetooth|display|sound|battery|apps|accessibility|dnd)\\s+settings\\b")
        private val WA_CALL_REGEX = Regex("whatsapp\\s+call\\s+(.+)", RegexOption.IGNORE_CASE)
        private val WA_MSG_REGEX = Regex("(?:send\\s+)?whatsapp\\s+(?:message\\s+)?to\\s+([a-zA-Z0-9 +]+?)\\s+(?:saying|that|:)\\s+(.+)", RegexOption.IGNORE_CASE)
        private val WA_MSG_HINGLISH_REGEX = Regex("whatsapp\\s+(?:bhejo|karo)\\s+([a-zA-Z0-9 +]+?)\\s+ko\\s+(.+)", RegexOption.IGNORE_CASE)
        private val SMS_REGEX = Regex("\\b(send\\s+sms|text|message|sms)\\s+(?:to\\s+)?([a-zA-Z0-9 +]+?)\\s+(?:saying|that|:)\\s+(.+)", RegexOption.IGNORE_CASE)
        private val DIAL_REGEX = Regex("\\bdial\\s+([0-9+*#\\- ]{3,})\\b")
        private val CALL_REGEX = Regex("^(?:please\\s+)?(?:call|phone)\\s+(.+)$", RegexOption.IGNORE_CASE)
        private val CALL_HINGLISH_REGEX = Regex("^(.+?)\\s+ko\\s+(?:call|phone)\\s+(?:karo|lagao)$", RegexOption.IGNORE_CASE)
        private val CREATE_FILE_REGEX = Regex("^(?:create|make|new)\\s+(?:a\\s+)?(file|note|document|doc|pdf|csv)\\s+(?:named|called)?\\s*([a-zA-Z0-9._-]+)(?:\\s+(?:with|saying|content)\\s+(.+))?$", RegexOption.IGNORE_CASE)
        private val CREATE_FOLDER_REGEX = Regex("^(?:create|make)\\s+(?:a\\s+)?folder\\s+(?:named|called)?\\s*([a-zA-Z0-9._-]+)$", RegexOption.IGNORE_CASE)
        private val DELETE_FILE_REGEX = Regex("^delete\\s+(?:the\\s+)?(?:file\\s+)?([a-zA-Z0-9._ -]+)$", RegexOption.IGNORE_CASE)
        private val RENAME_FILE_REGEX = Regex("^rename\\s+(?:file\\s+)?([a-zA-Z0-9._ -]+?)\\s+to\\s+([a-zA-Z0-9._ -]+)$", RegexOption.IGNORE_CASE)
        private val TAP_REGEX = Regex("^(tap|click|press)\\s+(.+)$", RegexOption.IGNORE_CASE)
        private val TYPE_REGEX = Regex("^(type|enter|write)\\s+(.+)$", RegexOption.IGNORE_CASE)
        private val OPEN_APP_REGEX = Regex("^(open|launch|start)\\s+(.+)$", RegexOption.IGNORE_CASE)
        private val OPEN_APP_HINGLISH_REGEX = Regex("^(.+?)\\s+(?:kholo|open karo)$", RegexOption.IGNORE_CASE)
        private val LIVE_INFO_REGEX = Regex("\\b(weather|forecast|news|stock price|cricket score|live score|google|search online|web search)\\b")
    }
}
