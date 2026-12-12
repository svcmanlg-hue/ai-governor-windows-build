package com.technote.governor.step01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.8: a person with no hands answers questions by voice only. */
class VoiceChoiceTest {

    @Test
    fun yesAndNoInTheWayPeopleActuallySpeak() {
        listOf("예", "네", "응", "그래", "좋아", "맞아", "오케이", "어").forEach {
            assertEquals("$it 는 예", VoiceChoice.Kind.YES, VoiceChoice.parse(it).kind)
        }
        listOf("아니", "아니오", "아뇨", "싫어", "취소", "됐어").forEach {
            assertEquals("$it 는 아니오", VoiceChoice.Kind.NO, VoiceChoice.parse(it).kind)
        }
    }

    @Test
    fun numbersAreUnderstood() {
        assertEquals(1, VoiceChoice.parse("1번").number)
        assertEquals(2, VoiceChoice.parse("2번").number)
        assertEquals(1, VoiceChoice.parse("일 번").number)
        assertEquals(3, VoiceChoice.parse("세 번째").number)
        assertEquals(2, VoiceChoice.parse("둘").number)
        assertEquals(VoiceChoice.Kind.NUMBER, VoiceChoice.parse("3").kind)
    }

    @Test
    fun outOfRangeNumberIsNotANumber() {
        assertEquals(VoiceChoice.Kind.NONE, VoiceChoice.parse("5번", optionCount = 2).kind)
    }

    @Test
    fun unknownSpeechIsNotAChoice() {
        assertEquals(VoiceChoice.Kind.NONE, VoiceChoice.parse("그거 암거나").kind)
        assertEquals(VoiceChoice.Kind.NONE, VoiceChoice.parse("").kind)
    }

    @Test
    fun questionReadsOutLoudWithNumbers() {
        val question = VoiceChoice.question(listOf("카카오톡", "카톡", "카카오페이지"))
        assertTrue(question.contains("1번 카카오톡"))
        assertTrue(question.contains("2번 카톡"))
        assertTrue(question.contains("번호"))
    }
}
