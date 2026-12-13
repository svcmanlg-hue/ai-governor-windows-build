package com.technote.governor.step01

import java.util.Locale

/**
 * v1.0.0-integrated — "노트에 저장" / "삼성 노트 정리" / "노트로 보내".
 *
 * The person speaks a result (a 5-line report, a translation, an answer) and it
 * must land in a note without him typing or copying anything. The sentence is
 * decided here in code; [NoteBridge] only carries out the hand-over to the
 * Samsung Notes app (or, when that app is not on the phone, the normal share
 * sheet).
 *
 * Grammar that must work (fixed by IntegratedV100Test):
 *
 *   "노트 저장 관리비 12월 20일"      → content = "관리비 12월 20일"
 *   "삼성 노트 저장 냉장고 Er FF"     → content = "냉장고 Er FF"
 *   "노트에 저장"                    → content = "" (the last answer / report)
 *   "노트로 보내" / "삼성 노트 정리"   → content = "" (the last answer / report)
 *   "보고서 노트에 저장"              → content = "" (the last report)
 *   "노트 열어"                      → null (that is an app launch)
 *   "노트북 사야 해"                  → null (a task, not a note)
 */
sealed class NoteCommand {
    /** content = "" means "whatever was just answered or reported". */
    data class Save(val content: String) : NoteCommand()
}

object NoteCommandParser {

    private val NOTE_WORDS = listOf("노트", "note")

    /** Words that make a note sentence an action rather than a name. */
    private val VERBS = listOf(
        "저장", "보내", "보관", "넣어", "담아", "기록", "정리", "옮겨", "써줘", "써"
    )

    /** "노트 열어" / "삼성 노트 켜줘" are launches, handled by the app router. */
    private val LAUNCH_WORDS = listOf(
        "열어", "켜줘", "켜", "실행", "띄워", "보여줘", "가자", "시작"
    )

    /**
     * Words before "노트" that name the thing being saved, not content itself:
     * "삼성 노트", "보고서 노트에 저장", "방금 거 노트에".
     */
    private val BEFORE_FILLER = setOf(
        "삼성", "삼성노트", "내", "우리", "이거", "그거", "그것", "방금", "방금거", "아까",
        "마지막", "마지막거", "보고서", "5줄보고서", "다섯줄보고서", "오줄보고서",
        "요약", "번역", "읽은", "글자", "결과", "대답", "답", "이", "그", "저"
    )

    private val PARTICLES = listOf("에는", "에다", "으로", "로", "에", "도", "는", "를", "을")

    /** Questions about notes must stay questions for the local AI. */
    private val QUESTION_WORDS = listOf(
        "알려줘", "알려", "뭐야", "무슨", "어떻게", "어떡해", "방법", "왜", "어디"
    )

    fun parse(raw: String): NoteCommand.Save? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val compact = SubtitleHud.compact(text)
        if (compact.isEmpty()) return null

        val noteWord = NOTE_WORDS.firstOrNull { word ->
            compact.contains(SubtitleHud.compact(word))
        } ?: return null

        val verb = VERBS.firstOrNull { compact.contains(SubtitleHud.compact(it)) } ?: return null

        // A question about notes is not a note being saved.
        if (QUESTION_WORDS.any { compact.endsWith(SubtitleHud.compact(it)) }) return null

        // "노트 열어" carries the note word but is an app launch: leave it to
        // the app router so the notes app really opens.
        val isLaunch = LAUNCH_WORDS.any { compact.endsWith(SubtitleHud.compact(it)) }
        if (isLaunch && verb != "저장") return null

        val lowered = text.lowercase(Locale.ROOT)
        val index = if (noteWord == "note") {
            lowered.indexOf("note")
        } else {
            text.indexOf(noteWord)
        }
        if (index < 0) return null

        val before = text.substring(0, index).trim().trim(':', ',', '·', '-', '：').trim()
        var after = text.substring(index + noteWord.length)

        // Drop the particle right after the word ("노트에", "노트로").
        after = after.trimStart()
        for (particle in PARTICLES) {
            if (after.startsWith(particle)) {
                after = after.removePrefix(particle)
                break
            }
        }
        // Drop the verb(s) around what is left ("노트에 저장 관리비" / "… 보내줘").
        after = stripVerbs(after)

        val contentTail = after.trim().trim(':', ',', '·', '-', '：').trim()
        val headText = if (SubtitleHud.compact(before) in BEFORE_FILLER) "" else before
        val content = listOf(headText, contentTail)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
            .trim('"', '\'')

        return NoteCommand.Save(content.take(4000))
    }

    /** Removes leading/trailing save verbs without touching the words between. */
    private fun stripVerbs(text: String): String {
        var rest = text.trim()
        var changed = true
        var guard = 0
        while (changed && rest.isNotEmpty() && guard++ < 12) {
            changed = false
            val compact = SubtitleHud.compact(rest)
            for (verb in VERBS) {
                val v = SubtitleHud.compact(verb)
                if (v.isEmpty()) continue
                // leading verb: "저장 관리비 …" / "저장해줘 관리비 …"
                if (compact.startsWith(v)) {
                    rest = rest.trimStart()
                    var cut = 0
                    var consumed = 0
                    while (cut < rest.length && consumed < v.length) {
                        val ch = rest[cut]
                        if (ch.isLetterOrDigit()) consumed++
                        cut++
                    }
                    rest = rest.substring(cut)
                    rest = rest.removePrefix("해줘").removePrefix("해").removePrefix("줘")
                    rest = rest.trim().trim(':', ',', '·', '-').trim()
                    changed = true
                    break
                }
                // trailing verb: "… 관리비 저장" / "… 보내줘"
                if (compact.endsWith(v)) {
                    var end = rest.length
                    var consumed = 0
                    while (end > 0 && consumed < v.length) {
                        end--
                        if (rest[end].isLetterOrDigit()) consumed++
                    }
                    var head = rest.substring(0, end)
                    for (tail in listOf("해줘", "해", "줘", "해 주세요", "주세요")) {
                        head = head.removeSuffix(tail)
                    }
                    rest = head.trim().trim(':', ',', '·', '-').trim()
                    changed = true
                    break
                }
            }
        }
        return rest
    }
}

/**
 * Pure text rules for the note hand-over: what goes into the note, the one-line
 * title read back, and what is said afterwards. The wording is deliberately
 * about the hand-over (what actually happened), not about a save the app cannot
 * confirm.
 */
object NoteText {

    const val SAMSUNG_NOTES_PACKAGE = "com.samsung.android.app.notes"

    /** content → body: spoken content first, then the last answer, then the last report. */
    fun bodyFor(content: String, lastAnswer: String, lastReport: String): String {
        val explicit = content.trim()
        if (explicit.isNotBlank()) return explicit
        val answer = lastAnswer.trim()
        if (answer.isNotBlank()) return answer
        return lastReport.trim()
    }

    /** The first meaningful line, for a short spoken confirmation. */
    fun title(body: String, max: Int = 28): String {
        val first = body.lineSequence()
            .map { SubtitleHud.clean(it) }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
        return SubtitleHud.clip(first, max)
    }

    fun sentToSamsungNotesSpeech(body: String): String =
        "삼성 노트로 넘겼습니다. 첫 줄은 " + title(body, 24) + " 입니다. " +
            "노트 화면에서 저장만 눌러 주세요."

    fun sentToShareSheetSpeech(body: String): String =
        "삼성 노트가 없어서 공유 화면을 열었습니다. 목록에서 노트를 골라 주세요. 첫 줄은 " +
            title(body, 24) + " 입니다."

    fun sentToNoteAppSpeech(body: String): String =
        "노트 앱으로 넘겼습니다. 첫 줄은 " + title(body, 24) + " 입니다. 저장만 눌러 주세요."

    fun failedSpeech(): String =
        "노트로 보내지 못했습니다. 화면에 남은 글자를 그대로 두었습니다. 다시 말해 주세요."

    fun askSpeech(): String =
        "노트에 보낼 내용이 없습니다. 보고서나 번역을 먼저 만들거나, 노트 저장 이라고 하고 내용을 말해 주세요."

    fun savedBodySpeech(count: Int): String = if (count > 0) "기억에도 $count 건 저장했습니다." else ""
}
