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
 * v0.6 생활·현장 루틴.
 *
 * - 아침 / 출근 / 현장 / 약복용 / 저녁 기본 루틴을 처음 실행할 때 넣어 두고,
 *   사용자가 자기 루틴을 추가할 수 있다.
 * - "오늘 브리핑해줘"는 날짜·루틴 진행·남은 할 일·오늘 기억·최근 현장 기록을
 *   한 번에 화면과 음성으로 보여 준다.
 * - 루틴은 `lifeos.db`(기기 내부)에만 저장되고, 백업 JSON에도 함께 들어간다.
 */
data class RoutineItem(
    val id: Long,
    val name: String,
    val slot: String,
    val items: List<String>,
    val createdMs: Long,
    val lastDoneMs: Long?,
    val lastDoneDay: String
) {
    val itemsLine: String get() = items.joinToString(" · ")
}

data class BackupRoutine(
    val id: Long,
    val name: String,
    val items: String,
    val createdMs: Long,
    val lastDoneMs: Long?,
    val lastDoneDay: String
)

object RoutineCatalog {

    data class Default(val name: String, val slot: String, val items: List<String>)

    val defaults: List<Default> = listOf(
        Default("아침", "아침", listOf("물 한 잔", "약 확인", "오늘 일정 확인")),
        Default("출근", "출근", listOf("지갑·열쇠", "휴대폰 충전", "부품·공구 확인")),
        Default("현장", "현장", listOf("명판 촬영", "에러코드 기록", "고객 증상 확인", "5줄 보고서 저장")),
        Default("약복용", "약복용", listOf("아침 약", "저녁 약")),
        Default("저녁", "저녁", listOf("내일 준비", "오늘 기억 정리", "충전"))
    )
}

sealed class RoutineCommand {
    object ListAll : RoutineCommand()
    object Briefing : RoutineCommand()
    data class Add(val name: String, val items: List<String>) : RoutineCommand()
    /** name == "" → 아직 완료하지 않은 첫 루틴 */
    data class Done(val name: String) : RoutineCommand()
}

object RoutineCommandParser {

    fun compact(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), "")

    fun parse(raw: String): RoutineCommand? {
        val c = compact(raw)
        if (c.isEmpty() || c.length > 40) return null
        if (c.contains("브리핑")) return RoutineCommand.Briefing
        if (!c.contains("루틴")) return null

        val addMarker = listOf("등록", "추가", "만들", "새로").firstOrNull { c.contains(it) }
        if (addMarker != null) {
            val idx = raw.indexOf(addMarker)
            if (idx < 0) return null
            var tail = raw.substring(idx + addMarker.length)
            tail = tail.replace(Regex("^[\\s:：,·\\-]+"), "").trim()
            val tokens = tail.split(Regex("\\s+")).filter { it.isNotBlank() }
                .filterNot { it in setOf("해줘", "해", "줘", "좀", "을", "를", "루틴") }
            if (tokens.isEmpty()) return null
            val name = tokens.first().trim(',', '.', ':')
            if (name.isEmpty()) return null
            val itemText = tail.substringAfter(name, "").trim()
            val items = itemText.split(Regex("[,\\/·]")).flatMap { block ->
                block.split(Regex("\\s+"))
            }.map { it.trim().trim(',', '.') }.filter { it.isNotEmpty() }
            return RoutineCommand.Add(name, items)
        }

        val done = listOf("완료", "했어", "끝냈", "체크", "다했")
        if (done.any { c.contains(it) }) {
            var name = raw.trim()
            val routineIdx = name.indexOf("루틴")
            if (routineIdx > 0) {
                name = name.substring(0, routineIdx)
            } else {
                for (word in done) {
                    val i = name.indexOf(word)
                    if (i >= 0) {
                        name = name.substring(i + word.length)
                        break
                    }
                }
            }
            name = name.replace("루틴", "").trim().trim(':', '：', ',', '.').trim()
            return RoutineCommand.Done(name)
        }

        return RoutineCommand.ListAll
    }
}

/**
 * 똑똑한 오프라인 기억 검색 (v0.6).
 *
 * 정확한 단어를 기억하지 못해도 찾을 수 있게
 *  - 부분일치 (관리 → 관리비)
 *  - 키워드 분리 (여러 단어 중 일부 일치)
 *  - 동의어 (주차 → 주차장·파킹, 약 → 약국·처방, 에러 → 오류·코드)
 *  - 철자 유사도 (한 글자 틀린 단어, bigram Dice)
 * 로 점수를 매긴다. 순수 Kotlin이라 JVM 테스트로 규칙을 확인한다.
 */
object MemorySearch {

    const val MIN_SCORE = 30

    private val SYNONYMS: Map<String, List<String>> = mapOf(
        "주차" to listOf("주차장", "파킹", "차량", "주차비"),
        "약" to listOf("약국", "처방", "복용", "알약"),
        "에러" to listOf("오류", "고장", "코드", "고장코드"),
        "고객" to listOf("손님", "방문", "집", "현장"),
        "관리비" to listOf("관리", "납부", "고지", "월세"),
        "부모" to listOf("아버지", "어머니", "부모님"),
        "병원" to listOf("진료", "의원", "검진", "처방"),
        "회사" to listOf("출근", "근무", "현장", "반"),
        "계약" to listOf("임대", "보증금", "만기")
    )

    data class Hit(val index: Int, val score: Int, val matchedBy: String)

    fun normalize(text: String): String =
        text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    /** null when the content has nothing to do with the query. */
    fun score(query: String, content: String): Pair<Int, String>? {
        val q = normalize(query)
        val c = normalize(content)
        if (q.isEmpty() || c.isEmpty()) return null

        if (c.contains(q)) return (100 + minOf(q.length, 20)) to "부분일치"

        val tokens = query.trim().split(Regex("\\s+"))
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
        if (tokens.size > 1) {
            val hits = tokens.count { c.contains(it) }
            if (hits == tokens.size) return 85 to "키워드"
            if (hits > 0) return 60 to "키워드일부"
        }

        for (token in tokens) {
            val syns = SYNONYMS[token] ?: SYNONYMS.entries
                .firstOrNull { (key, _) -> token.contains(key) || key.contains(token) }?.value
            if (syns != null) {
                val syn = syns.firstOrNull { c.contains(normalize(it)) }
                if (syn != null) return 55 to "동의어($syn)"
            }
        }

        val dice = bestWindowDice(q, c)
        if (dice >= 0.45) return (40 + (dice * 20).toInt()) to "유사철자"

        return null
    }

    fun rank(query: String, contents: List<String>, limit: Int = 15): List<Hit> {
        if (query.isBlank()) return emptyList()
        val out = mutableListOf<Hit>()
        contents.forEachIndexed { index, content ->
            val s = score(query, content) ?: return@forEachIndexed
            if (s.first >= MIN_SCORE) out.add(Hit(index, s.first, s.second))
        }
        return out.sortedWith(
            compareByDescending<Hit> { it.score }.thenBy { it.index }
        ).take(limit)
    }

    /**
     * 철자 유사도는 내용 전체가 아니라 "같은 길이의 단어 창"과 비교한다.
     * "냉장구"가 "LG 냉장고 오류 Er FF 팬 교체" 안의 "냉장고"와 50% 겹치는 식.
     */
    fun bestWindowDice(query: String, content: String): Double {
        if (query.length < 2) return 0.0
        val text = if (content.length > 400) content.take(400) else content
        var best = 0.0
        for (len in (query.length - 1)..(query.length + 1)) {
            if (len < 2 || len > text.length) continue
            var i = 0
            while (i + len <= text.length) {
                val d = diceCoefficient(query, text.substring(i, i + len))
                if (d > best) best = d
                if (best >= 1.0) return best
                i++
            }
        }
        return best
    }

    fun diceCoefficient(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return 0.0
        val bigrams = mutableMapOf<String, Int>()
        for (i in 0 until a.length - 1) {
            val g = a.substring(i, i + 2)
            bigrams[g] = (bigrams[g] ?: 0) + 1
        }
        var overlap = 0
        for (i in 0 until b.length - 1) {
            val g = b.substring(i, i + 2)
            val count = bigrams[g] ?: 0
            if (count > 0) {
                overlap++
                bigrams[g] = count - 1
            }
        }
        return 2.0 * overlap / ((a.length - 1) + (b.length - 1))
    }
}

class LifeAssistantEngine(context: Context) {

    private val appContext: Context = context.applicationContext
    private val helper = Db(appContext)

    private val db: SQLiteDatabase get() = helper.writableDatabase

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "lifeos.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE routines (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "name TEXT NOT NULL UNIQUE," +
                    "slot TEXT NOT NULL," +
                    "items TEXT NOT NULL," +
                    "created_ms INTEGER NOT NULL," +
                    "last_done_ms INTEGER," +
                    "last_done_day TEXT NOT NULL DEFAULT '')"
            )
            val now = System.currentTimeMillis()
            RoutineCatalog.defaults.forEachIndexed { i, r ->
                db.execSQL(
                    "INSERT INTO routines (name, slot, items, created_ms) VALUES (?, ?, ?, ?)",
                    arrayOf(r.name, r.slot, r.items.joinToString(" · "), now - (100L - i))
                )
            }
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // additive only: routines only grow
        }
    }

    // ---------------------------------------------------------------- routines
    fun routines(): List<RoutineItem> = try {
        db.query("routines", null, null, null, null, null, "id ASC").use { c ->
            val out = mutableListOf<RoutineItem>()
            while (c.moveToNext()) {
                out.add(
                    RoutineItem(
                        c.getLong(c.getColumnIndexOrThrow("id")),
                        c.getString(c.getColumnIndexOrThrow("name")),
                        c.getString(c.getColumnIndexOrThrow("slot")),
                        c.getString(c.getColumnIndexOrThrow("items"))
                            .split(" · ").map { it.trim() }.filter { it.isNotEmpty() },
                        c.getLong(c.getColumnIndexOrThrow("created_ms")),
                        if (c.isNull(c.getColumnIndexOrThrow("last_done_ms"))) null
                        else c.getLong(c.getColumnIndexOrThrow("last_done_ms")),
                        c.getString(c.getColumnIndexOrThrow("last_done_day")).orEmpty()
                    )
                )
            }
            out
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun routineCount(): Int = routines().size

    fun doneTodayCount(): Int = routines().count { it.lastDoneDay == todayKey() }

    fun exportForBackup(): List<BackupRoutine> = routines().map {
        BackupRoutine(it.id, it.name, it.items.joinToString(" · "), it.createdMs, it.lastDoneMs, it.lastDoneDay)
    }

    fun completeRoutine(nameRaw: String): RoutineItem? {
        val all = routines()
        if (all.isEmpty()) return null
        val name = nameRaw.trim()
        val hit = if (name.isEmpty()) {
            all.firstOrNull { it.lastDoneDay != todayKey() } ?: all.first()
        } else {
            val n = MemorySearch.normalize(name)
            all.firstOrNull { MemorySearch.normalize(it.name) == n }
                ?: all.firstOrNull {
                    val rn = MemorySearch.normalize(it.name)
                    rn.contains(n) || n.contains(rn)
                }
        } ?: return null

        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("last_done_ms", now)
            put("last_done_day", todayKey())
        }
        return try {
            db.update("routines", values, "id = ?", arrayOf(hit.id.toString()))
            hit.copy(lastDoneMs = now, lastDoneDay = todayKey())
        } catch (e: Exception) {
            null
        }
    }

    fun addRoutine(nameRaw: String, items: List<String>): RoutineItem? {
        val name = nameRaw.trim().replace(Regex("\\s+"), " ").take(20)
        if (name.isEmpty()) return null
        if (routines().any { MemorySearch.normalize(it.name) == MemorySearch.normalize(name) }) return null
        val cleanItems = if (items.isEmpty()) listOf("항목 직접 추가") else items.map { it.take(40) }
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("name", name)
            put("slot", name)
            put("items", cleanItems.joinToString(" · "))
            put("created_ms", now)
        }
        return try {
            val id = db.insert("routines", null, values)
            if (id <= 0) null else RoutineItem(id, name, name, cleanItems, now, null, "")
        } catch (e: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------- routing
    fun handle(raw: String, brain: LocalBrain, evidence: List<EvidenceRecord>): BrainResult? =
        when (val cmd = RoutineCommandParser.parse(raw)) {
            null -> null
            RoutineCommand.ListAll -> routineList()
            RoutineCommand.Briefing -> briefing(brain, evidence, "IDLE")
            is RoutineCommand.Add -> addRoutineResult(cmd)
            is RoutineCommand.Done -> doneRoutineResult(cmd)
        }

    fun routineList(): BrainResult {
        val all = routines()
        if (all.isEmpty()) {
            return BrainResult("ROUTINE_LIST", "루틴이 없습니다", "등록된 루틴이 없습니다.", "등록된 루틴이 없습니다.")
        }
        val done = all.count { it.lastDoneDay == todayKey() }
        val body = buildString {
            append("오늘 루틴 ").append(all.size).append("개 중 ").append(done).append("개 완료\n\n")
            all.forEach { r ->
                append(if (r.lastDoneDay == todayKey()) "✔ " else "○ ")
                    .append(r.name).append(" — ").append(r.itemsLine).append("\n")
            }
            append("\n완료하려면: \"아침 루틴 완료\" 또는 루틴 탭에서 1탭")
        }
        return BrainResult(
            "ROUTINE_LIST",
            "오늘 루틴 — $done/${all.size} 완료",
            body,
            "오늘 루틴 ${all.size}개 중 ${done}개 완료했습니다. " +
                all.filter { it.lastDoneDay != todayKey() }.take(3).joinToString(", ") { it.name } + " 가 남았습니다."
        )
    }

    private fun addRoutineResult(cmd: RoutineCommand.Add): BrainResult {
        val added = addRoutine(cmd.name, cmd.items)
            ?: return BrainResult(
                "ROUTINE_ADD",
                "루틴을 등록하지 못했습니다",
                "\"${cmd.name}\" 루틴을 등록하지 못했습니다. 같은 이름이 이미 있거나 내용이 비어 있습니다.\n\n예: \"루틴 등록 저녁운동 스트레칭, 정리정돈\"",
                "루틴을 등록하지 못했습니다."
            )
        return BrainResult(
            "ROUTINE_ADD",
            "루틴 등록 — ${added.name}",
            "루틴을 등록했습니다.\n\n이름: ${added.name}\n항목: ${added.itemsLine}\n\n완료하려면 \"${added.name} 루틴 완료\" 또는 루틴 탭에서 1탭.",
            "${added.name} 루틴을 등록했습니다."
        )
    }

    private fun doneRoutineResult(cmd: RoutineCommand.Done): BrainResult {
        val done = completeRoutine(cmd.name)
            ?: return BrainResult(
                "ROUTINE_DONE",
                "루틴을 찾지 못했습니다",
                "\"${cmd.name}\" 루틴을 찾지 못했습니다. \"루틴 목록\"으로 이름을 확인해 주세요.",
                "${cmd.name} 루틴을 찾지 못했습니다."
            )
        val doneCount = doneTodayCount()
        val total = routineCount()
        return BrainResult(
            "ROUTINE_DONE",
            "루틴 완료 — ${done.name}",
            "루틴을 완료했습니다.\n\n이름: ${done.name}\n항목: ${done.itemsLine}\n오늘 진행: $doneCount/$total",
            "${done.name} 루틴 완료했습니다. 오늘 $total 개 중 $doneCount 개 완료."
        )
    }

    // --------------------------------------------------------------- briefing
    fun briefing(brain: LocalBrain, evidence: List<EvidenceRecord>, stateLine: String): BrainResult {
        val all = routines()
        val doneToday = all.count { it.lastDoneDay == todayKey() }
        val remainingRoutines = all.filter { it.lastDoneDay != todayKey() }
        val pending = brain.pendingTasks()
        val todayMemories = brain.memoriesOfToday()
        val recentField = brain.allMemories(300)
            .firstOrNull { it.kind == "5줄보고" || it.kind == "현장" || it.kind == "사진OCR" }

        val body = buildString {
            append("오늘 브리핑 — ").append(dayStamp()).append("\n\n")

            append("[루틴] ").append(all.size).append("개 중 ").append(doneToday).append("개 완료\n")
            if (remainingRoutines.isEmpty()) {
                append("· 남은 루틴 없음\n")
            } else {
                remainingRoutines.take(5).forEach { r ->
                    append("· ").append(r.name).append(" — ").append(r.itemsLine).append("\n")
                }
            }
            append("\n[할 일] ").append(if (pending.isEmpty()) "남은 할 일 없음" else "남은 ${pending.size}개").append("\n")
            pending.take(4).forEach { append("· ").append(it.content).append("\n") }

            append("\n[오늘 기억] ").append(todayMemories.size).append("건\n")
            todayMemories.take(3).forEach { append("· ").append(it.content.take(60)).append("\n") }
            if (todayMemories.isEmpty()) append("· 없음\n")

            append("\n[최근 현장] ")
            if (recentField == null) {
                append("기록 없음\n")
            } else {
                append(recentField.content.lineSequence().firstOrNull().orEmpty().take(60)).append("\n")
            }

            append("\n[안전 상태] ").append(stateLine).append("\n")
            append("[증거 로그] ").append(evidence.size).append("건 최근 기록 확인\n")
            append("\n저장 위치: 기기 내부 lifeos.db · assistant.db (오프라인)")
        }

        val spoken = buildString {
            append("오늘 브리핑입니다. ").append(dayStampSpoken()).append(". ")
            append("루틴 ${all.size}개 중 ${doneToday}개 완료. ")
            if (remainingRoutines.isNotEmpty()) {
                append("남은 루틴은 ").append(remainingRoutines.take(3).joinToString(", ") { it.name }).append(". ")
            }
            append(if (pending.isEmpty()) "남은 할 일은 없습니다. " else "남은 할 일 ${pending.size}개. ")
            append("오늘 기억 ${todayMemories.size}건.")
        }

        return BrainResult("BRIEFING", "오늘 브리핑 — ${dayStamp()}", body, spoken)
    }

    // ----------------------------------------------------------------- helpers
    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(Date())

    private fun dayStamp(): String =
        SimpleDateFormat("yyyy-MM-dd (E)", Locale.KOREA).format(Date())

    private fun dayStampSpoken(): String {
        val cal = Calendar.getInstance()
        val week = listOf("일", "월", "화", "수", "목", "금", "토")[cal.get(Calendar.DAY_OF_WEEK) - 1]
        return "${cal.get(Calendar.MONTH) + 1}월 ${cal.get(Calendar.DAY_OF_MONTH)}일 $week 요일"
    }
}
