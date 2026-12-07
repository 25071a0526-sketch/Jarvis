package com.jarvis.assistant.engine

import android.content.Context
import android.content.res.AssetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts tiny bundled assets (Piper TTS voice, tokens, espeak-ng-data) into app filesDir
 * while emitting progress so the UI can show "Preparing models… NN%" without freezing.
 */
class ModelInstaller(context: Context) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()

    private val _progress = MutableStateFlow(ModelInstallProgress(isBusy = true, percent = 0, statusText = "Preparing models… 0%"))
    val progress: StateFlow<ModelInstallProgress> = _progress.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    suspend fun ensureInstalled() {
        if (_isReady.value) return
        mutex.withLock {
            if (_isReady.value) return
            withContext(Dispatchers.IO) {
                _progress.value = ModelInstallProgress(
                    isBusy = true,
                    percent = 0,
                    statusText = "Preparing models… 0%"
                )
                val assets = appContext.assets
                val allAssetPaths = mutableListOf<String>()
                collectAssetPaths(assets, "models/piper", allAssetPaths)
                collectAssetPaths(assets, "espeak-ng-data", allAssetPaths)

                if (allAssetPaths.isEmpty()) {
                    _progress.value = ModelInstallProgress(
                        isBusy = false,
                        percent = 0,
                        errorText = "Required TTS/voice assets are missing."
                    )
                    throw ModelMissingException("Required TTS/voice assets are missing.")
                }

                val total = allAssetPaths.size
                allAssetPaths.forEachIndexed { index, assetPath ->
                    if (!tryCopyAssetFile(assets, assetPath)) {
                        _progress.value = ModelInstallProgress(
                            isBusy = false,
                            percent = 0,
                            errorText = "Failed to prepare $assetPath"
                        )
                        throw ModelMissingException("Required asset missing: $assetPath")
                    }
                    val pct = (((index + 1) * 100) / total).coerceIn(1, 100)
                    _progress.value = ModelInstallProgress(
                        isBusy = pct < 100,
                        percent = pct,
                        statusText = if (pct < 100) "Preparing models… $pct%" else "Assets ready"
                    )
                }
                _isReady.value = true
                _progress.value = ModelInstallProgress(
                    isBusy = false,
                    percent = 100,
                    statusText = "Models ready"
                )
            }
        }
    }

    fun file(relativePath: String): File = File(appContext.filesDir, relativePath)

    fun isInstalled(relativePath: String): Boolean {
        val target = file(relativePath)
        return target.exists() && target.length() > 0L
    }

    private fun collectAssetPaths(assets: AssetManager, assetPath: String, out: MutableList<String>) {
        val children = assets.list(assetPath) ?: return
        if (children.isEmpty()) {
            out.add(assetPath)
            return
        }
        val targetDir = File(appContext.filesDir, assetPath)
        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }
        for (child in children) {
            collectAssetPaths(assets, "$assetPath/$child", out)
        }
    }

    private fun tryCopyAssetFile(assets: AssetManager, assetPath: String): Boolean {
        val target = File(appContext.filesDir, assetPath)
        val expectedSize = try {
            assets.openFd(assetPath).use { it.length }
        } catch (_: Exception) {
            -1L
        }

        if (expectedSize >= 0L && target.exists() && target.length() == expectedSize) {
            return true
        }

        val input = try {
            assets.open(assetPath)
        } catch (_: Exception) {
            return false
        }

        val parent = target.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }

        val tmpFile = File(target.parentFile, "${target.name}.tmp")
        input.use { src ->
            FileOutputStream(tmpFile).use { dst ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = src.read(buffer)
                    if (read <= 0) break
                    dst.write(buffer, 0, read)
                }
                dst.fd.sync()
            }
        }

        if (expectedSize >= 0L && tmpFile.length() != expectedSize) {
            tmpFile.delete()
            return false
        }

        if (target.exists()) {
            target.delete()
        }
        return tmpFile.renameTo(target)
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
    }
}
