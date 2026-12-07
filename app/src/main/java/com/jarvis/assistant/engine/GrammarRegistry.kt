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
                toolName = "type_text",
                ruleName = "typ",
                ruleBody = "\"{\\\"tool\\\":\\\"type_text\\\",\\\"args\\\":{\\\"text\\\":\" str \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "swipe",
                ruleName = "swipe",
                ruleBody = "\"{\\\"tool\\\":\\\"swipe\\\",\\\"args\\\":{\\\"direction\\\":\" (\"\\\"up\\\"\" | \"\\\"down\\\"\" | \"\\\"left\\\"\" | \"\\\"right\\\"\") \"}}\""
            ),
            ToolGrammarSpec(
                toolName = "navigate",
                ruleName = "nav",
                ruleBody = "\"{\\\"tool\\\":\\\"navigate\\\",\\\"args\\\":{\\\"target\\\":\" (\"\\\"back\\\"\" | \"\\\"home\\\"\" | \"\\\"recents\\\"\") \"}}\""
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
                toolName = "set_volume",
                ruleName = "volume",
                ruleBody = "\"{\\\"tool\\\":\\\"set_volume\\\",\\\"args\\\":{\\\"level\\\":\\\"\" [0-9] [0-9]? [0-9]? \"\\\"}}\""
            ),
            ToolGrammarSpec(
                toolName = "speak",
                ruleName = "speak",
                ruleBody = "\"{\\\"tool\\\":\\\"speak\\\",\\\"args\\\":{\\\"text\\\":\" str \"}}\""
            )
        )
    }
}
