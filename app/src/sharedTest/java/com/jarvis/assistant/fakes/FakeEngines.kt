package com.jarvis.assistant.fakes

import com.jarvis.assistant.audio.AudioInput
import com.jarvis.assistant.audio.RecordResult
import com.jarvis.assistant.engine.ChatTurn
import com.jarvis.assistant.engine.LlmEngine
import com.jarvis.assistant.engine.TtsEngine
import com.jarvis.assistant.engine.WhisperEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections

class EventLog {
    private val backing = Collections.synchronizedList(mutableListOf<String>())
    val events: MutableList<String>
        get() = backing

    fun add(e: String) {
        backing.add(e)
    }

    fun snapshot(): List<String> = synchronized(backing) { backing.toList() }
}

class FakeWhisperEngine(
    private val log: EventLog,
    private val transcripts: ArrayDeque<String> = ArrayDeque(),
    private val loadError: Throwable? = null,
    private val transcribeDelayMs: Long = 0L
) : WhisperEngine {
    @Volatile
    override var isLoaded: Boolean = false
        private set

    var loadCount: Int = 0
        private set

    override suspend fun load() {
        loadCount++
        if (loadError != null) throw loadError
        if (!isLoaded) {
            isLoaded = true
            log.add("whisper.load")
        }
    }

    override suspend fun transcribe(pcm: ShortArray): String {
        log.add("whisper.transcribe")
        if (transcribeDelayMs > 0L) {
            delay(transcribeDelayMs)
        }
        return if (transcripts.isEmpty()) "" else transcripts.removeFirst()
    }

    override fun abort() {
        log.add("whisper.abort")
    }

    override fun release() {
        isLoaded = false
        log.add("whisper.release")
    }
}

class FakeLlmEngine(
    private val log: EventLog,
    private val outputs: ArrayDeque<String> = ArrayDeque(),
    private val loadError: Throwable? = null,
    private val generateDelayMs: Long = 0L
) : LlmEngine {
    @Volatile
    override var isLoaded: Boolean = false
        private set

    var generateCount: Int = 0
        private set

    val historySizesSeen: MutableList<Int> = mutableListOf()

    override suspend fun load() {
        if (loadError != null) throw loadError
        if (!isLoaded) {
            isLoaded = true
            log.add("llm.load")
        }
    }

    override suspend fun generate(userText: String, history: List<ChatTurn>): String {
        generateCount++
        historySizesSeen.add(history.size)
        log.add("llm.generate")
        if (generateDelayMs > 0L) {
            delay(generateDelayMs)
        }
        return if (outputs.isEmpty()) "" else outputs.removeFirst()
    }

    override fun abort() {
        log.add("llm.abort")
    }

    override fun release() {
        isLoaded = false
        log.add("llm.release")
    }
}

class FakeTtsEngine(
    private val log: EventLog,
    private val speakDelayMs: Long = 0L,
    private val loadError: Throwable? = null
) : TtsEngine {
    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    override val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    @Volatile
    override var isLoaded: Boolean = false
        private set

    val spokenTexts: MutableList<String> = mutableListOf()

    override suspend fun load() {
        if (loadError != null) throw loadError
        isLoaded = true
        log.add("tts.load")
    }

    override suspend fun speak(text: String) {
        _isSpeaking.value = true
        _amplitude.value = 0.5f
        spokenTexts.add(text)
        log.add("tts.speak:$text")
        try {
            if (speakDelayMs > 0L) {
                delay(speakDelayMs)
            }
        } finally {
            _amplitude.value = 0f
            _isSpeaking.value = false
        }
    }

    override fun stop() {
        _amplitude.value = 0f
        _isSpeaking.value = false
        log.add("tts.stop")
    }

    override fun release() {
        log.add("tts.release")
    }
}

class FakeRecorderScript(
    private val log: EventLog,
    private val results: ArrayDeque<RecordResult>,
    private val delayMs: Long = 0L
) : AudioInput {
    override suspend fun recordUtterance(
        noSpeechTimeoutMs: Long,
        trailingSilenceMs: Long,
        maxMs: Long,
        onAmplitude: (Float) -> Unit
    ): RecordResult {
        log.add("recorder.record:$noSpeechTimeoutMs")
        if (delayMs > 0L) {
            delay(delayMs)
        }
        return if (results.isEmpty()) RecordResult.NoSpeech else results.removeFirst()
    }
}
