package com.technote.governor.step01

/** Desktop (JVM) check of the Korean command parser compiled into the APK. */
object BrainCommandCheck {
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

    @JvmStatic
    fun main(args: Array<String>) {
        fun p(text: String) = BrainCommandParser.parse(text)

        println("== 할 일 ==")
        check("'할 일 추가 우유 사기'", p("할 일 추가 우유 사기") == BrainCommand.AddTask("우유 사기"), "${p("할 일 추가 우유 사기")}")
        check("'할일추가 우유사기'", p("할일추가 우유사기") == BrainCommand.AddTask("우유사기"), "${p("할일추가 우유사기")}")
        check("'할 일 목록'", p("할 일 목록") == BrainCommand.ListTasks, "${p("할 일 목록")}")
        check("'할일 보여줘'", p("할일 보여줘") == BrainCommand.ListTasks, "${p("할일 보여줘")}")
        check("'다 했어'", p("다 했어") == BrainCommand.CompleteTask(""), "${p("다 했어")}")
        check("'완료 우유 사기'", p("완료 우유 사기") == BrainCommand.CompleteTask("우유 사기"), "${p("완료 우유 사기")}")

        println("== 기억 ==")
        check("'기억해 관리비 12월 20일'", p("기억해 관리비 12월 20일") == BrainCommand.AddMemory("관리비 12월 20일"), "${p("기억해 관리비 12월 20일")}")
        check("'메모해 E3 오류 확인'", p("메모해 E3 오류 확인") == BrainCommand.AddMemory("E3 오류 확인"), "${p("메모해 E3 오류 확인")}")
        check("'기억 찾아줘 관리비'", p("기억 찾아줘 관리비") == BrainCommand.FindMemory("관리비"), "${p("기억 찾아줘 관리비")}")
        check("'관리비 찾아줘'", p("관리비 찾아줘") == BrainCommand.FindMemory("관리비"), "${p("관리비 찾아줘")}")
        check("'기억 목록'", p("기억 목록") == BrainCommand.ListMemories, "${p("기억 목록")}")
        check("'기억 찾아줘' (키워드 없음 → 목록)", p("기억 찾아줘") == BrainCommand.FindMemory(""), "${p("기억 찾아줘")}")

        println("== 요약 / 도움말 ==")
        check("'오늘 요약'", p("오늘 요약") == BrainCommand.TodaySummary, "${p("오늘 요약")}")
        check("'오늘요약'", p("오늘요약") == BrainCommand.TodaySummary, "${p("오늘요약")}")
        check("'도움말'", p("도움말") == BrainCommand.Help, "${p("도움말")}")

        println("== 앱 실행 명령은 로컬 두뇌를 통과하지 않아야 함 ==")
        check("'유튜브 켜줘' → null", p("유튜브 켜줘") == null, "${p("유튜브 켜줘")}")
        check("'카톡 열어줘' → null", p("카톡 열어줘") == null, "${p("카톡 열어줘")}")
        check("'네이버 지도 실행' → null", p("네이버 지도 실행") == null, "${p("네이버 지도 실행")}")
        check("'설정 열어' → null", p("설정 열어") == null, "${p("설정 열어")}")
        check("'카메라 열어' → null", p("카메라 열어") == null, "${p("카메라 열어")}")

        println()
        println("RESULT: passed=$passed failed=$failed")
        if (failed > 0) System.exit(1)
    }
}
