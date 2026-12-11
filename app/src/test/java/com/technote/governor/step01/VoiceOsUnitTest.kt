package com.technote.governor.step01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * v0.7.0-voiceos unit tests: the voice loop state, the big-subtitle card format,
 * the spoken-intent matcher, the Vosk JSON reader and the model layout check.
 * All of it is plain Kotlin, so these run on the desktop JVM exactly as the
 * phone runs them.
 */
class VoiceOsUnitTest {

    @get:Rule
    val temp = TemporaryFolder()

    // ------------------------------------------------------------ voice loop
    @Test
    fun voiceLoopStartsIdle() {
        val loop = VoiceLoop()
        assertEquals(VoicePhase.IDLE, loop.state.phase)
        assertEquals("대기", loop.state.phase.label)
        assertFalse(loop.isListening)
    }

    @Test
    fun beginListeningClearsPreviousTurn() {
        val loop = VoiceLoop()
        loop.heard("화면 읽어줘")
        loop.finished("제목", "본문", "다음")
        loop.beginListening("폰 내장 Vosk")
        assertEquals(VoicePhase.LISTENING, loop.state.phase)
        assertTrue(loop.isListening)
        assertEquals("", loop.state.heard)
        assertEquals("", loop.state.resultTitle)
        assertEquals("폰 내장 Vosk", loop.state.detail)
    }

    @Test
    fun partialOnlyWhileListening() {
        val loop = VoiceLoop()
        loop.updatePartial("무시됨")
        assertEquals("", loop.state.heard)
        loop.beginListening()
        loop.updatePartial("화면 읽")
        assertEquals("화면 읽", loop.state.heard)
        assertEquals(VoicePhase.LISTENING, loop.state.phase)
    }

    @Test
    fun heardMovesToRunningAndCleansText() {
        val loop = VoiceLoop()
        loop.beginListening()
        loop.heard("지금  뭐야\n")
        assertEquals(VoicePhase.RUNNING, loop.state.phase)
        assertEquals("지금 뭐야", loop.state.heard)
    }

    @Test
    fun finishedShowsResultAndNextAction() {
        val loop = VoiceLoop()
        loop.heard("오늘 뭐해")
        loop.finished("오늘 브리핑", "루틴 5개 중 2개 완료", "할 일: 우유 사기")
        assertEquals(VoicePhase.DONE, loop.state.phase)
        assertEquals("오늘 브리핑", loop.state.resultTitle)
        assertEquals("할 일: 우유 사기", loop.state.nextAction)
    }

    @Test
    fun standbyKeepsLastTurnVisible() {
        val loop = VoiceLoop()
        loop.heard("사진 읽어줘")
        loop.finished("사진 글자", "3줄", "할 일")
        loop.standby()
        assertEquals(VoicePhase.IDLE, loop.state.phase)
        assertEquals("사진 글자", loop.state.resultTitle)
    }

    @Test
    fun stopFromListeningLeavesNoHalfHeardSentence() {
        val loop = VoiceLoop()
        loop.beginListening()
        loop.updatePartial("사진")
        loop.stopped("STOP 버튼")
        assertEquals(VoicePhase.STOPPED, loop.state.phase)
        assertEquals("", loop.state.heard)
        assertEquals("중단됨", loop.state.resultTitle)
        assertEquals("STOP 버튼", loop.state.detail)
        assertFalse(loop.isListening)
    }

    @Test
    fun stopFromDoneIsRecorded() {
        val loop = VoiceLoop()
        loop.finished("결과", "본문", "다음")
        loop.stopped("말로 STOP")
        assertEquals(VoicePhase.STOPPED, loop.state.phase)
    }

    @Test
    fun notHeardIsAnHonestFailureNotASuccess() {
        val loop = VoiceLoop()
        loop.beginListening()
        loop.notHeard("목소리를 알아듣지 못했습니다")
        assertEquals(VoicePhase.DONE, loop.state.phase)
        assertEquals("못 들었습니다", loop.state.resultTitle)
        assertEquals("", loop.state.heard)
    }

    // ----------------------------------------------------------- subtitle HUD
    @Test
    fun clipCollapsesWhitespaceAndEllipsizes() {
        assertEquals("가 나 다", SubtitleHud.clean(" 가 \n 나\t다 "))
        assertEquals("12345…", SubtitleHud.clip("1234567890", 6))
        assertEquals("", SubtitleHud.clip("아무거나", 0))
    }

    @Test
    fun cardUsesPlaceholdersWhenEmpty() {
        val card = SubtitleHud.card("", "", "", "")
        assertEquals("—", card.heard)
        assertEquals("—", card.result)
        assertEquals(SubtitleHud.defaultNextHint(), card.nextAction)
    }

    @Test
    fun cardDoesNotRepeatTheTitle() {
        val card = SubtitleHud.card(
            "화면 읽어줘",
            "실행 — 유튜브",
            "실행 — 유튜브\n패키지: com.google.youtube\n판정: 허용",
            "할 일: 우유 사기"
        )
        assertFalse(card.result.startsWith("실행 — 유튜브 — "))
        assertTrue(card.result.startsWith("실행 — 유튜브"))
    }

    @Test
    fun cardJoinsDifferentTitleAndBody() {
        val card = SubtitleHud.card("명령", "실행 실패", "앱을 찾지 못했습니다", "다시 말해보세요")
        assertEquals("실행 실패 — 앱을 찾지 못했습니다", card.result)
    }

    @Test
    fun nextActionPrefersAnOpenTask() {
        val next = SubtitleHud.nextAction(listOf("우유 사기", "전화하기"), listOf("아침 루틴"))
        assertTrue(next.startsWith("할 일: 우유 사기"))
        assertTrue(next.contains("완료"))
    }

    @Test
    fun nextActionFallsBackToRoutine() {
        val next = SubtitleHud.nextAction(emptyList(), listOf("저녁 운동"))
        assertTrue(next.startsWith("루틴: 저녁 운동"))
        assertTrue(next.contains("루틴 완료"))
    }

    @Test
    fun nextActionFallsBackToHint() {
        assertEquals(SubtitleHud.defaultNextHint(), SubtitleHud.nextAction(emptyList(), emptyList()))
        assertTrue(SubtitleHud.defaultNextHint().contains("화면 읽어줘"))
    }

    @Test
    fun nextActionIsClippedToTheCardWidth() {
        val next = SubtitleHud.nextAction(listOf("가".repeat(200)), emptyList())
        assertTrue(next.length <= SubtitleHud.MAX_NEXT)
    }

    @Test
    fun statusLineNamesPhaseAndEngine() {
        val line = SubtitleHud.statusLine(VoicePhase.LISTENING, "폰 내장 Vosk")
        assertTrue(line.contains("듣는 중"))
        assertTrue(line.contains("폰 내장 Vosk"))
        assertTrue(SubtitleHud.statusLine(VoicePhase.IDLE, "").contains("음성 엔진 확인 중"))
    }

    @Test
    fun statusSpokenSaysPhaseAndNextAction() {
        val spoken = SubtitleHud.statusSpoken(
            VoicePhase.DONE, "오늘 뭐해", "오늘 브리핑", "할 일: 우유 사기"
        )
        assertTrue(spoken.contains("완료"))
        assertTrue(spoken.contains("오늘 뭐해"))
        assertTrue(spoken.contains("우유 사기"))
        assertTrue(spoken.trim().endsWith("."))
    }

    // ------------------------------------------------------- voice intents
    @Test
    fun statusIntent() {
        assertEquals(VoiceIntent.Status, VoiceCommandMatcher.match("지금 뭐야"))
        assertEquals(VoiceIntent.Status, VoiceCommandMatcher.match("지금  뭐 해?"))
        assertEquals(VoiceIntent.Status, VoiceCommandMatcher.match("상태 알려줘"))
    }

    @Test
    fun repeatIntent() {
        assertEquals(VoiceIntent.Repeat, VoiceCommandMatcher.match("다시 말해줘"))
        assertEquals(VoiceIntent.Repeat, VoiceCommandMatcher.match("다시 말해 줘."))
        assertEquals(VoiceIntent.Repeat, VoiceCommandMatcher.match("한 번 더 말해줘"))
    }

    @Test
    fun rereadMeansReadTheScreenAgain() {
        assertEquals(VoiceIntent.Run("화면 읽어줘"), VoiceCommandMatcher.match("다시 읽어줘"))
    }

    @Test
    fun todayMeansTheBriefing() {
        assertEquals(VoiceIntent.Run("오늘 브리핑해줘"), VoiceCommandMatcher.match("오늘 뭐해"))
        assertEquals(VoiceIntent.Run("오늘 브리핑해줘"), VoiceCommandMatcher.match("브리핑해줘"))
    }

    @Test
    fun hudSizeIntents() {
        assertEquals(VoiceIntent.HudFull, VoiceCommandMatcher.match("자막만 크게"))
        assertEquals(VoiceIntent.HudFull, VoiceCommandMatcher.match("큰 글씨"))
        assertEquals(VoiceIntent.HudCompact, VoiceCommandMatcher.match("원래대로"))
    }

    @Test
    fun existingCommandsAreNotStolen() {
        // v0.3~v0.6 routers must still get these unchanged.
        assertNull(VoiceCommandMatcher.match("화면 읽어줘"))
        assertNull(VoiceCommandMatcher.match("사진 읽어줘"))
        assertNull(VoiceCommandMatcher.match("사진 읽고 5줄 정리"))
        assertNull(VoiceCommandMatcher.match("할 일 추가 우유 사기"))
        assertNull(VoiceCommandMatcher.match("오늘 요약"))
        assertNull(VoiceCommandMatcher.match("유튜브 켜줘"))
        assertNull(VoiceCommandMatcher.match("멈춰"))
        assertNull(VoiceCommandMatcher.match(""))
        assertNull(VoiceCommandMatcher.match("가".repeat(40)))
    }

    @Test
    fun canonicalTextIsWhatTheOldRoutersUnderstand() {
        assertEquals("오늘 브리핑해줘", VoiceCommandMatcher.canonical(VoiceCommandMatcher.match("오늘 뭐해")!!))
        assertEquals("화면 읽어줘", VoiceCommandMatcher.canonical(VoiceCommandMatcher.match("다시 읽어줘")!!))
        assertEquals("다시 말해줘", VoiceCommandMatcher.canonical(VoiceIntent.Repeat))
        assertEquals("지금 뭐야", VoiceCommandMatcher.canonical(VoiceIntent.Status))
    }

    @Test
    fun normalizeStripsPunctuationForVoskOutput() {
        assertEquals("화면읽어줘", VoiceCommandMatcher.normalize(" 화면 읽어줘. "))
    }

    // ------------------------------------------------------------ Vosk JSON
    @Test
    fun voskResultJson() {
        assertEquals("화면 읽어줘", VoskJson.text("{\"text\" : \"화면 읽어줘\"}"))
        assertEquals("", VoskJson.text("{\"text\" : \"\"}"))
        assertEquals("오늘 뭐해", VoskJson.text("{\"text\":\"오늘 뭐해\"}"))
    }

    @Test
    fun voskPartialJson() {
        assertEquals("지금", VoskJson.partial("{\"partial\" : \"지금\"}"))
        assertEquals("", VoskJson.partial("{\"partial\" : \"\"}"))
    }

    @Test
    fun voskJsonHandlesEscapesAndMissingKeys() {
        assertEquals("그는 \"좋다\"라고 말했다", VoskJson.text("{\"text\":\"그는 \\\"좋다\\\"라고 말했다\"}"))
        assertEquals("", VoskJson.text("{\"partial\":\"음\"}"))
        assertEquals("", VoskJson.text("not json"))
        assertEquals("가", VoskJson.value("{\"text\":\"\\uAC00\"}", "text"))
    }

    // -------------------------------------------------------- model layout
    @Test
    fun modelLayoutListsWhatIsMissing() {
        val dir = temp.newFolder("vosk-empty")
        assertEquals(VoskModelLayout.REQUIRED_FILES.size, VoskModelLayout.missing(dir).size)
        assertFalse(VoskModelLayout.isComplete(dir))
    }

    @Test
    fun modelLayoutRejectsEmptyFiles() {
        val dir = temp.newFolder("vosk-empty-files")
        for (rel in VoskModelLayout.REQUIRED_FILES) {
            val f = File(dir, rel)
            f.parentFile.mkdirs()
            f.writeText("")
        }
        assertFalse(VoskModelLayout.isComplete(dir))
        assertEquals(VoskModelLayout.REQUIRED_FILES.size, VoskModelLayout.missing(dir).size)
    }

    @Test
    fun modelLayoutAcceptsTheRealFileSet() {
        val dir = temp.newFolder("vosk-full")
        for (rel in VoskModelLayout.REQUIRED_FILES) {
            val f = File(dir, rel)
            f.parentFile.mkdirs()
            f.writeText("x")
        }
        assertTrue(VoskModelLayout.isComplete(dir))
        assertTrue(VoskModelLayout.missing(dir).isEmpty())
    }

    @Test
    fun markerMustMatchTheBundledUuid() {
        val marker = File(temp.newFolder("vosk-marker"), "vosk-ko.uuid")
        assertFalse(VoskModelLayout.markerMatches(marker, "abc"))
        marker.writeText("abc")
        assertTrue(VoskModelLayout.markerMatches(marker, "abc"))
        assertFalse(VoskModelLayout.markerMatches(marker, "other"))
        assertFalse(VoskModelLayout.markerMatches(marker, ""))
        assertNotNull(VoskModelLayout.REQUIRED_FILES.firstOrNull { it == "am/final.mdl" })
    }
}
