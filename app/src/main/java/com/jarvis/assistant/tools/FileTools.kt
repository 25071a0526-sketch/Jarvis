package com.jarvis.assistant.tools

import android.content.ContentValues
import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream

/**
 * In-RAM only session file tracker for "that doc" resolution.
 * Wiped at session end; never persisted.
 */
class SessionFileMemory {
    @Volatile
    var lastFileName: String? = null
        private set

    fun record(fileName: String) {
        lastFileName = fileName
    }

    fun resolveName(requested: String): String? {
        val norm = requested.trim().lowercase()
        if (norm == "that doc" || norm == "that document" || norm == "that file" || norm == "it") {
            return lastFileName
        }
        return requested.trim().takeIf { it.isNotEmpty() }
    }

    fun clear() {
        lastFileName = null
    }
}

interface FileToolsApi {
    fun createFile(name: String, content: String, format: String = "txt"): Pair<Boolean, String>
    fun createFolder(name: String): Pair<Boolean, String>
    fun appendFile(name: String, content: String): Pair<Boolean, String>
    fun overwriteFile(name: String, content: String, format: String = "txt"): Pair<Boolean, String>
    fun renameFile(oldName: String, newName: String): Pair<Boolean, String>
    fun moveFile(name: String, targetFolder: String): Pair<Boolean, String>
    fun copyFile(name: String, targetName: String): Pair<Boolean, String>
    fun deleteFile(name: String): Pair<Boolean, String>
    fun listFiles(folder: String = ""): Pair<Boolean, String>
}

class FileTools(
    context: Context,
    private val baseDirOverride: File? = null
) : FileToolsApi {
    private val appContext = context.applicationContext

    private fun docsRoot(): File {
        baseDirOverride?.let {
            if (!it.exists()) it.mkdirs()
            return it
        }
        if (Environment.isExternalStorageManager()) {
            val pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            val jarvisDir = File(pub, "Jarvis")
            if (jarvisDir.exists() || jarvisDir.mkdirs()) {
                return jarvisDir
            }
        }
        val fallback = File(appContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "Jarvis")
        if (!fallback.exists()) fallback.mkdirs()
        return fallback
    }

    private fun safeTarget(rawName: String): File? {
        val clean = rawName.trim().replace("..", "").trimStart('/')
        if (clean.isEmpty()) return null
        val root = docsRoot().canonicalFile
        val target = File(root, clean).canonicalFile
        if (!target.path.startsWith(root.path)) return null
        return target
    }

    private fun ensureExtension(name: String, format: String): String {
        val ext = format.lowercase().trimStart('.')
        return if (name.contains('.')) name else "$name.$ext"
    }

    override fun createFile(name: String, content: String, format: String): Pair<Boolean, String> {
        val fileName = ensureExtension(name, format)
        val target = safeTarget(fileName) ?: return false to "Invalid file name."
        return writeContent(target, content, format)
    }

    override fun overwriteFile(name: String, content: String, format: String): Pair<Boolean, String> {
        val fileName = ensureExtension(name, format)
        val target = safeTarget(fileName) ?: return false to "Invalid file name."
        return writeContent(target, content, format)
    }

    private fun writeContent(target: File, content: String, format: String): Pair<Boolean, String> {
        return try {
            target.parentFile?.mkdirs()
            if (format.equals("pdf", ignoreCase = true) || target.extension.equals("pdf", ignoreCase = true)) {
                val pdf = PdfDocument()
                val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
                val page = pdf.startPage(pageInfo)
                val paint = Paint().apply { textSize = 14f }
                var y = 48f
                for (line in content.ifEmpty { " " }.lines()) {
                    if (y > 800f) break
                    page.canvas.drawText(line, 40f, y, paint)
                    y += 22f
                }
                pdf.finishPage(page)
                FileOutputStream(target).use { out -> pdf.writeTo(out) }
                pdf.close()
            } else {
                target.writeText(content, Charsets.UTF_8)
            }
            if (target.exists() && target.length() >= 0L) {
                publishToMediaStoreIfPossible(target)
                true to "Saved ${target.name}."
            } else {
                false to "Could not verify saved file."
            }
        } catch (_: Throwable) {
            false to "I couldn't write ${target.name}."
        }
    }

    private fun publishToMediaStoreIfPossible(file: File) {
        if (baseDirOverride != null) return
        try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            appContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } catch (_: Throwable) {
        }
    }

    override fun createFolder(name: String): Pair<Boolean, String> {
        val target = safeTarget(name) ?: return false to "Invalid folder name."
        return try {
            if (target.exists() || target.mkdirs()) {
                true to "Created folder ${target.name}."
            } else {
                false to "Could not create folder ${target.name}."
            }
        } catch (_: Throwable) {
            false to "Could not create folder."
        }
    }

    override fun appendFile(name: String, content: String): Pair<Boolean, String> {
        val target = safeTarget(name) ?: return false to "Invalid file name."
        if (!target.exists() || !target.isFile) return false to "I couldn't find ${target.name}."
        return try {
            val prefix = if (target.length() > 0L) "\n" else ""
            target.appendText(prefix + content, Charsets.UTF_8)
            true to "Updated ${target.name}."
        } catch (_: Throwable) {
            false to "I couldn't update ${target.name}."
        }
    }

    override fun renameFile(oldName: String, newName: String): Pair<Boolean, String> {
        val src = safeTarget(oldName) ?: return false to "Invalid file name."
        val dst = safeTarget(newName) ?: return false to "Invalid new file name."
        if (!src.exists()) return false to "I couldn't find ${src.name}."
        return try {
            if (src.renameTo(dst) && dst.exists()) {
                true to "Renamed to ${dst.name}."
            } else {
                false to "Could not rename ${src.name}."
            }
        } catch (_: Throwable) {
            false to "Could not rename ${src.name}."
        }
    }

    override fun moveFile(name: String, targetFolder: String): Pair<Boolean, String> {
        val src = safeTarget(name) ?: return false to "Invalid file name."
        val folder = safeTarget(targetFolder) ?: return false to "Invalid folder."
        if (!src.exists()) return false to "I couldn't find ${src.name}."
        return try {
            folder.mkdirs()
            val dst = File(folder, src.name)
            if (src.renameTo(dst) && dst.exists()) {
                true to "Moved ${src.name} to ${folder.name}."
            } else {
                false to "Could not move ${src.name}."
            }
        } catch (_: Throwable) {
            false to "Could not move ${src.name}."
        }
    }

    override fun copyFile(name: String, targetName: String): Pair<Boolean, String> {
        val src = safeTarget(name) ?: return false to "Invalid file name."
        val dst = safeTarget(targetName) ?: return false to "Invalid target name."
        if (!src.exists() || !src.isFile) return false to "I couldn't find ${src.name}."
        return try {
            dst.parentFile?.mkdirs()
            src.copyTo(dst, overwrite = true)
            if (dst.exists()) true to "Copied to ${dst.name}." else false to "Copy failed."
        } catch (_: Throwable) {
            false to "Could not copy ${src.name}."
        }
    }

    override fun deleteFile(name: String): Pair<Boolean, String> {
        val target = safeTarget(name) ?: return false to "Invalid file name."
        if (!target.exists()) return false to "I couldn't find ${target.name}."
        return try {
            val ok = if (target.isDirectory) target.deleteRecursively() else target.delete()
            if (ok && !target.exists()) true to "Deleted ${target.name}." else false to "Could not delete ${target.name}."
        } catch (_: Throwable) {
            false to "Could not delete ${target.name}."
        }
    }

    override fun listFiles(folder: String): Pair<Boolean, String> {
        val dir = if (folder.isBlank()) docsRoot() else (safeTarget(folder) ?: return false to "Invalid folder.")
        if (!dir.exists() || !dir.isDirectory) return false to "Folder not found."
        val names = dir.listFiles()?.map { it.name }?.sorted().orEmpty()
        return if (names.isEmpty()) {
            true to "The folder is empty."
        } else {
            true to "Files: ${names.take(10).joinToString(", ")}."
        }
    }
}
