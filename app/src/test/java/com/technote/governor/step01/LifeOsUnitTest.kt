package com.technote.governor.step01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.6 JVM unit tests (`./gradlew testDebugUnitTest`).
 *
 * They run the exact pure-Kotlin classes compiled into the APK:
 *  - GovernorStateMachine: IDLE→LOCKED→EVIDENCE→VALIDATE, refused transitions, STOP
 *  - StopWords: only exact "멈춰/취소/중단" forms
 *  - EvidenceChain: hash chain verifies; changing one field or one prev link is caught
 *  - LgErrorDictionary / TechNoteFieldEngine: 25+ codes, extraction, 5-line report
 *  - RoutineCommandParser / RoutineCatalog: list/add/done/briefing
 *  - MemorySearch: partial match, synonym, typo similarity
 *  - CommandChain: 8 steps, compound "사진 읽고 5줄 정리해서 기억해"
 */
class LifeOsUnitTest {

    // ------------------------------------------------------- state machine
    @Test
    fun fullCycleRunsIdleLockedEvidenceValidateIdle() {
        var interrupts = 0
        val m = GovernorStateMachine { interrupts++ }
        assertEquals(GovernorState.IDLE, m.state)
        assertTrue(m.begin())
        assertEquals(GovernorState.LOCKED, m.state)
        assertTrue(m.markEvidence())
        assertEquals(GovernorState.EVIDENCE, m.state)
        assertTrue(m.validate(true))
        assertEquals(GovernorState.VALIDATE, m.state)
        assertTrue(m.complete())
        assertEquals(GovernorState.IDLE, m.state)
        assertEquals(0, interrupts)
        assertEquals(4, m.transitions().count { it.accepted })
    }

    @Test
    fun outOfOrderTransitionsAreRefusedAndLogged() {
        val m = GovernorStateMachine()
        assertFalse(m.markEvidence())
        assertEquals(GovernorState.IDLE, m.state)
        assertTrue(m.begin())
        assertFalse(m.validate(true))
        assertEquals(GovernorState.LOCKED, m.state)
        assertFalse(m.complete())
        assertEquals(GovernorState.LOCKED, m.state)
        assertEquals(3, m.transitions().count { !it.accepted })
        assertTrue(m.statusLine().contains("거부 3회"))
    }

    @Test
    fun secondBeginWhileRunningIsRefused() {
        val m = GovernorStateMachine()
        assertTrue(m.begin())
        assertFalse(m.begin())
        assertEquals(GovernorState.LOCKED, m.state)
    }

    @Test
    fun stopInterruptsAndBumpsGenerationSoQueuedWorkExpires() {
        var interrupted = ""
        val m = GovernorStateMachine { interrupted = it }
        m.begin()
        m.markEvidence()
        val generation = m.generation

        assertTrue(m.stop("멈춰"))
        assertEquals(GovernorState.STOPPED, m.state)
        assertEquals("멈춰", interrupted)
        assertEquals(generation + 1, m.generation)
        assertFalse(m.isActive)
        assertTrue(m.isStopped)

        // a chain step captured with the old generation must see the difference
        assertTrue(m.generation != generation)

        // after STOP a new command can start
        assertTrue(m.begin())
        assertEquals(GovernorState.LOCKED, m.state)
    }

    @Test
    fun stopFromIdleStillInterrupts() {
        var count = 0
        val m = GovernorStateMachine { count++ }
        m.stop("취소")
        assertEquals(1, count)
        assertEquals(GovernorState.STOPPED, m.state)
    }

    @Test
    fun stopWordsOnlyMatchExactForms() {
        for (w in listOf("멈춰", "멈춰!", "취소", "취소해줘", "중단", "중단해", "그만", "stop", "STOP", "스톱")) {
            assertTrue(w, StopWords.isStop(w))
        }
        for (w in listOf("예약 취소", "확인", "취소표", "화면 읽어줘", "멈춰줘봐")) {
            assertFalse(w, StopWords.isStop(w))
        }
    }

    // ----------------------------------------------------------- hash chain
    private fun link(id: Long, prev: String, result: String): EvidenceLink {
        val ts = "2026-12-11T10:00:0$id.000+0900"
        val stage = "COMMAND"
        val command = "명령 $id"
        val decision = "ALLOW"
        val target = ""
        val device = "LGE LG-V500N"
        val hash = EvidenceChain.chainHash(prev, ts, stage, command, decision, target, result, device)
        return EvidenceLink(id, ts, stage, command, decision, target, result, device, prev, hash)
    }

    @Test
    fun intactChainVerifies() {
        val a = link(1, EvidenceChain.GENESIS, "ok-1")
        val b = link(2, a.sha256, "ok-2")
        val c = link(3, b.sha256, "ok-3")
        val res = EvidenceChain.verify(listOf(a, b, c))
        assertTrue(res.detail, res.ok)
        assertEquals(3, res.chained)
        assertEquals(0, res.legacy)
        assertEquals(0, res.broken)
    }

    @Test
    fun changedRecordBreaksItsOwnHash() {
        val a = link(1, EvidenceChain.GENESIS, "ok-1")
        val b = link(2, a.sha256, "ok-2")
        val res = EvidenceChain.verify(listOf(a, b.copy(result = "변조")))
        assertFalse(res.ok)
        assertEquals(1, res.broken)
        assertEquals(2L, res.firstBrokenId)
    }

    @Test
    fun brokenPrevLinkIsDetected() {
        val a = link(1, EvidenceChain.GENESIS, "ok-1")
        val b = link(2, a.sha256, "ok-2")
        val res = EvidenceChain.verify(listOf(a, b.copy(prevSha256 = EvidenceChain.GENESIS)))
        assertFalse(res.ok)
        assertEquals(1, res.broken)
        assertEquals(2L, res.firstBrokenId)
    }

    @Test
    fun removedMiddleRecordBreaksTheChain() {
        val a = link(1, EvidenceChain.GENESIS, "ok-1")
        val b = link(2, a.sha256, "ok-2")
        val c = link(3, b.sha256, "ok-3")
        // b deleted: c still points at b's hash, which no longer matches a.sha256
        val res = EvidenceChain.verify(listOf(a, c))
        assertFalse(res.ok)
        assertEquals(3L, res.firstBrokenId)
    }

    @Test
    fun legacyV05RecordsVerifyWithOldHash() {
        val ts = "2026-12-10T01:00:00.000+0900"
        val legacyHash = EvidenceChain.legacyHash(ts, "COMMAND", "유튜브 열어", "ALLOW", "", "실행", "dev")
        val legacy = EvidenceLink(1, ts, "COMMAND", "유튜브 열어", "ALLOW", "", "실행", "dev", "", legacyHash)
        val fresh = link(2, legacyHash, "ok")
        val res = EvidenceChain.verify(listOf(legacy, fresh))
        assertTrue(res.detail, res.ok)
        assertEquals(1, res.legacy)
        assertEquals(1, res.chained)
    }

    @Test
    fun sha256KnownVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            EvidenceChain.sha256("")
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            EvidenceChain.sha256("abc")
        )
        assertEquals(EvidenceChain.sha256("abc"), EvidenceLogger.sha256("abc"))
    }

    // ---------------------------------------------------- LG codes / report
    @Test
    fun dictionaryHasAtLeast25CodesAndCoversTheBrief() {
        assertTrue(LgErrorDictionary.size() >= 25)
        val codes = LgErrorDictionary.entries.map { LgErrorDictionary.normalize(it.code) }.toSet()
        for (expected in listOf(
            "oe", "ie", "ue", "de", "de1", "de2", "le", "fe", "pe", "te", "cl",
            "ch05", "ch10", "ch21", "ch38", "ch61", "erff", "erdh", "erco", "e3"
        )) {
            assertTrue("missing $expected", codes.contains(expected))
        }
    }

    @Test
    fun findsCodesRegardlessOfCaseAndSpacing() {
        assertEquals("OE", LgErrorDictionary.find("oe")!!.code)
        assertEquals("dE1", LgErrorDictionary.find("DE1")!!.code)
        assertEquals("Er FF", LgErrorDictionary.find("er ff")!!.code)
        assertEquals("Er dH", LgErrorDictionary.find("Er dH")!!.code)
        assertEquals("CH05", LgErrorDictionary.find("ch05")!!.code)
        assertNull(LgErrorDictionary.find("XYZ"))
    }

    @Test
    fun extractsModelCodeAndSymptomFromLabelOcr() {
        val text = "LG\n모델명: F873SW\n에러코드 Er FF\n냉동실 온도가 안 내려감"
        val ex = TechNoteFieldEngine.extract(text)
        assertEquals("F873SW", ex.model)
        assertEquals("Er FF", ex.primaryCode!!.code)
        assertTrue(ex.symptoms.contains("온도 이상"))
    }

    @Test
    fun prefersLongerCodeDE1OverDE() {
        val ex = TechNoteFieldEngine.extract("도어 오류 dE1 표시")
        assertEquals(1, ex.codes.size)
        assertEquals("dE1", ex.primaryCode!!.code)
    }

    @Test
    fun reportHasExactlyFiveStandardLines() {
        val r = TechNoteFieldEngine.buildReport("모델 F873SW\nEr FF", memo = "냉동팬 이물 제거")
        assertEquals(5, r.lines.size)
        assertEquals("[1. 모델] F873SW", r.lines[0])
        assertTrue(r.lines[1].startsWith("[2. 에러/증상] Er FF"))
        assertTrue(r.lines[2].startsWith("[3. 예상원인] 냉동실 증발팬"))
        assertTrue(r.lines[3].startsWith("[4. 점검순서] 1)"))
        assertTrue(r.lines[3].contains("→"))
        assertTrue(r.lines[4].startsWith("[5. 조치메모] 냉동팬 이물 제거"))
        assertEquals(5, r.text.split("\n").size)
        assertTrue(r.headline.contains("F873SW"))
    }

    @Test
    fun reportWithoutCodeKeepsFiveLinesAndGenericChecks() {
        val r = TechNoteFieldEngine.buildReport("그냥 적은 메모")
        assertEquals(5, r.lines.size)
        assertEquals("[1. 모델] 명판 확인 필요", r.lines[0])
        assertTrue(r.lines[1].contains("에러코드 미확인"))
        assertTrue(r.lines[3].contains("1)"))
        assertTrue(r.lines[3].contains("매뉴얼 코드표"))
        assertTrue(r.lines[4].contains(TechNoteFieldEngine.DEFAULT_MEMO))
    }

    @Test
    fun reportRecognizesWashingMachineDrainCode() {
        val r = TechNoteFieldEngine.buildReport(
            "드럼세탁기 모델명 F0C9VDW 표시부 OE\n배수가 안 됩니다"
        )
        assertEquals("F0C9VDW", r.model)
        assertTrue(r.codeLine.contains("OE"))
        assertTrue(r.cause.contains("배수"))
        assertTrue(r.checks.contains("배수 필터"))
    }

    @Test
    fun reportCommandMatchingDoesNotStealOtherCommands() {
        assertTrue(FieldReportCommand.matches("5줄 정리해줘"))
        assertTrue(FieldReportCommand.matches("사진 읽고 5줄 정리해서 기억해"))
        assertTrue(FieldReportCommand.matches("현장 보고서 만들어"))
        assertFalse(FieldReportCommand.matches("할 일 추가 우유 사기"))
        assertFalse(FieldReportCommand.matches("오늘 요약"))
        assertFalse(FieldReportCommand.matches("유튜브 열어"))
        assertTrue(FieldReportCommand.wantsMemory("5줄 정리해서 기억해"))
        assertFalse(FieldReportCommand.wantsMemory("5줄 정리"))
        assertEquals("배수 필터 제거", FieldReportCommand.memoOf("5줄 보고서 메모: 배수 필터 제거"))
    }

    @Test
    fun codeLookupNeedsAnErrorKeyword() {
        val q = LgCodeCommand.parse("에러코드 OE")
        assertTrue(q is LgCodeQuery.Lookup)
        assertEquals("OE", (q as LgCodeQuery.Lookup).entry.code)

        assertTrue(LgCodeCommand.parse("냉장고 Er dH 뜻") is LgCodeQuery.Lookup)
        assertTrue(LgCodeCommand.parse("에러코드 목록") is LgCodeQuery.ListAll)
        assertNull(LgCodeCommand.parse("유튜브 열어"))
        assertNull(LgCodeCommand.parse("기억 찾아줘 코드"))
    }

    // ------------------------------------------------------------ routines
    @Test
    fun parsesRoutineCommands() {
        assertTrue(RoutineCommandParser.parse("루틴 목록") is RoutineCommand.ListAll)
        assertTrue(RoutineCommandParser.parse("루틴") is RoutineCommand.ListAll)
        assertTrue(RoutineCommandParser.parse("오늘 브리핑해줘") is RoutineCommand.Briefing)

        val done = RoutineCommandParser.parse("아침 루틴 완료")
        assertTrue(done is RoutineCommand.Done)
        assertEquals("아침", (done as RoutineCommand.Done).name)

        val add = RoutineCommandParser.parse("루틴 등록 저녁운동 스트레칭, 정리정돈")
        assertTrue(add is RoutineCommand.Add)
        assertEquals("저녁운동", (add as RoutineCommand.Add).name)
        assertTrue(add.items.contains("스트레칭"))
        assertTrue(add.items.contains("정리정돈"))

        assertNull(RoutineCommandParser.parse("할 일 추가 우유 사기"))
    }

    @Test
    fun defaultCatalogHasTheFiveLifeRoutines() {
        val names = RoutineCatalog.defaults.map { it.name }
        assertTrue(names.containsAll(listOf("아침", "출근", "현장", "약복용", "저녁")))
        assertTrue(RoutineCatalog.defaults.size >= 5)
    }

    // -------------------------------------------------------- memory search
    private val memories = listOf(
        "우면동 3층 주차장 월 5만원",
        "약국에서 혈압약 처방받기",
        "관리비 12월 20일 납부",
        "LG 냉장고 오류 Er FF 팬 교체"
    )

    @Test
    fun partialWordMatches() {
        assertEquals(0, MemorySearch.rank("주차", memories).first().index)
        assertEquals(1, MemorySearch.rank("약", memories).first().index)
        assertEquals(2, MemorySearch.rank("관리", memories).first().index)
    }

    @Test
    fun synonymMatchesWithoutExactWord() {
        // 저장된 글에는 "오류"만 있고 "에러"는 없다
        val hits = MemorySearch.rank("에러", memories)
        assertTrue(hits.isNotEmpty())
        assertEquals(3, hits.first().index)
        assertTrue(hits.first().matchedBy.startsWith("동의어"))
    }

    @Test
    fun typoStillFindsTheMemory() {
        val hits = MemorySearch.rank("냉장구", memories)
        assertTrue(hits.isNotEmpty())
        assertEquals(3, hits.first().index)
    }

    @Test
    fun unrelatedQueryFindsNothing() {
        assertTrue(MemorySearch.rank("자동차보험", memories).isEmpty())
        assertTrue(MemorySearch.rank("", memories).isEmpty())
    }

    @Test
    fun ranksBetterMatchesFirst() {
        val items = listOf("주차", "주차장 관리", "관리비")
        val hits = MemorySearch.rank("주차", items)
        assertEquals(0, hits.first().index)
        assertTrue(hits.first().score > 100)
    }

    // ---------------------------------------------------------- chain split
    @Test
    fun splitsCompoundFieldCommand() {
        assertEquals(
            listOf("사진 읽고", "5줄 정리해서 기억해"),
            CommandChain.split("사진 읽고 5줄 정리해서 기억해")
        )
    }

    @Test
    fun chainSupportsEightStepsAndCapsThere() {
        val eight = (1..8).joinToString(" 그리고 ") { "앱$it 열어" }
        assertEquals(8, CommandChain.split(eight).size)
        assertEquals(8, CommandChain.MAX_STEPS)

        val ten = (1..10).joinToString(" 그리고 ") { "앱$it 열어" }
        assertEquals(8, CommandChain.split(ten).size)
    }

    @Test
    fun photoVerbDoesNotBreakReportWord() {
        // "보고서" must not be split at "보고"
        assertEquals(1, CommandChain.split("현장 보고서 만들어").size)
        assertEquals(1, CommandChain.split("화면 읽어줘").size)
        assertEquals(
            listOf("유튜브 열어", "화면 읽어줘"),
            CommandChain.split("유튜브 열어 그리고 화면 읽어줘")
        )
    }
}
