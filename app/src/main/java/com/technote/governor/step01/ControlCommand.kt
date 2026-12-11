package com.technote.governor.step01

import java.util.Locale

/**
 * v0.4 accessibility control commands:
 *  - read the current screen out loud ("화면 읽어줘")
 *  - press a button/text on screen ("확인 눌러줘")
 *  - scroll down / up ("아래로 내려줘" / "위로 올려줘")
 *  - back / home ("뒤로 가기" / "홈으로")
 *
 * Pure Kotlin: compiled into the APK and also run by a desktop JVM check
 * (tools/ControlCheck.kt), so the spoken forms are verified without a phone.
 * The commands only *describe* an intent; whether it may touch the screen is
 * decided by [ControlPolicy] and, at run time, by the accessibility service.
 */
sealed class ControlCommand {
    object ReadScreen : ControlCommand()
    data class Click(val target: String) : ControlCommand()
    object ScrollDown : ControlCommand()
    object ScrollUp : ControlCommand()
    object Back : ControlCommand()
    object Home : ControlCommand()
}

object ControlCommandParser {

    private val READ_FORMS = listOf(
        "화면읽어줘", "화면읽어", "화면읽기", "화면읽어서들려줘", "화면읽어줄래",
        "화면내용읽어줘", "화면내용읽어", "화면내용", "지금화면읽어줘", "지금화면읽어",
        "읽어줘", "읽어", "읽어서들려줘", "화면보고읽어줘"
    )

    private val SCROLL_DOWN_FORMS = listOf(
        "아래로내려줘", "아래로내려", "아래내려줘", "아래내려", "아래로스크롤",
        "스크롤내려줘", "스크롤내려", "화면내려줘", "화면내려", "밑으로내려줘", "밑으로내려",
        "다음화면으로", "다음화면", "아래로가줘", "아래로"
    )

    private val SCROLL_UP_FORMS = listOf(
        "위로올려줘", "위로올려", "위로스크롤", "스크롤올려줘", "스크롤올려",
        "화면올려줘", "화면올려", "위로가줘", "위로"
    )

    private val BACK_FORMS = listOf(
        "뒤로가기", "뒤로가줘", "뒤로", "이전화면", "이전화면으로", "이전으로", "뒤로돌아가", "back"
    )

    private val HOME_FORMS = listOf(
        "홈으로", "홈화면", "홈화면으로", "홈화면으로가줘", "홈으로가줘", "홈", "바탕화면", "홈버튼", "home", "홈스크린"
    )

    /** Words that mean the request is about a photo/OCR, not the live screen. */
    private val PHOTO_WORDS = listOf("사진", "글자", "카메라", "갤러리", "앨범", "이미지", "ocr")

    /** Existing brain / field prefixes: never steal these. */
    private val OTHER_PREFIXES = listOf(
        "할일", "기억", "메모", "완료", "다했어", "백업", "오늘요약", "요약", "도움말"
    )

    private val CLICK_SUFFIXES = listOf(
        "눌러주세요", "눌러줘", "눌러", "클릭해줘", "클릭해", "클릭",
        "탭해줘", "탭해", "탭", "터치해줘", "터치해", "터치",
        "선택해줘", "선택해", "press", "click", "tap"
    )

    private val CLICK_NOISE_PREFIX = listOf("화면에서", "여기", "저기", "그", "이", "좀", "빨리", "제발")
    private val CLICK_NOISE_SUFFIX = listOf("버튼", "메뉴", "아이콘")

    /**
     * Returns the control command, or null when the sentence belongs to another
     * part of the app (app launch, brain, OCR, ...).
     */
    fun parse(raw: String): ControlCommand? {
        val compact = compactOf(raw)
        if (compact.isEmpty() || compact.length > 40) return null
        if (OTHER_PREFIXES.any { compact.startsWith(it) }) return null

        // click is checked before the fixed forms: "뒤로 버튼 눌러줘" is a click.
        clickTarget(compact)?.let { return ControlCommand.Click(it) }

        if (PHOTO_WORDS.any { compact.contains(it) }) return null

        if (READ_FORMS.any { compact == it }) return ControlCommand.ReadScreen
        if (BACK_FORMS.any { compact == it }) return ControlCommand.Back
        if (HOME_FORMS.any { compact == it }) return ControlCommand.Home
        if (SCROLL_DOWN_FORMS.any { compact == it }) return ControlCommand.ScrollDown
        if (SCROLL_UP_FORMS.any { compact == it }) return ControlCommand.ScrollUp
        return null
    }

    fun isControl(raw: String): Boolean = parse(raw) != null

    /** "확인 눌러줘" → "확인". null when the sentence is not a press request. */
    fun clickTarget(compactRaw: String): String? {
        val compact = compactOf(compactRaw)
        val suffix = CLICK_SUFFIXES.sortedByDescending { it.length }
            .firstOrNull { compact.endsWith(it) && compact.length > it.length }
            ?: return null
        var target = compact.dropLast(suffix.length)
        // "유튜브에서 확인 눌러줘" → last "에서" separates the app from the target
        val at = target.lastIndexOf("에서")
        if (at >= 0 && at + 2 < target.length) target = target.substring(at + 2)
        for (noise in CLICK_NOISE_PREFIX) if (target.startsWith(noise) && target.length > noise.length + 1) {
            target = target.substring(noise.length)
            break
        }
        for (noise in CLICK_NOISE_SUFFIX) if (target.endsWith(noise) && target.length > noise.length + 1) {
            target = target.dropLast(noise.length)
            break
        }
        if (target.length < 1 || target.length > 30) return null
        return target
    }

    fun compactOf(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), "")
}

/**
 * "유튜브 열어 그리고 화면 읽어줘" — one spoken sentence, several steps.
 * The app launches first, then the next step runs after the screen changed.
 * Pure Kotlin so the split rule is checked on a desktop JVM.
 */
object CommandChain {

    private val CONNECTORS = listOf(
        "그리고", "그담에", "그러고", "그다음에", "그다음", "한다음에", "한다음", "하고나서", "한후에"
    )

    /**
     * v0.6: verb endings end a step while staying inside it,
     * e.g. "사진 읽고 / 5줄 정리해서 기억해". A connector must be a whole word,
     * so "보고서" or "확인하고" is never split.
     */
    private val VERB_ENDINGS = listOf(
        "읽고", "읽은", "열고", "켜고", "찍고", "찾고", "누르고", "고르고",
        "내리고", "올리고", "저장하고", "기억하고", "요약하고"
    )

    private val VERB_SPLIT = Regex(
        "(?:^|\\s)(" + VERB_ENDINGS.joinToString("|") + ")(?=\\s|$)"
    )

    const val MAX_STEPS = 8

    fun split(raw: String): List<String> {
        var text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val parts = mutableListOf<String>()
        var guard = 0
        while (guard++ < MAX_STEPS) {
            val hit = splitAtConnector(text) ?: splitAtVerbEnding(text) ?: break
            val head = hit.first.trim().trim(',', '/', '·')
            val tail = hit.second.trim().trim(',', '/', '·')
            if (head.length < 2 || tail.length < 2) break
            parts.add(head)
            text = tail
        }
        parts.add(text.trim().trim(',', '/', '·'))
        return parts.filter { it.length >= 2 }.take(MAX_STEPS)
    }

    private fun splitAtConnector(text: String): Pair<String, String>? {
        val hit = CONNECTORS
            .mapNotNull { c -> text.indexOf(c, ignoreCase = true).let { i -> if (i > 0) c to i else null } }
            .minByOrNull { it.second } ?: return null
        return text.substring(0, hit.second) to text.substring(hit.second + hit.first.length)
    }

    private fun splitAtVerbEnding(text: String): Pair<String, String>? {
        val m = VERB_SPLIT.find(text) ?: return null
        val end = m.range.last + 1
        return text.substring(0, end) to text.substring(end)
    }
}
