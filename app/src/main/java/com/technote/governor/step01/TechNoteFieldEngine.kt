package com.technote.governor.step01

import java.util.Locale

/**
 * LG 가전 현장 오류코드 사전 (v0.6, 오프라인).
 *
 * Gmail `TechNote_Pro_Plus_FINAL.zip`의 취지(현장 용어·에러코드)를 이어받아,
 * 드럼세탁기·건조기·워시타워, 에어컨, 냉장고의 대표 코드에 대해
 * "원인 요약 + 현장 점검 순서"를 기기에 내장했다. 인터넷을 쓰지 않는다.
 *
 * 주의: 같은 코드라도 모델·연식에 따라 의미가 다를 수 있다. 그래서 모든
 * 항목의 3번째 줄에는 모델 매뉴얼 코드표를 먼저 확인하라는 문구가 붙는다.
 * 이 사전은 "현장에서 순서를 잃지 않기 위한 참고"이지 제조사 매뉴얼의 대체가 아니다.
 */
data class LgErrorCode(
    val code: String,
    val appliance: String,
    val cause: String,
    val checks: List<String>
) {
    val checkLine: String
        get() = checks.mapIndexed { i, s -> "${i + 1}) $s" }.joinToString(" → ")
}

object LgErrorDictionary {

    val entries: List<LgErrorCode> = listOf(
        // ---------------------------------------------- 드럼세탁기 · 건조기 · 워시타워
        LgErrorCode(
            "OE", "드럼세탁기·워시타워",
            "배수 지연/배수 안 됨 — 배수 필터 이물, 배수 호스 꺾임·높이, 배수 펌프, 겨울철 호스 동결",
            listOf("전원 끄고 3분 뒤 다시 켜기", "하단 배수 필터 이물 제거", "배수 호스 꺾임·높이(60~90cm)·동결 확인", "배수 펌프 소리·회전 확인", "반복되면 펌프·호스 교체 상담")
        ),
        LgErrorCode(
            "IE", "드럼세탁기·워시타워",
            "급수 지연/급수 안 됨 — 수도 밸브 잠김, 급수 호스 막힘·동결, 수압 부족, 급수 밸브 고장",
            listOf("수도꼭지 열림 확인", "급수 호스 막힘·동결 확인", "급수구 필터망 청소", "집 안 다른 수도 사용으로 수압이 떨어지는지 확인", "급수 밸브 동작 확인")
        ),
        LgErrorCode(
            "UE", "드럼세탁기·워시타워",
            "탈수 편심 — 세탁물 한쪽 치우침, 본체 수평·다리 불균형, 서스펜션 마모",
            listOf("세탁물 고르게 펴기(대형 1~2점 단독 탈수 금지)", "본체 수평·다리 높이 조정", "세탁조 흔들림·서스펜션 확인", "과다 세탁량 줄이기")
        ),
        LgErrorCode(
            "dE", "드럼세탁기·건조기·워시타워",
            "도어 열림/잠금 감지 — 도어 미닫힘, 도어 걸림, 도어 스위치·잠금장치",
            listOf("도어 안쪽 이물 제거 후 완전히 닫기", "도어 걸쇠·힌지 정렬 확인", "도어 스위치 단자·배선 확인", "잠금장치 동작음 확인")
        ),
        LgErrorCode(
            "dE1", "드럼세탁기·워시타워",
            "도어 잠금 장치(1) 이상 — 잠금 센서·모터·배선",
            listOf("도어 완전 닫힘 확인", "잠금장치 커넥터·배선 확인", "도어 스위치 저항 확인", "잠금장치 교체 상담")
        ),
        LgErrorCode(
            "dE2", "드럼세탁기·워시타워",
            "도어 잠금 장치(2) 이상 — 잠금 신호 불일치, 메인보드 신호",
            listOf("도어 다시 닫고 전원 리셋", "잠금장치 배선 확인", "메인보드-잠금장치 신호 확인", "잠금장치·보드 교체 상담")
        ),
        LgErrorCode(
            "LE", "드럼세탁기·워시타워",
            "모터/구동 이상 — 과부하, 모터 커넥터, 홀 센서, 구동 벨트·드럼 막힘",
            listOf("세탁량 줄이고 전원 리셋", "드럼을 손으로 돌려 걸림 확인", "모터 커넥터·홀 센서 배선 확인", "구동 벨트 장력·마모 확인")
        ),
        LgErrorCode(
            "FE", "드럼세탁기·워시타워",
            "급수 과다/넘침 — 급수 밸브 고장, 수위 센서 이상, 압력 호스",
            listOf("급수 밸브 잠그고 넘침 멈추는지 확인", "수위 센서 압력 호스 연결 확인", "급수 밸브 누수 확인", "메인보드 급수 제어 확인")
        ),
        LgErrorCode(
            "PE", "드럼세탁기·워시타워",
            "수위 센서 이상 — 압력 호스 이탈·막힘, 센서 단자",
            listOf("수위 센서 호스 연결·꺾임 확인", "호스 막힘·물기 확인", "센서 단자 청소", "센서 저항 확인")
        ),
        LgErrorCode(
            "tE", "드럼세탁기·건조기·워시타워",
            "온도 센서 이상 — 온도 센서, 히터, 배선",
            listOf("센서 커넥터 확인", "센서 저항 측정", "히터 절연·단선 확인", "세탁조·건조 덕트 내부 이물 확인")
        ),
        LgErrorCode(
            "CL", "드럼세탁기·건조기·워시타워",
            "차일드락(어린이 보호 잠금) — 고장이 아니라 잠금 상태",
            listOf("표시부의 '어린이 보호' 표시 확인", "모델 매뉴얼의 잠금 해제(보통 두 버튼 3초) 실행", "해제 후에도 표시되면 버튼·표시부 점검")
        ),
        LgErrorCode(
            "CE", "드럼세탁기·워시타워",
            "전류 이상(과전류) — 히터·모터 과부하, 전원 전압, 배선",
            listOf("전원 차단 후 3분 뒤 재시작", "같은 콘센트에 다른 제품으로 전원 확인", "히터·모터 절연 확인", "배선·단자 탄 흔적 확인")
        ),
        LgErrorCode(
            "E1", "드럼세탁기·워시타워",
            "모델별 코드 — 급수/수위 계열이 많은 코드 (모델 매뉴얼 코드표 확인)",
            listOf("모델명·표시부 코드 다시 확인", "급수·배수 기본 상태 확인", "매뉴얼 코드표 대조", "같은 증상 반복 시 서비스 접수")
        ),
        LgErrorCode(
            "E3", "일반(모델별)",
            "일반 오류 — 모델별 의미가 달라 매뉴얼 코드표를 먼저 확인",
            listOf("모델명·에러코드 사진으로 기록", "전원 끄고 3분 뒤 재시작", "매뉴얼 코드표 대조", "반복되면 서비스 접수")
        ),

        // ---------------------------------------------------------------- 에어컨
        LgErrorCode(
            "CH01", "에어컨",
            "실내기 실온 센서 이상",
            listOf("실내기 필터·센서 주변 막힘 확인", "센서 커넥터 확인", "표시되는 실온이 실제와 맞는지 확인", "매뉴얼 코드표 대조")
        ),
        LgErrorCode(
            "CH02", "에어컨",
            "실내기 배관 온도 센서 이상",
            listOf("배관 센서 커넥터 확인", "결로·물기 확인", "센서 저항 측정", "매뉴얼 코드표 대조")
        ),
        LgErrorCode(
            "CH05", "에어컨",
            "실내·실외기 통신 이상",
            listOf("실외기 전원 차단 후 3분 뒤 재인가", "실내외 통신선 연결 확인", "차단기·전원 확인", "매뉴얼 코드표 대조")
        ),
        LgErrorCode(
            "CH10", "에어컨",
            "실내팬 모터 이상",
            listOf("실내기 팬을 손으로 돌려 걸림 확인", "팬 모터 커넥터 확인", "필터·팬 주변 이물 제거", "모터 교체 상담")
        ),
        LgErrorCode(
            "CH21", "에어컨",
            "실외기 팬/모터 계열(모델별)",
            listOf("실외기 팬 회전·이물 확인", "팬 모터 커넥터 확인", "실외기 전원 확인", "매뉴얼 코드표 대조")
        ),
        LgErrorCode(
            "CH38", "에어컨",
            "실외 온도 센서 이상",
            listOf("실외기 센서 커넥터 확인", "직사광·열원에 센서가 노출됐는지 확인", "센서 저항 측정", "매뉴얼 코드표 대조")
        ),
        LgErrorCode(
            "CH61", "에어컨",
            "실외기 제어/통신 계열(모델별)",
            listOf("실외기 전원 리셋", "통신선 연결 확인", "실외기 보드 표시(LED) 확인", "매뉴얼 코드표 대조")
        ),

        // ---------------------------------------------------------------- 냉장고
        LgErrorCode(
            "Er FF", "냉장고",
            "냉동실 증발팬 이상 — 팬 막힘·모터, 성에, 팬 커넥터",
            listOf("전원 뽑고 5분 뒤 다시 연결", "냉동실 팬 주변 성에·이물 제거", "팬을 손으로 돌려 걸림 확인", "팬 모터 커넥터 확인")
        ),
        LgErrorCode(
            "Er dH", "냉장고",
            "제상(히터/센서) 이상 — 제상 히터, 제상 센서, 퓨즈",
            listOf("전원 리셋 후 성에 상태 확인", "제상 히터 단선·퓨즈 확인", "제상 센서 저항 확인", "배수구 막힘 확인")
        ),
        LgErrorCode(
            "Er CO", "냉장고",
            "표시부-메인보드 통신 이상",
            listOf("전원 리셋", "도어 힌지 부위 통신선 확인", "표시부 커넥터 확인", "보드 교체 상담")
        ),
        LgErrorCode(
            "Er rS", "냉장고",
            "냉장실 온도 센서 이상",
            listOf("센서 위치·커넥터 확인", "냉장실 실제 온도 확인", "센서 저항 측정", "매뉴얼 코드표 대조")
        ),
        LgErrorCode(
            "Er FS", "냉장고",
            "냉동실 온도 센서 이상",
            listOf("센서 위치·커넥터 확인", "냉동실 실제 온도 확인", "센서 저항 측정", "매뉴얼 코드표 대조")
        ),
        LgErrorCode(
            "Er IF", "냉장고",
            "제빙 계열(모델별) — 아이스메이커·급수",
            listOf("급수 밸브 열림·수압 확인", "얼음통 걸림·이물 확인", "제빙기 커넥터 확인", "매뉴얼 코드표 대조")
        )
    )

    private val byKey: Map<String, LgErrorCode> =
        entries.associateBy { normalize(it.code) }

    fun normalize(raw: String): String =
        raw.lowercase(Locale.ROOT).replace(Regex("[\\s\\-]"), "")

    fun find(raw: String): LgErrorCode? {
        val key = normalize(raw).trim(':', '.', ',', '(', ')', '[', ']')
        return byKey[key]
    }

    fun size(): Int = entries.size

    fun groupLines(): List<String> = entries
        .groupBy { it.appliance }
        .map { (appliance, list) -> "· $appliance: " + list.joinToString(", ") { it.code } }

    fun summaryText(): String = buildString {
        append("LG 가전 오류코드 사전 ").append(entries.size).append("종 (오프라인)\n\n")
        groupLines().forEach { append(it).append("\n") }
        append("\n※ 같은 코드도 모델·연식에 따라 의미가 다를 수 있습니다. 모델 매뉴얼 코드표를 우선 확인하세요.\n")
        append("사용: \"에러코드 OE\" / \"OE 에러 원인\"")
    }
}

data class FieldExtract(
    val models: List<String>,
    val codes: List<LgErrorCode>,
    val symptoms: List<String>
) {
    val primaryCode: LgErrorCode? get() = codes.firstOrNull()
    val model: String get() = models.firstOrNull().orEmpty()
}

/** 5줄 표준 현장 보고서. `lines`는 항상 정확히 5개다. */
data class FiveLineReport(
    val model: String,
    val codeLine: String,
    val cause: String,
    val checks: String,
    val memo: String,
    val lines: List<String>
) {
    val text: String get() = lines.joinToString("\n")
    val headline: String get() = "5줄 보고서 — " + model + (if (codeLine.isNotBlank()) " · $codeLine" else "")
}

/**
 * 명판/에러 OCR 텍스트(또는 직접 입력)에서 모델명·에러코드·증상 키워드를 찾아
 * `[1. 모델] [2. 에러/증상] [3. 예상원인] [4. 점검순서] [5. 조치메모]` 5줄로 정리한다.
 * 모든 처리는 기기 안에서 끝나고, 같은 입력에는 항상 같은 결과가 나온다.
 */
object TechNoteFieldEngine {

    const val DEFAULT_MEMO = "현장 확인 후 결과·교체 부품 기록"

    private val LABELED_MODEL = Regex(
        "(?:모델(?:명)?|기종|model)\\s*[:：]?\\s*([A-Za-z0-9][A-Za-z0-9\\-]{2,19})",
        RegexOption.IGNORE_CASE
    )

    private val GENERIC_MODEL = Regex(
        "(?<![A-Za-z0-9])([A-Za-z]{1,4}[0-9][A-Za-z0-9]{2,8})(?![A-Za-z0-9])"
    )

    private val SYMPTOMS: List<Pair<Regex, String>> = listOf(
        Regex("(안\\s*시원|시원하지|냉방\\s*안|냉방이\\s*약|차갑지\\s*않)") to "냉방 부족",
        Regex("(배수\\s*안|물이\\s*안\\s*빠|물\\s*안\\s*빠|배수가\\s*안)") to "배수 지연/안 됨",
        Regex("(소음|시끄|덜컹|우웅)") to "소음",
        Regex("(진동|흔들|덜덜)") to "진동",
        Regex("(누수|물이\\s*새|물\\s*샘|물이\\s*떨어)") to "누수",
        Regex("(냄새|악취|곰팡)") to "냄새",
        Regex("(전원이\\s*안|안\\s*켜|저절로\\s*꺼|꺼져)") to "전원/작동 안 됨",
        Regex("(문이\\s*안\\s*열|도어가\\s*안\\s*열|문이\\s*안\\s*닫|도어\\s*안\\s*닫)") to "도어 이상",
        Regex("(건조가\\s*안|건조\\s*안|안\\s*마르)") to "건조 불량",
        Regex("(얼음이\\s*안|제빙\\s*안|얼음\\s*안\\s*나)") to "제빙 이상",
        Regex("(온도가\\s*안\\s*내려|온도\\s*이상|너무\\s*차가)") to "온도 이상",
        Regex("(급수\\s*안|물이\\s*안\\s*나와|물\\s*안\\s*나와)") to "급수 이상"
    )

    /** Text → models / codes / symptoms. Never throws on arbitrary OCR noise. */
    fun extract(raw: String): FieldExtract {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        if (text.isBlank()) return FieldExtract(emptyList(), emptyList(), emptyList())

        val codes = findAllCodes(text)
        val models = findModels(text, codes)
        val symptoms = SYMPTOMS.mapNotNull { (re, label) -> if (re.containsMatchIn(text)) label else null }

        return FieldExtract(models.distinct(), codes, symptoms.distinct())
    }

    private fun findAllCodes(text: String): List<LgErrorCode> {
        data class Hit(val start: Int, val end: Int, val code: LgErrorCode)

        val hits = mutableListOf<Hit>()
        // Longest code first so "dE1" wins over "dE" at the same position.
        val ordered = LgErrorDictionary.entries.sortedByDescending {
            LgErrorDictionary.normalize(it.code).length
        }
        for (entry in ordered) {
            val key = LgErrorDictionary.normalize(entry.code)
            if (key.isEmpty()) continue
            val pattern = key.map { Regex.escape(it.toString()) }.joinToString("\\s*")
            val re = Regex("(?<![a-z0-9])$pattern(?![a-z0-9])", RegexOption.IGNORE_CASE)
            for (m in re.findAll(text)) {
                val range = m.range
                val overlaps = hits.any { h -> range.first <= h.end && h.start <= range.last }
                if (!overlaps) hits.add(Hit(range.first, range.last, entry))
            }
        }
        return hits.sortedBy { it.start }.map { it.code }.distinctBy { it.code }
    }

    private fun findModels(text: String, codes: List<LgErrorCode>): List<String> {
        val out = mutableListOf<String>()

        for (m in LABELED_MODEL.findAll(text)) {
            val token = m.groupValues[1].trim('-')
            if (looksLikeModel(token)) out.add(token.uppercase(Locale.ROOT))
        }

        val codeKeys = codes.map { LgErrorDictionary.normalize(it.code) }.toSet()
        for (m in GENERIC_MODEL.findAll(text)) {
            val token = m.groupValues[1]
            if (!looksLikeModel(token)) continue
            if (LgErrorDictionary.normalize(token) in codeKeys) continue
            if (LgErrorDictionary.find(token) != null) continue
            out.add(token.uppercase(Locale.ROOT))
        }
        return out.distinct()
    }

    private fun looksLikeModel(token: String): Boolean {
        if (token.length < 4 || token.length > 20) return false
        val letters = token.count { it.isLetter() }
        val digits = token.count { it.isDigit() }
        return letters >= 1 && letters <= 8 && digits >= 1
    }

    /**
     * 5줄 보고서. `memo`가 비어 있으면 5번째 줄은 확인 안내 문구가 된다.
     * `hasPhoto`는 사진에서 읽은 글자인지 표시만 하기 위해 받는다(결과에는 영향 없음).
     */
    fun buildReport(input: String, memo: String = "", hasPhoto: Boolean = false): FiveLineReport {
        val ex = extract(input)
        val model = ex.models.firstOrNull() ?: "명판 확인 필요"
        val primary = ex.primaryCode

        val codeLine = buildString {
            if (primary != null) {
                append(primary.code)
                if (ex.codes.size > 1) append(" 외 ").append(ex.codes.size - 1).append("건")
            }
            if (ex.symptoms.isNotEmpty()) {
                if (isNotEmpty()) append(" · ")
                append(ex.symptoms.take(3).joinToString(" · "))
            }
            if (isEmpty()) {
                append("에러코드 미확인")
                val firstLine = input.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }
                if (!firstLine.isNullOrBlank()) append(" · ").append(firstLine.take(30))
            }
        }

        val cause = when {
            primary != null && ex.codes.size > 1 ->
                primary.cause + " / 추가: " + ex.codes.drop(1).joinToString(", ") { "${it.code} ${it.cause}" }
            primary != null -> primary.cause
            else -> "표시부 코드가 확인되지 않음 — 모델명·코드를 다시 확인해야 합니다"
        }

        val checks = primary?.checkLine
            ?: "1) 모델명·표시부 코드 다시 확인 → 2) 전원 끄고 3분 뒤 재시작 → " +
            "3) 급·배수·도어·전원 기본 상태 확인 → 4) 모델 매뉴얼 코드표 대조 → 5) 반복 시 서비스 접수"

        val memoLine = memo.trim().ifBlank { DEFAULT_MEMO }

        val lines = listOf(
            "[1. 모델] $model",
            "[2. 에러/증상] $codeLine",
            "[3. 예상원인] $cause",
            "[4. 점검순서] $checks",
            "[5. 조치메모] $memoLine"
        )
        return FiveLineReport(model, codeLine, cause, checks, memoLine, lines)
    }

    /** "에러코드 OE" → dictionary entry text; used by the error-code lookup command. */
    fun lookupText(entry: LgErrorCode): String = buildString {
        append("[").append(entry.code).append("] ").append(entry.appliance).append("\n\n")
        append("원인: ").append(entry.cause).append("\n\n")
        append("현장 점검 순서:\n")
        entry.checks.forEachIndexed { i, s -> append(i + 1).append(". ").append(s).append("\n") }
        append("\n※ 모델·연식에 따라 의미가 다를 수 있으니 매뉴얼 코드표를 먼저 확인하세요.")
    }
}

/**
 * "5줄 정리해줘" / "사진 읽고 5줄 정리해서 기억해" / "현장 보고서 만들어" 같은
 * 보고서 요청을 알아본다. "오늘 요약", "기억 찾아줘" 등은 건드리지 않는다.
 */
object FieldReportCommand {

    fun compactOf(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), "")

    fun matches(raw: String): Boolean {
        val c = compactOf(raw)
        if (c.isEmpty()) return false
        if (c.contains("5줄") || c.contains("다섯줄") || c.contains("오줄")) return true
        if (c == "보고서" || c == "보고서보여줘" || c == "현장보고서") return true
        if (c.contains("보고서") && (c.contains("정리") || c.contains("만들") || c.contains("작성") || c.contains("뽑"))) {
            return true
        }
        return c.contains("정리해서기억") || c.contains("정리하고기억")
    }

    fun wantsMemory(raw: String): Boolean {
        val c = compactOf(raw)
        return c.contains("기억") || c.contains("저장")
    }

    /** "메모: 부품 없음" / "메모 부품 없음" → "부품 없음" */
    fun memoOf(raw: String): String {
        val m = Regex("메모\\s*[:：]?\\s*(.+)$").find(raw) ?: return ""
        return m.groupValues[1].trim().trim('"', '\'').take(200)
    }
}

/**
 * "에러코드 OE", "OE 에러 원인", "LG 에러 코드 목록" 같은 조회 요청.
 * 에러/오류/코드/뜻/의미 같은 단어가 있을 때만 반응하므로 앱 이름·기억 검색을
 * 가로채지 않는다.
 */
sealed class LgCodeQuery {
    data class Lookup(val entry: LgErrorCode) : LgCodeQuery()
    object ListAll : LgCodeQuery()
}

object LgCodeCommand {

    private val KEYWORDS = listOf("에러", "오류", "코드", "뜻", "의미", "고장코드")

    fun parse(raw: String): LgCodeQuery? {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 40) return null
        val compact = FieldReportCommand.compactOf(text)
        if (KEYWORDS.none { compact.contains(it) }) return null

        LgErrorDictionary.find(text)?.let { return LgCodeQuery.Lookup(it) }

        // A code may sit inside a longer sentence: look for each code with boundaries.
        for (entry in LgErrorDictionary.entries.sortedByDescending { it.code.length }) {
            val key = LgErrorDictionary.normalize(entry.code)
            val pattern = key.map { Regex.escape(it.toString()) }.joinToString("\\s*")
            if (Regex("(?<![a-z0-9])$pattern(?![a-z0-9])", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                return LgCodeQuery.Lookup(entry)
            }
        }

        if (compact.contains("목록") || compact.contains("전체") || compact.contains("뭐있") ||
            compact.contains("알려") || compact.contains("보여")
        ) {
            return LgCodeQuery.ListAll
        }
        return null
    }
}
