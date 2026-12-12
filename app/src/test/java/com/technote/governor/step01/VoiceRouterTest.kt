package com.technote.governor.step01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.8 hands-free routing: what a spoken sentence is allowed to mean.
 * The v0.6 bug ("거지 같은 거는 뭐야 이게" taken for an app name) is a test here.
 */
class VoiceRouterTest {

    private fun route(text: String) = VoiceRouter.plan(text).route

    @Test
    fun plainSentenceGoesToTheLocalAi() {
        assertEquals(VoiceRouter.Route.QUESTION, route("거지 같은 거는 뭐야 이게"))
        assertEquals(VoiceRouter.Route.QUESTION, route("에어컨 실외기에서 물이 새면 어떻게 해"))
        assertEquals(VoiceRouter.Route.QUESTION, route("오늘 뭐 해야 해"))
    }

    @Test
    fun appLaunchKeepsWorking() {
        val plan = VoiceRouter.plan("카톡 열어")
        assertEquals(VoiceRouter.Route.APP_OPEN, plan.route)
        assertTrue(plan.appQuery.isNotEmpty())
        assertEquals(VoiceRouter.Route.APP_OPEN, route("유튜브 켜줘"))
        // "설정" means this app's settings screen, not a random app named 설정.
        assertEquals(VoiceRouter.Route.SETTINGS, route("설정 열어"))
    }

    @Test
    fun stopWinsOverEverything() {
        assertEquals(VoiceRouter.Route.STOP, route("멈춰"))
        assertEquals(VoiceRouter.Route.STOP, route("그만"))
        assertEquals(VoiceRouter.Route.STOP, route("스톱"))
    }

    @Test
    fun statusAndRepeatAreWords() {
        assertEquals(VoiceRouter.Route.STATUS, route("지금 뭐야"))
        assertEquals(VoiceRouter.Route.STATUS, route("상태"))
        assertEquals(VoiceRouter.Route.REPEAT, route("다시"))
        assertEquals(VoiceRouter.Route.REPEAT, route("다시 들려줘"))
    }

    @Test
    fun cameraIsNotAnAppLaunch() {
        assertEquals(VoiceRouter.Route.CAMERA, route("사진 찍어"))
        assertEquals(VoiceRouter.Route.CAMERA, route("명판 읽어"))
        // "카메라 열어" is an app launch, not the camera action.
        assertEquals(VoiceRouter.Route.APP_OPEN, route("카메라 열어"))
    }

    @Test
    fun emptyInputIsIgnored() {
        assertEquals(VoiceRouter.Route.EMPTY, route(""))
        assertEquals(VoiceRouter.Route.EMPTY, route("   "))
    }

    @Test
    fun settingsIsReachableByVoice() {
        assertEquals(VoiceRouter.Route.SETTINGS, route("설정"))
        assertEquals(VoiceRouter.Route.SETTINGS, route("진단"))
    }
}
