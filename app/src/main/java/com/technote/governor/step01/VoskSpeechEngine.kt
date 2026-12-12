package com.technote.governor.step01

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** What the screen says about the on-device recognizer. */
enum class VoskStatus(val label: String) {
    IDLE("준비 전"),
    PREPARING("모델 준비 중"),
    READY("폰 내장 인식 준비됨"),
    FAILED("준비 실패")
}

/**
 * Reads the JSON Vosk produces (`{"text": "..."}` / `{"partial": "..."}`)
 * without org.json, so the exact same parser is exercised by JVM unit tests.
 */
object VoskJson {

    fun value(json: String, key: String): String {
        val keyAt = json.indexOf("\"$key\"")
        if (keyAt < 0) return ""
        var i = json.indexOf(':', keyAt + key.length + 2)
        if (i < 0) return ""
        i++
        while (i < json.length && json[i].isWhitespace()) i++
        if (i >= json.length || json[i] != '"') return ""
        i++
        val out = StringBuilder()
        while (i < json.length) {
            val ch = json[i]
            when {
                ch == '\\' -> {
                    i++
                    if (i >= json.length) break
                    when (val esc = json[i]) {
                        'n', 't', 'r' -> out.append(' ')
                        'u' -> {
                            if (i + 4 < json.length) {
                                val code = json.substring(i + 1, i + 5).toIntOrNull(16)
                                if (code != null) out.append(code.toChar())
                                i += 4
                            }
                        }
                        else -> out.append(esc)
                    }
                    i++
                }
                ch == '"' -> break
                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString().replace(Regex("\\s+"), " ").trim()
    }

    fun text(json: String): String = value(json, "text")

    fun partial(json: String): String = value(json, "partial")
}

/**
 * Where the bundled model lives on the device and what "installed" means.
 * The file list is the real content of vosk-model-small-ko-0.22 (checked at
 * build time by unpackVoskModel), so a half-copied model is never reported as
 * ready.
 */
object VoskModelLayout {

    const val ASSET_DIR = "vosk-ko"
    const val TARGET_DIR = "vosk-ko"

    val REQUIRED_FILES = listOf(
        "am/final.mdl",
        "conf/mfcc.conf",
        "conf/model.conf",
        "graph/HCLr.fst",
        "graph/Gr.fst",
        "graph/phones/word_boundary.int",
        "ivector/final.ie",
        "ivector/final.dubm"
    )

    fun missing(dir: File): List<String> = REQUIRED_FILES.filter { rel ->
        val f = File(dir, rel)
        !f.isFile || f.length() == 0L
    }

    fun isComplete(dir: File): Boolean = missing(dir).isEmpty()

    fun markerMatches(marker: File, uuid: String): Boolean = try {
        uuid.isNotBlank() && marker.isFile && marker.readText().trim() == uuid
    } catch (e: Exception) {
        false
    }
}

/**
 * Copies assets/vosk-ko (the whole Korean model, ~264 MB unpacked) into the
 * app's private files dir on first launch. The copy is guarded by a uuid
 * marker, so a reinstall of a new APK replaces the model and a normal restart
 * does not copy again.
 *
 * Nothing is downloaded: the model travels inside the APK, so this works with
 * no network and with no INTERNET permission.
 */
object VoskModelInstaller {

    private const val FILES_MARKER = "vosk-ko.uuid"

    fun bundledUuid(context: Context): String = try {
        context.assets.open("${VoskModelLayout.ASSET_DIR}/uuid").use { stream ->
            stream.bufferedReader().readLine()?.trim().orEmpty()
        }
    } catch (e: Exception) {
        ""
    }

    fun installedDir(context: Context): File = File(context.filesDir, VoskModelLayout.TARGET_DIR)

    fun isInstalled(context: Context): Boolean {
        val uuid = bundledUuid(context)
        if (uuid.isEmpty()) return false
        val marker = File(context.filesDir, FILES_MARKER)
        if (!VoskModelLayout.markerMatches(marker, uuid)) return false
        return VoskModelLayout.isComplete(installedDir(context))
    }

    /**
     * Returns the directory of the ready model. [onProgress] is called with
     * (bytes copied so far, file count) while the first copy runs.
     */
    fun ensureInstalled(
        context: Context,
        onProgress: (Long, Int) -> Unit = { _, _ -> }
    ): File {
        val target = installedDir(context)
        if (isInstalled(context)) return target

        val uuid = bundledUuid(context)
        if (uuid.isEmpty()) throw IOException("APK 안에 vosk-ko 모델이 없습니다 (assets/vosk-ko/uuid 없음)")

        if (target.exists()) target.deleteRecursively()
        if (!target.mkdirs() && !target.isDirectory) {
            throw IOException("모델 폴더를 만들지 못했습니다: ${target.absolutePath}")
        }
        val counter = CopyCounter()
        copyAssetDir(context, VoskModelLayout.ASSET_DIR, target, counter, onProgress)
        if (!VoskModelLayout.isComplete(target)) {
            throw IOException(
                "모델 파일이 불완전합니다 — 빠진 파일: " +
                    VoskModelLayout.missing(target).joinToString(", ")
            )
        }
        File(context.filesDir, FILES_MARKER).writeText(uuid)
        return target
    }

    private class CopyCounter {
        var bytes: Long = 0L
        var files: Int = 0
    }

    private fun copyAssetDir(
        context: Context,
        assetPath: String,
        target: File,
        counter: CopyCounter,
        onProgress: (Long, Int) -> Unit
    ) {
        val assets = context.assets
        val children = assets.list(assetPath) ?: return
        for (name in children) {
            if (name.isEmpty()) continue
            val childAsset = "$assetPath/$name"
            val grandChildren = assets.list(childAsset)
            if (grandChildren != null && grandChildren.isNotEmpty()) {
                val dir = File(target, name)
                if (!dir.exists() && !dir.mkdirs()) throw IOException("폴더 생성 실패: ${dir.absolutePath}")
                copyAssetDir(context, childAsset, dir, counter, onProgress)
            } else {
                val out = File(target, name)
                assets.open(childAsset).use { input ->
                    out.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            counter.bytes += read
                        }
                    }
                }
                counter.files += 1
                onProgress(counter.bytes, counter.files)
            }
        }
    }
}

/**
 * Fully on-device Korean speech recognition: Vosk + the bundled small Korean
 * model, capturing 16 kHz mono PCM from the phone microphone or a Bluetooth
 * SCO headset. No network, no Google voice pack.
 *
 * The engine reports exactly what it achieved: READY only after the native
 * library loaded and the model opened; otherwise FAILED with the real reason,
 * and the caller falls back to the platform recognizer.
 */
class VoskSpeechEngine(context: Context) {

    private val appContext: Context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    @Volatile var status: VoskStatus = VoskStatus.IDLE
        private set

    @Volatile var statusText: String = "준비 전"
        private set

    @Volatile var modelDir: String = ""
        private set

    @Volatile private var capturing = false
    @Volatile private var continuousMode = false
    @Volatile private var activeRecorder: AudioRecord? = null

    private var model: Model? = null
    private var recognizer: Recognizer? = null

    var onStatus: ((VoskStatus, String) -> Unit)? = null
    var onPartial: ((String) -> Unit)? = null
    var onResult: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    fun isReady(): Boolean = status == VoskStatus.READY && recognizer != null

    fun isListening(): Boolean = capturing

    /** One line for the HUD / evidence log. */
    fun engineLabel(): String = when (status) {
        VoskStatus.READY -> "폰 내장 Vosk (한국어 모델 내장)"
        VoskStatus.PREPARING -> statusText.ifBlank { "모델 준비 중" }
        VoskStatus.FAILED -> "Vosk 준비 실패 — 구글 음성인식 폴백"
        VoskStatus.IDLE -> "준비 전"
    }

    /** Loads libvosk + the model off the UI thread. */
    fun prepareAsync() {
        if (status == VoskStatus.PREPARING || status == VoskStatus.READY) return
        status = VoskStatus.PREPARING
        statusText = "한국어 모델 확인 중"
        post { onStatus?.invoke(status, statusText) }
        worker.execute {
            try {
                val dir = VoskModelInstaller.ensureInstalled(appContext) { bytes, files ->
                    val mb = bytes / (1024 * 1024)
                    statusText = "한국어 모델 준비 중 ${mb}MB (${files}개 파일)"
                    postQuiet { onStatus?.invoke(VoskStatus.PREPARING, statusText) }
                }
                statusText = "Vosk 엔진 여는 중"
                postQuiet { onStatus?.invoke(VoskStatus.PREPARING, statusText) }
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                val loaded = Model(dir.absolutePath)
                val rec = Recognizer(loaded, SAMPLE_RATE.toFloat())
                rec.setWords(false)
                model = loaded
                recognizer = rec
                modelDir = dir.absolutePath
                status = VoskStatus.READY
                statusText = "한국어 모델 준비됨 · ${dir.absolutePath}"
                post { onStatus?.invoke(status, statusText) }
            } catch (e: Throwable) {
                // UnsatisfiedLinkError (wrong ABI) and IOException (model) both
                // end here; the real message is kept, never replaced by "OK".
                model?.close()
                model = null
                recognizer = null
                status = VoskStatus.FAILED
                statusText = "${e.javaClass.simpleName}: ${e.message ?: "이유 없음"}"
                post { onStatus?.invoke(status, statusText) }
            }
        }
    }

    /**
     * Starts listening. Returns false when the engine is not ready or the
     * microphone could not be opened — the caller then reports that honestly.
     *
     * [continuous] is the hands-free mode of v0.8: the microphone and the model
     * stay open and every finished sentence is delivered through [onResult],
     * one after another, with no button press between them. The caller pauses it
     * with [cancel] while it thinks or speaks, then calls it again.
     */
    fun startListening(continuous: Boolean = false): Boolean {
        val rec = recognizer ?: return false
        if (capturing) return false
        continuousMode = continuous
        val recorder = openRecorder() ?: run {
            statusText = "마이크를 열지 못했습니다"
            post { onError?.invoke("마이크를 열지 못했습니다 (다른 앱이 사용 중이거나 권한 없음)") }
            return false
        }
        capturing = true
        activeRecorder = recorder
        val thread = Thread({ captureLoop(rec, recorder, continuous) }, "vosk-capture")
        thread.isDaemon = true
        thread.start()
        return true
    }

    /** STOP: stop the microphone and throw away the half-heard sentence. */
    fun cancel() {
        capturing = false
        try {
            activeRecorder?.stop()
        } catch (e: Exception) {
            // already stopped
        }
    }

    fun release() {
        cancel()
        worker.shutdownNow()
        try {
            recognizer?.close()
        } catch (e: Exception) {
            // nothing to close
        }
        try {
            model?.close()
        } catch (e: Exception) {
            // nothing to close
        }
        recognizer = null
        model = null
    }

    private fun captureLoop(rec: Recognizer, recorder: AudioRecord, continuous: Boolean) {
        var finished = false
        var cancelledByUser = false
        var text = ""
        var error: String? = null
        try {
            rec.reset()
            recorder.startRecording()
            val buffer = ByteArray(CHUNK_BYTES)
            var sawSpeech = false
            var silenceMs = 0
            val started = System.currentTimeMillis()
            while (capturing) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) break
                val level = rms16(buffer, read)
                if (level >= SPEECH_RMS) {
                    sawSpeech = true
                    silenceMs = 0
                } else if (sawSpeech) {
                    silenceMs += CHUNK_MS
                }
                if (rec.acceptWaveForm(buffer, read)) {
                    text = VoskJson.text(rec.result)
                    rec.reset()
                    if (text.isNotBlank()) postQuiet { onResult?.invoke(text) }
                    sawSpeech = false
                    silenceMs = 0
                    if (!continuous) {
                        finished = true
                        break
                    }
                    continue
                }
                val partial = VoskJson.partial(rec.partialResult)
                if (partial.isNotEmpty()) postQuiet { onPartial?.invoke(partial) }
                if (sawSpeech && silenceMs >= END_SILENCE_MS) {
                    text = VoskJson.text(rec.finalResult)
                    rec.reset()
                    sawSpeech = false
                    silenceMs = 0
                    if (text.isNotBlank()) postQuiet { onResult?.invoke(text) }
                    if (!continuous) {
                        finished = true
                        break
                    }
                    continue
                }
                if (!continuous && System.currentTimeMillis() - started >= MAX_LISTEN_MS) {
                    text = VoskJson.text(rec.finalResult)
                    finished = true
                    break
                }
            }
            cancelledByUser = !capturing
            if (!finished) rec.reset()
        } catch (e: Exception) {
            error = "${e.javaClass.simpleName}: ${e.message ?: "마이크 오류"}"
        } finally {
            try {
                recorder.stop()
            } catch (e: Exception) {
                // never started
            }
            try {
                recorder.release()
            } catch (e: Exception) {
                // already released
            }
            activeRecorder = null
            capturing = false
            continuousMode = false
        }
        val failure = error
        val result = text
        if (failure != null) {
            post { onError?.invoke(failure) }
        } else if (finished) {
            post { onResult?.invoke(result) }
        } else if (!cancelledByUser) {
            post { onError?.invoke("듣기를 중단했습니다") }
        }
    }

    private fun openRecorder(): AudioRecord? {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) return null
        val size = maxOf(minBuffer * 2, CHUNK_BYTES * 8)
        val sources = listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
        for (source in sources) {
            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    size
                )
                if (recorder.state == AudioRecord.STATE_INITIALIZED) return recorder
                recorder.release()
            } catch (e: SecurityException) {
                return null
            } catch (e: Exception) {
                try {
                    recorder?.release()
                } catch (ignored: Exception) {
                    // nothing to release
                }
            }
        }
        return null
    }

    private fun rms16(buffer: ByteArray, length: Int): Int {
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < length) {
            val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort().toInt()
            sum += sample.toDouble() * sample
            count++
            i += 2
        }
        if (count == 0) return 0
        return Math.sqrt(sum / count).toInt()
    }

    private fun post(block: () -> Unit) {
        main.post(block)
    }

    private fun postQuiet(block: () -> Unit) {
        main.post {
            try {
                block()
            } catch (e: Exception) {
                // a UI callback must never kill the capture thread
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16000
        private const val CHUNK_MS = 100
        private const val CHUNK_BYTES = SAMPLE_RATE / 10 * 2 // 100 ms of 16-bit mono
        private const val SPEECH_RMS = 600
        private const val END_SILENCE_MS = 1200L
        private const val MAX_LISTEN_MS = 15000L
    }
}
