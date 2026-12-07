package com.jarvis.assistant.engine

/**
 * Deterministic, LLM-free fast-path hook consulted before invoking the LLM.
 * Prompt 2 will implement concrete rules; Prompt 1 provides the interface and wiring.
 */
interface FastPathRouter {
    fun route(transcript: String): ToolCall?
}

object NoopFastPathRouter : FastPathRouter {
    override fun route(transcript: String): ToolCall? = null
}
