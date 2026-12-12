package com.technote.governor.step01

/**
 * v0.8.0-localai — chat formatting and reply cleanup for the on-device LLM.
 *
 * Model: HyperCLOVA X SEED Text Instruct 0.5B (Q4_K_M, GGUF), NAVER's
 * Korean-first small model. Its GGUF chat template is ChatML:
 *
 *   <|im_start|>system\n{system}<|im_end|>\n
 *   <|im_start|>user\n{user}<|im_end|>\n
 *   <|im_start|>assistant\n
 *
 * The exact bytes are produced here (checked by LlmTextTest), so the model is
 * asked the way its own template asks.
 *
 * Everything is pure Kotlin: the JVM tests run the same formatting and cleanup
 * that the phone runs.
 */
object LlmText {

    const val IM_START = "<|im_start|>"
    const val IM_END = "<|im_end|>"

    /** Phrases that mean "stop", checked before anything is sent to the model. */
    val STOP_WORDS = listOf(
        "멈춰", "멈춰줘", "그만", "정지", "중지", "스톱", "stop", "멈춤"
    )

    /**
     * The persona the phone speaks with. Written for someone who cannot touch
     * the screen or read small text: short, spoken Korean, no lists, no English,
     * and an explicit line about what an offline model cannot know.
     */
    val SYSTEM_PROMPT: String = buildString {
        append("너는 이성문님의 휴대폰 안에서 인터넷 없이 돌아가는 비서다. ")
        append("이성문님은 팔을 쓸 수 없어 말로만 쓴다. ")
        append("답은 한국어 두 문장 이내로, 소리 내어 듣기 좋게 한다. ")
        append("목록과 기호는 쓰지 않는다. ")
        append("날씨, 뉴스, 인터넷 정보는 알 수 없으니 인터넷이 없어 알 수 없다고 답한다. ")
        append("모르는 것은 모른다고 한다.")
    }

    /** Today's date/time line so "오늘", "내일" questions have a real anchor. */
    fun timeContext(now: java.util.Date, locale: java.util.Locale = java.util.Locale.KOREA): String {
        val format = java.text.SimpleDateFormat("M월 d일 EEEE a h시", locale)
        return "지금은 ${format.format(now)}이다."
    }

    /** The full ChatML prompt for one turn (system + one user message + answer start). */
    fun buildPrompt(userText: String, system: String = SYSTEM_PROMPT, now: java.util.Date? = null): String {
        val sys = if (now == null) system else "$system ${timeContext(now)}"
        val user = cleanInput(userText)
        return buildString {
            append(IM_START).append("system\n").append(sys).append(IM_END).append('\n')
            append(IM_START).append("user\n").append(user).append(IM_END).append('\n')
            append(ASSISTANT_PREFIX)
        }
    }

    /** Where generation starts, exactly as the GGUF template writes it. */
    const val ASSISTANT_PREFIX = "<|im_start|>assistant\n"

    /** Speech input arrives with stray spaces and filler; keep the words, drop the noise. */
    fun cleanInput(raw: String): String = raw
        .replace(Regex("[\\r\\n\\t]+"), " ")
        .replace(Regex("\\s{2,}"), " ")
        .trim()

    /**
     * Turns whatever the model produced into something safe to read out loud:
     * drops a thinking block, chat tokens, markdown, code fences and the usual
     * "답변:" prefixes; keeps at most [maxSentences] sentences.
     */
    fun clean(raw: String, maxSentences: Int = 3, maxChars: Int = 240): String {
        var text = raw
        // Closed thinking block(s): keep only what follows the last one.
        val lastThinkEnd = text.lastIndexOf("</think>")
        if (lastThinkEnd >= 0) text = text.substring(lastThinkEnd + "</think>".length)
        text = text.replace(Regex("</?think>"), " ")
        text = text.replace(Regex("<\\|[^|>]*\\|>"), " ")
        text = text.replace(Regex("```[\\s\\S]*?```"), " ")
        text = text.replace(Regex("[`*_#>~|]+"), " ")
        text = text.replace(Regex("(?m)^\\s*[-•·]\\s*"), "")
        text = text.replace(Regex("(?m)^\\s*\\d+[.)]\\s*"), "")
        text = text.replace(Regex("\\s{2,}"), " ").trim()
        // "답변:", "대답:", "Answer:" prefixes
        text = text.replace(Regex("^(답변|대답|answer)\\s*[:：]\\s*", RegexOption.IGNORE_CASE), "")
        text = text.trim()
        if (text.isEmpty()) return ""

        val sentences = splitSentences(text)
        val kept = sentences.take(maxSentences.coerceAtLeast(1)).joinToString(" ").trim()
        return clipAt(kept.ifEmpty { text }, maxChars)
    }

    /** Sentence split on Korean/English terminators, keeping the terminator. */
    fun splitSentences(text: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        for (ch in text) {
            current.append(ch)
            if (ch == '.' || ch == '!' || ch == '?' || ch == '。' || ch == '？' || ch == '！' ||
                ch == '\n'
            ) {
                val s = current.toString().replace(Regex("\\s+"), " ").trim()
                if (s.isNotEmpty()) out.add(s)
                current.setLength(0)
            }
        }
        val tail = current.toString().replace(Regex("\\s+"), " ").trim()
        if (tail.isNotEmpty()) out.add(tail)
        return out
    }

    private fun clipAt(text: String, max: Int): String {
        if (max <= 0 || text.length <= max) return text
        val cut = text.take(max)
        val lastEnd = cut.lastIndexOfAny(charArrayOf('.', '!', '?', '다', '요'))
        if (lastEnd >= max / 2) return cut.substring(0, lastEnd + 1).trim()
        return cut.trim() + "…"
    }

    /** What TTS reads: the cleaned answer, cut to a length the user can follow. */
    fun speakable(raw: String, maxChars: Int = 180): String =
        clean(raw, maxSentences = 2, maxChars = maxChars)

    /** True when the heard text is a stop command (whole phrase, not a substring). */
    fun isStopCommand(heard: String): Boolean {
        val compact = SubtitleHud.compact(heard)
        if (compact.isEmpty()) return false
        return STOP_WORDS.any { word ->
            val w = SubtitleHud.compact(word)
            w.isNotEmpty() && (compact == w || compact == w + "줘" || compact.startsWith(w) && compact.length <= w.length + 4)
        }
    }
}
