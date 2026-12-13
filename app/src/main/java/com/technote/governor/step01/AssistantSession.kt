package com.technote.governor.step01

import android.content.Context

/**
 * v0.9.0-assistant — the database half of the spoken assistant.
 *
 * [VoiceAssistant] decides what a sentence means; this class carries it out on
 * the two databases the app already had (no new database is created):
 *
 *   assistant.db  — 기억 / 할 일        (v0.3 LocalBrain, reused as is)
 *   lifeos.db     — 루틴 / 오늘 브리핑   (v0.6 LifeAssistantEngine, reused as is)
 *   evidence.db   — what was said and what happened (v0.5 hash chain)
 *
 * The rule for "완료" is deliberately narrow: it completes only the task that was
 * just read out loud. A voice assistant that marks *some* task done is worse
 * than one that asks again, because the person cannot see which row moved.
 */
class AssistantSession(context: Context) {

    private val appContext: Context = context.applicationContext
    private val brain = LocalBrain(appContext)
    private val life = LifeAssistantEngine(appContext)
    private val evidence = EvidenceLogger(appContext)

    /** The task id that was last announced out loud; "완료" applies to this one. */
    var currentTaskId: Long? = null
        private set

    /** Last OCR text from the camera button, used by a later "보고서". */
    var lastOcrText: String = ""
        private set

    /** Last 5-line report built, so "보고서 보여줘" needs no new photo. */
    var lastReport: FiveLineReport? = null
        private set

    // ------------------------------------------------------------------ entry
    fun handle(cmd: AssistantCommand): BrainResult = try {
        when (cmd) {
            is AssistantCommand.Remember -> remember(cmd.content)
            AssistantCommand.Recall -> recall()
            is AssistantCommand.Find -> find(cmd.keyword)
            is AssistantCommand.AddTask -> addTask(cmd.content)
            AssistantCommand.NextTask -> nextTask()
            is AssistantCommand.Done -> done(cmd.content)
            is AssistantCommand.Report -> report(cmd.content)
            AssistantCommand.Briefing -> briefing()
        }
    } catch (t: Throwable) {
        failure(t)
    }

    // -------------------------------------------------------------- memories
    private fun remember(contentRaw: String): BrainResult {
        val content = contentRaw.trim()
        if (content.isEmpty()) {
            return BrainResult(
                "MEMORY_ADD",
                "기억 — 내용을 말해 주세요",
                "기억할 내용이 비어 있습니다.\n\n예: \"기억해 3층 관리비 12월 20일 납부\"",
                VoiceAssistant.nothingToRememberSpeech()
            )
        }
        val id = brain.addMemoryText(content, "기억")
            ?: return failure(IllegalStateException("memory insert failed"))
        log("ASSIST", "기억해 $content", "ALLOW", "memory id=$id")
        val body = buildString {
            append("기억했습니다.\n\n").append(content).append("\n\n")
            append("저장된 기억: ").append(brain.memoryCount()).append("건\n")
            append("저장 위치: 기기 내부 assistant.db (오프라인)\n\n")
            append("확인하려면: \"기억 알려줘\"")
        }
        return BrainResult(
            "MEMORY_ADD",
            "기억 저장 — " + SubtitleHud.clip(content, 24),
            body,
            VoiceAssistant.rememberedSpeech(content)
        )
    }

    private fun recall(): BrainResult {
        val items = brain.recentMemories(3)
        val body = if (items.isEmpty()) {
            "저장된 기억이 없습니다.\n\n예: \"기억해 3층 관리비 12월 20일 납부\""
        } else {
            buildString {
                append("최근 기억 ").append(items.size).append("건 (전체 ")
                append(brain.memoryCount()).append("건)\n\n")
                items.forEach { m ->
                    append("· [").append(m.kind).append("] ")
                    append(SubtitleHud.clip(m.content, 90)).append('\n')
                }
                append("\n더 찾으려면: \"기억 찾아줘 <단어>\"")
            }
        }
        log("ASSIST", "기억 알려줘", "ALLOW", "recent ${items.size}")
        return BrainResult(
            if (items.isEmpty()) "MEMORY_LIST" else "MEMORY_RECENT",
            if (items.isEmpty()) "저장된 기억이 없습니다" else "최근 기억 ${items.size}건",
            body,
            VoiceAssistant.recallSpeech(items.map { it.content })
        )
    }

    private fun find(keywordRaw: String): BrainResult {
        val keyword = keywordRaw.trim()
        if (keyword.isEmpty()) return recall()
        val hits = brain.searchMemories(keyword, 3)
        val body = if (hits.isEmpty()) {
            "\"$keyword\" 기억을 찾지 못했습니다.\n\n· 비슷한 다른 단어로 시도해 보세요\n· \"기억 알려줘\"로 최근 기억을 볼 수 있습니다"
        } else {
            buildString {
                append("\"").append(keyword).append("\" 검색 — ").append(hits.size).append("건\n\n")
                hits.forEach { m ->
                    append("· [").append(m.kind).append("] ")
                    append(SubtitleHud.clip(m.content, 120)).append('\n')
                }
                append("\n※ 부분일치·동의어·유사 철자까지 찾습니다.")
            }
        }
        log("ASSIST", "기억 찾아줘 $keyword", if (hits.isEmpty()) "FAIL" else "ALLOW", "hits ${hits.size}")
        return BrainResult(
            "MEMORY_FIND",
            "\"$keyword\" 기억 ${hits.size}건",
            body,
            VoiceAssistant.findSpeech(keyword, hits.map { it.content })
        )
    }

    // ----------------------------------------------------------------- tasks
    private fun addTask(contentRaw: String): BrainResult {
        val content = contentRaw.trim()
        if (content.isEmpty()) {
            return BrainResult(
                "TASK_ADD",
                "할 일 — 내용을 말해 주세요",
                "할 일 내용이 비어 있습니다.\n\n예: \"할 일 추가 우면동 3층 관리비 확인\"",
                "할 일 내용을 말해 주세요. 예를 들어, 할 일 추가, 우유 사기."
            )
        }
        val id = brain.addTaskText(content)
            ?: return failure(IllegalStateException("task insert failed"))
        val pending = brain.pendingTaskCount()
        log("ASSIST", "할 일 추가 $content", "ALLOW", "task id=$id · 남은 $pending")
        val body = buildString {
            append("할 일을 저장했습니다.\n\n").append(content).append("\n\n")
            append("남은 할 일: ").append(pending).append("개\n")
            append("저장 위치: 기기 내부 assistant.db (오프라인)\n\n")
            append("지금 할 일을 들으려면: \"오늘 할 일\"")
        }
        return BrainResult(
            "TASK_ADD",
            "할 일 추가 — " + SubtitleHud.clip(content, 24),
            body,
            VoiceAssistant.taskAddedSpeech(content, pending)
        )
    }

    private fun nextTask(): BrainResult {
        val pending = brain.pendingTasks()
        val front = VoiceAssistant.frontTask(pending)
        if (front == null) {
            currentTaskId = null
            log("ASSIST", "오늘 할 일", "ALLOW", "pending 0")
            return BrainResult(
                "TASK_NEXT",
                "남은 할 일 없음",
                "남은 할 일이 없습니다.\n\n추가하려면: \"할 일 추가 우유 사기\"",
                VoiceAssistant.noTaskSpeech()
            )
        }
        currentTaskId = front.id
        log("ASSIST", "오늘 할 일", "ALLOW", "task id=${front.id} · 남은 ${pending.size}")
        val body = buildString {
            append("● 지금 할 일\n\n").append(front.content).append("\n\n")
            append("남은 할 일: ").append(pending.size).append("개\n\n")
            append("끝났으면 \"완료\"라고 말하세요. 다음 할 일을 이어서 알려 드립니다.")
        }
        return BrainResult(
            "TASK_NEXT",
            "지금 할 일 — " + SubtitleHud.clip(front.content, 30),
            body,
            VoiceAssistant.nextTaskSpeech(front.content)
        )
    }

    private fun done(contentRaw: String): BrainResult {
        val content = contentRaw.trim()
        val pending = brain.pendingTasks()
        if (pending.isEmpty()) {
            currentTaskId = null
            log("ASSIST", "완료", "ALLOW", "pending 0")
            return BrainResult(
                "TASK_DONE",
                "완료할 할 일 없음",
                "남은 할 일이 없습니다.\n\n추가하려면: \"할 일 추가 우유 사기\"",
                "완료할 할 일이 없습니다. 할 일을 넣으려면 할 일 추가 라고 말해 주세요."
            )
        }

        val target: TaskItem? = if (content.isEmpty()) {
            pending.firstOrNull { it.id == currentTaskId }
        } else {
            val key = MemorySearch.normalize(content)
            pending.firstOrNull { MemorySearch.normalize(it.content) == key }
                ?: pending.firstOrNull {
                    val c = MemorySearch.normalize(it.content)
                    key.isNotEmpty() && (c.contains(key) || key.contains(c))
                }
        }

        if (target == null) {
            if (content.isEmpty()) {
                // Nothing was announced yet: read the next one instead of
                // guessing which row to mark done.
                val front = VoiceAssistant.frontTask(pending)!!
                currentTaskId = front.id
                log("ASSIST", "완료", "BLOCK", "안내 전 완료 요청 — task id=${front.id} 안내만 함")
                return BrainResult(
                    "TASK_NEXT",
                    "지금 할 일 — " + SubtitleHud.clip(front.content, 30),
                    "● 지금 할 일\n\n" + front.content + "\n\n남은 할 일: " + pending.size +
                        "개\n\n끝났으면 \"완료\"라고 말하세요.",
                    VoiceAssistant.notAnnouncedSpeech(front.content)
                )
            }
            log("ASSIST", "완료 $content", "FAIL", "일치하는 할 일 없음")
            return BrainResult(
                "TASK_DONE",
                "일치하는 할 일 없음",
                "남은 할 일에서 \"$content\"를 찾지 못했습니다.\n\n\"오늘 할 일\"이라고 하면 지금 할 일을 알려 드립니다.",
                VoiceAssistant.taskNotFoundSpeech(content)
            )
        }

        if (!brain.completeTaskById(target.id)) {
            return failure(IllegalStateException("task update failed"))
        }
        if (currentTaskId == target.id) currentTaskId = null
        val left = brain.pendingTasks()
        val next = VoiceAssistant.frontTask(left)
        if (next != null) currentTaskId = next.id
        log("ASSIST", "완료 ${target.content}", "ALLOW", "task id=${target.id} 완료 · 남은 ${left.size}")

        val body = buildString {
            append("✔ 완료: ").append(target.content).append("\n\n")
            append("남은 할 일: ").append(left.size).append("개\n")
            if (next != null) {
                append("\n● 다음 할 일\n").append(next.content)
                append("\n\n끝났으면 \"완료\"라고 말하세요.")
            } else {
                append("\n남은 할 일이 없습니다. 오늘 몫은 다 끝났습니다.")
            }
        }
        return BrainResult(
            "TASK_DONE",
            "완료 — " + SubtitleHud.clip(target.content, 28),
            body,
            VoiceAssistant.taskDoneSpeech(target.content, next?.content)
        )
    }

    // -------------------------------------------------------- 5-line report
    private fun report(contentRaw: String): BrainResult {
        val raw = contentRaw.trim()
        val memo = VoiceAssistant.memoOf(raw)
        val textPart = VoiceAssistant.stripReportFiller(VoiceAssistant.textWithoutMemo(raw))

        val source = when {
            textPart.isNotBlank() -> textPart
            lastOcrText.isNotBlank() -> lastOcrText
            lastReport != null && memo.isBlank() -> return showLastReport()
            else -> ""
        }
        if (source.isBlank() && memo.isBlank()) {
            return BrainResult(
                "FIELD_REPORT",
                "보고서 — 내용이 필요합니다",
                "5줄 보고서로 만들 내용이 없습니다.\n\n· \"보고서 냉장고 Er FF 팬 소음\"처럼 내용을 말하거나\n· 화면의 카메라를 눌러 명판·표시부를 찍어 주세요.",
                VoiceAssistant.reportAskSpeech()
            )
        }
        return buildAndSave(source, memo, hasPhoto = false)
    }

    private fun showLastReport(): BrainResult {
        val report = lastReport ?: return BrainResult(
            "FIELD_REPORT",
            "보고서 없음",
            "아직 만든 보고서가 없습니다.",
            VoiceAssistant.reportAskSpeech()
        )
        return BrainResult(
            "FIELD_REPORT",
            report.headline,
            report.text + "\n\n(마지막으로 만든 보고서)",
            VoiceAssistant.reportSpeech(report)
        )
    }

    /** v1.0: the camera text is kept for a later "파파고로 보내" / "노트에 저장". */
    fun rememberOcrText(ocrText: String) {
        lastOcrText = OcrText.forMemory(ocrText)
    }

    /** Camera path: Korean OCR text in, saved 5-line report out. */
    fun onCameraText(ocrText: String): BrainResult {
        val cleaned = OcrText.forMemory(ocrText)
        lastOcrText = cleaned
        val summary = OcrText.summarize(ocrText)
        if (summary.empty) {
            log("OCR", "카메라 사진 글자 읽기", "FAIL", "글자 0줄")
            return BrainResult(
                "OCR",
                "글자를 찾지 못했습니다",
                "사진에서 읽을 수 있는 글자가 없습니다.\n\n· 명판·표시부를 화면 가운데 크게\n· 그림자·반사 피하기\n· 다시 찍으려면 \"카메라\"",
                VoiceAssistant.photoEmptySpeech()
            )
        }
        val built = buildAndSave(cleaned, "", hasPhoto = true)
        log("OCR", "카메라 사진 글자 읽기", "ALLOW", "줄 ${summary.lineCount} · 자 ${summary.charCount}")
        return built.copy(
            kind = "FIELD_PHOTO_REPORT",
            headline = "사진 ${summary.lineCount}줄 → " + built.headline,
            body = "사진에서 읽은 글자 ${summary.lineCount}줄\n\n" + built.body,
            spoken = built.spoken
        )
    }

    private fun buildAndSave(source: String, memo: String, hasPhoto: Boolean): BrainResult {
        val report = TechNoteFieldEngine.buildReport(source, memo, hasPhoto = hasPhoto)
        lastReport = report
        val id = brain.addMemoryText(report.text, "5줄보고")
        log(
            "FIELD",
            "5줄 보고서 저장",
            "ALLOW",
            "memory id=${id ?: -1} · 모델 ${report.model} · ${report.codeLine}"
        )
        val body = buildString {
            append(report.text)
            append("\n\n기기 안 assistant.db에 저장했습니다(5줄보고).")
            append("\n복사해서 문자·카톡에 붙여 넣을 수 있습니다.")
        }
        return BrainResult(
            "FIELD_REPORT",
            report.headline,
            body,
            VoiceAssistant.reportSpeech(report)
        )
    }

    // -------------------------------------------------------------- briefing
    private fun briefing(): BrainResult {
        val result = life.briefing(brain, evidence.recent(10), "IDLE")
        log("ASSIST", "오늘 브리핑", "ALLOW", "routines ${life.routineCount()}")
        return result
    }

    // --------------------------------------------------- v1.0 note & document
    /**
     * "노트에 저장" — the text is first kept in assistant.db (kind 노트) so it is
     * not lost if the notes app is closed, then the caller hands it over.
     * Returns the memory id, or null when the row could not be written.
     */
    fun storeNote(contentRaw: String): Long? {
        val content = contentRaw.trim()
        if (content.isEmpty()) return null
        val id = brain.addMemoryText(content, "노트")
        log(
            "NOTE",
            "노트에 저장",
            if (id == null) "FAIL" else "ALLOW",
            if (id == null) "memory insert failed" else "memory id=$id · " + OcrText.forMemory(content, 60)
        )
        return id
    }

    /**
     * Camera document path: the three easy-Korean lines are saved in assistant.db
     * (kind 문서요약) next to the original reading, so "기억 찾아줘" finds them.
     */
    fun storeSummary(source: String, lines: List<String>): Long? {
        val body = lines.joinToString("\n").trim()
        if (body.isEmpty()) return null
        val text = buildString {
            append("문서요약 ").append(java.text.SimpleDateFormat("M월 d일 HH:mm", java.util.Locale.KOREA)
                .format(java.util.Date()))
            append("\n").append(body)
            append("\n— 사진에서 읽은 글자 ").append(source.length).append("자")
        }
        val id = brain.addMemoryText(text, "문서요약")
        log(
            "DOC",
            "문서 3줄 정리 저장",
            if (id == null) "FAIL" else "ALLOW",
            "memory id=$id · 줄 ${lines.size} · 원문 ${source.length}자"
        )
        return id
    }

    /** For the diagnostics screen and the report: how many memories of a kind. */
    fun noteCount(): Int = brain.memoryCount()

    // --------------------------------------------------------------- helpers
    private fun log(stage: String, command: String, decision: String, result: String) {
        try {
            evidence.record(stage, command.take(120), decision, "", result.take(200))
        } catch (t: Throwable) {
            // evidence is a nice-to-have; never break a spoken turn over it
        }
    }

    private fun failure(t: Throwable): BrainResult {
        val detail = "${t.javaClass.simpleName} ${t.message ?: ""}".trim()
        return BrainResult(
            "ASSIST_ERROR",
            "처리하지 못했습니다",
            "요청을 처리하는 중 문제가 생겼습니다.\n\n원인: $detail\n\n다시 말해 주세요.",
            "처리하지 못했습니다. 다시 말해 주세요."
        )
    }
}
