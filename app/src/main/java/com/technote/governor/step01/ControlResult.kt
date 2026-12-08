package com.technote.governor.step01

/**
 * Result of one accessibility action, in the same shape the app already uses
 * for every other command (screen + text + Korean TTS + evidence verdict).
 */
data class ControlResult(
    val ok: Boolean,
    val title: String,
    val body: String,
    val spoken: String,
    val verdict: String = if (ok) "ALLOW" else "FAIL",
    val stage: String = "CONTROL",
    val packageName: String = ""
) {
    companion object {
        fun inactive(): ControlResult = ControlResult(
            false,
            "접근성 서비스가 꺼져 있습니다",
            "화면 읽기·앱 내부 버튼 누르기는 접근성 서비스를 켜야 동작합니다.\n\n" +
                "1) 아래 '접근성 설정 열기' 버튼을 누릅니다.\n" +
                "2) 설치된 서비스(또는 다운로드한 앱) 목록에서 '통합 로컬 AI'를 찾습니다.\n" +
                "3) 스위치를 켜고 '허용'을 누릅니다.\n" +
                "4) 이 앱으로 돌아와 다시 명령합니다.\n\n" +
                "인터넷은 쓰지 않으며, 화면 내용은 기기 밖으로 나가지 않습니다.",
            "접근성 서비스가 꺼져 있습니다. 접근성 설정에서 통합 로컬 AI를 켜 주세요.",
            "FAIL"
        )

        fun noScreen(): ControlResult = ControlResult(
            false,
            "화면을 읽지 못했습니다",
            "지금 읽을 수 있는 화면이 없습니다. 앱을 하나 열어 둔 상태에서 다시 시도해 주세요.",
            "읽을 수 있는 화면이 없습니다.",
            "FAIL"
        )
    }
}
