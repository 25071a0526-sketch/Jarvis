package com.jarvis.assistant.engine

import android.content.Context
import com.jarvis.assistant.data.Prefs
import com.jarvis.whisper.WhisperNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

interface WhisperEngine {
    val isLoaded: Boolean
    val activeTier: SttModelTier? get() = null
    suspend fun load()
    suspend fun transcribe(pcm: ShortArray): String
    fun abort()
    fun release()
}

class WhisperCppEngine(
    context: Context,
    private val modelStore: ModelStore,
    private val prefs: Prefs,
    private val deviceProfile: DeviceProfile = DeviceProfile(context)
) : WhisperEngine {
    private val native = WhisperNative()
    private val handle = AtomicLong(0L)

    @Volatile
    override var isLoaded: Boolean = false
        private set

    @Volatile
    override var activeTier: SttModelTier? = null
        private set

    override suspend fun load() {
        if (isLoaded && handle.get() != 0L) return

        withContext(Dispatchers.Default) {
            if (isLoaded && handle.get() != 0L) return@withContext

            val preferred = SttModelTier.fromId(prefs.sttModelTier) ?: SttModelTier.BASE_Q5_1
            val mem = deviceProfile.memorySnapshot()
            val ramCapped = if (mem.availRamMb < preferred.minAvailRamMb) {
                SttModelTier.TINY_EN_Q5_1
            } else {
                preferred
            }

            val resolved = modelStore.resolveBestSttFile(ramCapped)
            val modelFile = when (resolved) {
                is ModelVerifyResult.Valid -> resolved.file
                is ModelVerifyResult.Corrupt -> throw ModelCorruptException(resolved.reason)
                is ModelVerifyResult.Missing -> throw ModelMissingException(
                    "Whisper model missing: place ${ramCapped.defaultFileName} in models directory."
                )
            }

            activeTier = SttModelTier.entries.firstOrNull { it.defaultFileName == modelFile.name }
                ?: ramCapped

            val ptr = try {
                native.nativeLoad(modelFile.absolutePath)
            } catch (oom: OutOfMemoryError) {
                throw ModelOomException("Out of memory loading Whisper", oom)
            }
            if (ptr == 0L) {
                throw ModelOomException("Failed to allocate Whisper context")
            }
            handle.set(ptr)
            isLoaded = true
        }
    }

    override suspend fun transcribe(pcm: ShortArray): String {
        val ptr = handle.get()
        if (ptr == 0L) return ""
        val language = resolveWhisperLanguage(prefs.sttLanguage, activeTier)
        val threads = deviceProfile.bigCoreCount()
        return withContext(Dispatchers.Default) {
            val cappedLen = minOf(pcm.size, MAX_SAMPLES)
            val floats = FloatArray(cappedLen)
            for (i in 0 until cappedLen) {
                floats[i] = pcm[i] / 32768f
            }
            native.nativeTranscribe(ptr, floats, threads, language).trim()
        }
    }

    override fun abort() {
        val ptr = handle.get()
        if (ptr != 0L) {
            native.nativeAbort(ptr)
        }
    }

    override fun release() {
        val ptr = handle.getAndSet(0L)
        isLoaded = false
        activeTier = null
        if (ptr != 0L) {
            native.nativeRelease(ptr)
        }
    }

    companion object {
        private const val MAX_SAMPLES = 16000 * 15

        fun resolveWhisperLanguage(prefLang: String, tier: SttModelTier?): String {
            if (tier != null && !tier.multilingual) {
                return "en"
            }
            return when (prefLang.lowercase()) {
                "hi", "hindi" -> "hi"
                "auto" -> "auto"
                else -> "en"
            }
        }
    }
}
