package com.technote.governor.step01

import java.util.Locale

/**
 * v1.0.0-integrated — the subtitle shape an AI-glasses screen needs.
 *
 * The phone screen can show a paragraph; a glasses screen cannot. The apps on
 * the S26 (Hi Rokid, Even, 글라스) show a few short, very high-contrast lines, so
 * every answer is cut to:
 *
 *   한 줄 18자 안팎 · 최대 3줄 = 한 페이지
 *
 * A longer answer becomes several pages that are shown and read in order. Pure
 * Kotlin: the wrapping, the paging and the sentences are unit-tested on the JVM.
 */
data class GlassesPage(val lines: List<String>) {
    val text: String get() = lines.joinToString("\n")
}

object GlassesFormatter {

    const val LINE_CHARS = 18
    const val PAGE_LINES = 3

    /** Wraps one answer into lines of at most [maxChars] characters. */
    fun wrap(text: String, maxChars: Int = LINE_CHARS): List<String> {
        val limit = maxChars.coerceAtLeast(4)
        val cleaned = SubtitleHud.clean(text)
        if (cleaned.isEmpty()) return emptyList()

        val lines = mutableListOf<String>()
        val current = StringBuilder()

        fun flush() {
            val line = current.toString().trim()
            if (line.isNotEmpty()) lines.add(line)
            current.setLength(0)
        }

        for (word in cleaned.split(' ')) {
            if (word.isEmpty()) continue
            if (word.length > limit) {
                // No spaces (a recogniser that dropped them) or one very long
                // word: split it so no line ever overflows the glasses width.
                flush()
                var rest = word
                while (rest.length > limit) {
                    lines.add(rest.substring(0, limit))
                    rest = rest.substring(limit)
                }
                if (rest.isNotEmpty()) current.append(rest)
                continue
            }
            when {
                current.isEmpty() -> current.append(word)
                current.length + 1 + word.length <= limit -> current.append(' ').append(word)
                else -> {
                    flush()
                    current.append(word)
                }
            }
        }
        flush()
        return lines
    }

    /** 3 lines per page, in order. */
    fun pages(text: String, maxChars: Int = LINE_CHARS, pageLines: Int = PAGE_LINES): List<GlassesPage> {
        val lines = wrap(text, maxChars)
        if (lines.isEmpty()) return emptyList()
        val perPage = pageLines.coerceAtLeast(1)
        return lines.chunked(perPage).map { GlassesPage(it) }
    }

    fun firstPage(text: String): GlassesPage? = pages(text).firstOrNull()

    /** "안경 자막 1/3" — the notification label when there is more than one page. */
    fun label(index: Int, total: Int): String =
        if (total <= 1) "안경 자막" else "안경 자막 ${index + 1}/$total"

    fun modeOnSpeech(): String =
        "안경 모드를 켰습니다. 이제 대답을 한 줄 열여덟 자, 세 줄까지 자막으로도 보냅니다."

    fun modeOffSpeech(): String = "안경 모드를 껐습니다. 화면과 음성은 그대로입니다."

    fun modeStateSpeech(on: Boolean): String =
        if (on) "안경 모드가 켜져 있습니다. 대답마다 세 줄 자막을 함께 보냅니다."
        else "안경 모드가 꺼져 있습니다. 안경 모드 켜 라고 말하면 켜집니다."

    /** True when the sentence is about glasses mode, not about opening an app. */
    fun modeCommand(raw: String): GlassesModeCommand? {
        val compact = SubtitleHud.compact(raw)
        if (compact.isEmpty()) return null
        if (!compact.contains("안경모드") && !compact.contains("글라스모드") && !compact.contains("자막모드")) {
            return null
        }
        return when {
            compact.contains("꺼") || compact.contains("끄") || compact.contains("껐") ||
                compact.contains("해제") ||
                compact.contains("오프") || compact.contains("off") -> GlassesModeCommand.OFF
            compact.contains("켜") || compact.contains("온") || compact.contains("on") -> GlassesModeCommand.ON
            else -> GlassesModeCommand.STATUS
        }
    }

    fun normalize(raw: String): String = raw.trim().lowercase(Locale.ROOT)
}

enum class GlassesModeCommand { ON, OFF, STATUS }
