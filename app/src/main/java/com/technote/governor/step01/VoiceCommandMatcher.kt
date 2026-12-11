package com.technote.governor.step01

import java.util.Locale

/**
 * v0.7 spoken-intent routing on top of the v0.1~v0.6 command routers.
 *
 * Only the *new* voice-OS intents are intercepted here. Everything else
 * returns null and keeps the existing routing untouched, so no v0.6 command is
 * taken over by voice mode (the tests pin that down).
 */
sealed class VoiceIntent {
    /** Run this canonical command through the existing command router. */
    data class Run(val command: String) : VoiceIntent()

    /** "다시 말해줘" — speak the last answer again. */
    object Repeat : VoiceIntent()

    /** "지금 뭐야" — say the current state, the last result, the next action. */
    object Status : VoiceIntent()

    /** "자막만 크게" — subtitle-only HUD for glasses / an external monitor. */
    object HudFull : VoiceIntent()

    /** "화면 원래대로" — back to the full screen. */
    object HudCompact : VoiceIntent()
}

object VoiceCommandMatcher {

    private val STATUS_FORMS = setOf(
        "지금뭐야", "지금뭐지", "지금뭐해", "지금상태", "지금상태야", "상태알려줘", "상태알려",
        "뭐하고있어", "지금어때", "상황알려줘", "통제상태", "지금무슨상태야"
    )

    private val REPEAT_FORMS = setOf(
        "다시말해줘", "다시말해", "다시말해줄래", "한번더말해줘", "한번더말해",
        "또말해줘", "다시들려줘", "다시들려", "방금뭐라고했어"
    )

    private val REREAD_FORMS = setOf(
        "다시읽어줘", "다시읽어", "한번더읽어줘", "한번더읽어"
    )

    private val BRIEFING_FORMS = setOf(
        "오늘뭐해", "오늘뭐하지", "오늘뭐할까", "오늘일정", "오늘브리핑", "브리핑해줘", "브리핑"
    )

    private val HUD_FULL_FORMS = setOf(
        "자막크게", "자막만크게", "큰글씨", "글씨크게", "글씨크게보여줘", "화면크게",
        "화면크게보여줘", "크게보여줘", "자막만보여줘", "자막만", "자막화면", "글자크게"
    )

    private val HUD_COMPACT_FORMS = setOf(
        "자막작게", "작게보여줘", "원래화면", "원래대로", "작은글씨", "전체화면으로"
    )

    fun match(raw: String): VoiceIntent? {
        val c = SubtitleHud.compact(raw)
        if (c.isEmpty() || c.length > 24) return null
        return when {
            c in STATUS_FORMS -> VoiceIntent.Status
            c in REPEAT_FORMS -> VoiceIntent.Repeat
            c in REREAD_FORMS -> VoiceIntent.Run("화면 읽어줘")
            c in BRIEFING_FORMS -> VoiceIntent.Run("오늘 브리핑해줘")
            c in HUD_FULL_FORMS -> VoiceIntent.HudFull
            c in HUD_COMPACT_FORMS -> VoiceIntent.HudCompact
            else -> null
        }
    }

    /** Canonical text the existing routers understand, for the tests and logs. */
    fun canonical(intent: VoiceIntent): String = when (intent) {
        is VoiceIntent.Run -> intent.command
        VoiceIntent.Repeat -> "다시 말해줘"
        VoiceIntent.Status -> "지금 뭐야"
        VoiceIntent.HudFull -> "자막만 크게"
        VoiceIntent.HudCompact -> "화면 원래대로"
    }

    /** Letters/digits only, lower case — Vosk emits no punctuation. */
    fun normalize(raw: String): String = raw.trim().lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
}
