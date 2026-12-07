package com.jarvis.whisper

class WhisperNative {
    companion object {
        init {
            System.loadLibrary("jarvis_whisper")
        }
    }

    external fun nativeLoad(modelPath: String): Long

    external fun nativeTranscribe(
        handle: Long,
        pcmFloat: FloatArray,
        numThreads: Int,
        language: String = "en"
    ): String

    external fun nativeAbort(handle: Long)

    external fun nativeRelease(handle: Long)
}
