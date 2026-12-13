package com.technote.governor.step01

import java.util.Locale

/**
 * Pure matching rules for app names and the financial blocklist.
 *
 * No Android API is touched here, so the exact rules that ship inside the APK
 * can also be executed and asserted on a desktop JVM (see tools/MatcherCheck).
 */
object AppNameMatcher {

    const val SCORE_EXACT = 1000
    const val SCORE_ALIAS = 900
    const val SCORE_CONTAINS = 800
    const val SCORE_SUBSEQUENCE = 700
    const val SCORE_SIMILAR = 600
    const val SCORE_PACKAGE = 550
    const val MIN_SCORE = 550

    // ------------------------------------------------------------- normalising
    fun norm(text: String): String =
        text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    /** "유튜브 켜줘" → "유튜브", "네이버 지도 실행" → "네이버지도" */
    fun extractQuery(raw: String): String {
        var q = norm(raw)
        for (noise in politenessWords) q = q.replace(noise, "")
        val suffixes = launchSuffixes.sortedByDescending { it.length }
        var guard = 0
        var changed = true
        while (changed && guard++ < 8) {
            changed = false
            for (s in suffixes) {
                if (s.isNotEmpty() && q.length > s.length && q.endsWith(s)) {
                    q = q.substring(0, q.length - s.length)
                    changed = true
                    break
                }
            }
        }
        for (prefix in launchPrefixes.sortedByDescending { it.length }) {
            if (prefix.isNotEmpty() && q.length > prefix.length && q.startsWith(prefix)) {
                q = q.substring(prefix.length)
                break
            }
        }
        return q
    }

    // ----------------------------------------------------------------- matching
    /**
     * Higher is better. 0 means "no match". The caller keeps the best scores and
     * refuses to act when two different apps share the top score (ambiguity).
     */
    fun score(query: String, label: String, pkg: String): Int {
        if (query.isEmpty()) return 0
        if (label == query) return SCORE_EXACT

        var aliasBest = 0
        for (v in aliasVariantsFor(query)) {
            val nv = norm(v)
            if (nv.isEmpty()) continue
            val hit = label == nv || (nv.length >= 3 && label.contains(nv)) ||
                (nv.length >= 3 && pkg.contains(nv))
            if (hit) {
                val exactBonus = if (label == nv) 50 else 0
                aliasBest = maxOf(aliasBest, SCORE_ALIAS + minOf(nv.length, 60) + exactBonus)
            }
        }
        if (aliasBest > 0) return aliasBest

        if (label.contains(query)) return SCORE_CONTAINS + minOf(query.length, 40)
        if (query.contains(label) && label.length >= 2) return SCORE_CONTAINS - 20 + minOf(label.length, 40)

        if (query.length >= 2 && isSubsequence(query, label)) {
            return SCORE_SUBSEQUENCE + minOf(query.length * 6, 60)
        }

        val sim = similarity(query, label)
        if (sim >= SIMILARITY_THRESHOLD) return SCORE_SIMILAR + (sim * 99).toInt()

        if (query.length >= 3 && pkg.contains(query)) return SCORE_PACKAGE + minOf(query.length, 30)
        return 0
    }

    fun matchKind(score: Int): String = when {
        score >= SCORE_EXACT -> "정확히 일치"
        score >= SCORE_ALIAS -> "별칭 일치"
        score >= SCORE_CONTAINS -> "이름 포함"
        score >= SCORE_SUBSEQUENCE -> "글자 순서 일치"
        score >= SCORE_SIMILAR -> "유사 이름"
        else -> "패키지 이름 일치"
    }

    fun aliasVariantsFor(query: String): List<String> {
        if (query.length < 2) return emptyList()
        val out = mutableListOf<String>()
        for ((alias, variants) in koreanAliases) {
            val na = norm(alias)
            val hit = query == na || (na.length >= 2 && query.length > na.length && query.contains(na))
            if (hit) out.addAll(variants)
        }
        return out
    }

    fun isSubsequence(query: String, label: String): Boolean {
        var i = 0
        for (c in label) {
            if (i < query.length && c == query[i]) i++
        }
        return i == query.length
    }

    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]
            d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return 1.0 - d[b.length].toDouble() / maxOf(a.length, b.length).toDouble()
    }

    // --------------------------------------------------------------- blocklists
    fun isBlockedPackage(packageName: String): Boolean {
        val p = packageName.lowercase(Locale.ROOT)
        return blockPackageTokens.any { p.contains(it) }
    }

    fun isBlockedLabel(label: String): Boolean {
        val l = label.lowercase(Locale.ROOT).replace(" ", "")
        if (labelExclusions.any { l.contains(it) }) return false
        return blockLabelWords.any { l.contains(it) }
    }

    /** Returns the financial word found in the command, or null. */
    fun blockedCommandKeyword(command: String): String? {
        val lower = command.lowercase(Locale.ROOT)
        return blockCommandKeywords.firstOrNull { lower.contains(it) }
    }

    // ------------------------------------------------------------------ tables
    private const val SIMILARITY_THRESHOLD = 0.66

    private val blockPackageTokens: List<String> = listOf(
        "kakaobank", "kbank", "kbstar", "kbcard", "shinhan", "shinhancard", "sbank",
        "woori", "wooribank", "hanabank", "hanacard", "nh.smart", "nhbank", "nonghyup",
        "ibk", "citibank", "scbank", "epostbank", "kdb", "mgcommunity",
        "toss", "viva.republica", "spay", "samsungpay", "kakaopay", "payco",
        "naverpay", "naverfin", "hyundaicard", "lottecard", "bccard", "samsungcard",
        "coupangpay", "walletnfcrel", "banking", "securities", "bank", "card"
    )

    private val blockLabelWords: List<String> = listOf(
        "은행", "뱅크", "카드", "증권", "주식", "뱅킹", "atm", "bank", "securities",
        "stock", "brokerage", "페이코", "카카오페이", "네이버페이", "삼성페이",
        "애플페이", "구글페이", "토스", "현대카드", "롯데카드", "비씨카드",
        "신한카드", "kb카드", "우리카드", "하나카드", "농협카드"
    )

    private val labelExclusions: List<String> = listOf("페이스북", "facebook", "카드뉴스")

    private val blockCommandKeywords: List<String> = listOf(
        "은행", "뱅크", "카드", "송금", "이체", "결제", "대출", "예금", "적금", "계좌",
        "증권", "주식", "투자", "코인", "암호화폐", "비트코인", "지갑", "월렛",
        "토스", "카카오뱅크", "카카오페이", "케이뱅크", "신한", "국민은행", "우리은행",
        "하나은행", "농협", "수협", "우체국", "새마을금고", "삼성페이", "페이코",
        "네이버페이", "현대카드", "롯데카드", "비씨카드", "삼성카드",
        "kakaobank", "toss", "kbank", "kbcard", "shinhan", "woori", "hanabank",
        "nh.smart", "spay", "samsungpay", "kakaopay", "payco", "naverpay",
        "bank", "banking", "payment", "wallet", "atm"
    )

    private val launchSuffixes: List<String> = listOf(
        "실행시켜줘", "실행해줘", "실행시켜", "실행해", "실행",
        "열어줘", "열어", "켜줘", "켜", "띄워줘", "띄워", "보여줘", "보여",
        "시작해줘", "시작해", "시작", "접속해줘", "접속", "가줘",
        "launch", "open", "run", "start", "app", "어플", "앱"
    )

    private val launchPrefixes: List<String> = listOf("어플리케이션", "어플", "앱")

    private val politenessWords: List<String> = listOf("제발", "빨리", "좀")

    private val koreanAliases: Map<String, List<String>> = mapOf(
        "카톡" to listOf("카카오톡", "kakaotalk"),
        "카카오" to listOf("카카오톡", "kakaotalk"),
        "인스타" to listOf("인스타그램", "instagram"),
        "페북" to listOf("페이스북", "facebook"),
        "유튜브" to listOf("youtube"),
        "유튜브뮤직" to listOf("youtubemusic"),
        "넷플릭스" to listOf("netflix"),
        "웨이브" to listOf("wavve"),
        "티빙" to listOf("tving"),
        "틱톡" to listOf("tiktok"),
        "텔레그램" to listOf("telegram"),
        "왓츠앱" to listOf("whatsapp"),
        "크롬" to listOf("chrome"),
        "지메일" to listOf("gmail"),
        "구글지도" to listOf("googlemaps"),
        "네이버지도" to listOf("네이버지도", "navermap"),
        "카카오맵" to listOf("카카오맵", "kakaomap"),
        "당근" to listOf("당근", "karrot"),
        "배민" to listOf("배달의민족", "baemin"),
        "쿠팡" to listOf("쿠팡", "coupang"),
        "네이버" to listOf("네이버", "naver"),
        "트위터" to listOf("twitter"),
        "멜론" to listOf("멜론", "melon"),
        "지니" to listOf("지니뮤직", "genie"),

        // ------------------------------------------------ v1.0: apps on the S26
        // The person names these apps in Korean; the labels are English or
        // vendor-specific, so each spoken name is mapped to the letters that the
        // real label/package contains. Matching stays substring-based, so an app
        // that is not installed simply finds nothing (the answer says so).
        "삼성노트" to listOf("삼성노트", "samsungnotes", "notes"),
        "노트" to listOf("노트", "samsungnotes", "notes"),
        "s노트" to listOf("samsungnotes"),
        "파파고" to listOf("파파고", "papago"),
        "구글번역" to listOf("번역", "translate"),
        "번역" to listOf("번역", "papago", "translate"),
        "번역기" to listOf("번역", "papago", "translate"),
        "하이로키드" to listOf("hirokid", "rokid"),
        "로키드" to listOf("rokid"),
        "로키드맥스" to listOf("rokid"),
        "이븐" to listOf("even", "이븐"),
        "이븐지원" to listOf("even"),
        "글라스" to listOf("글라스", "glasses"),
        "안경" to listOf("글라스", "glasses", "rokid", "even"),
        "브이380" to listOf("v380"),
        "브이쓰리팔공" to listOf("v380"),
        "cctv" to listOf("v380"),
        "에스제이캠" to listOf("sjcam"),
        "액션캠" to listOf("sjcam", "aochuan"),
        "아오추안" to listOf("aochuan"),
        "짐벌" to listOf("aochuan"),
        "내파일" to listOf("내파일", "myfiles", "files"),
        "파일" to listOf("내파일", "myfiles", "files", "documentsui"),
        "파일스" to listOf("files", "documentsui"),
        "캘린더" to listOf("캘린더", "calendar"),
        "달력" to listOf("캘린더", "calendar"),
        "카카오톡" to listOf("카카오톡", "kakaotalk"),
        "명함" to listOf("명함", "businesscard"),
        "계산기" to listOf("계산기", "calculator"),
        "시계" to listOf("시계", "clock"),
        "설정" to listOf("설정", "settings")
    )
}
