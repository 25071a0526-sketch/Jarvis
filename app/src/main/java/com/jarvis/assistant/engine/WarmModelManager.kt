package com.jarvis.assistant.engine

import android.content.ComponentCallbacks2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface ModelStatus {
    data object Unloaded : ModelStatus
    data object Loading : ModelStatus
    data object Ready : ModelStatus
    data class Error(val message: String) : ModelStatus
}

class WarmModelManager(
    private val whisper: WhisperEngine,
    private val llm: LlmEngine,
    private val tts: TtsEngine,
    private val scope: CoroutineScope,
    private val idleTimeoutMsProvider: () -> Long = { DEFAULT_IDLE_TIMEOUT_MS },
    private val keepSttAndTtsWarmProvider: () -> Boolean = { false }
) {
    private val loadMutex = Mutex()
    private val timerLock = Any()

    private val _status = MutableStateFlow<ModelStatus>(ModelStatus.Unloaded)
    val status: StateFlow<ModelStatus> = _status.asStateFlow()

    @Volatile
    private var idleJob: Job? = null

    fun onSessionStarted() {
        cancelIdleTimer()
    }

    fun onSessionEnded() {
        scheduleIdleRelease()
    }

    /**
     * Loads Whisper + TTS in parallel without touching the LLM.
     * Used when WakeWordService is enabled or before Layer A fast-path routing.
     */
    suspend fun ensureSttAndTtsLoaded() {
        cancelIdleTimer()
        if (whisper.isLoaded && tts.isLoaded) {
            if (_status.value == ModelStatus.Unloaded) {
                _status.value = ModelStatus.Ready
            }
            return
        }
        loadMutex.withLock {
            cancelIdleTimer()
            _status.value = ModelStatus.Loading
            try {
                coroutineScope {
                    val w = async { whisper.load() }
                    val t = async { tts.load() }
                    awaitAll(w, t)
                }
                _status.value = ModelStatus.Ready
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _status.value = ModelStatus.Error(t.message ?: "Model load failed")
                throw t
            }
        }
    }

    suspend fun ensureAllLoaded() {
        cancelIdleTimer()
        if (whisper.isLoaded && llm.isLoaded && tts.isLoaded && _status.value == ModelStatus.Ready) {
            return
        }
        loadMutex.withLock {
            cancelIdleTimer()
            if (whisper.isLoaded && llm.isLoaded && tts.isLoaded && _status.value == ModelStatus.Ready) {
                return
            }
            _status.value = ModelStatus.Loading
            try {
                coroutineScope {
                    val w = async { whisper.load() }
                    val l = async { llm.load() }
                    val t = async { tts.load() }
                    awaitAll(w, l, t)
                }
                _status.value = ModelStatus.Ready
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _status.value = ModelStatus.Error(t.message ?: "Model load failed")
                throw t
            }
        }
    }

    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        ) {
            releaseNow()
        }
    }

    fun onLowMemory() {
        releaseNow()
    }

    fun releaseLlmOnly() {
        try {
            llm.abort()
            llm.release()
        } catch (_: Throwable) {
        }
    }

    fun releaseNow() {
        cancelIdleTimer()
        try {
            llm.abort()
            llm.release()
        } catch (_: Throwable) {
        }
        try {
            whisper.abort()
            whisper.release()
        } catch (_: Throwable) {
        }
        try {
            tts.release()
        } catch (_: Throwable) {
        }
        _status.value = ModelStatus.Unloaded
    }

    private fun scheduleIdleRelease() {
        val timeoutMs = idleTimeoutMsProvider().coerceAtLeast(0L)
        synchronized(timerLock) {
            idleJob?.cancel()
            idleJob = scope.launch {
                delay(timeoutMs)
                if (keepSttAndTtsWarmProvider()) {
                    // Keep Whisper and TTS loaded while wake service is enabled; unload LLM only.
                    releaseLlmOnly()
                } else {
                    releaseNow()
                }
            }
        }
    }

    private fun cancelIdleTimer() {
        synchronized(timerLock) {
            idleJob?.cancel()
            idleJob = null
        }
    }

    companion object {
        const val DEFAULT_IDLE_TIMEOUT_MS = 90_000L
    }
}
