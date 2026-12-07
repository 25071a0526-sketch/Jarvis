package com.jarvis.assistant.engine

import android.app.ActivityManager
import android.content.Context
import java.io.File

enum class LlmTier(
    val id: String,
    val displayName: String,
    val defaultFileName: String,
    val minTotalRamGb: Double,
    val minAvailRamMb: Long
) {
    QWEN_3B(
        id = "qwen2.5-3b",
        displayName = "Qwen2.5-3B-Instruct Q4_K_M",
        defaultFileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
        minTotalRamGb = 8.0,
        minAvailRamMb = 2400L
    ),
    QWEN_1_5B(
        id = "qwen2.5-1.5b",
        displayName = "Qwen2.5-1.5B-Instruct Q4_K_M",
        defaultFileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        minTotalRamGb = 4.0,
        minAvailRamMb = 1300L
    ),
    QWEN_0_5B(
        id = "qwen2.5-0.5b",
        displayName = "Qwen2.5-0.5B-Instruct Q4_K_M",
        defaultFileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        minTotalRamGb = 0.0,
        minAvailRamMb = 500L
    );

    companion object {
        fun fromId(id: String?): LlmTier? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

enum class SttModelTier(
    val id: String,
    val displayName: String,
    val defaultFileName: String,
    val multilingual: Boolean,
    val minAvailRamMb: Long
) {
    SMALL_Q5_1(
        id = "whisper-small",
        displayName = "Whisper Small (q5_1, multilingual)",
        defaultFileName = "ggml-small-q5_1.bin",
        multilingual = true,
        minAvailRamMb = 600L
    ),
    BASE_Q5_1(
        id = "whisper-base",
        displayName = "Whisper Base (q5_1, multilingual)",
        defaultFileName = "ggml-base-q5_1.bin",
        multilingual = true,
        minAvailRamMb = 280L
    ),
    TINY_EN_Q5_1(
        id = "whisper-tiny.en",
        displayName = "Whisper Tiny.en (q5_1, English)",
        defaultFileName = "ggml-tiny.en-q5_1.bin",
        multilingual = false,
        minAvailRamMb = 140L
    );

    companion object {
        fun fromId(id: String?): SttModelTier? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

data class MemorySnapshot(
    val totalRamBytes: Long,
    val availRamBytes: Long,
    val lowMemory: Boolean
) {
    val totalRamGb: Double get() = totalRamBytes / (1024.0 * 1024.0 * 1024.0)
    val availRamMb: Long get() = availRamBytes / (1024L * 1024L)
}

data class TierSelection(
    val preferred: LlmTier,
    val selected: LlmTier,
    val fallbackReason: String?
)

class DeviceProfile(private val context: Context? = null) {

    fun memorySnapshot(): MemorySnapshot {
        val ctx = context?.applicationContext
        if (ctx != null) {
            val am = ctx.getSystemService(ActivityManager::class.java)
            if (am != null) {
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                return MemorySnapshot(
                    totalRamBytes = info.totalMem,
                    availRamBytes = info.availMem,
                    lowMemory = info.lowMemory
                )
            }
        }
        val runtime = Runtime.getRuntime()
        return MemorySnapshot(
            totalRamBytes = runtime.maxMemory(),
            availRamBytes = runtime.freeMemory(),
            lowMemory = false
        )
    }

    fun bigCoreCount(): Int {
        val freqs = readCpuMaxFreqsKHz()
        return computeBigCoreCount(freqs, Runtime.getRuntime().availableProcessors())
    }

    private fun readCpuMaxFreqsKHz(): List<Long> {
        val cpuDir = File("/sys/devices/system/cpu")
        if (!cpuDir.exists() || !cpuDir.isDirectory) return emptyList()
        val freqs = mutableListOf<Long>()
        val children = cpuDir.listFiles { f -> f.isDirectory && f.name.matches(Regex("cpu\\d+")) }
            ?: return emptyList()
        for (cpu in children) {
            val freqFile = File(cpu, "cpufreq/cpuinfo_max_freq")
            if (freqFile.exists() && freqFile.canRead()) {
                val khz = try {
                    freqFile.readText().trim().toLongOrNull()
                } catch (_: Throwable) {
                    null
                }
                if (khz != null && khz > 0L) {
                    freqs.add(khz)
                }
            }
        }
        return freqs
    }

    companion object {
        fun computeBigCoreCount(maxFreqsKHz: List<Long>, totalProcessors: Int): Int {
            if (maxFreqsKHz.isEmpty()) {
                return totalProcessors.coerceIn(2, 4)
            }
            val maxFreq = maxFreqsKHz.maxOrNull() ?: return totalProcessors.coerceIn(2, 4)
            val threshold = (maxFreq * 0.80).toLong()
            val bigCount = maxFreqsKHz.count { it >= threshold }
            return bigCount.coerceIn(2, 8)
        }

        fun isConstrainedRam(totalRamGb: Double): Boolean = totalRamGb < 6.0

        fun effectiveNCtx(totalRamGb: Double, configuredNCtx: Int): Int =
            if (isConstrainedRam(totalRamGb)) configuredNCtx.coerceAtMost(2048) else configuredNCtx

        fun effectiveDigestTokenCap(totalRamGb: Double): Int =
            if (isConstrainedRam(totalRamGb)) 600 else 1200

        fun effectiveMaxAgentSteps(totalRamGb: Double): Int =
            if (isConstrainedRam(totalRamGb)) 8 else 12

        fun allowConcurrentInference(totalRamGb: Double): Boolean =
            !isConstrainedRam(totalRamGb)

        fun hasEnoughMemoryToStart(availRamMb: Long, lowMemory: Boolean): Boolean =
            !lowMemory && availRamMb >= 400L

        fun selectLlmTier(
            totalRamGb: Double,
            availRamMb: Long,
            lowMemory: Boolean = false,
            userOverrideId: String? = null
        ): TierSelection {
            // Devices under 6 GB (e.g., 4 GB Realme Narzo 90x) default to Qwen2.5-0.5B; 1.5B is opt-in only.
            val autoPreferred = when {
                totalRamGb >= 8.0 -> LlmTier.QWEN_3B
                totalRamGb >= 6.0 -> LlmTier.QWEN_1_5B
                else -> LlmTier.QWEN_0_5B
            }
            val requested = LlmTier.fromId(userOverrideId) ?: autoPreferred

            if (lowMemory) {
                val reason = "System memory is low; falling back to ${LlmTier.QWEN_0_5B.displayName}."
                return TierSelection(
                    preferred = requested,
                    selected = LlmTier.QWEN_0_5B,
                    fallbackReason = if (requested == LlmTier.QWEN_0_5B) null else reason
                )
            }

            // Pick requested if it fits in available RAM; otherwise step down gracefully.
            val orderedCandidates = when (requested) {
                LlmTier.QWEN_3B -> listOf(LlmTier.QWEN_3B, LlmTier.QWEN_1_5B, LlmTier.QWEN_0_5B)
                LlmTier.QWEN_1_5B -> listOf(LlmTier.QWEN_1_5B, LlmTier.QWEN_0_5B)
                LlmTier.QWEN_0_5B -> listOf(LlmTier.QWEN_0_5B)
            }

            val chosen = orderedCandidates.firstOrNull { availRamMb >= it.minAvailRamMb }
                ?: LlmTier.QWEN_0_5B

            val reason = when {
                chosen != requested ->
                    "Insufficient available RAM (${availRamMb}MB) for ${requested.displayName}; using ${chosen.displayName}."
                availRamMb < chosen.minAvailRamMb ->
                    "Available RAM (${availRamMb}MB) is below recommended ${chosen.minAvailRamMb}MB for ${chosen.displayName}."
                else -> null
            }

            return TierSelection(
                preferred = requested,
                selected = chosen,
                fallbackReason = reason
            )
        }
    }
}
