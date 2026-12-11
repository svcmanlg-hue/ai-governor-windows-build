package com.technote.governor.step01

import java.util.Locale

/**
 * The big high-contrast card that mirrors what the app is doing. It is the same
 * information on the phone screen and on an external monitor / XREAL glasses,
 * so every line is short, plain Korean and readable at arm's length:
 *
 *   방금 들은 말  →  실행 결과  →  다음 할 일 1개
 *
 * Pure Kotlin: the formatting rules are unit-tested on the JVM.
 */
data class HudCard(
    val heard: String,
    val result: String,
    val nextAction: String
)

object SubtitleHud {

    const val MAX_HEARD = 90
    const val MAX_TITLE = 40
    const val MAX_RESULT = 200
    const val MAX_NEXT = 70

    private val DEFAULT_HINT =
        "말해보세요: 화면 읽어줘 · 오늘 뭐해 · 사진 읽어줘 · 지금 뭐야"

    /** One line, no stray newlines/tabs, collapsed spaces. */
    fun clean(text: String): String = text
        .replace(Regex("[\\r\\n\\t\\u000B\\u000C]+"), " ")
        .replace(Regex("\\s{2,}"), " ")
        .trim()

    /** Collapse to one line and cut at [max] characters with an ellipsis. */
    fun clip(text: String, max: Int): String {
        val c = clean(text)
        if (max <= 0) return ""
        if (c.length <= max) return c
        if (max == 1) return "…"
        return c.take(max - 1) + "…"
    }

    fun defaultNextHint(): String = DEFAULT_HINT

    /** The three card lines, already clipped for a big-font display. */
    fun card(heard: String, resultTitle: String, result: String, nextAction: String): HudCard {
        val title = clip(resultTitle, MAX_TITLE)
        val body = clip(result, MAX_RESULT)
        val resultLine = when {
            title.isBlank() && body.isBlank() -> "—"
            title.isBlank() -> body
            body.isBlank() -> title
            // The title is usually the first line of the body; do not print it twice.
            body.startsWith(title) || title.startsWith(body) -> if (body.length >= title.length) body else title
            else -> "$title — $body"
        }
        return HudCard(
            heard = clip(heard, MAX_HEARD).ifBlank { "—" },
            result = resultLine,
            nextAction = clip(nextAction, MAX_NEXT).ifBlank { DEFAULT_HINT }
        )
    }

    /**
     * Exactly one next thing to do, chosen from what the device already knows:
     * an open task first, then a routine that is not done today, else a hint.
     */
    fun nextAction(
        pendingTasks: List<String>,
        remainingRoutines: List<String>,
        lastSpoken: String = ""
    ): String {
        val task = pendingTasks.map { clean(it) }.firstOrNull { it.isNotBlank() }
        if (task != null) return clip("할 일: $task — \"완료\"라고 말하세요", MAX_NEXT)
        val routine = remainingRoutines.map { clean(it) }.firstOrNull { it.isNotBlank() }
        if (routine != null) {
            return clip("루틴: $routine — \"$routine 루틴 완료\"라고 말하세요", MAX_NEXT)
        }
        val spoken = clean(lastSpoken)
        if (spoken.isNotBlank()) return clip(spoken, MAX_NEXT)
        return DEFAULT_HINT
    }

    /** Status line: ● 대기 · 폰 내장 Vosk (or 구글 음성인식 폴백). */
    fun statusLine(phase: VoicePhase, engine: String): String {
        val dot = when (phase) {
            VoicePhase.LISTENING -> "🟢"
            VoicePhase.RUNNING -> "🟡"
            VoicePhase.DONE -> "🔵"
            VoicePhase.STOPPED -> "🔴"
            VoicePhase.IDLE -> "⚪"
        }
        val engineText = clean(engine).ifBlank { "음성 엔진 확인 중" }
        return "$dot ${phase.label} · $engineText"
    }

    /** What "지금 뭐야" says out loud. */
    fun statusSpoken(phase: VoicePhase, heard: String, resultTitle: String, nextAction: String): String =
        buildString {
            append("지금은 ").append(phase.label).append(" 상태입니다. ")
            if (heard.isNotBlank()) append("방금 들은 말은 ").append(clip(heard, 60)).append(" 입니다. ")
            if (resultTitle.isNotBlank()) append("마지막 결과는 ").append(clip(resultTitle, 40)).append(" 입니다. ")
            append("다음 할 일은 ").append(clip(nextAction, SubtitleHud.MAX_NEXT)).append(".")
        }

    /** Lower-case letters/digits only — the same normalisation the parsers use. */
    fun compact(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
}
