package com.jarvis.assistant.engine

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class ModelRole(val wire: String) {
    LLM("llm"),
    STT("stt");

    companion object {
        fun fromWire(value: String): ModelRole? = entries.firstOrNull { it.wire.equals(value, ignoreCase = true) }
    }
}

data class ModelManifestEntry(
    val name: String,
    val role: ModelRole,
    val file: String,
    val sha256: String,
    val sizeBytes: Long,
    val minRamGb: Double
)

sealed interface ModelVerifyResult {
    data class Valid(val file: File, val entry: ModelManifestEntry?) : ModelVerifyResult
    data class Missing(val fileName: String, val role: ModelRole) : ModelVerifyResult
    data class Corrupt(
        val fileName: String,
        val role: ModelRole,
        val reason: String
    ) : ModelVerifyResult
}

data class ModelInstallProgress(
    val isBusy: Boolean = false,
    val percent: Int = 0,
    val statusText: String = "",
    val errorText: String? = null
)

class ModelStore(
    private val modelsDir: File,
    private val appContext: Context? = null
) {
    constructor(context: Context) : this(
        modelsDir = context.applicationContext.getExternalFilesDir("models")
            ?: File(context.applicationContext.filesDir, "models"),
        appContext = context.applicationContext
    )

    private val _progress = MutableStateFlow(ModelInstallProgress())
    val progress: StateFlow<ModelInstallProgress> = _progress.asStateFlow()

    private val _modelsReady = MutableStateFlow(false)
    val modelsReady: StateFlow<Boolean> = _modelsReady.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private data class VerifiedStamp(val size: Long, val lastModified: Long)
    private val verifiedCache = ConcurrentHashMap<String, VerifiedStamp>()

    fun directory(): File {
        if (!modelsDir.exists()) {
            modelsDir.mkdirs()
        }
        return modelsDir
    }

    fun manifestFile(): File = File(directory(), MANIFEST_FILE_NAME)

    fun loadManifest(): List<ModelManifestEntry> {
        val file = manifestFile()
        if (!file.exists() || !file.isFile) {
            return defaultManifestEntries()
        }
        return try {
            parseManifestJson(file.readText(Charsets.UTF_8))
        } catch (_: Throwable) {
            defaultManifestEntries()
        }
    }

    fun writeDefaultManifestIfMissing() {
        val file = manifestFile()
        if (!file.exists()) {
            try {
                file.writeText(serializeManifest(defaultManifestEntries()), Charsets.UTF_8)
            } catch (_: Throwable) {
            }
        }
    }

    suspend fun refreshReadiness() {
        withContext(Dispatchers.IO) {
            writeDefaultManifestIfMissing()
            val hasLlm = resolveBestLlmFile(LlmTier.QWEN_0_5B) is ModelVerifyResult.Valid
            val hasStt = resolveBestSttFile(SttModelTier.TINY_EN_Q5_1) is ModelVerifyResult.Valid
            _modelsReady.value = hasLlm && hasStt
        }
    }

    fun verifyFile(fileName: String, role: ModelRole): ModelVerifyResult {
        val target = File(directory(), fileName)
        if (!target.exists() || !target.isFile || target.length() <= 0L) {
            return ModelVerifyResult.Missing(fileName, role)
        }

        val entry = loadManifest().firstOrNull { it.file == fileName }
        if (entry != null) {
            if (entry.sizeBytes > 0L && target.length() != entry.sizeBytes) {
                return ModelVerifyResult.Corrupt(
                    fileName = fileName,
                    role = role,
                    reason = "Size mismatch for $fileName: expected ${entry.sizeBytes} bytes, found ${target.length()} bytes."
                )
            }
            val expectedSha = entry.sha256.trim().lowercase(Locale.US)
            if (expectedSha.isNotEmpty() && !expectedSha.startsWith("replace_")) {
                val cached = verifiedCache[fileName]
                val stamp = VerifiedStamp(target.length(), target.lastModified())
                if (cached != stamp) {
                    val actualSha = computeSha256(target)
                    if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                        return ModelVerifyResult.Corrupt(
                            fileName = fileName,
                            role = role,
                            reason = "Checksum mismatch for $fileName (corrupt or incomplete file)."
                        )
                    }
                    verifiedCache[fileName] = stamp
                }
            }
        }

        return ModelVerifyResult.Valid(target, entry)
    }

    fun resolveBestLlmFile(preferredTier: LlmTier): ModelVerifyResult {
        val candidates = when (preferredTier) {
            LlmTier.QWEN_3B -> listOf(LlmTier.QWEN_3B, LlmTier.QWEN_1_5B, LlmTier.QWEN_0_5B)
            LlmTier.QWEN_1_5B -> listOf(LlmTier.QWEN_1_5B, LlmTier.QWEN_0_5B)
            LlmTier.QWEN_0_5B -> listOf(LlmTier.QWEN_0_5B)
        }
        var firstCorrupt: ModelVerifyResult.Corrupt? = null
        for (tier in candidates) {
            when (val res = verifyFile(tier.defaultFileName, ModelRole.LLM)) {
                is ModelVerifyResult.Valid -> return res
                is ModelVerifyResult.Corrupt -> if (firstCorrupt == null) firstCorrupt = res
                is ModelVerifyResult.Missing -> {}
            }
        }
        return firstCorrupt ?: ModelVerifyResult.Missing(preferredTier.defaultFileName, ModelRole.LLM)
    }

    fun resolveBestSttFile(preferredTier: SttModelTier): ModelVerifyResult {
        val candidates = when (preferredTier) {
            SttModelTier.SMALL_Q5_1 -> listOf(SttModelTier.SMALL_Q5_1, SttModelTier.BASE_Q5_1, SttModelTier.TINY_EN_Q5_1)
            SttModelTier.BASE_Q5_1 -> listOf(SttModelTier.BASE_Q5_1, SttModelTier.TINY_EN_Q5_1)
            SttModelTier.TINY_EN_Q5_1 -> listOf(SttModelTier.TINY_EN_Q5_1)
        }
        var firstCorrupt: ModelVerifyResult.Corrupt? = null
        for (tier in candidates) {
            when (val res = verifyFile(tier.defaultFileName, ModelRole.STT)) {
                is ModelVerifyResult.Valid -> return res
                is ModelVerifyResult.Corrupt -> if (firstCorrupt == null) firstCorrupt = res
                is ModelVerifyResult.Missing -> {}
            }
        }
        return firstCorrupt ?: ModelVerifyResult.Missing(preferredTier.defaultFileName, ModelRole.STT)
    }

    suspend fun importFromUri(uri: Uri, targetFileName: String, totalBytesHint: Long = -1L): ModelVerifyResult {
        val ctx = appContext ?: return ModelVerifyResult.Corrupt(
            targetFileName,
            inferRole(targetFileName),
            "Application context unavailable for SAF import."
        )
        return withContext(Dispatchers.IO) {
            val stream = try {
                ctx.contentResolver.openInputStream(uri)
            } catch (t: Throwable) {
                null
            } ?: return@withContext ModelVerifyResult.Corrupt(
                targetFileName,
                inferRole(targetFileName),
                "Could not open selected file."
            )
            stream.use { input ->
                importFromStream(input, targetFileName, totalBytesHint)
            }
        }
    }

    suspend fun importFromStream(
        input: InputStream,
        targetFileName: String,
        totalBytesHint: Long = -1L
    ): ModelVerifyResult = withContext(Dispatchers.IO) {
        val role = inferRole(targetFileName)
        val safeName = File(targetFileName).name
        val destDir = directory()
        val finalFile = File(destDir, safeName)
        val tmpFile = File(destDir, "$safeName.tmp")
        val entry = loadManifest().firstOrNull { it.file == safeName }
        val expectedTotal = if (totalBytesHint > 0L) totalBytesHint else (entry?.sizeBytes ?: -1L)

        _lastError.value = null
        _progress.value = ModelInstallProgress(
            isBusy = true,
            percent = 0,
            statusText = "Importing $safeName…"
        )

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            FileOutputStream(tmpFile).use { out ->
                val buf = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    digest.update(buf, 0, read)
                    copied += read
                    val pct = if (expectedTotal > 0L) {
                        ((copied * 100L) / expectedTotal).toInt().coerceIn(0, 99)
                    } else {
                        50
                    }
                    _progress.value = ModelInstallProgress(
                        isBusy = true,
                        percent = pct,
                        statusText = "Importing $safeName… $pct%"
                    )
                }
                out.fd.sync()
            }

            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (entry != null) {
                if (entry.sizeBytes > 0L && copied != entry.sizeBytes) {
                    tmpFile.delete()
                    val msg = "Size mismatch for $safeName: expected ${entry.sizeBytes}, got $copied."
                    _lastError.value = msg
                    _progress.value = ModelInstallProgress(isBusy = false, percent = 0, errorText = msg)
                    return@withContext ModelVerifyResult.Corrupt(safeName, role, msg)
                }
                val expectedSha = entry.sha256.trim().lowercase(Locale.US)
                if (expectedSha.isNotEmpty() && !expectedSha.startsWith("replace_") &&
                    !actualSha.equals(expectedSha, ignoreCase = true)
                ) {
                    tmpFile.delete()
                    val msg = "SHA-256 verification failed for $safeName."
                    _lastError.value = msg
                    _progress.value = ModelInstallProgress(isBusy = false, percent = 0, errorText = msg)
                    return@withContext ModelVerifyResult.Corrupt(safeName, role, msg)
                }
            }

            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.delete()
                val msg = "Failed to finalize $safeName."
                _lastError.value = msg
                _progress.value = ModelInstallProgress(isBusy = false, percent = 0, errorText = msg)
                return@withContext ModelVerifyResult.Corrupt(safeName, role, msg)
            }

            verifiedCache[safeName] = VerifiedStamp(finalFile.length(), finalFile.lastModified())
            refreshReadiness()
            _progress.value = ModelInstallProgress(
                isBusy = false,
                percent = 100,
                statusText = "$safeName ready"
            )
            ModelVerifyResult.Valid(finalFile, entry)
        } catch (t: Throwable) {
            tmpFile.delete()
            val msg = "Import failed for $safeName."
            _lastError.value = msg
            _progress.value = ModelInstallProgress(isBusy = false, percent = 0, errorText = msg)
            ModelVerifyResult.Corrupt(safeName, role, msg)
        }
    }

    private fun inferRole(fileName: String): ModelRole {
        return if (fileName.endsWith(".gguf", ignoreCase = true)) ModelRole.LLM else ModelRole.STT
    }

    companion object {
        const val MANIFEST_FILE_NAME = "manifest.json"
        private const val BUFFER_SIZE = 64 * 1024

        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buf = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun defaultManifestEntries(): List<ModelManifestEntry> = listOf(
            ModelManifestEntry(
                name = "Qwen2.5-3B-Instruct Q4_K_M",
                role = ModelRole.LLM,
                file = LlmTier.QWEN_3B.defaultFileName,
                sha256 = "replace_with_sha256_or_leave_empty_for_custom",
                sizeBytes = 0L,
                minRamGb = 8.0
            ),
            ModelManifestEntry(
                name = "Qwen2.5-1.5B-Instruct Q4_K_M",
                role = ModelRole.LLM,
                file = LlmTier.QWEN_1_5B.defaultFileName,
                sha256 = "replace_with_sha256_or_leave_empty_for_custom",
                sizeBytes = 0L,
                minRamGb = 4.0
            ),
            ModelManifestEntry(
                name = "Qwen2.5-0.5B-Instruct Q4_K_M",
                role = ModelRole.LLM,
                file = LlmTier.QWEN_0_5B.defaultFileName,
                sha256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db",
                sizeBytes = 491400032L,
                minRamGb = 2.0
            ),
            ModelManifestEntry(
                name = "Whisper Small (q5_1)",
                role = ModelRole.STT,
                file = SttModelTier.SMALL_Q5_1.defaultFileName,
                sha256 = "replace_with_sha256_or_leave_empty_for_custom",
                sizeBytes = 0L,
                minRamGb = 4.0
            ),
            ModelManifestEntry(
                name = "Whisper Base (q5_1)",
                role = ModelRole.STT,
                file = SttModelTier.BASE_Q5_1.defaultFileName,
                sha256 = "replace_with_sha256_or_leave_empty_for_custom",
                sizeBytes = 0L,
                minRamGb = 2.0
            ),
            ModelManifestEntry(
                name = "Whisper Tiny.en (q5_1)",
                role = ModelRole.STT,
                file = SttModelTier.TINY_EN_Q5_1.defaultFileName,
                sha256 = "c77c5766f1cef09b6b7d47f21b546cbddd4157886b3b5d6d4f709e91e66c7c2b",
                sizeBytes = 32166155L,
                minRamGb = 1.0
            )
        )

        fun parseManifestJson(json: String): List<ModelManifestEntry> {
            val out = mutableListOf<ModelManifestEntry>()
            val objRegex = Regex("""\{([^{}]*)\}""")
            for (match in objRegex.findAll(json)) {
                val body = match.groupValues[1]
                val fields = parseFlatJsonFields(body)
                val role = ModelRole.fromWire(fields["role"] ?: "") ?: continue
                val file = (fields["file"] ?: "").trim()
                if (file.isEmpty()) continue
                out.add(
                    ModelManifestEntry(
                        name = fields["name"] ?: file,
                        role = role,
                        file = file,
                        sha256 = fields["sha256"] ?: "",
                        sizeBytes = fields["sizeBytes"]?.toLongOrNull() ?: 0L,
                        minRamGb = fields["minRamGb"]?.toDoubleOrNull() ?: 0.0
                    )
                )
            }
            return out
        }

        private fun parseFlatJsonFields(body: String): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            val pairRegex = Regex(""""([^"]+)"\s*:\s*(?:"([^"]*)"|(-?\d+(?:\.\d+)?))""")
            for (m in pairRegex.findAll(body)) {
                val key = m.groupValues[1]
                val strVal = m.groupValues[2]
                val numVal = m.groupValues[3]
                map[key] = if (numVal.isNotEmpty()) numVal else strVal
            }
            return map
        }

        private fun escapeJson(s: String): String =
            s.replace("\\", "\\\\").replace("\"", "\\\"")

        fun serializeManifest(entries: List<ModelManifestEntry>): String {
            val sb = StringBuilder("{\n  \"models\": [\n")
            entries.forEachIndexed { idx, e ->
                sb.append("    {\n")
                sb.append("      \"name\": \"${escapeJson(e.name)}\",\n")
                sb.append("      \"role\": \"${escapeJson(e.role.wire)}\",\n")
                sb.append("      \"file\": \"${escapeJson(e.file)}\",\n")
                sb.append("      \"sha256\": \"${escapeJson(e.sha256)}\",\n")
                sb.append("      \"sizeBytes\": ${e.sizeBytes},\n")
                sb.append("      \"minRamGb\": ${e.minRamGb}\n")
                sb.append("    }")
                if (idx < entries.lastIndex) sb.append(",")
                sb.append("\n")
            }
            sb.append("  ]\n}\n")
            return sb.toString()
        }
    }
}
