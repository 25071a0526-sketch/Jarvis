package com.jarvis.assistant.engine

data class ToolGrammarSpec(
    val toolName: String,
    val ruleName: String,
    val ruleBody: String
)

/**
 * Extensible GBNF grammar registry so Prompt 2 can register additional tools
 * without hand-editing monolithic GBNF strings.
 */
class GrammarRegistry(
    initialSpecs: List<ToolGrammarSpec> = defaultSpecs()
) {
    private val specs = LinkedHashMap<String, ToolGrammarSpec>()

    init {
        for (spec in initialSpecs) {
            specs[spec.toolName] = spec
        }
    }

    @Synchronized
    fun register(spec: ToolGrammarSpec) {
        specs[spec.toolName] = spec
    }

    @Synchronized
    fun unregister(toolName: String) {
        specs.remove(toolName)
    }

    @Synchronized
    fun registeredToolNames(): Set<String> = specs.keys.toSet()

    @Synchronized
    fun buildGbnf(): String {
        val values = specs.values.toList()
        if (values.isEmpty()) {
            return "root ::= \"{}\""
        }
        val sb = StringBuilder(512)
        sb.append("root ::= ")
        sb.append(values.joinToString(" | ") { it.ruleName })
        sb.append('\n')
        sb.append("str ::= \"\\\"\" ([^\"\\\\\\x00-\\x1F] | \"\\\\\" [\"\\\\/bfnrt])* \"\\\"\"\n")
        for (spec in values) {
            sb.append(spec.ruleName)
            sb.append(" ::= ")
            sb.append(spec.ruleBody)
            sb.append('\n')
        }
        return sb.toString().trimEnd()
    }

    companion object {
        fun defaultSpecs(): List<ToolGrammarSpec> = listOf(
            ToolGrammarSpec(
                toolName = "open_app",
                ruleName = "openapp",
                ruleBody = "\"{\\\"tool\\\":\\\"open_app\\\",\\\"args\\\":{\\\"app_name\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "tap_text",
                ruleName = "tap",
                ruleBody = "\"{\\\"tool\\\":\\\"tap_text\\\",\\\"args\\\":{\\\"text\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "tap_by_desc",
                ruleName = "tapdesc",
                ruleBody = "\"{\\\"tool\\\":\\\"tap_by_desc\\\",\\\"args\\\":{\\\"desc\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "tap_by_id",
                ruleName = "tapid",
                ruleBody = "\"{\\\"tool\\\":\\\"tap_by_id\\\",\\\"args\\\":{\\\"id\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "tap_index",
                ruleName = "tapidx",
                ruleBody = "\"{\\\"tool\\\":\\\"tap_index\\\",\\\"args\\\":{\\\"index\\\":\\\"\" [0-9]+ \"\\\"}}\""
            ),
            ToolGrammarSpec(
                toolName = "long_press",
                ruleName = "longpress",
                ruleBody = "\"{\\\"tool\\\":\\\"long_press\\\",\\\"args\\\":{\\\"text\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "type_text",
                ruleName = "typ",
                ruleBody = "\"{\\\"tool\\\":\\\"type_text\\\",\\\"args\\\":{\\\"text\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "clear_text",
                ruleName = "cleartxt",
                ruleBody = "\"{\\\"tool\\\":\\\"clear_text\\\",\\\"args\\\":{}}\""
            ),
            ToolGrammarSpec(
                toolName = "press_enter",
                ruleName = "pressenter",
                ruleBody = "\"{\\\"tool\\\":\\\"press_enter\\\",\\\"args\\\":{}}\""
            ),
            ToolGrammarSpec(
                toolName = "scroll_until_text_visible",
                ruleName = "scrollvis",
                ruleBody = "\"{\\\"tool\\\":\\\"scroll_until_text_visible\\\",\\\"args\\\":{\\\"text\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "swipe",
                ruleName = "swipe",
                ruleBody = "\"{\\\"tool\\\":\\\"swipe\\\",\\\"args\\\":{\\\"direction\\\":\" (\"\\\"up\\\"\" | \"\\\"down\\\"\" | \"\\\"left\\\"\" | \"\\\"right\\\"\") \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "navigate",
                ruleName = "nav",
                ruleBody = "\"{\\\"tool\\\":\\\"navigate\\\",\\\"args\\\":{\\\"target\\\":\" (\"\\\"back\\\"\" | \"\\\"home\\\"\" | \"\\\"recents\\\"\" | \"\\\"notifications\\\"\" | \"\\\"quick_settings\\\"\" | \"\\\"screenshot\\\"\" | \"\\\"lock_screen\\\"\") \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "read_screen",
                ruleName = "readscr",
                ruleBody = "\"{\\\"tool\\\":\\\"read_screen\\\",\\\"args\\\":{}}\""
            ),
            ToolGrammarSpec(
                toolName = "open_settings",
                ruleName = "openset",
                ruleBody = "\"{\\\"tool\\\":\\\"open_settings\\\",\\\"args\\\":{\\\"page\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "call_contact",
                ruleName = "callc",
                ruleBody = "\"{\\\"tool\\\":\\\"call_contact\\\",\\\"args\\\":{\\\"name\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "dial_number",
                ruleName = "dialnum",
                ruleBody = "\"{\\\"tool\\\":\\\"dial_number\\\",\\\"args\\\":{\\\"number\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "answer_call",
                ruleName = "anscall",
                ruleBody = "\"{\\\"tool\\\":\\\"answer_call\\\",\\\"args\\\":{}}\""
            ),
            ToolGrammarSpec(
                toolName = "end_call",
                ruleName = "endcall",
                ruleBody = "\"{\\\"tool\\\":\\\"end_call\\\",\\\"args\\\":{}}\""
            ),
            ToolGrammarSpec(
                toolName = "send_sms",
                ruleName = "sendsms",
                ruleBody = "\"{\\\"tool\\\":\\\"send_sms\\\",\\\"args\\\":{\\\"recipient\\\":\" str \",\\\"body\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "whatsapp_message",
                ruleName = "wamsg",
                ruleBody = "\"{\\\"tool\\\":\\\"whatsapp_message\\\",\\\"args\\\":{\\\"recipient\\\":\" str \",\\\"body\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "whatsapp_call",
                ruleName = "wacall",
                ruleBody = "\"{\\\"tool\\\":\\\"whatsapp_call\\\",\\\"args\\\":{\\\"recipient\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "set_torch",
                ruleName = "torch",
                ruleBody = "\"{\\\"tool\\\":\\\"set_torch\\\",\\\"args\\\":{\\\"on\\\":\" (\"\\\"true\\\"\" | \"\\\"false\\\"\") \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "set_alarm",
                ruleName = "alarm",
                ruleBody = "\"{\\\"tool\\\":\\\"set_alarm\\\",\\\"args\\\":{\\\"time\\\":\\\"\" [0-2][0-9] \":\" [0-5][0-9] \"\\\",\\\"label\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "set_timer",
                ruleName = "timer",
                ruleBody = "\"{\\\"tool\\\":\\\"set_timer\\\",\\\"args\\\":{\\\"seconds\\\":\\\"\" [0-9]+ \"\\\",\\\"label\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "set_volume",
                ruleName = "volume",
                ruleBody = "\"{\\\"tool\\\":\\\"set_volume\\\",\\\"args\\\":{\\\"level\\\":\\\"\" [0-9] [0-9]? [0-9]? \"\\\"}}\""
            ),
            ToolGrammarSpec(
                toolName = "set_brightness",
                ruleName = "bright",
                ruleBody = "\"{\\\"tool\\\":\\\"set_brightness\\\",\\\"args\\\":{\\\"level\\\":\\\"\" [0-9] [0-9]? [0-9]? \"\\\"}}\""
            ),
            ToolGrammarSpec(
                toolName = "set_ringer",
                ruleName = "ringer",
                ruleBody = "\"{\\\"tool\\\":\\\"set_ringer\\\",\\\"args\\\":{\\\"mode\\\":\" (\"\\\"normal\\\"\" | \"\\\"vibrate\\\"\" | \"\\\"silent\\\"\" | \"\\\"dnd_on\\\"\" | \"\\\"dnd_off\\\"\") \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "media_control",
                ruleName = "media",
                ruleBody = "\"{\\\"tool\\\":\\\"media_control\\\",\\\"args\\\":{\\\"command\\\":\" (\"\\\"play\\\"\" | \"\\\"pause\\\"\" | \"\\\"toggle\\\"\" | \"\\\"next\\\"\" | \"\\\"previous\\\"\" | \"\\\"stop\\\"\") \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "device_info",
                ruleName = "devinfo",
                ruleBody = "\"{\\\"tool\\\":\\\"device_info\\\",\\\"args\\\":{\\\"kind\\\":\" (\"\\\"battery\\\"\" | \"\\\"storage\\\"\" | \"\\\"time\\\"\" | \"\\\"date\\\"\") \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "speak",
                ruleName = "speak",
                ruleBody = "\"{\\\"tool\\\":\\\"speak\\\",\\\"args\\\":{\\\"text\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "done",
                ruleName = "done",
                ruleBody = "\"{\\\"tool\\\":\\\"done\\\",\\\"args\\\":{\\\"summary\\\":\" str \"}}\""
            )
        )
    }
}
