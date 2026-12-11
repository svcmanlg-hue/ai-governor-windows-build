package com.technote.governor.step01

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * LocalBrain — the on-device assistant that never leaves the phone.
 *
 * Everything below is stored in `assistant.db` (SQLite, app-private storage):
 *  - tasks      : "할 일 추가 ..." / "할 일 목록" / "다 했어" / "완료 ..."
 *  - memories   : "기억해 ..." / "기억 찾아줘 <키워드>" / "<키워드> 찾아줘"
 *  - today      : "오늘 요약" (pending tasks + today's memories + recent runs)
 *
 * The seed notes are written once, marked [내장참고], and are searchable field
 * process reminders — not manufacturer error-code tables.
 */
data class BrainResult(
    val kind: String,
    val headline: String,
    val body: String,
    val spoken: String
)

data class TaskItem(val id: Long, val content: String, val createdAt: Long, val done: Boolean)

data class MemoryItem(val id: Long, val content: String, val kind: String, val createdAt: Long)

class LocalBrain(context: Context) {

    private val helper = Db(context.applicationContext)

    private val db: SQLiteDatabase get() = helper.writableDatabase

    // ------------------------------------------------------------------ query
    fun pendingTaskCount(): Int = count("SELECT COUNT(*) FROM tasks WHERE done = 0")

    fun memoryCount(): Int = count("SELECT COUNT(*) FROM memories")

    fun pendingTasks(): List<TaskItem> = queryTasks("done = 0")

    fun recentMemories(limit: Int = 10): List<MemoryItem> =
        queryMemories(null, null, limit)

    fun memoriesOfToday(): List<MemoryItem> {
        val start = startOfTodayMs()
        return queryMemories("created_ms >= ?", arrayOf(start.toString()), 20)
    }

    /** v0.3 tab UI: every task (done and pending), newest first. */
    fun allTasks(limit: Int = 300): List<TaskItem> = queryTasks(null, limit)

    /** v0.3 tab UI / backup: every memory, newest first. */
    fun allMemories(limit: Int = 500): List<MemoryItem> = queryMemories(null, null, limit)

    /** v0.3 1-tap add from the 작업 tab (no command grammar needed). */
    fun addTaskText(contentRaw: String): Long? {
        val content = contentRaw.trim().trim('"', '\'').trim()
        if (content.isEmpty()) return null
        val values = ContentValues().apply {
            put("content", content)
            put("created_ms", System.currentTimeMillis())
            put("done", 0)
        }
        val id = db.insert("tasks", null, values)
        return if (id > 0) id else null
    }

    /** v0.3 1-tap 완료 button. */
    fun completeTaskById(id: Long): Boolean {
        val values = ContentValues().apply {
            put("done", 1)
            put("done_ms", System.currentTimeMillis())
        }
        return try {
            db.update("tasks", values, "id = ?", arrayOf(id.toString())) > 0
        } catch (e: Exception) {
            false
        }
    }

    /** v0.3 1-tap save from the OCR result / 기억 tab. */
    fun addMemoryText(contentRaw: String, kind: String = "기억"): Long? {
        val content = contentRaw.trim()
        if (content.isEmpty()) return null
        val values = ContentValues().apply {
            put("content", content)
            put("kind", kind.ifBlank { "기억" })
            put("created_ms", System.currentTimeMillis())
        }
        val id = db.insert("memories", null, values)
        return if (id > 0) id else null
    }

    fun deleteMemoryById(id: Long): Boolean = try {
        db.delete("memories", "id = ?", arrayOf(id.toString())) > 0
    } catch (e: Exception) {
        false
    }

    fun searchMemories(keyword: String, limit: Int = 15): List<MemoryItem> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return recentMemories(limit)
        val all = queryMemories(null, null, 500)
        // v0.6: partial match + keyword split + synonyms + typo similarity
        val hits = MemorySearch.rank(kw, all.map { it.content }, limit)
        return hits.map { all[it.index] }
    }

    // ---------------------------------------------------------------- routing
    /**
     * Returns a result when the command belongs to the local assistant,
     * or null when it should go to the Governor (app launch).
     */
    fun handle(raw: String, recentLogs: List<EvidenceRecord> = emptyList()): BrainResult? =
        when (val command = BrainCommandParser.parse(raw)) {
        is BrainCommand.AddTask -> addTask(command.content)
        is BrainCommand.CompleteTask -> completeTask(command.content)
        is BrainCommand.ListTasks -> listTasks()
        is BrainCommand.AddMemory -> addMemory(command.content)
        is BrainCommand.FindMemory -> findMemories(command.keyword)
        is BrainCommand.ListMemories -> listMemories()
        is BrainCommand.TodaySummary -> todaySummary(recentLogs)
        is BrainCommand.Help -> help()
        null -> null
    }

    // ------------------------------------------------------------------ tasks
    private fun addTask(contentRaw: String): BrainResult {
        val content = contentRaw.trim().trim('"', '\'').trim()
        if (content.isEmpty()) return note("할 일 추가", "내용이 비어 있습니다.", "할 일 내용을 말해 주세요.")
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("content", content)
            put("created_ms", now)
            put("done", 0)
        }
        db.insert("tasks", null, values)
        val pending = pendingTaskCount()
        val body = buildString {
            append("할 일을 저장했습니다.\n\n")
            append("내용: ").append(content).append("\n")
            append("등록: ").append(stamp(now)).append("\n")
            append("남은 할 일: ").append(pending).append("개\n\n")
            append("저장 위치: 기기 내부 assistant.db (오프라인)")
        }
        return BrainResult(
            "TASK_ADD",
            "할 일 추가 — $content",
            body,
            "할 일 추가했습니다. $content. 남은 할 일 ${pending}개."
        )
    }

    private fun listTasks(): BrainResult {
        val pending = pendingTasks()
        val doneToday = count("SELECT COUNT(*) FROM tasks WHERE done = 1 AND done_ms >= ${startOfTodayMs()}")
        if (pending.isEmpty()) {
            return BrainResult(
                "TASK_LIST",
                "할 일이 없습니다",
                "남은 할 일이 없습니다.\n\n추가하려면: \"할 일 추가 우유 사기\"",
                "남은 할 일이 없습니다."
            )
        }
        val body = buildString {
            append("남은 할 일 ").append(pending.size).append("개\n\n")
            pending.forEachIndexed { i, t ->
                append(i + 1).append(". ").append(t.content)
                append("  (").append(stamp(t.createdAt)).append(")\n")
            }
            if (doneToday > 0) append("\n오늘 완료: ").append(doneToday).append("개")
        }
        return BrainResult(
            "TASK_LIST",
            "할 일 ${pending.size}개",
            body,
            "남은 할 일 ${pending.size}개입니다. " + pending.take(2).joinToString(", ") { it.content }
        )
    }

    private fun completeTask(argRaw: String): BrainResult {
        val arg = argRaw.trim().trim('"', '\'').trim()
        val pending = pendingTasks()
        if (pending.isEmpty()) {
            return BrainResult("TASK_DONE", "완료할 할 일이 없습니다", "남은 할 일이 없습니다.", "완료할 할 일이 없습니다.")
        }

        val target: TaskItem
        if (arg.isEmpty()) {
            if (pending.size == 1) {
                target = pending.first()
            } else {
                val body = buildString {
                    append("어느 할 일을 완료할까요? 남은 할 일이 ").append(pending.size).append("개입니다.\n\n")
                    pending.forEachIndexed { i, t -> append(i + 1).append(". ").append(t.content).append("\n") }
                    append("\n예: \"완료 ").append(pending.first().content).append("\"")
                }
                return BrainResult(
                    "TASK_DONE_ASK",
                    "완료할 항목을 지정해 주세요",
                    body,
                    "남은 할 일이 ${pending.size}개입니다. 완료할 항목을 말해 주세요."
                )
            }
        } else {
            val nArg = digitsAndLetters(arg)
            val exact = pending.filter { digitsAndLetters(it.content) == nArg }
            val partial = pending.filter { digitsAndLetters(it.content).contains(nArg) }
            val hits = if (exact.isNotEmpty()) exact else partial
            if (hits.isEmpty()) {
                val body = buildString {
                    append("\"").append(arg).append("\"와 맞는 남은 할 일이 없습니다.\n\n")
                    pending.forEachIndexed { i, t -> append(i + 1).append(". ").append(t.content).append("\n") }
                }
                return BrainResult("TASK_DONE", "일치하는 할 일이 없습니다", body, "일치하는 할 일이 없습니다.")
            }
            target = hits.first()
        }

        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("done", 1)
            put("done_ms", now)
        }
        db.update("tasks", values, "id = ?", arrayOf(target.id.toString()))
        val remaining = pendingTaskCount()
        val body = buildString {
            append("완료 처리했습니다.\n\n")
            append("완료: ").append(target.content).append("\n")
            append("완료 시각: ").append(stamp(now)).append("\n")
            append("남은 할 일: ").append(remaining).append("개\n\n")
            append("저장 위치: 기기 내부 assistant.db (오프라인)")
        }
        return BrainResult("TASK_DONE", "완료 — ${target.content}", body, "완료했습니다. ${target.content}. 남은 할 일 ${remaining}개.")
    }

    // --------------------------------------------------------------- memories
    private fun addMemory(contentRaw: String): BrainResult {
        val content = contentRaw.trim().trim('"', '\'').trim()
        if (content.isEmpty()) return note("기억 저장", "내용이 비어 있습니다.", "기억할 내용을 말해 주세요.")
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("content", content)
            put("kind", "기억")
            put("created_ms", now)
        }
        db.insert("memories", null, values)
        val total = memoryCount()
        val body = buildString {
            append("기억을 저장했습니다.\n\n")
            append("내용: ").append(content).append("\n")
            append("시각: ").append(stamp(now)).append("\n")
            append("저장된 기억: ").append(total).append("건\n\n")
            append("찾으려면: \"기억 찾아줘 ").append(firstWord(content)).append("\" 또는 \"").append(firstWord(content)).append(" 찾아줘\"")
        }
        return BrainResult("MEMORY_ADD", "기억 저장 — ${firstWord(content)}", body, "기억했습니다. ${content.take(60)}")
    }

    private fun listMemories(): BrainResult {
        val recent = recentMemories(15)
        if (recent.isEmpty()) {
            return BrainResult("MEMORY_LIST", "저장된 기억이 없습니다", "기억이 없습니다.\n\n예: \"기억해 3층 건물 관리비는 12월 20일 납부\"", "저장된 기억이 없습니다.")
        }
        val body = buildString {
            append("최근 기억 ").append(recent.size).append("건 (전체 ").append(memoryCount()).append("건)\n\n")
            recent.forEach { m -> append("· [").append(m.kind).append("] ").append(m.content).append("  (").append(stamp(m.createdAt)).append(")\n") }
        }
        return BrainResult("MEMORY_LIST", "기억 ${memoryCount()}건", body, "저장된 기억 ${memoryCount()}건입니다. 최근 것은 ${recent.first().content.take(50)}")
    }

    private fun findMemories(keywordRaw: String): BrainResult {
        val keyword = keywordRaw.trim().trim('"', '\'').trim()
        if (keyword.isEmpty()) return listMemories()
        val hits = searchMemories(keyword)
        val tasks = pendingTasks()
        val taskHits = MemorySearch.rank(keyword, tasks.map { it.content }, 5)
        if (hits.isEmpty() && taskHits.isEmpty()) {
            val body = buildString {
                append("기억에서 \"").append(keyword).append("\"를 찾지 못했습니다.\n\n")
                append("· 비슷한 다른 단어로도 찾아보세요 (부분일치·동의어 검색)\n")
                append("· 저장하려면: \"기억해 ").append(keyword).append(" ...\"\n")
                append("· 앱을 열려면: \"").append(keyword).append(" 열어\"")
            }
            return BrainResult("MEMORY_SEARCH", "기억 검색 결과 없음 — $keyword", body, "기억에서 $keyword 를 찾지 못했습니다.")
        }
        val body = buildString {
            append("\"").append(keyword).append("\" 검색 결과 — 기억 ").append(hits.size).append("건")
            if (taskHits.isNotEmpty()) append(" · 할 일 ").append(taskHits.size).append("건")
            append("\n\n")
            hits.forEach { m ->
                append("· [").append(m.kind).append("] ").append(m.content)
                append("  (").append(stamp(m.createdAt)).append(")\n")
            }
            if (taskHits.isNotEmpty()) {
                append("\n[관련 할 일]\n")
                taskHits.forEach { h ->
                    append("· ").append(tasks[h.index].content)
                    append("  (").append(stamp(tasks[h.index].createdAt)).append(")\n")
                }
            }
            append("\n※ 부분일치·키워드 분리·동의어·유사 철자까지 함께 찾습니다.")
        }
        val spoken = buildString {
            append("기억에서 ").append(hits.size).append("건")
            if (taskHits.isNotEmpty()) append(", 할 일 ").append(taskHits.size).append("건")
            append(" 찾았습니다. ")
            if (hits.isNotEmpty()) append(hits.first().content.take(80))
            else append(taskHits.first().let { tasks[it.index].content.take(60) })
        }
        return BrainResult(
            "MEMORY_SEARCH",
            "기억 검색 — $keyword (${hits.size}건)",
            body,
            spoken
        )
    }

    // ---------------------------------------------------------------- summary
    fun todaySummary(recentLogs: List<EvidenceRecord> = emptyList()): BrainResult {
        val pending = pendingTasks()
        val todayMemories = memoriesOfToday()
        val doneToday = count("SELECT COUNT(*) FROM tasks WHERE done = 1 AND done_ms >= ${startOfTodayMs()}")

        val body = buildString {
            append("오늘 요약 (").append(dayStamp()).append(")\n\n")

            append("[할 일] ").append(if (pending.isEmpty()) "남은 할 일 없음" else "남은 ${pending.size}개").append("\n")
            pending.take(5).forEach { append("· ").append(it.content).append("\n") }
            if (pending.size > 5) append("· 외 ").append(pending.size - 5).append("개\n")
            append("· 오늘 완료 ").append(doneToday).append("개\n\n")

            append("[오늘 기억] ").append(todayMemories.size).append("건\n")
            todayMemories.take(3).forEach { append("· ").append(it.content).append("\n") }
            if (todayMemories.isEmpty()) append("· 없음\n")
            append("\n")

            append("[최근 실행] ").append(recentLogs.size).append("건\n")
            if (recentLogs.isEmpty()) {
                append("· 기록 없음\n")
            } else {
                recentLogs.take(5).forEach { r ->
                    append("· ").append(r.decision).append(" ").append(r.stage)
                    append(" \"").append(r.command.take(30)).append("\"")
                    append(" — ").append(r.result.take(40)).append("\n")
                }
            }
            append("\n저장 위치: 기기 내부 assistant.db · evidence.db (오프라인)")
        }

        val spoken = buildString {
            append("오늘 요약입니다. ")
            append(if (pending.isEmpty()) "남은 할 일은 없습니다. " else "남은 할 일 ${pending.size}개. ")
            append("오늘 기억 ${todayMemories.size}건, 최근 실행 기록 ${recentLogs.size}건.")
        }
        return BrainResult("TODAY", "오늘 요약 — ${dayStamp()}", body, spoken)
    }

    // ------------------------------------------------------------------- help
    fun help(): BrainResult {
        val body = buildString {
            append("로컬 AI 명령 예시 (모두 기기 안에서 처리, 인터넷 없음)\n\n")
            append("[사진 글자 읽기 — 오프라인]\n")
            append("· 사진 읽기   (갤러리/카메라 선택창)\n")
            append("· 카메라로 글자 읽기\n")
            append("· 갤러리에서 사진 읽기\n")
            append("  → 읽은 글자는 화면·음성으로 나오고 '기억에 저장' 버튼으로 저장\n\n")
            append("[할 일]\n")
            append("· 할 일 추가 우유 사기\n")
            append("· 할 일 목록\n")
            append("· 다 했어   /   완료 우유 사기\n")
            append("  → 작업 탭에서 '완료' 버튼 1탭으로도 됩니다\n\n")
            append("[기억]\n")
            append("· 기억해 3층 건물 관리비 12월 20일 납부\n")
            append("· 기억 찾아줘 관리비\n")
            append("· 관리비 찾아줘\n")
            append("· 기억 목록\n")
            append("  → 기억 탭에서 검색·복사·삭제\n\n")
            append("[백업]\n")
            append("· 백업   (할 일·기억·증거 로그 전체 JSON + 저장 위치 선택)\n")
            append("  → 백업 탭에서 검증(SHA-256)·공유\n\n")
            append("[요약·루틴·브리핑 — v0.6]\n")
            append("· 오늘 브리핑해줘   (루틴·할 일·기억·현장 기록을 한 번에)\n")
            append("· 루틴 목록 / 아침 루틴 완료 / 루틴 등록 저녁운동 스트레칭\n")
            append("· 오늘 요약\n\n")
            append("[현장 — v0.6]\n")
            append("· 사진 읽고 5줄 정리해서 기억해   (OCR → 모델·코드 추출 → 5줄)\n")
            append("· 5줄 보고서 만들어 메모: 배수 필터 이물 제거\n")
            append("· 에러코드 OE / 냉장고 Er FF 뜻 / 에러코드 목록\n")
            append("  → [1.모델][2.에러/증상][3.예상원인][4.점검순서][5.조치메모]\n")
            append("  → 1탭 복사 + 기억 저장 + 음성 안내\n\n")
            append("[앱 실행 — 설치된 앱 전체, 금융 앱 제외]\n")
            append("· 유튜브 켜줘 / 카톡 열어줘 / 네이버 지도 실행\n")
            append("· 설정 열어 / 알람 보여줘\n\n")
            append("[화면 읽기·앱 제어 — 접근성, 오늘 탭에서 한 번 켜기]\n")
            append("· 화면 읽어줘\n")
            append("· 확인 눌러줘 / 설정 버튼 눌러줘\n")
            append("· 아래로 내려줘 / 위로 올려줘\n")
            append("· 뒤로 가기 / 홈으로\n")
            append("· 유튜브 열어 그리고 화면 읽어줘   (연속 실행, 최대 8단계)\n")
            append("  → 금융·결제 앱 화면에서는 읽지도, 누르지도, 넘기지도 않습니다\n\n")
            append("결과는 화면·텍스트·음성으로 동시에 나옵니다. STOP(멈춰/취소/중단)을 누르거나 말하면\n")
            append("진행 중인 음성·연속 실행·화면 동작이 즉시 멈춥니다.")
        }
        return BrainResult(
            "HELP",
            "도움말",
            body,
            "도움말입니다. 화면 읽어줘, 확인 눌러줘, 아래로 내려줘, 뒤로 가기 같은 화면 제어와 사진 읽기, 5줄 보고서, 에러코드 조회, 할 일, 기억, 루틴, 오늘 브리핑, 백업, 앱 이름 열어를 쓸 수 있습니다."
        )
    }

    private fun note(kind: String, headline: String, spoken: String) =
        BrainResult(kind, headline, headline, spoken)

    // ------------------------------------------------------------------ fields
    private fun firstWord(content: String): String =
        content.split(Regex("\\s+")).firstOrNull()?.take(12).orEmpty().ifBlank { content.take(12) }

    private fun digitsAndLetters(text: String): String =
        text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun count(sql: String): Int = try {
        db.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    } catch (e: Exception) {
        0
    }

    private fun queryTasks(where: String?, limit: Int = 0): List<TaskItem> {
        val out = mutableListOf<TaskItem>()
        try {
            val limitArg = if (limit > 0) limit.toString() else null
            db.query("tasks", null, where, null, null, null, "created_ms DESC", limitArg).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        TaskItem(
                            c.getLong(c.getColumnIndexOrThrow("id")),
                            c.getString(c.getColumnIndexOrThrow("content")),
                            c.getLong(c.getColumnIndexOrThrow("created_ms")),
                            c.getInt(c.getColumnIndexOrThrow("done")) == 1
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // return what we have
        }
        return out
    }

    private fun queryMemories(where: String?, args: Array<String>?, limit: Int): List<MemoryItem> {
        val out = mutableListOf<MemoryItem>()
        try {
            db.query("memories", null, where, args, null, null, "created_ms DESC", limit.toString()).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        MemoryItem(
                            c.getLong(c.getColumnIndexOrThrow("id")),
                            c.getString(c.getColumnIndexOrThrow("content")),
                            c.getString(c.getColumnIndexOrThrow("kind")),
                            c.getLong(c.getColumnIndexOrThrow("created_ms"))
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // return what we have
        }
        return out
    }

    private fun stamp(ms: Long): String =
        SimpleDateFormat("MM-dd HH:mm", Locale.KOREA).format(Date(ms))

    private fun dayStamp(): String =
        SimpleDateFormat("yyyy-MM-dd (E)", Locale.KOREA).format(Date())

    private fun startOfTodayMs(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    // -------------------------------------------------------------------- db
    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "assistant.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE tasks (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "content TEXT NOT NULL," +
                    "created_ms INTEGER NOT NULL," +
                    "done INTEGER NOT NULL DEFAULT 0," +
                    "done_ms INTEGER)"
            )
            db.execSQL(
                "CREATE TABLE memories (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "content TEXT NOT NULL," +
                    "kind TEXT NOT NULL," +
                    "created_ms INTEGER NOT NULL)"
            )
            seedNotes(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS tasks")
            db.execSQL("DROP TABLE IF EXISTS memories")
            onCreate(db)
        }

        /** Neutral field-process notes, marked as built-in; searchable like any memory. */
        private fun seedNotes(db: SQLiteDatabase) {
            val seed = listOf(
                "현장 접수 시 모델명·증상·표시부 오류 코드·설치 연도를 먼저 기록",
                "E3 계열 오류는 제조사·모델별 의미가 다르므로 모델명 확인 후 매뉴얼 기준으로 판단",
                "냉장고 냉동실 성에는 도어 개스킷과 배수구 막힘을 먼저 확인",
                "세탁기 배수 오류는 배수 필터 이물과 배수 호스 꺾임을 먼저 확인",
                "출장 전 방문 주소·고객 연락처·부품 지참 여부를 확인"
            )
            val now = System.currentTimeMillis()
            seed.forEach { content ->
                db.execSQL(
                    "INSERT INTO memories (content, kind, created_ms) VALUES (?, '내장참고', ?)",
                    arrayOf(content, now - 1_000L)
                )
            }
        }
    }
}
