package com.jarvis.assistant

import com.jarvis.assistant.engine.DeviceProfile
import com.jarvis.assistant.engine.LlmTier
import com.jarvis.assistant.engine.ModelManifestEntry
import com.jarvis.assistant.engine.ModelRole
import com.jarvis.assistant.engine.ModelStore
import com.jarvis.assistant.engine.ModelVerifyResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class ModelStoreTest {

    @Test
    fun tierSelectionRespectsRamAndFallbacksGracefully() {
        // >= 8 GB with plenty of free RAM -> 3B
        val high = DeviceProfile.selectLlmTier(totalRamGb = 12.0, availRamMb = 4000L)
        assertEquals(LlmTier.QWEN_3B, high.selected)

        // >= 8 GB but tight free RAM -> falls back to 1.5B
        val highTight = DeviceProfile.selectLlmTier(totalRamGb = 12.0, availRamMb = 1600L)
        assertEquals(LlmTier.QWEN_1_5B, highTight.selected)
        assertNotNull(highTight.fallbackReason)

        // 4-8 GB -> 1.5B
        val mid = DeviceProfile.selectLlmTier(totalRamGb = 6.0, availRamMb = 2000L)
        assertEquals(LlmTier.QWEN_1_5B, mid.selected)

        // < 4 GB -> 0.5B
        val low = DeviceProfile.selectLlmTier(totalRamGb = 3.0, availRamMb = 900L)
        assertEquals(LlmTier.QWEN_0_5B, low.selected)

        // User override blocked if insufficient RAM
        val overrideBlocked = DeviceProfile.selectLlmTier(
            totalRamGb = 4.0,
            availRamMb = 700L,
            userOverrideId = LlmTier.QWEN_3B.id
        )
        assertEquals(LlmTier.QWEN_0_5B, overrideBlocked.selected)
        assertNotNull(overrideBlocked.fallbackReason)
    }

    @Test
    fun sha256VerificationDetectsValidAndCorruptModels() = runTest {
        val tempDir = Files.createTempDirectory("jarvis_models_test").toFile()
        try {
            val store = ModelStore(modelsDir = tempDir)
            val payload = "fake-gguf-binary-content".toByteArray()
            val expectedSha = MessageDigest.getInstance("SHA-256")
                .digest(payload)
                .joinToString("") { "%02x".format(it) }

            val manifest = ModelStore.serializeManifest(
                listOf(
                    ModelManifestEntry(
                        name = "Test LLM",
                        role = ModelRole.LLM,
                        file = LlmTier.QWEN_0_5B.defaultFileName,
                        sha256 = expectedSha,
                        sizeBytes = payload.size.toLong(),
                        minRamGb = 2.0
                    )
                )
            )
            File(tempDir, ModelStore.MANIFEST_FILE_NAME).writeText(manifest)

            // Valid import
            val ok = store.importFromStream(
                ByteArrayInputStream(payload),
                LlmTier.QWEN_0_5B.defaultFileName,
                payload.size.toLong()
            )
            assertTrue(ok is ModelVerifyResult.Valid)
            assertTrue(store.verifyFile(LlmTier.QWEN_0_5B.defaultFileName, ModelRole.LLM) is ModelVerifyResult.Valid)

            // Corrupt import
            val bad = store.importFromStream(
                ByteArrayInputStream("corrupted-bytes-content!".toByteArray()),
                LlmTier.QWEN_0_5B.defaultFileName,
                payload.size.toLong()
            )
            assertTrue(bad is ModelVerifyResult.Corrupt)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
