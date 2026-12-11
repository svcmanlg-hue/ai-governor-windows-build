package com.technote.governor.step01

import java.util.Locale

/**
 * v0.6 safety state machine, ported from the OneDrive `governor.py` flow and the
 * PC BlackBox C# design:
 *
 *   IDLE ──begin()──▶ LOCKED ──markEvidence()──▶ EVIDENCE ──validate()──▶ VALIDATE ──complete()──▶ IDLE
 *     ▲                                                                                                │
 *     └──────────────────────────── stop() from any state ──▶ STOPPED ◀───────────────────────────────┘
 *
 * Rules that the *code* enforces (never a prompt):
 *  - every step of a command must pass LOCKED → EVIDENCE → VALIDATE to count;
 *  - a transition outside that order is refused and kept in the transition log;
 *  - [stop] always bumps [generation] and calls [onInterrupt], so TTS, a queued
 *    chain step and accessibility actions that belong to the older generation
 *    see a different generation and do nothing.
 *
 * Pure Kotlin (no Android class), so the JVM unit tests can drive every
 * transition without a phone.
 */
enum class GovernorState { IDLE, LOCKED, EVIDENCE, VALIDATE, STOPPED }

data class StateTransition(
    val from: GovernorState,
    val to: GovernorState,
    val accepted: Boolean,
    val reason: String,
    val atMs: Long = System.currentTimeMillis()
)

class GovernorStateMachine(private val onInterrupt: ((String) -> Unit)? = null) {

    var state: GovernorState = GovernorState.IDLE
        private set

    /** Incremented by every STOP. Work captured with an older value must not run. */
    var generation: Long = 0L
        private set

    private val history = mutableListOf<StateTransition>()
    private var lastStopReason: String = ""

    val isActive: Boolean
        get() = state == GovernorState.LOCKED ||
            state == GovernorState.EVIDENCE ||
            state == GovernorState.VALIDATE

    val isStopped: Boolean get() = state == GovernorState.STOPPED

    /** IDLE/STOPPED → LOCKED. A command may not start while one is still running. */
    fun begin(): Boolean {
        if (isActive) {
            move(GovernorState.LOCKED, false, "이미 실행 중인 명령이 있습니다 (${state.name})")
            return false
        }
        lastStopReason = ""
        move(GovernorState.LOCKED, true, "명령 시작")
        return true
    }

    /** LOCKED → EVIDENCE. The decision has been written to the evidence log. */
    fun markEvidence(): Boolean {
        if (state != GovernorState.LOCKED) {
            move(GovernorState.EVIDENCE, false, "LOCKED 상태에서만 증거 기록으로 갈 수 있습니다 (현재 ${state.name})")
            return false
        }
        move(GovernorState.EVIDENCE, true, "증거 기록 완료")
        return true
    }

    /** EVIDENCE → VALIDATE. A result that did not validate must not reach the user as success. */
    fun validate(ok: Boolean): Boolean {
        if (state != GovernorState.EVIDENCE) {
            move(GovernorState.VALIDATE, false, "EVIDENCE 상태에서만 검증으로 갈 수 있습니다 (현재 ${state.name})")
            return false
        }
        move(
            GovernorState.VALIDATE,
            true,
            if (ok) "검증 통과" else "검증 실패 — 결과를 성공으로 표시하지 않음"
        )
        return ok
    }

    /** VALIDATE → IDLE, ready for the next step or command. */
    fun complete(): Boolean {
        if (state != GovernorState.VALIDATE) {
            move(GovernorState.IDLE, false, "VALIDATE 상태에서만 종료할 수 있습니다 (현재 ${state.name})")
            return false
        }
        move(GovernorState.IDLE, true, "단계 종료")
        return true
    }

    /**
     * STOP from any state. Returns true when this call changed the state
     * (a second STOP still interrupts but reports false).
     */
    fun stop(reason: String): Boolean {
        val changed = state != GovernorState.STOPPED
        val from = state
        generation++
        lastStopReason = reason
        move(GovernorState.STOPPED, true, "STOP: $reason")
        if (!changed) {
            // keep the history readable: the extra STOP is still logged
            history.add(StateTransition(from, GovernorState.STOPPED, true, "STOP(중복): $reason"))
        }
        try {
            onInterrupt?.invoke(reason)
        } catch (e: Exception) {
            // an interruption hook must never crash the caller
        }
        return changed
    }

    /** Back to IDLE without running (used after the UI handled the STOP). */
    fun reset(): Boolean {
        if (state == GovernorState.IDLE) return true
        move(GovernorState.IDLE, true, "초기화")
        return true
    }

    fun transitions(): List<StateTransition> = history.toList()

    fun stopReason(): String = lastStopReason

    /** One line for the screen: current state + how many transitions were refused. */
    fun statusLine(): String {
        val refused = history.count { !it.accepted }
        return "상태 ${state.name} · 세대 ${generation} · 전이 ${history.size}회" +
            (if (refused > 0) " · 거부 ${refused}회" else "")
    }

    private fun move(to: GovernorState, accepted: Boolean, reason: String) {
        val from = state
        history.add(StateTransition(from, to, accepted, reason))
        if (history.size > 200) history.removeAt(0)
        if (accepted) state = to
    }
}

/**
 * The spoken forms that mean STOP ("멈춰/취소/중단"). Only an exact (whitespace
 * and punctuation insensitive) match counts, so "예약 취소" or "확인" is never
 * mistaken for a STOP.
 */
object StopWords {

    private val EXACT = setOf(
        "멈춰", "멈춰줘", "멈춰요", "멈춰라", "멈춤", "멈춰주세요",
        "취소", "취소해", "취소해줘", "취소해요", "취소해주세요",
        "중단", "중단해", "중단해줘", "중단해요", "중단해주세요",
        "중지", "중지해", "중지해줘", "중지해요",
        "그만", "그만해", "그만해줘", "그만해요", "그만해주세요",
        "정지", "정지해", "정지해줘", "정지해요",
        "스톱", "스탑", "stop"
    )

    fun normalize(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace(Regex("[\\s.!?~,·…]"), "")

    fun isStop(raw: String): Boolean {
        val n = normalize(raw)
        return n.isNotEmpty() && n in EXACT
    }
}
