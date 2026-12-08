package com.technote.governor.step01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.4 JVM unit tests (`./gradlew testDebugUnitTest`).
 *
 * They run the exact pure-Kotlin classes that are compiled into the APK:
 * the control command parser, the UI node matcher, the screen summary, and the
 * financial block policy. The same rules are also exercised by
 * tools/ControlCheck.kt from a plain JVM.
 */
class ControlUnitTest {

    // ------------------------------------------------------------- parser
    @Test
    fun readsScreen() {
        assertEquals(ControlCommand.ReadScreen, ControlCommandParser.parse("화면 읽어줘"))
        assertEquals(ControlCommand.ReadScreen, ControlCommandParser.parse("지금 화면 읽어줘"))
    }

    @Test
    fun pressesNamedButton() {
        val command = ControlCommandParser.parse("확인 눌러줘")
        assertTrue(command is ControlCommand.Click)
        assertEquals("확인", (command as ControlCommand.Click).target)
        assertEquals("설정", (ControlCommandParser.parse("설정 버튼 눌러줘") as ControlCommand.Click).target)
    }

    @Test
    fun scrollsAndNavigates() {
        assertEquals(ControlCommand.ScrollDown, ControlCommandParser.parse("아래로 내려줘"))
        assertEquals(ControlCommand.ScrollUp, ControlCommandParser.parse("위로 올려줘"))
        assertEquals(ControlCommand.Back, ControlCommandParser.parse("뒤로 가기"))
        assertEquals(ControlCommand.Home, ControlCommandParser.parse("홈으로"))
    }

    @Test
    fun doesNotStealOtherCommands() {
        assertNull(ControlCommandParser.parse("사진 읽어줘"))
        assertNull(ControlCommandParser.parse("유튜브 켜줘"))
        assertNull(ControlCommandParser.parse("할 일 추가 우유 사기"))
        assertNull(ControlCommandParser.parse("기억 찾아줘 관리비"))
    }

    @Test
    fun splitsSpokenChain() {
        assertEquals(
            listOf("유튜브 열어", "화면 읽어줘"),
            CommandChain.split("유튜브 열어 그리고 화면 읽어줘")
        )
        assertEquals(1, CommandChain.split("화면 읽어줘").size)
    }

    // -------------------------------------------------------------- matcher
    private val screen = listOf(
        UiNode(text = "설정"),
        UiNode(text = "확인", clickable = true),
        UiNode(text = "", description = "뒤로", clickable = true),
        UiNode(text = "자동저장", clickable = true),
        UiNode(text = "환경저장", clickable = true)
    )

    @Test
    fun findsExactText() {
        val match = UiNodeMatcher.find("확인", screen)
        assertNotNull(match)
        assertEquals(1, match!!.index)
        assertEquals(UiNodeMatcher.SCORE_TEXT_EXACT, match.score)
    }

    @Test
    fun findsContentDescription() {
        val match = UiNodeMatcher.find("뒤로", screen)
        assertNotNull(match)
        assertEquals(2, match!!.index)
    }

    @Test
    fun reportsAmbiguousCandidates() {
        val match = UiNodeMatcher.find("저장", screen)
        assertNotNull(match)
        assertTrue(match!!.ambiguous)
        assertTrue(match.candidates.size >= 2)
    }

    @Test
    fun missingTextIsNull() {
        assertNull(UiNodeMatcher.find("프린터", screen))
    }

    // -------------------------------------------------------------- summary
    @Test
    fun summaryDeduplicatesAndSpeaks() {
        val summary = ScreenTextSummary.summarize(
            listOf("설정", "설정", "Wi-Fi", " ", "블루투스 및 연결"),
            "설정"
        )
        assertEquals(3, summary.lineCount)
        assertEquals("설정", summary.lines.first())
        assertTrue(summary.spoken.contains("설정 화면"))
        assertTrue(ScreenTextSummary.summarize(emptyList(), "설정").empty)
    }

    // --------------------------------------------------------------- policy
    @Test
    fun financialForegroundBlocksEveryAction() {
        for (pkg in listOf(
            "com.kakaobank.channel", "viva.republica.toss", "com.kbcard.cxh.appcard",
            "com.shinhan.sbank", "com.wooribank.smart.npib", "com.hanabank.ebk.channel.android.hananbank",
            "com.nh.smartbanking", "com.samsung.android.spay", "com.kakaopay.app"
        )) {
            val kind = ControlPolicy.foregroundKind(pkg, "com.technote.governor.step01")
            assertEquals(ForegroundKind.FINANCIAL, kind)
            for (action in ControlAction.values()) {
                assertTrue("$pkg $action", ControlPolicy.isBlocked(action, kind))
            }
        }
    }

    @Test
    fun normalAppIsAllowed() {
        val kind = ControlPolicy.foregroundKind("com.google.android.youtube", "com.technote.governor.step01")
        assertEquals(ForegroundKind.OTHER, kind)
        assertFalse(ControlPolicy.isBlocked(ControlAction.READ_SCREEN, kind))
    }

    @Test
    fun financialButtonKeywordIsRefused() {
        assertNotNull(AppNameMatcher.blockedCommandKeyword("결제"))
        assertNull(AppNameMatcher.blockedCommandKeyword("확인"))
    }
}
