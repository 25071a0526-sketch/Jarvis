package com.jarvis.assistant.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

interface TtsEngine {
    val isSpeaking: StateFlow<Boolean>
    val amplitude: StateFlow<Float>
    suspend fun load()
    suspend fun speak(text: String)
    fun stop()
    fun release()
}

class SherpaPiperTtsEngine(
    context: Context,
    private val installer: ModelInstaller
) : TtsEngine {
    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    override val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val stopFlag = AtomicBoolean(false)

    @Volatile
    private var tts: OfflineTts? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    override suspend fun load() {
        if (tts != null) return
        installer.ensureInstalled()
        val modelFile = installer.file(MODEL_REL_PATH)
        val tokensFile = installer.file(TOKENS_REL_PATH)
        val dataDir = installer.file(ESPEAK_DIR_REL_PATH)
        if (!modelFile.exists() || modelFile.length() == 0L ||
            !tokensFile.exists() || tokensFile.length() == 0L ||
            !dataDir.exists() || !dataDir.isDirectory
        ) {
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
                throw ModelOomException("Out of memory loading TTS", oom)
            }
        }
    }

    override suspend fun speak(text: String) {
        val engine = tts ?: return
        if (text.isBlank()) return

        withContext(Dispatchers.Default) {
            stopFlag.set(false)
            _isSpeaking.value = true

            val sampleRate = engine.sampleRate().coerceAtLeast(8000)
            val minBufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT
            ).coerceAtLeast(4096)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBufBytes * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            activeTrack = track
            try {
                track.play()
                engine.generateWithCallback(text = text, sid = 0, speed = 1.0f) { samples ->
                    if (stopFlag.get()) {
                        return@generateWithCallback 0
                    }
                    if (samples.isNotEmpty()) {
                        _amplitude.value = computeRms(samples).coerceIn(0f, 1f)
                        val written = track.write(
                            samples,
                            0,
                            samples.size,
                            AudioTrack.WRITE_BLOCKING
                        )
                        if (written < 0 || stopFlag.get()) {
                            return@generateWithCallback 0
                        }
                    }
                    1
                }
                if (!stopFlag.get()) {
                    track.stop()
                }
            } finally {
                activeTrack = null
                try {
                    track.release()
                } catch (_: IllegalStateException) {
                }
                _amplitude.value = 0f
                _isSpeaking.value = false
            }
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
        _amplitude.value = 0f
        _isSpeaking.value = false
    }

    override fun release() {
        stop()
        val engine = tts
        tts = null
        engine?.release()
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
