package com.jarvis.assistant.error

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque

data class ErrorEntry(
    val timestampMs: Long,
    val code: String,
    val type: String
)

data class TurnLatency(
    val sttMs: Long = 0L,
    val llmMs: Long = 0L,
    val ttsMs: Long = 0L
)

/**
 * In-memory only diagnostics ring buffer (no persistence, no user content).
 */
object DiagnosticsStore {
    private const val MAX_ERRORS = 50
    private val lock = Any()
    private val ring = ArrayDeque<ErrorEntry>(MAX_ERRORS + 1)

    private val _errors = MutableStateFlow<List<ErrorEntry>>(emptyList())
    val errors: StateFlow<List<ErrorEntry>> = _errors.asStateFlow()

    private val _latency = MutableStateFlow(TurnLatency())
    val latency: StateFlow<TurnLatency> = _latency.asStateFlow()

    fun recordError(code: String, t: Throwable? = null) {
        val type = t?.let { it::class.simpleName ?: "Throwable" } ?: "Warn"
        val entry = ErrorEntry(
            timestampMs = System.currentTimeMillis(),
            code = code.take(48),
            type = type
        )
        synchronized(lock) {
            if (ring.size >= MAX_ERRORS) {
                ring.removeFirst()
            }
            ring.addLast(entry)
            _errors.value = ring.toList().asReversed()
        }
    }

    fun recordLatency(sttMs: Long, llmMs: Long, ttsMs: Long) {
        _latency.value = TurnLatency(sttMs = sttMs, llmMs = llmMs, ttsMs = ttsMs)
    }

    fun clear() {
        synchronized(lock) {
            ring.clear()
            _errors.value = emptyList()
            _latency.value = TurnLatency()
        }
    }
}
