package com.jarvis.assistant.engine

import android.content.Context
import android.util.Log
import com.jarvis.assistant.data.Prefs
import com.jarvis.assistant.error.ErrorReporter
import com.jarvis.llama.LlamaNative
import com.jarvis.llama.LlamaTokenCallback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class ChatTurn(val user: String, val assistantRaw: String)

class ModelMissingException(message: String) : Exception(message)

class ModelCorruptException(message: String) : Exception(message)

class ModelOomException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface LlmEngine {
    val isLoaded: Boolean
    val activeTier: LlmTier? get() = null
    val tierFallbackReason: String? get() = null
    suspend fun load()
    suspend fun generate(userText: String, history: List<ChatTurn>): String
    suspend fun generate(
        userText: String,
        history: List<ChatTurn>,
        onToken: (String) -> Unit
    ): String = generate(userText, history)
    fun abort()
    fun release()
}

object LlmPrompts {
    const val SYSTEM_PROMPT: String =
        "Offline phone tool router. Reply with one JSON object only.\n" +
            "Tools: open_app(app_name) tap_text(text) type_text(text) swipe(direction up|down|left|right) navigate(target back|home|recents) set_torch(on true|false) set_alarm(time HH:MM,label) set_volume(level 0-100) speak(text)\n" +
            "Format: {\"tool\":\"NAME\",\"args\":{\"ARG\":\"VALUE\"}}. All values are strings.\n" +
            "Use the user's exact words. You are 100% offline: if asked for live info, weather, news, or web search, speak saying you are offline. Chat, math, or anything unmappable: speak with a short answer."

    val FEW_SHOT: List<ChatTurn> = listOf(
        ChatTurn("turn the torch on", "{\"tool\":\"set_torch\",\"args\":{\"on\":\"true\"}}"),
        ChatTurn("open Chrome", "{\"tool\":\"open_app\",\"args\":{\"app_name\":\"Chrome\"}}"),
        ChatTurn("what is five times six", "{\"tool\":\"speak\",\"args\":{\"text\":\"Thirty.\"}}"),
        ChatTurn("go back", "{\"tool\":\"navigate\",\"args\":{\"target\":\"back\"}}")
    )
}

class LlamaCppEngine(
    context: Context,
    private val modelStore: ModelStore,
    private val prefs: Prefs,
    private val deviceProfile: DeviceProfile = DeviceProfile(context),
    private val grammarRegistry: GrammarRegistry = GrammarRegistry(),
    private val perCallTimeoutMs: Long = DEFAULT_CALL_TIMEOUT_MS
) : LlmEngine {
    private val native = LlamaNative()
    private val handle = AtomicLong(0L)
    private val loggedPromptTokens = AtomicBoolean(false)

    @Volatile
    override var isLoaded: Boolean = false
        private set

    @Volatile
    override var activeTier: LlmTier? = null
        private set

    @Volatile
    override var tierFallbackReason: String? = null
        private set

    override suspend fun load() {
        if (isLoaded && handle.get() != 0L) return

        withContext(Dispatchers.Default) {
            if (isLoaded && handle.get() != 0L) return@withContext

            val mem = deviceProfile.memorySnapshot()
            val selection = DeviceProfile.selectLlmTier(
                totalRamGb = mem.totalRamGb,
                availRamMb = mem.availRamMb,
                lowMemory = mem.lowMemory,
                userOverrideId = prefs.llmModelTier
            )
            tierFallbackReason = selection.fallbackReason

            val resolved = modelStore.resolveBestLlmFile(selection.selected)
            val modelFile = when (resolved) {
                is ModelVerifyResult.Valid -> resolved.file
                is ModelVerifyResult.Corrupt -> throw ModelCorruptException(resolved.reason)
                is ModelVerifyResult.Missing -> throw ModelMissingException(
                    "LLM model missing: place ${selection.selected.defaultFileName} in models directory."
                )
            }

            val actualTier = LlmTier.entries.firstOrNull { it.defaultFileName == modelFile.name }
                ?: selection.selected
            if (actualTier != selection.selected && tierFallbackReason == null) {
                tierFallbackReason = "${selection.selected.displayName} not installed; using ${actualTier.displayName}."
            }
            activeTier = actualTier

            val nThreads = deviceProfile.bigCoreCount()
            val nCtx = DeviceProfile.effectiveNCtx(mem.totalRamGb, prefs.llmNCtx)
            val ptr = try {
                native.nativeLoad(modelFile.absolutePath, nCtx, N_BATCH, nThreads)
            } catch (oom: OutOfMemoryError) {
                throw ModelOomException("Out of memory loading LLM", oom)
            }
            if (ptr == 0L) {
                throw ModelOomException("Failed to allocate LLM context")
            }
            handle.set(ptr)
            isLoaded = true

            if (loggedPromptTokens.compareAndSet(false, true)) {
                val count = native.nativeCountTokens(ptr, LlmPrompts.SYSTEM_PROMPT)
                Log.i("JARVIS", "system_prompt_tokens=$count")
                if (count > 160) {
                    ErrorReporter.w("E05_PROMPT_TOKENS_$count")
                }
            }
        }
    }

    override suspend fun generate(userText: String, history: List<ChatTurn>): String {
        return generate(userText, history) {}
    }

    override suspend fun generate(
        userText: String,
        history: List<ChatTurn>,
        onToken: (String) -> Unit
    ): String {
        val ptr = handle.get()
        if (ptr == 0L) return ""
        val grammar = grammarRegistry.buildGbnf()
        val prompt = buildChatMlPrompt(userText, history)

        return try {
            val result = withTimeoutOrNull(perCallTimeoutMs) {
                withContext(Dispatchers.Default) {
                    native.nativeGenerateStreaming(
                        handle = ptr,
                        prompt = prompt,
                        grammarStr = grammar,
                        maxTokens = MAX_NEW_TOKENS,
                        tokenCallback = LlamaTokenCallback { token ->
                            onToken(token)
                        }
                    )
                }
            }
            if (result == null) {
                abort()
                ""
            } else {
                result
            }
        } catch (ce: CancellationException) {
            abort()
            throw ce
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

    private fun buildChatMlPrompt(userText: String, history: List<ChatTurn>): String {
        val sb = StringBuilder(1024)
        sb.append("<|im_start|>system\n")
        sb.append(LlmPrompts.SYSTEM_PROMPT)
        sb.append("<|im_end|>\n")

        for (turn in LlmPrompts.FEW_SHOT) {
            appendTurn(sb, turn)
        }
        for (turn in history) {
            appendTurn(sb, turn)
        }

        sb.append("<|im_start|>user\n")
        sb.append(userText)
        sb.append("<|im_end|>\n<|im_start|>assistant\n")
        return sb.toString()
    }

    private fun appendTurn(sb: StringBuilder, turn: ChatTurn) {
        sb.append("<|im_start|>user\n")
        sb.append(turn.user)
        sb.append("<|im_end|>\n<|im_start|>assistant\n")
        sb.append(turn.assistantRaw)
        sb.append("<|im_end|>\n")
    }

    companion object {
        private const val N_BATCH = 256
        private const val MAX_NEW_TOKENS = 128
        private const val DEFAULT_CALL_TIMEOUT_MS = 30_000L
    }
}
