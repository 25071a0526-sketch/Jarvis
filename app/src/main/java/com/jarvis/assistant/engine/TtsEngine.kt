package com.jarvis.assistant.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jarvis.assistant.audio.AudioFocusHelper
import com.jarvis.assistant.error.ErrorReporter
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlin.math.sqrt

interface TtsEngine {
    val isLoaded: Boolean get() = false
    val isSpeaking: StateFlow<Boolean>
    val amplitude: StateFlow<Float>
    val lastFirstAudioMs: Long get() = 0L
    val lastErrorReason: StateFlow<String?> get() = MutableStateFlow(null)
    suspend fun load()
    suspend fun speak(text: String)
    suspend fun selfTest(): Pair<Boolean, String> = true to "OK"
    fun stop()
    fun release()
}

class SherpaPiperTtsEngine(
    context: Context,
    private val installer: ModelInstaller,
    private val audioFocusHelper: AudioFocusHelper = AudioFocusHelper(context)
) : TtsEngine {
    private val appContext = context.applicationContext

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    override val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _lastErrorReason = MutableStateFlow<String?>(null)
    override val lastErrorReason: StateFlow<String?> = _lastErrorReason.asStateFlow()

    override val isLoaded: Boolean
        get() = tts != null

    @Volatile
    override var lastFirstAudioMs: Long = 0L
        private set

    private val stopFlag = AtomicBoolean(false)

    @Volatile
    private var tts: OfflineTts? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var systemTts: TextToSpeech? = null

    override suspend fun load() {
        if (tts != null) return
        try {
            installer.ensureInstalled()
        } catch (t: Throwable) {
            _lastErrorReason.value = "E_TTS_ASSETS: ${t.message}"
            ErrorReporter.e("E_TTS_ASSETS", t)
            throw t
        }
        val modelFile = installer.file(MODEL_REL_PATH)
        val tokensFile = installer.file(TOKENS_REL_PATH)
        val dataDir = installer.file(ESPEAK_DIR_REL_PATH)
        if (!modelFile.exists() || modelFile.length() == 0L ||
            !tokensFile.exists() || tokensFile.length() == 0L ||
            !dataDir.exists() || !dataDir.isDirectory
        ) {
            _lastErrorReason.value = "E_TTS_MODEL_MISSING: Piper voice or espeak-ng-data missing"
            ErrorReporter.w("E_TTS_MODEL_MISSING")
            throw ModelMissingException("TTS model or espeak-ng-data missing")
        }

        withContext(Dispatchers.Default) {
            if (tts != null) return@withContext
            val vitsConfig = OfflineTtsVitsModelConfig(
                model = modelFile.absolutePath,
                tokens = tokensFile.absolutePath,
                dataDir = dataDir.absolutePath
            )
            val modelConfig = OfflineTtsModelConfig(
                vits = vitsConfig,
                numThreads = 2,
                debug = false,
                provider = "cpu"
            )
            val config = OfflineTtsConfig(model = modelConfig)
            tts = try {
                OfflineTts(assetManager = null, config = config)
            } catch (oom: OutOfMemoryError) {
                _lastErrorReason.value = "E_TTS_OOM: Out of memory loading Piper"
                ErrorReporter.e("E_TTS_OOM", oom)
                throw ModelOomException("Out of memory loading TTS", oom)
            } catch (t: Throwable) {
                _lastErrorReason.value = "E_TTS_INIT_FAIL: ${t::class.simpleName}"
                ErrorReporter.e("E_TTS_INIT_FAIL", t)
                throw IllegalStateException("Piper init failed", t)
            }
            _lastErrorReason.value = null
        }
    }

    override suspend fun speak(text: String) {
        if (text.isBlank()) return
        lastFirstAudioMs = 0L

        // Try loading Piper lazily if not loaded yet; fall back to Android TTS if Piper fails.
        if (tts == null) {
            try {
                load()
            } catch (_: Throwable) {
                speakWithSystemTtsFallback(text)
                return
            }
        }
        val engine = tts
        if (engine == null) {
            _lastErrorReason.value = "E_TTS_NOT_LOADED"
            ErrorReporter.w("E_TTS_NOT_LOADED")
            speakWithSystemTtsFallback(text)
            return
        }

        val piperOk = speakWithPiper(engine, text)
        if (!piperOk && !stopFlag.get()) {
            speakWithSystemTtsFallback(text)
        }
    }

    private suspend fun speakWithPiper(engine: OfflineTts, text: String): Boolean = withContext(Dispatchers.Default) {
        stopFlag.set(false)
        _isSpeaking.value = true
        val startMs = SystemClock.elapsedRealtime()

        if (!audioFocusHelper.requestTransientFocus()) {
            ErrorReporter.w("E_TTS_AUDIO_FOCUS")
        }

        val sampleRate = engine.sampleRate().coerceAtLeast(8000)
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBufBytes * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (t: Throwable) {
            _lastErrorReason.value = "E_TTS_AUDIO_TRACK_BUILD: ${t::class.simpleName}"
            ErrorReporter.e("E_TTS_AUDIO_TRACK_BUILD", t)
            _isSpeaking.value = false
            return@withContext false
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            _lastErrorReason.value = "E_TTS_AUDIO_TRACK_INIT"
            ErrorReporter.w("E_TTS_AUDIO_TRACK_INIT")
            track.release()
            _isSpeaking.value = false
            return@withContext false
        }

        activeTrack = track
        var producedSamples = 0
        var writeFailed = false
        try {
            track.play()
            engine.generateWithCallback(text = text, sid = 0, speed = 1.0f) { samples ->
                if (stopFlag.get()) {
                    return@generateWithCallback 0
                }
                if (samples.isNotEmpty()) {
                    if (producedSamples == 0) {
                        lastFirstAudioMs = SystemClock.elapsedRealtime() - startMs
                    }
                    producedSamples += samples.size
                    _amplitude.value = computeRms(samples).coerceIn(0f, 1f)
                    val pcm16 = ShortArray(samples.size) { i ->
                        (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                    }
                    val written = track.write(
                        pcm16,
                        0,
                        pcm16.size,
                        AudioTrack.WRITE_BLOCKING
                    )
                    if (written < 0 || stopFlag.get()) {
                        if (written < 0) writeFailed = true
                        return@generateWithCallback 0
                    }
                }
                1
            }
            if (!stopFlag.get()) {
                track.stop()
            }
        } catch (t: Throwable) {
            _lastErrorReason.value = "E_TTS_PLAY_FAIL: ${t::class.simpleName}"
            ErrorReporter.e("E_TTS_PLAY_FAIL", t)
            writeFailed = true
        } finally {
            activeTrack = null
            try {
                track.release()
            } catch (_: IllegalStateException) {
            }
            _amplitude.value = 0f
            _isSpeaking.value = false
        }

        if (producedSamples == 0 && !stopFlag.get()) {
            _lastErrorReason.value = "E_TTS_EMPTY_AUDIO: Piper generated 0 samples"
            ErrorReporter.w("E_TTS_EMPTY_AUDIO")
            return@withContext false
        }
        if (writeFailed) {
            _lastErrorReason.value = "E_TTS_PLAY_FAIL: AudioTrack write error"
            ErrorReporter.w("E_TTS_PLAY_FAIL")
            return@withContext false
        }
        _lastErrorReason.value = null
        true
    }

    private suspend fun speakWithSystemTtsFallback(text: String) {
        val startMs = SystemClock.elapsedRealtime()
        stopFlag.set(false)
        _isSpeaking.value = true
        _amplitude.value = 0.35f
        try {
            val engine = ensureSystemTts() ?: run {
                ErrorReporter.w("E_TTS_SYS_UNAVAILABLE")
                return
            }
            val done = CompletableDeferred<Unit>()
            val uttId = UUID.randomUUID().toString()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId == uttId && lastFirstAudioMs == 0L) {
                        lastFirstAudioMs = SystemClock.elapsedRealtime() - startMs
                    }
                }
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == uttId) done.complete(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == uttId) done.complete(Unit)
                }
            })
            val params = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            }
            val rc = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, uttId)
            if (rc == TextToSpeech.SUCCESS) {
                withTimeoutOrNull(15_000L) { done.await() }
            } else {
                ErrorReporter.w("E_TTS_SYS_SPEAK_FAIL")
            }
        } catch (t: Throwable) {
            ErrorReporter.e("E_TTS_SYS_FAIL", t)
        } finally {
            _amplitude.value = 0f
            _isSpeaking.value = false
        }
    }

    private suspend fun ensureSystemTts(): TextToSpeech? {
        systemTts?.let { return it }
        val ready = CompletableDeferred<TextToSpeech?>()
        var instance: TextToSpeech? = null
        withContext(Dispatchers.Main) {
            instance = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    instance?.language = Locale.US
                    instance?.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    ready.complete(instance)
                } else {
                    ready.complete(null)
                }
            }
        }
        val initialized = withTimeoutOrNull(4000L) { ready.await() }
        systemTts = initialized
        return initialized
    }

    override suspend fun selfTest(): Pair<Boolean, String> {
        val am = appContext.getSystemService(AudioManager::class.java)
        val vol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1
        if (vol == 0) {
            return false to "Media volume is 0 (muted). Turn up media volume and try again."
        }
        return try {
            load()
            speak("Voice check successful.")
            val err = _lastErrorReason.value
            if (err == null) {
                true to "Piper TTS speaking OK (media volume $vol/$maxVol, 1st audio ${lastFirstAudioMs}ms)."
            } else {
                false to "Piper failed ($err); Android TTS fallback used."
            }
        } catch (t: Throwable) {
            speakWithSystemTtsFallback("Voice check using fallback.")
            false to "Piper unavailable (${_lastErrorReason.value ?: t.message}); Android TTS fallback used."
        }
    }

    override fun stop() {
        stopFlag.set(true)
        val track = activeTrack
        if (track != null) {
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: IllegalStateException) {
            }
        }
        try {
            systemTts?.stop()
        } catch (_: Throwable) {
        }
        _amplitude.value = 0f
        _isSpeaking.value = false
    }

    override fun release() {
        stop()
        val engine = tts
        tts = null
        engine?.release()
        try {
            systemTts?.shutdown()
        } catch (_: Throwable) {
        }
        systemTts = null
    }

    private fun computeRms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sumSq = 0.0
        for (s in samples) {
            sumSq += s * s
        }
        return sqrt(sumSq / samples.size).toFloat()
    }

    companion object {
        private const val MODEL_REL_PATH = "models/piper/piper-voice.onnx"
        private const val TOKENS_REL_PATH = "models/piper/tokens.txt"
        private const val ESPEAK_DIR_REL_PATH = "espeak-ng-data"
    }
}
