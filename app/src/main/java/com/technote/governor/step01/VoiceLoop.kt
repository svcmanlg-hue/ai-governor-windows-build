package com.technote.governor.step01

/**
 * v0.7 voice loop — the one thing the screen has to make obvious for someone
 * who cannot read small text: which of the four states the app is in.
 *
 *   대기 ──🎤 말하기──▶ 듣는 중 ──(인식 결과)──▶ 실행 중 ──(결과)──▶ 완료 ──▶ 대기
 *     ▲                                                              │
 *     └──────────────── STOP (멈춰/STOP 버튼) ──▶ 중단 ◀───────────────┘
 *
 * Pure Kotlin (no Android class), so the JVM tests drive every transition the
 * same way the phone does.
 */
enum class VoicePhase(val label: String) {
    IDLE("대기"),
    LISTENING("듣는 중"),
    RUNNING("실행 중"),
    DONE("완료"),
    STOPPED("중단")
}

data class VoiceHudState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val heard: String = "",
    val resultTitle: String = "",
    val result: String = "",
    val nextAction: String = "",
    val detail: String = ""
)

class VoiceLoop {

    var state: VoiceHudState = VoiceHudState()
        private set

    val isListening: Boolean get() = state.phase == VoicePhase.LISTENING

    /** 🎤 말하기: clear the previous turn, start listening. */
    fun beginListening(detail: String = ""): VoiceHudState {
        state = VoiceHudState(phase = VoicePhase.LISTENING, detail = detail)
        return state
    }

    /** Live partial transcript while the user is still talking. */
    fun updatePartial(text: String): VoiceHudState {
        if (state.phase != VoicePhase.LISTENING) return state
        val clean = SubtitleHud.clip(text, SubtitleHud.MAX_HEARD)
        if (clean.isNotEmpty()) state = state.copy(heard = clean)
        return state
    }

    /** A final transcript arrived; the command is about to run. */
    fun heard(text: String): VoiceHudState {
        val clean = SubtitleHud.clip(text, SubtitleHud.MAX_HEARD)
        state = state.copy(
            phase = VoicePhase.RUNNING,
            heard = clean,
            resultTitle = "",
            result = "",
            nextAction = ""
        )
        return state
    }

    /** A result is on screen and was spoken. */
    fun finished(title: String, body: String, nextAction: String): VoiceHudState {
        state = state.copy(
            phase = VoicePhase.DONE,
            resultTitle = SubtitleHud.clip(title, SubtitleHud.MAX_TITLE),
            result = SubtitleHud.clip(body, SubtitleHud.MAX_RESULT),
            nextAction = SubtitleHud.clip(nextAction, SubtitleHud.MAX_NEXT)
        )
        return state
    }

    /** Back to 대기 but keep the last turn visible. */
    fun standby(): VoiceHudState {
        state = state.copy(phase = VoicePhase.IDLE, detail = "")
        return state
    }

    /** STOP from any phase. Nothing stays "listening" or "running" afterwards. */
    fun stopped(reason: String): VoiceHudState {
        state = state.copy(
            phase = VoicePhase.STOPPED,
            heard = "",
            resultTitle = "중단됨",
            result = SubtitleHud.clip(reason, SubtitleHud.MAX_RESULT),
            nextAction = SubtitleHud.defaultNextHint(),
            detail = reason
        )
        return state
    }

    /** Listening finished without a sentence (silence / mic error). */
    fun notHeard(reason: String): VoiceHudState {
        state = state.copy(
            phase = VoicePhase.DONE,
            heard = "",
            resultTitle = "못 들었습니다",
            result = SubtitleHud.clip(reason, SubtitleHud.MAX_RESULT),
            nextAction = SubtitleHud.defaultNextHint()
        )
        return state
    }
}
