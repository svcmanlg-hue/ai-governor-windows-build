package com.technote.governor.step01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.9 spoken assistant grammar. Each sentence must mean exactly one thing:
 * a memory, a task, the next task, a completion, or a 5-line report — and a
 * real question must stay a question (the v0.6 lesson: an app name was guessed
 * out of a sentence and the assistant launched the wrong thing).
 */
class AssistantVoiceTest {

    private fun parse(text: String) = VoiceAssistant.parse(text)

    // ------------------------------------------------------------- memories
    @Test
    fun rememberSavesWhatWasSaid() {
        val cmd = parse("기억해 관리비 12월 20일 납부") as AssistantCommand.Remember
        assertEquals("관리비 12월 20일 납부", cmd.content)

        val memo = parse("메모해 우면동 3층 열쇠는 관리실") as AssistantCommand.Remember
        assertEquals("우면동 3층 열쇠는 관리실", memo.content)

        // The recogniser sometimes drops or moves the space.
        val tight = parse("기억해관리비 12월 20일") as AssistantCommand.Remember
        assertEquals("관리비 12월 20일", tight.content)
    }

    @Test
    fun rememberWithoutContentIsStillRemember() {
        val cmd = parse("기억해") as AssistantCommand.Remember
        assertEquals("", cmd.content)
    }

    @Test
    fun recallSentencesAreRecall() {
        assertEquals(AssistantCommand.Recall, parse("기억 알려줘"))
        assertEquals(AssistantCommand.Recall, parse("아까 뭐라고 했지"))
        assertEquals(AssistantCommand.Recall, parse("최근 기억"))
        assertEquals(AssistantCommand.Recall, parse("기억"))
    }

    @Test
    fun findAndRecallAreDifferent() {
        val find = parse("기억 찾아줘 관리비") as AssistantCommand.Find
        assertEquals("관리비", find.keyword)
        // "기억 알려줘" must not become a search for "알려줘".
        assertEquals(AssistantCommand.Recall, parse("기억 알려줘"))
    }

    // ---------------------------------------------------------------- tasks
    @Test
    fun addTaskSavesWhatWasSaid() {
        val a = parse("할 일 추가 우유 사기") as AssistantCommand.AddTask
        assertEquals("우유 사기", a.content)

        val b = parse("해야 할 일 냉장고 부품 챙기기") as AssistantCommand.AddTask
        assertEquals("냉장고 부품 챙기기", b.content)

        val c = parse("할일추가 현장 사진 정리") as AssistantCommand.AddTask
        assertEquals("현장 사진 정리", c.content)
    }

    @Test
    fun taskQuestionIsNextTaskNotAnAdd() {
        assertEquals(AssistantCommand.NextTask, parse("해야 할 일"))
        assertEquals(AssistantCommand.NextTask, parse("할 일 추가 뭐야"))
        assertEquals(AssistantCommand.NextTask, parse("오늘 할 일"))
        assertEquals(AssistantCommand.NextTask, parse("다음 뭐 해야 해"))
        assertEquals(AssistantCommand.NextTask, parse("지금 뭐 해"))
        assertEquals(AssistantCommand.NextTask, parse("다음 할 일"))
    }

    @Test
    fun doneSentencesAreDone() {
        assertEquals(AssistantCommand.Done(""), parse("완료"))
        assertEquals(AssistantCommand.Done(""), parse("다 했어"))
        assertEquals(AssistantCommand.Done(""), parse("했어"))
        assertEquals(AssistantCommand.Done(""), parse("끝났어"))

        val byName = parse("완료 우유 사기") as AssistantCommand.Done
        assertEquals("우유 사기", byName.content)
    }

    @Test
    fun aQuestionAboutHavingDoneSomethingIsNotDone() {
        assertNull(parse("이거 어떻게 했어"))
        assertNull(parse("어제는 왜 안 됐어"))
    }

    // -------------------------------------------------------------- reports
    @Test
    fun reportTakesTheContentAfterTheWord() {
        val r = parse("보고서 냉장고 Er FF 팬 소음") as AssistantCommand.Report
        assertTrue(r.content.contains("냉장고"))

        // "5줄 보고서 만들어 메모: 배수 필터 이물 제거" → memo kept, filler dropped
        val photo = parse("5줄 보고서 만들어 메모: 배수 필터 이물 제거") as AssistantCommand.Report
        assertTrue(photo.content.startsWith("메모"))
        assertEquals("배수 필터 이물 제거", VoiceAssistant.memoOf(photo.content))
        assertEquals("", VoiceAssistant.textWithoutMemo(photo.content))
    }

    @Test
    fun bareReportAsksForContent() {
        assertEquals(AssistantCommand.Report(""), parse("보고서"))
        assertEquals(AssistantCommand.Report(""), parse("5줄 보고서 만들어줘"))
        assertEquals(AssistantCommand.Report(""), parse("보고서 보여줘"))
    }

    // ------------------------------------------------------- not commands
    @Test
    fun realQuestionsAndAppLaunchesStayOut() {
        assertNull(parse("거지 같은 거는 뭐야 이게"))
        assertNull(parse("에어컨 실외기에서 물이 새면 어떻게 해"))
        assertNull(parse("카톡 열어"))
        assertNull(parse("유튜브 켜줘"))
        assertNull(parse("사진 찍어"))
        assertNull(parse("멈춰"))
        assertNull(parse(""))
    }

    @Test
    fun briefingIsRecognised() {
        assertEquals(AssistantCommand.Briefing, parse("오늘 브리핑해줘"))
    }

    @Test
    fun voiceScreenReturnIsItsOwnSentence() {
        assertTrue(VoiceAssistant.isVoiceScreenCommand("음성 비서"))
        assertTrue(VoiceAssistant.isVoiceScreenCommand("피클 돌아가"))
        assertTrue(VoiceAssistant.isVoiceScreenCommand("돌아가"))
        // It must not swallow real assistant sentences.
        assertEquals(false, VoiceAssistant.isVoiceScreenCommand("오늘 할 일"))
        assertEquals(false, VoiceAssistant.isVoiceScreenCommand("기억 알려줘"))
    }

    // --------------------------------------------------------- spoken text
    @Test
    fun nextTaskSpeechAsksForDone() {
        val spoken = VoiceAssistant.nextTaskSpeech("3층 관리비 확인")
        assertTrue(spoken.startsWith("지금 할 일은 3층 관리비 확인 입니다."))
        assertTrue(spoken.contains("완료라고 말해"))
    }

    @Test
    fun doneSpeechContinuesWithTheNextTask() {
        val withNext = VoiceAssistant.taskDoneSpeech("우유 사기", "관리비 확인")
        assertTrue(withNext.contains("완료했습니다: 우유 사기"))
        assertTrue(withNext.contains("다음 할 일은 관리비 확인"))

        val last = VoiceAssistant.taskDoneSpeech("우유 사기", null)
        assertTrue(last.contains("남은 할 일이 없습니다"))
    }

    @Test
    fun recallSpeechReadsAtMostThree() {
        val spoken = VoiceAssistant.recallSpeech(listOf("하나", "둘", "셋", "넷"))
        assertTrue(spoken.contains("최근 기억 3건"))
        assertTrue(spoken.contains("하나"))
        assertTrue(!spoken.contains("넷"))
    }

    @Test
    fun taskAddedSpeechReportsTheCount() {
        val spoken = VoiceAssistant.taskAddedSpeech("우유 사기", 4)
        assertTrue(spoken.contains("할 일 추가했습니다: 우유 사기"))
        assertTrue(spoken.contains("남은 할 일 4개"))
    }

    @Test
    fun spokenTextIsClippedForTheBigFont() {
        val long = "가".repeat(300)
        assertTrue(VoiceAssistant.nextTaskSpeech(long).length < 140)
    }

    // -------------------------------------------------------- next task pick
    @Test
    fun theFrontTaskIsTheOldestOpenOne() {
        val older = TaskItem(7, "먼저 한 일", 1_000, false)
        val newer = TaskItem(3, "나중 일", 5_000, false)
        assertEquals(older, VoiceAssistant.frontTask(listOf(newer, older)))
        // Same timestamp: the smaller id wins, so the answer is stable.
        assertEquals(
            TaskItem(2, "가", 1_000, false),
            VoiceAssistant.frontTask(
                listOf(TaskItem(9, "나", 1_000, false), TaskItem(2, "가", 1_000, false))
            )
        )
        assertNull(VoiceAssistant.frontTask(emptyList()))
    }
}
