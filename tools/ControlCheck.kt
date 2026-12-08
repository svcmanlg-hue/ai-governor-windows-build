package com.technote.governor.step01

/**
 * Desktop (JVM) check of the v0.4 remote-control rules compiled into the APK:
 *  - spoken control command parser (read / press / scroll / back / home)
 *  - spoken sentence chain splitter
 *  - UI node text matching (what "확인 눌러줘" hits on screen)
 *  - screen text summary
 *	- financial block policy (read/press/scroll/back/home all refused)
 *
 * Run from the repo root:
 *   java -cp <kotlin-compiler-embeddable.jar>:<kotlin-stdlib.jar> \
 *     org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib \
 *     -classpath <kotlin-stdlib.jar> -d /tmp/control-out \
 *     tools/ControlCheck.kt \
 *     app/src/main/java/com/technote/governor/step01/AppNameMatcher.kt \
 *     app/src/main/java/com/technote/governor/step01/ControlCommand.kt \
 *     app/src/main/java/com/technote/governor/step01/UiScreen.kt
 *   java -cp /tmp/control-out:<kotlin-stdlib.jar> com.technote.governor.step01.ControlCheckKt
 */
object ControlCheck {
    private var passed = 0
    private var failed = 0

    private fun check(name: String, expected: Boolean, detail: String = "") {
        if (expected) {
            passed++
            println("PASS  $name")
        } else {
            failed++
            println("FAIL  $name  $detail")
        }
    }

    private fun cmd(raw: String): String = ControlCommandParser.parse(raw)?.let { describe(it) } ?: "null"

    private fun describe(c: ControlCommand): String = when (c) {
        ControlCommand.ReadScreen -> "READ"
        is ControlCommand.Click -> "CLICK:${c.target}"
        ControlCommand.ScrollDown -> "SCROLL_DOWN"
        ControlCommand.ScrollUp -> "SCROLL_UP"
        ControlCommand.Back -> "BACK"
        ControlCommand.Home -> "HOME"
    }

    @JvmStatic
    fun main(args: Array<String>) {
        println("== 접근성 명령 파서 ==")
        check("'화면 읽어줘'", cmd("화면 읽어줘") == "READ", cmd("화면 읽어줘"))
        check("'화면 읽어'", cmd("화면 읽어") == "READ", cmd("화면 읽어"))
        check("'읽어줘'", cmd("읽어줘") == "READ", cmd("읽어줘"))
        check("'지금 화면 읽어줘'", cmd("지금 화면 읽어줘") == "READ", cmd("지금 화면 읽어줘"))
        check("'확인 눌러줘'", cmd("확인 눌러줘") == "CLICK:확인", cmd("확인 눌러줘"))
        check("'설정 버튼 눌러줘' → 설정", cmd("설정 버튼 눌러줘") == "CLICK:설정", cmd("설정 버튼 눌러줘"))
        check("'유튜브에서 좋아요 눌러줘' → 좋아요", cmd("유튜브에서 좋아요 눌러줘") == "CLICK:좋아요", cmd("유튜브에서 좋아요 눌러줘"))
        check("'확인 클릭해줘'", cmd("확인 클릭해줘") == "CLICK:확인", cmd("확인 클릭해줘"))
        check("'메뉴 탭해줘'", cmd("메뉴 탭해줘") == "CLICK:메뉴", cmd("메뉴 탭해줘"))
        check("'아래로 내려줘'", cmd("아래로 내려줘") == "SCROLL_DOWN", cmd("아래로 내려줘"))
        check("'스크롤 내려줘'", cmd("스크롤 내려줘") == "SCROLL_DOWN", cmd("스크롤 내려줘"))
        check("'위로 올려줘'", cmd("위로 올려줘") == "SCROLL_UP", cmd("위로 올려줘"))
        check("'화면 올려줘'", cmd("화면 올려줘") == "SCROLL_UP", cmd("화면 올려줘"))
        check("'뒤로 가기'", cmd("뒤로 가기") == "BACK", cmd("뒤로 가기"))
        check("'뒤로가기'", cmd("뒤로가기") == "BACK", cmd("뒤로가기"))
        check("'이전 화면으로'", cmd("이전 화면으로") == "BACK", cmd("이전 화면으로"))
        check("'홈으로'", cmd("홈으로") == "HOME", cmd("홈으로"))
        check("'홈 화면으로 가줘'", cmd("홈 화면으로 가줘") == "HOME", cmd("홈 화면으로 가줘"))
        check("'뒤로 버튼 눌러줘' → 누르기", cmd("뒤로 버튼 눌러줘") == "CLICK:뒤로", cmd("뒤로 버튼 눌러줘"))

        println("== 다른 기능을 가로채지 않기 ==")
        check("'사진 읽어줘' → OCR(제어 아님)", cmd("사진 읽어줘") == "null", cmd("사진 읽어줘"))
        check("'글자 읽어줘' → OCR(제어 아님)", cmd("글자 읽어줘") == "null", cmd("글자 읽어줘"))
        check("'카메라로 글자 읽기' → OCR(제어 아님)", cmd("카메라로 글자 읽기") == "null", cmd("카메라로 글자 읽기"))
        check("'유튜브 켜줘' → 앱 실행", cmd("유튜브 켜줘") == "null", cmd("유튜브 켜줘"))
        check("'할 일 추가 우유' → 두뇌", cmd("할 일 추가 우유") == "null", cmd("할 일 추가 우유"))
        check("'기억 찾아줘 관리비' → 두뇌", cmd("기억 찾아줘 관리비") == "null", cmd("기억 찾아줘 관리비"))
        check("'오늘 요약' → 두뇌", cmd("오늘 요약") == "null", cmd("오늘 요약"))
        check("'백업' → 필드", cmd("백업") == "null", cmd("백업"))

        println("== 연쇄 실행 문장 나누기 ==")
        val chain1 = CommandChain.split("유튜브 열어 그리고 화면 읽어줘")
        check("'유튜브 열어 그리고 화면 읽어줘' → 2단계", chain1 == listOf("유튜브 열어", "화면 읽어줘"), chain1.toString())
        val chain2 = CommandChain.split("아래로 내려줘 그리고 확인 눌러줘 그리고 뒤로 가기")
        check("3단계 문장", chain2.size == 3, chain2.toString())
        check("문장 하나는 나누지 않음", CommandChain.split("화면 읽어줘").size == 1)
        check("연결어 없으면 그대로", CommandChain.split("뒤로 가기") == listOf("뒤로 가기"), CommandChain.split("뒤로 가기").toString())

        println("== UI 노드 텍스트 매칭 ==")
        val screen = listOf(
            UiNode(text = "설정", className = "android.widget.TextView"),
            UiNode(text = "Wi-Fi", className = "android.widget.TextView"),
            UiNode(text = "확인", clickable = true, className = "android.widget.Button"),
            UiNode(text = "취소", clickable = true, className = "android.widget.Button"),
            UiNode(text = "", description = "뒤로", clickable = true, className = "android.widget.ImageButton"),
            UiNode(text = "블루투스 및 연결", clickable = true)
        )
        val exact = UiNodeMatcher.find("확인", screen)
        check("정확한 '확인' 찾기", exact != null && exact.index == 2, exact?.toString() ?: "null")
        check("정확한 '확인' 점수", exact != null && exact.score == UiNodeMatcher.SCORE_TEXT_EXACT, exact?.score.toString())
        val partial = UiNodeMatcher.find("블루투스", screen)
        check("'블루투스' 부분 일치", partial != null && partial.index == 5, partial?.toString() ?: "null")
        val desc = UiNodeMatcher.find("뒤로", screen)
        check("contentDescription '뒤로' 찾기", desc != null && desc.index == 4, desc?.toString() ?: "null")
        val similar = UiNodeMatcher.find("블루투스연결", screen)
        check("'블루투스연결' 유사 일치", similar != null && similar.index == 5, similar?.toString() ?: "null")
        check("없는 글자", UiNodeMatcher.find("프린터", screen) == null, UiNodeMatcher.find("프린터", screen)?.toString() ?: "")
        check("빈 화면", UiNodeMatcher.find("확인", emptyList()) == null)

        val ambiguous = listOf(
            UiNode(text = "자동저장", clickable = true),
            UiNode(text = "환경저장", clickable = true)
        )
        val amb = UiNodeMatcher.find("저장", ambiguous)
        check("'저장'이 여러 항목과 비슷하면 모호", amb != null && amb.ambiguous, amb?.toString() ?: "null")
        check("모호할 때 후보 2개", amb != null && amb.candidates.size == 2, amb?.candidates?.toString() ?: "")

        val exactWins = listOf(
            UiNode(text = "자동저장", clickable = true),
            UiNode(text = "저장", clickable = true)
        )
        val exactWin = UiNodeMatcher.find("저장", exactWins)
        check("정확한 항목이 부분 일치를 이김", exactWin != null && !exactWin.ambiguous && exactWin.index == 1, exactWin?.toString() ?: "null")

        val duplicates = listOf(
            UiNode(text = "확인", clickable = true),
            UiNode(text = "확인", clickable = true)
        )
        val dup = UiNodeMatcher.find("확인", duplicates)
        check("같은 이름 두 개는 첫 항목", dup != null && !dup.ambiguous && dup.index == 0, dup?.toString() ?: "null")

        val textAndButton = listOf(
            UiNode(text = "확인", clickable = false),
            UiNode(text = "확인", clickable = true)
        )
        val preferred = UiNodeMatcher.find("확인", textAndButton)
        check("누를 수 있는 노드를 먼저", preferred != null && preferred.index == 1, preferred?.toString() ?: "null")

        println("== 화면 글자 요약 ==")
        val summary = ScreenTextSummary.summarize(
            listOf("설정", "설정", "Wi-Fi", "  ", "블루투스 및 연결", "화면\n두 줄"),
            "설정"
        )
        check("중복 제거", summary.lineCount == 4, "${summary.lineCount}")
        check("첫 줄", summary.lines.firstOrNull() == "설정", summary.lines.toString())
        check("줄바꿈 정리", summary.lines.contains("화면 두 줄"), summary.lines.toString())
        check("음성 안내에 앱 이름", summary.spoken.contains("설정 화면"), summary.spoken)
        check("빈 화면 안내", ScreenTextSummary.summarize(emptyList(), "설정").empty)

        println("== 금융 앱 화면 차단 ==")
        val financials = listOf(
            "com.kakaobank.channel", "viva.republica.toss", "com.kbcard.cxh.appcard",
            "com.shinhan.sbank", "com.wooribank.smart.npib", "com.hanabank.ebk.channel.android.hananbank",
            "com.nh.smartbanking", "com.samsung.android.spay", "com.kakaopay.app"
        )
        for (pkg in financials) {
            val kind = ControlPolicy.foregroundKind(pkg, "com.technote.governor.step01")
            check("$pkg → 금융", kind == ForegroundKind.FINANCIAL, kind.toString())
            for (action in ControlAction.values()) {
                check("  $pkg ${action} 차단", ControlPolicy.isBlocked(action, kind))
            }
        }
        check("유튜브 → 일반 앱", ControlPolicy.foregroundKind("com.google.android.youtube", "com.technote.governor.step01") == ForegroundKind.OTHER)
        check("우리 앱 → OWN_APP", ControlPolicy.foregroundKind("com.technote.governor.step01", "com.technote.governor.step01") == ForegroundKind.OWN_APP)
        check("패키지 없음 → NONE", ControlPolicy.foregroundKind("", "com.technote.governor.step01") == ForegroundKind.NONE)
        check("카카오뱅크 라벨로도 차단", ControlPolicy.foregroundKind("com.unknown.app", "com.technote.governor.step01", "카카오뱅크") == ForegroundKind.FINANCIAL)
        check("유튜브는 읽기 허용", !ControlPolicy.isBlocked(ControlAction.READ_SCREEN, ControlPolicy.foregroundKind("com.google.android.youtube", "x")))

        println("== 누르기 대상의 금융 단어 차단 ==")
        for (target in listOf("결제", "송금", "이체", "카드", "토스")) {
            check("'$target' 눌러줘 → 금융 단어", AppNameMatcher.blockedCommandKeyword(target) != null, target)
        }
        for (target in listOf("확인", "취소", "다음", "좋아요", "검색")) {
            check("'$target' 눌러줘 → 허용", AppNameMatcher.blockedCommandKeyword(target) == null, target)
        }

        println()
        println("RESULT: passed=$passed failed=$failed")
        if (failed > 0) System.exit(1)
    }
}
