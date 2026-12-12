package com.technote.governor.step01

import android.content.Context
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Where the on-device LLM lives: assets/llm/model.gguf inside the APK, copied
 * once into the app's private files dir (llama.cpp needs a real file path for
 * mmap). The copy is guarded by a uuid marker and verified with the SHA-256
 * that was written next to the model at build time, so a half-copied or
 * damaged model is never reported as ready.
 */
object LlmModelLayout {
    const val ASSET_DIR = "llm"
    const val TARGET_DIR = "llm"
    const val FILE_NAME = "model.gguf"

    val REQUIRED_FILES = listOf(FILE_NAME)

    fun missing(dir: File): List<String> = REQUIRED_FILES.filter { rel ->
        val f = File(dir, rel)
        !f.isFile || f.length() == 0L
    }

    fun isComplete(dir: File): Boolean = missing(dir).isEmpty()
}

object LlmModelInstaller {

    private const val FILES_MARKER = "llm.uuid"

    fun bundledUuid(context: Context): String = try {
        context.assets.open("${LlmModelLayout.ASSET_DIR}/uuid").use { stream ->
            stream.bufferedReader().readLine()?.trim().orEmpty()
        }
    } catch (e: Exception) {
        ""
    }

    fun bundledSha256(context: Context): String = try {
        context.assets.open("${LlmModelLayout.ASSET_DIR}/model.sha256").use { stream ->
            stream.bufferedReader().readLine()?.trim()?.split(Regex("\\s+"))?.firstOrNull().orEmpty()
        }
    } catch (e: Exception) {
        ""
    }

    fun installedDir(context: Context): File = File(context.filesDir, LlmModelLayout.TARGET_DIR)

    fun installedFile(context: Context): File = File(installedDir(context), LlmModelLayout.FILE_NAME)

    fun isInstalled(context: Context): Boolean {
        val uuid = bundledUuid(context)
        if (uuid.isEmpty()) return false
        val marker = File(context.filesDir, FILES_MARKER)
        if (!uuidMarkerMatches(marker, uuid)) return false
        return LlmModelLayout.isComplete(installedDir(context))
    }

    private fun uuidMarkerMatches(marker: File, uuid: String): Boolean = try {
        marker.isFile && marker.readText().trim() == uuid
    } catch (e: Exception) {
        false
    }

    /** Bytes that still have to be copied on first launch (0 when ready). */
    fun pendingBytes(context: Context): Long = try {
        if (isInstalled(context)) 0L else context.assets.openFd("${LlmModelLayout.ASSET_DIR}/${LlmModelLayout.FILE_NAME}").use { it.length }
    } catch (e: Exception) {
        -1L
    }

    /**
     * Copies assets/llm/model.gguf (~397 MB) into files/llm/model.gguf.
     * [onProgress] receives (copiedBytes, totalBytes); totalBytes is -1 when the
     * asset length cannot be read.
     */
    fun ensureInstalled(context: Context, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val target = installedDir(context)
        val targetFile = installedFile(context)
        if (isInstalled(context)) return targetFile

        val uuid = bundledUuid(context)
        if (uuid.isEmpty()) throw IOException("APK 안에 로컬 AI 모델이 없습니다 (assets/llm/uuid 없음)")

        target.deleteRecursively()
        if (!target.mkdirs() && !target.isDirectory) {
            throw IOException("모델 폴더를 만들지 못했습니다: ${target.absolutePath}")
        }

        val total = try {
            context.assets.openFd("${LlmModelLayout.ASSET_DIR}/${LlmModelLayout.FILE_NAME}").use { it.length }
        } catch (e: Exception) {
            -1L
        }

        var copied = 0L
        context.assets.open("${LlmModelLayout.ASSET_DIR}/${LlmModelLayout.FILE_NAME}").use { input ->
            targetFile.outputStream().use { output ->
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    copied += read
                    onProgress(copied, total)
                }
            }
        }

        if (!LlmModelLayout.isComplete(target)) {
            throw IOException("모델 파일이 불완전합니다: " + LlmModelLayout.missing(target).joinToString(", "))
        }

        val expected = bundledSha256(context)
        if (expected.isNotEmpty()) {
            val actual = sha256(targetFile)
            if (!actual.equals(expected, ignoreCase = true)) {
                targetFile.delete()
                throw IOException("모델 무결성 확인 실패 (sha256 불일치)")
            }
        }
        File(context.filesDir, FILES_MARKER).writeText(uuid)
        return targetFile
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
