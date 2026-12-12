package com.technote.governor.step01

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Korean TTS output (Locale.KOREA). SPEAK result strings are produced by the
 * Governor, not by the recognizer, so the user always hears the actual outcome.
 *
 * Audio attributes choose the output route:
 *  - SCO active  -> USAGE_VOICE_COMMUNICATION (headset earpiece/mic path)
 *  - otherwise   -> USAGE_MEDIA (speaker, or A2DP headset)
 */
class TtsSpeaker(private val context: Context) : TextToSpeech.OnInitListener {

    var status: String = "TTS 초기화 중"
        private set

    var onStatusChanged: (() -> Unit)? = null

    /**
     * v0.8 hands-free: the caller stops listening while TTS talks and starts
     * again the moment it finishes. These two callbacks are that hand-off.
     */
    var onSpeechStart: (() -> Unit)? = null
    var onSpeechDone: (() -> Unit)? = null

    @Volatile var isSpeaking: Boolean = false
        private set

    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingUtterance: String? = null
    private var lastSpoken: String = ""

    fun init() {
        tts = TextToSpeech(context.applicationContext, this)
    }

    override fun onInit(initStatus: Int) {
        if (initStatus != TextToSpeech.SUCCESS) {
            status = "TTS 초기화 실패 (status=$initStatus)"
            ready = false
            onStatusChanged?.invoke()
            return
        }
        val engine = tts
        val lang = try {
            engine?.setLanguage(Locale.KOREA) ?: TextToSpeech.LANG_NOT_SUPPORTED
        } catch (e: Exception) {
            TextToSpeech.LANG_NOT_SUPPORTED
        }
        ready = lang != TextToSpeech.LANG_MISSING_DATA && lang != TextToSpeech.LANG_NOT_SUPPORTED
        status = if (ready) {
            "TTS 준비됨 (ko-KR, engine=${engine?.defaultEngine ?: "?"})"
        } else {
            "TTS 한국어 미지원/데이터 없음 (code=$lang) — 화면 텍스트로 결과 확인"
        }
        try {
            engine?.setSpeechRate(0.95f)
            engine?.setPitch(1.0f)
            engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    isSpeaking = true
                    onSpeechStart?.invoke()
                }

                override fun onDone(utteranceId: String?) {
                    isSpeaking = false
                    onStatusChanged?.invoke()
                    onSpeechDone?.invoke()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    isSpeaking = false
                    onSpeechDone?.invoke()
                }
            })
        } catch (e: Exception) {
            // keep going; TTS still usable
        }
        pendingUtterance?.let {
            pendingUtterance = null
            speak(it, false)
        }
        onStatusChanged?.invoke()
    }

    fun speak(text: String, useVoiceCommunication: Boolean) {
        val engine = tts
        if (text.isBlank()) return
        if (engine == null || !ready) {
            pendingUtterance = text
            lastSpoken = text
            isSpeaking = false
            onStatusChanged?.invoke()
            // No engine: still tell the hands-free loop the turn is over.
            onSpeechDone?.invoke()
            return
        }
        val usage = if (useVoiceCommunication) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
            AudioAttributes.USAGE_MEDIA
        }
        try {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "gov-${System.currentTimeMillis()}")
            lastSpoken = text
            isSpeaking = true
        } catch (e: Exception) {
            lastSpoken = "TTS 오류: ${e.javaClass.simpleName}"
            isSpeaking = false
            onSpeechDone?.invoke()
        }
    }

    fun stop() {
        pendingUtterance = null
        isSpeaking = false
        try {
            tts?.stop()
        } catch (e: Exception) {
            // nothing speaking
        }
    }

    fun shutdown() {
        pendingUtterance = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
            // nothing to release
        }
        tts = null
        ready = false
    }

    fun lastSpokenText(): String = lastSpoken
}
