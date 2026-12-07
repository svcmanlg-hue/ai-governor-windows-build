package com.technote.governor.step01

/**
 * Desktop (JVM) check of the exact matching rules compiled into the APK.
 *
 * Run from the repo root:
 *   java -cp <kotlin-compiler-embeddable.jar>:<kotlin-stdlib.jar> \
 *     org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -classpath <kotlin-stdlib.jar> \
 *     -d /tmp/matcher-out tools/MatcherCheck.kt app/src/main/java/com/technote/governor/step01/AppNameMatcher.kt
 *   java -cp /tmp/matcher-out:<kotlin-stdlib.jar> com.technote.governor.step01.MatcherCheckKt
 */
object MatcherCheck {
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
        println("== extractQuery (명령 → 앱 이름) ==")
        check("'유튜브 켜줘' → 유튜브", AppNameMatcher.extractQuery("유튜브 켜줘") == "유튜브", AppNameMatcher.extractQuery("유튜브 켜줘"))
        check("'카톡 열어줘' → 카톡", AppNameMatcher.extractQuery("카톡 열어줘") == "카톡", AppNameMatcher.extractQuery("카톡 열어줘"))
        check("'네이버 지도 실행' → 네이버지도", AppNameMatcher.extractQuery("네이버 지도 실행") == "네이버지도", AppNameMatcher.extractQuery("네이버 지도 실행"))
        check("'빨리 유튜브 열어' → 유튜브", AppNameMatcher.extractQuery("빨리 유튜브 열어") == "유튜브", AppNameMatcher.extractQuery("빨리 유튜브 열어"))
        check("'카카오톡 실행해줘' → 카카오톡", AppNameMatcher.extractQuery("카카오톡 실행해줘") == "카카오톡", AppNameMatcher.extractQuery("카카오톡 실행해줘"))
        check("'설정' → 설정", AppNameMatcher.extractQuery("설정") == "설정", AppNameMatcher.extractQuery("설정"))
        check("'알람 보여줘' → 알람", AppNameMatcher.extractQuery("알람 보여줘") == "알람", AppNameMatcher.extractQuery("알람 보여줘"))

        println("== score (앱 이름 일치) ==")
        fun s(q: String, label: String, pkg: String) = AppNameMatcher.score(q, AppNameMatcher.norm(label), AppNameMatcher.norm(pkg))
        check("유튜브 ↔ YouTube", s("유튜브", "YouTube", "com.google.android.youtube") >= AppNameMatcher.SCORE_ALIAS, "${s("유튜브", "YouTube", "com.google.android.youtube")}")
        check("유튜브 ↔ YouTube Music (점수 낮음)", s("유튜브", "YouTube Music", "com.google.android.apps.youtube.music") < s("유튜브", "YouTube", "com.google.android.youtube"))
        check("카톡 ↔ 카카오톡", s("카톡", "카카오톡", "com.kakao.talk") >= AppNameMatcher.SCORE_ALIAS, "${s("카톡", "카카오톡", "com.kakao.talk")}")
        check("카카오톡 ↔ 카카오톡 (정확)", s("카카오톡", "카카오톡", "com.kakao.talk") == AppNameMatcher.SCORE_EXACT)
        check("설정 ↔ 설정 (정확)", s("설정", "설정", "com.android.settings") == AppNameMatcher.SCORE_EXACT)
        check("네이버지도 ↔ 네이버 지도", s("네이버지도", "네이버 지도", "com.nhn.android.nmap") >= AppNameMatcher.SCORE_ALIAS, "${s("네이버지도", "네이버 지도", "com.nhn.android.nmap")}")
        check("오타 유투브 ↔ 유튜브", s("유투브", "유튜브", "com.google.android.youtube") >= AppNameMatcher.MIN_SCORE, "${s("유투브", "유튜브", "com.google.android.youtube")}")
        check("카톡 ↔ 카카오맵 (불일치)", s("카톡", "카카오맵", "com.kakao.maps") == 0, "${s("카톡", "카카오맵", "com.kakao.maps")}")
        check("설정 ↔ 유튜브 (불일치)", s("설정", "YouTube", "com.google.android.youtube") == 0)
        check("지도 ↔ 네이버 지도 vs 구글 지도 (동점=모호)", s("지도", "네이버 지도", "com.nhn.android.nmap") == s("지도", "구글 지도", "com.google.android.apps.maps"))
        check("카톡열어 ↔ 카카오톡 (붙여쓰기)", s("카톡", "카카오톡", "com.kakao.talk") > 0)

        println("== 금융 앱 차단 ==")
        check("viva.republica.toss 차단", AppNameMatcher.isBlockedPackage("viva.republica.toss"))
        check("com.kbcard.cxh.appcard 차단", AppNameMatcher.isBlockedPackage("com.kbcard.cxh.appcard"))
        check("com.shinhan.sbank 차단", AppNameMatcher.isBlockedPackage("com.shinhan.sbank"))
        check("카카오뱅크 라벨 차단", AppNameMatcher.isBlockedLabel("카카오뱅크"))
        check("삼성카드 라벨 차단", AppNameMatcher.isBlockedLabel("삼성카드"))
        check("토스 라벨 차단", AppNameMatcher.isBlockedLabel("토스"))
        check("페이스북 라벨 통과", !AppNameMatcher.isBlockedLabel("페이스북"))
        check("com.kakao.talk 통과", !AppNameMatcher.isBlockedPackage("com.kakao.talk"))
        check("com.google.android.youtube 통과", !AppNameMatcher.isBlockedPackage("com.google.android.youtube"))
        check("com.samsung.android.messaging 통과", !AppNameMatcher.isBlockedPackage("com.samsung.android.messaging"))
        check("삼성 인터넷 통과", !AppNameMatcher.isBlockedPackage("com.sec.android.app.sbrowser"))
        check("'카카오톡 열어' 명령 통과", AppNameMatcher.blockedCommandKeyword("카카오톡 열어") == null)
        check("'토스 열어' 차단", AppNameMatcher.blockedCommandKeyword("토스 열어") == "토스")
        check("'삼성페이 열어' 차단", AppNameMatcher.blockedCommandKeyword("삼성페이 열어") != null)
        check("'카드로 결제' 차단", AppNameMatcher.blockedCommandKeyword("카드로 결제") != null)

        println()
        println("RESULT: passed=$passed failed=$failed")
        if (failed > 0) System.exit(1)
    }
}
