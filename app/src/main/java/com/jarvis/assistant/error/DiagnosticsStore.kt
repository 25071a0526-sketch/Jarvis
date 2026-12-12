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
    val wakeToListeningMs: Long = 0L,
    val recordMs: Long = 0L,
    val sttMs: Long = 0L,
    val llmLoadMs: Long = 0L,
    val llmMs: Long = 0L,
    val dispatchMs: Long = 0L,
    val ttsFirstAudioMs: Long = 0L,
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

    private val _nativeBuildInfo = MutableStateFlow("uninitialized")
    val nativeBuildInfo: StateFlow<String> = _nativeBuildInfo.asStateFlow()

    fun setNativeBuildInfo(info: String) {
        _nativeBuildInfo.value = info
    }

    fun recordError(code: String, t: Throwable? = null) {
        val type = t?.let { it::class.simpleName ?: "Throwable" } ?: "Warn"
        val entry = ErrorEntry(
            timestampMs = System.currentTimeMillis(),
            code = code.take(64),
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

    fun recordLatency(
        sttMs: Long,
        llmMs: Long,
        ttsMs: Long,
        wakeToListeningMs: Long = 0L,
        recordMs: Long = 0L,
        llmLoadMs: Long = 0L,
        dispatchMs: Long = 0L,
        ttsFirstAudioMs: Long = 0L
    ) {
        _latency.value = TurnLatency(
            wakeToListeningMs = wakeToListeningMs,
            recordMs = recordMs,
            sttMs = sttMs,
            llmLoadMs = llmLoadMs,
            llmMs = llmMs,
            dispatchMs = dispatchMs,
            ttsFirstAudioMs = ttsFirstAudioMs,
            ttsMs = ttsMs
        )
    }

    fun clear() {
        synchronized(lock) {
            ring.clear()
            _errors.value = emptyList()
            _latency.value = TurnLatency()
        }
    }
}
