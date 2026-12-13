package com.technote.governor.step01

import java.util.Locale

/**
 * v0.9.0-assistant — the spoken sentences that carry a day, decided in code.
 *
 * v0.8 could listen and answer questions, but remembering a thing, adding a job,
 * being told the next single job and saying "했어" all fell through to the small
 * language model, which cannot change a database reliably. These are the
 * sentences that must do exactly one thing every time:
 *
 *   "기억해 관리비 12월 20일"      → save to assistant.db, read it back
 *   "기억 알려줘" / "아까 뭐라고 했지" → the last 1~3 memories, short
 *   "기억 찾아줘 관리비"           → fuzzy memory search (v0.6 MemorySearch)
 *   "할 일 추가 우유 사기"          → save a task
 *   "오늘 할 일" / "다음 뭐 해야 해" → exactly ONE pending task, read out loud
 *   "완료" / "했어"                → complete the task that was just announced,
 *                                    then announce the next one
 *   "보고서 ..." / (camera photo)  → 5-line LG field report, saved and spoken
 *   "오늘 브리핑"                  → lifeos.db routines + tasks + memories
 *
 * Everything here is pure Kotlin: the parsing and the spoken text are unit
 * tested on the JVM (AssistantVoiceTest). The database work lives in
 * [AssistantSession], which only calls what this file decided.
 */
sealed class AssistantCommand {
    /** "기억해 [내용]" — store a memory. */
    data class Remember(val content: String) : AssistantCommand()
    /** "기억 알려줘" / "아까 뭐라고 했지" — read the recent memories back. */
    object Recall : AssistantCommand()
    /** "기억 찾아줘 [키워드]" — fuzzy search in saved memories. */
    data class Find(val keyword: String) : AssistantCommand()
    /** "할 일 추가 [내용]" / "해야 할 일 [내용]". */
    data class AddTask(val content: String) : AssistantCommand()
    /** "오늘 할 일" / "다음 뭐 해야 해" — announce exactly one pending task. */
    object NextTask : AssistantCommand()
    /** "완료" (content = "") or "완료 [내용]". */
    data class Done(val content: String) : AssistantCommand()
    /** "보고서 [내용]"; content = "" means "use the last photo / last report". */
    data class Report(val content: String) : AssistantCommand()
    /** "오늘 브리핑" — routines (lifeos.db) + tasks + memories in one read. */
    object Briefing : AssistantCommand()
}

object VoiceAssistant {

    // ------------------------------------------------------------- sentences
    private val RECALL_EXACT = setOf(
        "기억", "기억알려줘", "기억알려", "기억알려주세요", "기억들려줘", "기억보여줘",
        "기억뭐있어", "무슨기억", "최근기억", "마지막기억", "기억기억나",
        "아까뭐라고했지", "아까뭐라했지", "아까뭐라고", "아까그거뭐였지",
        "방금뭐라고했지", "방금뭐라했지", "아까말한거", "기억다시"
    )

    private val NEXT_EXACT = setOf(
        "할일", "오늘할일", "오늘할일뭐야", "오늘할일알려줘", "오늘할일뭐있어",
        "지금뭐해", "지금할일", "지금할일뭐야", "지금뭐해야해", "지금뭐해야돼",
        "다음뭐해야해", "다음뭐해야돼", "다음뭐해", "다음할일", "다음할일뭐야",
        "다음거뭐야", "뭐해야해", "뭐해야돼", "뭐하지", "이제뭐해",
        "할일알려줘", "할일뭐있어", "할일뭐야", "오늘뭐해야해", "다음에뭐해"
    )

    private val DONE_EXACT = setOf(
        "완료", "완료했어", "완료했어요", "끝났어", "끝났어요", "끝냈어", "다했어", "다했어요",
        "다끝났어", "했어", "했어요", "이거완료", "이거했어", "그거완료", "그거했어", "끝"
    )

    private val REMEMBER_PREFIXES = listOf(
        "기억해줘", "기억해", "기억 해줘", "기억 해", "메모해줘", "메모해", "메모 해줘", "메모 해",
        "기억 저장", "메모 저장", "기억에 저장", "메모에 저장", "기억해 둬", "기억해둬", "메모해 둬"
    )

    private val FIND_PREFIXES = listOf(
        "기억에서 찾아줘", "기억에서 찾아", "기억 찾아줘", "기억 찾아", "기억 검색해줘",
        "기억 검색", "기억검색", "기억 조회", "기억조회"
    )

    private val TASK_PREFIXES = listOf(
        "할 일 추가", "할일 추가", "할일추가", "할 일 더", "할 일 등록", "할일등록",
        "해야 할 일", "해야할일", "할 일 저장", "투두 추가", "todo 추가"
    )

    private val REPORT_WORDS = listOf("보고서", "5줄", "다섯줄", "다섯 줄", "오줄")

    private val REPORT_PREFIXES = listOf(
        "5줄 보고서", "다섯 줄 보고서", "다섯줄 보고서", "현장 보고서", "5줄로", "5줄", "다섯줄", "보고서"
    )

    /** Leading words that ask for a report but carry no content of their own. */
    private val REPORT_FILLER = listOf(
        "정리해줘", "정리해", "정리", "만들어줘", "만들어", "만들", "작성해줘", "작성해", "작성",
        "써줘", "써", "뽑아줘", "뽑아", "보여줘", "해줘", "기억해", "저장해", "저장", "뭐야"
    )

    private val BRIEFING_WORDS = listOf("브리핑", "오늘어때", "오늘요약", "요약해줘")

    // ----------------------------------------------------------------- parse
    /**
     * Returns the one meaning of a sentence, or null when it is not an assistant
     * command (an app launch, a status question, or a real question for the LLM).
     */
    fun parse(raw: String): AssistantCommand? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val c = SubtitleHud.compact(text)
        if (c.isEmpty()) return null

        parseReport(text, c)?.let { return it }
        parseFind(text, c)?.let { return it }
        if (c in RECALL_EXACT) return AssistantCommand.Recall
        if (BRIEFING_WORDS.any { c.contains(it) } && c.length <= 14) return AssistantCommand.Briefing

        rememberContent(text)?.let { return AssistantCommand.Remember(it) }

        doneContent(text, c)?.let { return AssistantCommand.Done(it) }

        taskContent(text)?.let { return it }

        if (c in NEXT_EXACT || c.removeSuffix("요") in NEXT_EXACT) return AssistantCommand.NextTask

        return null
    }

    // --------------------------------------------------------------- helpers
    /**
     * Cuts [raw] after [prefixes], ignoring the spaces the recogniser puts in
     * different places ("할 일 추가" / "할일추가"). Returns null when no prefix
     * starts the sentence, and "" when the prefix is the whole sentence.
     */
    fun cutAfterPrefix(raw: String, prefixes: List<String>): String? {
        val compact = StringBuilder()
        val rawIndex = mutableListOf<Int>()
        raw.forEachIndexed { index, ch ->
            if (ch.isLetterOrDigit()) {
                compact.append(ch.lowercaseChar())
                rawIndex.add(index)
            }
        }
        val c = compact.toString()
        if (c.isEmpty()) return null
        for (prefix in prefixes.map { SubtitleHud.compact(it) }.filter { it.isNotEmpty() }) {
            if (!c.startsWith(prefix)) continue
            if (c.length == prefix.length) return ""
            val end = rawIndex[prefix.length - 1] + 1
            return raw.substring(end).trim().trim(':', '：', ',', '.', '-', '·').trim()
        }
        return null
    }

    private fun parseReport(text: String, c: String): AssistantCommand? {
        val hasWord = REPORT_WORDS.any { c.contains(SubtitleHud.compact(it)) }
        if (!hasWord) return null
        val tail = cutAfterPrefix(text, REPORT_PREFIXES) ?: return AssistantCommand.Report("")
        val cleaned = stripReportFiller(tail)
        return AssistantCommand.Report(cleaned)
    }

    /** Drops leading "정리해줘 / 만들어 / 뽑아" so only real content is left. */
    fun stripReportFiller(tail: String): String {
        var rest = tail.trim()
        var changed = true
        while (changed && rest.isNotEmpty()) {
            changed = false
            for (word in REPORT_FILLER) {
                if (rest.startsWith(word)) {
                    rest = rest.removePrefix(word).trim().trim(':', '：', ',', '.', '-').trim()
                    changed = true
                    break
                }
            }
        }
        return rest
    }

    private fun parseFind(text: String, c: String): AssistantCommand? {
        val hasFindWord = c.contains("찾아") || c.contains("검색")
        if (!hasFindWord) return null
        val tail = cutAfterPrefix(text, FIND_PREFIXES) ?: return null
        val keyword = tail.trim()
        return if (keyword.isEmpty()) AssistantCommand.Recall else AssistantCommand.Find(keyword)
    }

    private fun rememberContent(text: String): String? {
        val tail = cutAfterPrefix(text, REMEMBER_PREFIXES) ?: return null
        return tail
    }

    /** "다 했어" → "" (the task just announced); "완료 우유 사기" → "우유 사기". */
    private fun doneContent(text: String, c: String): String? {
        if (c in DONE_EXACT) return ""
        val tail = cutAfterPrefix(text, listOf("완료", "끝냈어", "끝냈")) ?: return null
        val content = tail.trim()
        val cc = SubtitleHud.compact(content)
        if (cc.isEmpty() || cc in setOf("했어", "했어요", "했습니다", "완료", "됐어")) return ""
        if (cc.length > 24) return null
        return content
    }

    private fun taskContent(text: String): AssistantCommand? {
        val tail = cutAfterPrefix(text, TASK_PREFIXES) ?: return null
        val content = tail.trim()
        val cc = SubtitleHud.compact(content)
        val questionOnly = cc.isEmpty() ||
            cc in setOf("뭐야", "뭐있어", "뭐", "알려줘", "목록", "있어", "뭐해", "뭐하지", "뭐할까")
        if (questionOnly) return AssistantCommand.NextTask
        return AssistantCommand.AddTask(content)
    }

    /** "메모: 부품 없음" inside a report sentence → "부품 없음". */
    fun memoOf(raw: String): String {
        val m = Regex("메모\\s*[:：]?\\s*(.+)$").find(raw) ?: return ""
        return m.groupValues[1].trim().trim('"', '\'').take(200)
    }

    /** The sentence with the "메모 ..." clause removed (what to build the report from). */
    fun textWithoutMemo(raw: String): String {
        val idx = raw.indexOf("메모")
        if (idx < 0) return raw.trim()
        return raw.substring(0, idx).trim().trim(',', ':', '：', '·').trim()
    }

    // ----------------------------------------------------------- the next job
    /**
     * The single task a person should do now: the oldest one still open.
     * Ties break on id so the same list always answers the same thing.
     */
    fun frontTask(pending: List<TaskItem>): TaskItem? =
        pending.minWithOrNull(compareBy({ it.createdAt }, { it.id }))

    // ---------------------------------------------------------- spoken text
    fun rememberedSpeech(content: String): String =
        "기억했습니다: " + SubtitleHud.clip(content, 80)

    fun nothingToRememberSpeech(): String =
        "기억할 내용을 말해 주세요. 예를 들어 기억해, 관리비 12월 20일 이렇게 말하면 됩니다."

    fun recallSpeech(items: List<String>): String {
        val clean = items.map { SubtitleHud.clean(it) }.filter { it.isNotBlank() }.take(3)
        if (clean.isEmpty()) return "저장된 기억이 없습니다. 기억해 라고 말하면 저장합니다."
        return buildString {
            append("최근 기억 ").append(clean.size).append("건입니다. ")
            clean.forEachIndexed { i, line ->
                if (clean.size > 1) append(i + 1).append("번. ")
                append(SubtitleHud.clip(line, 60)).append(". ")
            }
        }.trim()
    }

    fun findSpeech(keyword: String, hits: List<String>): String {
        val clean = hits.map { SubtitleHud.clean(it) }.filter { it.isNotBlank() }.take(2)
        if (clean.isEmpty()) return "$keyword 에 대한 기억을 찾지 못했습니다. 다르게 말해 보세요."
        return "$keyword 기억 ${clean.size}건입니다. " +
            clean.joinToString(" ") { SubtitleHud.clip(it, 70) + "." }
    }

    fun taskAddedSpeech(content: String, pending: Int): String =
        "할 일 추가했습니다: " + SubtitleHud.clip(content, 70) + ". 남은 할 일 " + pending + "개."

    fun nextTaskSpeech(content: String): String =
        "지금 할 일은 " + SubtitleHud.clip(content, 80) + " 입니다. 끝났으면 완료라고 말해 주세요."

    fun noTaskSpeech(): String =
        "남은 할 일이 없습니다. 할 일을 넣으려면 할 일 추가 라고 말해 주세요."

    fun notAnnouncedSpeech(content: String): String =
        "완료할 할 일을 아직 안내하지 않았습니다. 지금 할 일은 " +
            SubtitleHud.clip(content, 80) + " 입니다. 끝났으면 완료라고 말해 주세요."

    fun taskDoneSpeech(done: String, next: String?): String {
        val head = "완료했습니다: " + SubtitleHud.clip(done, 70) + ". "
        return if (next == null) head + "남은 할 일이 없습니다."
        else head + "다음 할 일은 " + SubtitleHud.clip(next, 80) +
            " 입니다. 끝났으면 완료라고 말해 주세요."
    }

    fun taskNotFoundSpeech(what: String): String =
        "남은 할 일에서 " + SubtitleHud.clip(what, 40) + " 를 찾지 못했습니다. 오늘 할 일 이라고 하면 알려 드립니다."

    fun reportAskSpeech(): String =
        "보고서로 만들 내용을 말하거나, 카메라 라고 해서 명판을 찍어 주세요."

    fun reportSpeech(report: FiveLineReport): String =
        "5줄 보고서를 저장했습니다. 모델 " + SubtitleHud.clip(report.model, 30) +
            ", 에러와 증상은 " + SubtitleHud.clip(report.codeLine, 50) +
            ". 점검 순서는 화면 4번 줄에 있습니다."

    fun photoEmptySpeech(): String =
        "사진에서 글자를 찾지 못했습니다. 밝은 곳에서 명판을 화면 가운데에 두고 다시 찍어 주세요."

    fun cameraFailedSpeech(): String = "카메라를 열지 못했습니다. 사진 찍기를 다시 해 보세요."

    fun cameraCancelledSpeech(): String = "사진을 찍지 않았습니다. 필요하면 카메라라고 다시 말해 주세요."

    fun normalize(raw: String): String = raw.trim().lowercase(Locale.ROOT)

    // ------------------------------------------------- voice screen return
    /**
     * "음성 비서" / "피클 돌아가" — spoken where a screen can still hear (the
     * settings screen). On Android 12+ another app's screen cannot hear this at
     * all, which is why the ongoing notification exists as the real way back.
     */
    private val RETURN_EXACT = setOf(
        "음성비서", "음성비서열어", "음성비서로", "소리비서", "피클", "피클돌아가", "피클로",
        "돌아가"
    )

    fun isVoiceScreenCommand(raw: String): Boolean {
        val c = SubtitleHud.compact(raw)
        return c in RETURN_EXACT
    }
}
