package com.technote.governor.step01

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/**
 * v0.8.0-localai — the real on-device language model.
 *
 * llama.cpp v1.1.1 (JNI: app/src/main/cpp/llm_jni.cpp) + Qwen3-0.6B-Instruct
 * Q4_K_M, both inside this APK. No network, no server, no INTERNET permission:
 * the weights are copied from assets once and loaded from the phone's storage.
 *
 * Honesty rules that this class keeps:
 *  - status is READY only after llama_model_load_from_file() returned a model
 *    and a context was created;
 *  - every failure carries the native error text, never a fabricated answer;
 *  - generated tokens / milliseconds are reported as measured.
 */
enum class LlmStatus(val label: String) {
    IDLE("준비 전"),
    PREPARING("로컬 AI 준비 중"),
    READY("로컬 AI 준비됨"),
    FAILED("로컬 AI 준비 실패")
}

class LocalLlm(context: Context) {

    private val appContext: Context = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "local-llm") }

    @Volatile var status: LlmStatus = LlmStatus.IDLE
        private set

    @Volatile var statusText: String = "준비 전"
        private set

    @Volatile var modelPath: String = ""
        private set

    @Volatile private var handle: Long = 0L
    @Volatile private var preparing = false
    @Volatile private var cancelled = false

    var onStatus: ((LlmStatus, String) -> Unit)? = null

    /** Last measured run: tokens generated, milliseconds spent. */
    @Volatile var lastStats: String = ""
        private set

    fun isReady(): Boolean = status == LlmStatus.READY && handle != 0L

    fun engineLabel(): String = when (status) {
        LlmStatus.READY -> "폰 내장 로컬 AI (HyperCLOVA X SEED 0.5B, 인터넷 없음)"
        LlmStatus.PREPARING -> statusText
        LlmStatus.FAILED -> statusText
        LlmStatus.IDLE -> "준비 전"
    }

    /** Loads the model on a worker thread. Safe to call more than once. */
    fun prepareAsync() {
        if (preparing || status == LlmStatus.READY) return
        preparing = true
        status = LlmStatus.PREPARING
        statusText = "로컬 AI 모델 확인 중"
        post { onStatus?.invoke(status, statusText) }
        worker.execute {
            try {
                NativeBridge.load()
                if (!NativeBridge.ok) {
                    fail(NativeBridge.error.ifBlank { "네이티브 라이브러리를 열지 못했습니다" })
                    return@execute
                }
                val file = LlmModelInstaller.ensureInstalled(appContext) { copied, total ->
                    val mb = copied / (1024 * 1024)
                    val totalMb = if (total > 0) "${total / (1024 * 1024)}MB" else "?"
                    statusText = "로컬 AI 모델 복사 중 ${mb}MB / $totalMb"
                    postQuiet { onStatus?.invoke(LlmStatus.PREPARING, statusText) }
                }
                modelPath = file.absolutePath
                statusText = "로컬 AI 엔진 여는 중"
                postQuiet { onStatus?.invoke(LlmStatus.PREPARING, statusText) }

                val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                val h = nativeLoad(file.absolutePath, CONTEXT_TOKENS, threads)
                if (h == 0L) {
                    fail(nativeLastError().ifBlank { "모델을 열지 못했습니다" })
                    return@execute
                }
                handle = h
                status = LlmStatus.READY
                statusText = "로컬 AI 준비됨 · " + engineVersion() + " · 스레드 $threads"
                post { onStatus?.invoke(status, statusText) }
                Log.i(TAG, "model ready: $statusText")
            } catch (t: Throwable) {
                fail("${t.javaClass.simpleName}: ${t.message ?: "이유 없음"}")
            } finally {
                preparing = false
            }
        }
    }

    private fun fail(reason: String) {
        status = LlmStatus.FAILED
        statusText = "로컬 AI 준비 실패 — $reason"
        post { onStatus?.invoke(status, statusText) }
        Log.w(TAG, statusText)
    }

    /**
     * One question → one answer. Blocking (run it off the UI thread).
     * Returns "" when the model is not ready; [statusText] then holds the reason.
     */
    fun ask(question: String): String {
        val h = handle
        if (status != LlmStatus.READY || h == 0L) {
            if (status != LlmStatus.FAILED) statusText = "로컬 AI가 아직 준비되지 않았습니다"
            return ""
        }
        val prompt = LlmText.buildPrompt(question, now = java.util.Date())
        val raw = generateRaw(h, prompt, MAX_NEW_TOKENS, TEMPERATURE) ?: return ""
        val cleaned = LlmText.clean(raw)
        if (cleaned.isBlank()) {
            statusText = if (cancelled) "멈췄습니다" else "로컬 AI가 빈 답을 냈습니다"
        }
        return cleaned
    }

    /**
     * v1.0.0-integrated — the camera document path.
     *
     * The OCR text is turned into three easy Korean sentences by the same
     * on-device model, with the summarising persona from [DocumentReader]; a
     * summary needs more room than a spoken answer, so its own token budget and
     * a lower temperature are used. Blocking (call it on a worker thread).
     * Returns "" when the model is not ready or produced nothing.
     */
    fun summarizeDocument(text: String): String {
        val h = handle
        if (status != LlmStatus.READY || h == 0L) {
            if (status != LlmStatus.FAILED) statusText = "로컬 AI가 아직 준비되지 않았습니다"
            return ""
        }
        val prompt = DocumentReader.summaryPrompt(text, java.util.Date())
        val raw = generateRaw(h, prompt, MAX_NEW_TOKENS_SUMMARY, SUMMARY_TEMPERATURE) ?: return ""
        val cleaned = LlmText.clean(raw, maxSentences = 6, maxChars = 400)
        if (cleaned.isBlank()) {
            statusText = if (cancelled) "멈췄습니다" else "로컬 AI가 빈 답을 냈습니다"
        }
        return cleaned
    }

    /** Shared native generation with measured statistics. null = hard failure. */
    private fun generateRaw(handle: Long, prompt: String, maxTokens: Int, temperature: Float): String? {
        cancelled = false
        val started = System.currentTimeMillis()
        val raw = try {
            nativeGenerate(handle, prompt, maxTokens, temperature, TOP_P, TOP_K)
        } catch (t: Throwable) {
            statusText = "로컬 AI 실행 오류: ${t.javaClass.simpleName}"
            Log.w(TAG, statusText, t)
            return null
        }
        val elapsed = System.currentTimeMillis() - started
        val stats = nativeStats(handle)
        lastStats = if (stats.size >= 5) {
            val genTokens = stats[1]
            val genMs = stats[4]
            val tokPerSec = if (genMs > 0) genTokens * 1000.0 / genMs else 0.0
            "프롬프트 ${stats[0]}토큰 · 생성 ${genTokens}토큰 · ${genMs}ms · %.1f토큰/초 · 전체 ${elapsed}ms"
                .format(tokPerSec)
        } else {
            "전체 ${elapsed}ms"
        }
        return raw
    }

    /** STOP: aborts the token loop in native code. */
    fun cancel() {
        cancelled = true
        val h = handle
        if (h != 0L) {
            try {
                nativeCancel(h)
            } catch (t: Throwable) {
                // nothing to cancel
            }
        }
    }

    fun release() {
        val h = handle
        handle = 0L
        if (h != 0L) {
            try {
                nativeFree(h)
            } catch (t: Throwable) {
                // already released
            }
        }
        worker.shutdownNow()
    }

    fun engineVersion(): String = try {
        if (NativeBridge.ok) nativeVersion() else "llama.cpp 없음"
    } catch (t: Throwable) {
        "llama.cpp 버전 확인 실패"
    }

    private fun post(block: () -> Unit) {
        android.os.Handler(android.os.Looper.getMainLooper()).post(block)
    }

    private fun postQuiet(block: () -> Unit) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try {
                block()
            } catch (t: Throwable) {
                // a status callback must never kill the loading thread
            }
        }
    }

    private external fun nativeLoad(path: String, nCtx: Int, nThreads: Int): Long
    private external fun nativeFree(handle: Long)
    private external fun nativeCancel(handle: Long)
    private external fun nativeGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int
    ): String
    private external fun nativeStats(handle: Long): LongArray
    private external fun nativeLastError(): String
    private external fun nativeVersion(): String

    /** Library loading happens once, in dependency order, and reports the real error. */
    private object NativeBridge {
        @Volatile var ok: Boolean = false
        @Volatile var error: String = ""
        @Volatile private var tried: Boolean = false

        @Synchronized
        fun load() {
            if (tried) return
            tried = true
            try {
                // llama.cpp first (its dependencies), then this app's JNI bridge.
                System.loadLibrary("ggml-base")
                System.loadLibrary("ggml-cpu")
                System.loadLibrary("ggml")
                System.loadLibrary("llama")
                System.loadLibrary("technotellm")
                ok = true
            } catch (t: Throwable) {
                error = "${t.javaClass.simpleName}: ${t.message ?: "라이브러리 없음"}"
                Log.w(TAG, "native load failed: $error")
            }
        }
    }

    companion object {
        private const val TAG = "LocalLlm"
        const val CONTEXT_TOKENS = 2048
        const val MAX_NEW_TOKENS = 80
        /** v1.0: a three-line easy-Korean document summary needs more room. */
        const val MAX_NEW_TOKENS_SUMMARY = 160
        private const val TEMPERATURE = 0.4f
        private const val SUMMARY_TEMPERATURE = 0.2f
        private const val TOP_P = 0.9f
        private const val TOP_K = 40
    }
}
