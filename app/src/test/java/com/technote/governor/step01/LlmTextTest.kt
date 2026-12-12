package com.technote.governor.step01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** v0.8: the prompt the phone sends and the answer it reads out loud. */
class LlmTextTest {

    @Test
    fun promptIsTheModelChatTemplate() {
        val prompt = LlmText.buildPrompt("오늘 뭐 해야 해", now = null)
        assertTrue(prompt.startsWith("<|im_start|>system\n"))
        assertTrue(prompt.contains("<|im_end|>\n<|im_start|>user\n오늘 뭐 해야 해<|im_end|>\n"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))
        // HyperCLOVA X SEED has no reasoning block: never send one.
        assertFalse(prompt.contains("think"))
    }

    @Test
    fun promptCarriesTheDateWhenGiven() {
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul"), Locale.KOREA)
        calendar.set(2026, Calendar.DECEMBER, 12, 20, 15, 0)
        val prompt = LlmText.buildPrompt("지금 몇 시야", now = Date(calendar.timeInMillis))
        assertTrue(prompt.contains("12월 12일"))
        assertTrue(prompt.contains("저녁") || prompt.contains("오후"))
    }

    @Test
    fun inputWhitespaceIsCollapsed() {
        assertEquals("카톡 열어", LlmText.cleanInput("  카톡 \n  열어 "))
    }

    @Test
    fun thinkingBlockAndMarkdownAreRemoved() {
        val open = "<" + "think>"
        val close = "<" + "/think>"
        val raw = open + "이건 내부 생각" + close + "\n**답변:** 에어컨 전원을 먼저 끄세요.\n- 그리고 물을 닦으세요."
        val cleaned = LlmText.clean(raw)
        assertFalse(cleaned.contains("내부 생각"))
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("- "))
        assertTrue(cleaned.contains("에어컨 전원을 먼저 끄세요"))
    }

    @Test
    fun atMostThreeSentencesAreKept() {
        val raw = "첫째 문장입니다. 둘째 문장입니다. 셋째 문장입니다. 넷째 문장입니다."
        val cleaned = LlmText.clean(raw, maxSentences = 3)
        assertTrue(cleaned.contains("첫째"))
        assertTrue(cleaned.contains("셋째"))
        assertFalse(cleaned.contains("넷째"))
    }

    @Test
    fun longAnswersAreCutForSpeech() {
        val long = (1..40).joinToString(" ") { "이것은 아주 긴 설명 문장 번호 $it 입니다." }
        val spoken = LlmText.speakable(long)
        assertTrue(spoken.length <= 181)
        assertTrue(spoken.isNotEmpty())
    }

    @Test
    fun emptyAnswerStaysEmpty() {
        assertEquals("", LlmText.clean("   "))
    }

    @Test
    fun stopWordsAreRecognisedAsWholePhrases() {
        assertTrue(LlmText.isStopCommand("멈춰"))
        assertTrue(LlmText.isStopCommand("그만!"))
        assertTrue(LlmText.isStopCommand("스톱"))
        assertFalse(LlmText.isStopCommand("오늘 뭐 해야 해"))
        assertFalse(LlmText.isStopCommand(""))
    }
}
