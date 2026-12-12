package com.jarvis.llama

fun interface LlamaTokenCallback {
    fun onToken(token: String)
}

class LlamaNative {
    companion object {
        init {
            System.loadLibrary("jarvis_llama")
        }
    }

    external fun nativeBuildInfo(): String

    external fun nativeLoad(modelPath: String, nCtx: Int, nBatch: Int, nThreads: Int): Long

    external fun nativeCountTokens(handle: Long, text: String): Int

    external fun nativeGenerate(handle: Long, prompt: String, grammarStr: String, maxTokens: Int): String

    external fun nativeGenerateStreaming(
        handle: Long,
        prompt: String,
        grammarStr: String,
        maxTokens: Int,
        tokenCallback: LlamaTokenCallback?
    ): String

    external fun nativeAbort(handle: Long)

    external fun nativeRelease(handle: Long)
}
