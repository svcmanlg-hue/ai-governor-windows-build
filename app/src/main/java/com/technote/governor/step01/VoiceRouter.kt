package com.technote.governor.step01

import java.util.Locale

/**
 * v0.8.0-localai — what one spoken sentence means, decided in code (never by
 * the model), so an app launch or a STOP never depends on a language model.
 *
 * Order matters and is fixed here:
 *   STOP → SETTINGS/STATUS/REPEAT → CAMERA → APP OPEN → everything else = question
 * "거지 같은 거는 뭐야" therefore reaches the local LLM instead of being
 * mistaken for an app name (the v0.6 bug the user complained about).
 *
 * Pure Kotlin, unit-tested on the JVM (VoiceRouterTest).
 */
object VoiceRouter {

    enum class Route {
        EMPTY,
        STOP,
        SETTINGS,
        STATUS,
        REPEAT,
        CAMERA,
        APP_LIST,
        APP_OPEN,
        QUESTION
    }

    data class Plan(
        val route: Route,
        val appQuery: String = "",
        val reason: String = ""
    )

    private val launchEndings = listOf(
        "열어줘", "열어라", "열어", "켜줘", "켜", "실행해줘", "실행해", "실행",
        "띄워줘", "띄워", "접속해줘", "접속", "시작해줘", "시작", "가자", "open", "launch", "run"
    )

    private val settingsWords = listOf(
        "설정", "세팅", "진단", "옵션", "전체기능", "전체화면", "관리화면", "고급"
    )
    private val statusWords = listOf(
        "지금뭐야", "지금상태", "상태", "뭐하고있어", "무슨상태", "어때", "지금어때"
    )
    private val repeatWords = listOf(
        "다시", "다시말해", "다시들려", "다시들려줘", "한번더", "뭐라고", "못들었"
    )
    private val cameraWords = listOf("사진", "카메라", "명판", "찍어", "촬영")
    private val appListWords = listOf("앱목록", "무슨앱", "앱뭐있어", "목록보여", "앱리스트")

    fun plan(heard: String): Plan {
        val raw = heard.trim()
        val compact = SubtitleHud.compact(raw)
        if (compact.isEmpty()) return Plan(Route.EMPTY, reason = "들은 말이 없음")

        if (LlmText.isStopCommand(raw)) return Plan(Route.STOP, reason = "정지 단어")

        if (settingsWords.any { compact == it || compact.startsWith(it) }) {
            return Plan(Route.SETTINGS, reason = "설정/진단 화면")
        }
        if (statusWords.any { compact == it || compact.contains(it) }) {
            return Plan(Route.STATUS, reason = "상태 질문")
        }
        if (repeatWords.any { compact == it || compact.startsWith(it) }) {
            return Plan(Route.REPEAT, reason = "다시 듣기")
        }
        if (appListWords.any { compact.contains(it) }) {
            return Plan(Route.APP_LIST, reason = "앱 목록")
        }

        // "카메라 열어" is an app launch; only a bare photo request is a camera action.
        val isLaunch = launchEndings.any { endsWithLaunch(raw, it) }
        val isCameraWord = cameraWords.any { compact.contains(SubtitleHud.compact(it)) }
        if (isCameraWord && !isLaunch) {
            return Plan(Route.CAMERA, reason = "사진/명판")
        }

        if (isLaunch) {
            val query = AppNameMatcher.extractQuery(raw)
            if (query.length >= 2) return Plan(Route.APP_OPEN, appQuery = query, reason = "앱 실행 명령")
        }

        return Plan(Route.QUESTION, reason = "로컬 LLM 질문")
    }

    /** The sentence ends with a launch verb ("카톡 열어", "유튜브 켜줘"). */
    private fun endsWithLaunch(raw: String, suffix: String): Boolean {
        val compactRaw = SubtitleHud.compact(raw)
        val compactSuffix = SubtitleHud.compact(suffix)
        if (compactSuffix.isEmpty()) return false
        return compactRaw.endsWith(compactSuffix) && compactRaw.length > compactSuffix.length
    }
}

/**
 * Spoken selection: "예 / 아니오" and "1번 / 2번". The app asks with
 * [question] and reads the reply with [parse]; both are pure and tested.
 */
object VoiceChoice {

    enum class Kind { YES, NO, NUMBER, NONE }

    data class Result(val kind: Kind, val number: Int = 0)

    private val yesWords = listOf(
        "예", "네", "넵", "응", "어", "그래", "그래요", "좋아", "좋아요", "맞아", "맞아요",
        "맞습니다", "오케이", "오케", "ok", "yes", "당연", "당연하지", "그럼", "콜"
    )
    private val noWords = listOf(
        "아니", "아니요", "아니오", "아뇨", "노", "싫어", "싫어요", "취소", "됐어", "안해",
        "no", "nope", "그만", "괜찮아"
    )

    /** Korean/ASCII numbers as they are actually spoken ("일 번", "첫 번째", "2번"). */
    private val numberWords: Map<String, Int> = mapOf(
        "1" to 1, "일" to 1, "하나" to 1, "한" to 1, "첫" to 1, "첫번째" to 1, "일번" to 1, "원" to 1,
        "2" to 2, "이" to 2, "둘" to 2, "두" to 2, "둘째" to 2, "두번째" to 2, "이번" to 2, "투" to 2,
        "3" to 3, "삼" to 3, "셋" to 3, "세" to 3, "셋째" to 3, "세번째" to 3, "삼번" to 3,
        "4" to 4, "사" to 4, "넷" to 4, "네번째" to 4, "사번" to 4,
        "5" to 5, "오" to 5, "다섯" to 5, "다섯번째" to 5
    )

    /** "1번 카카오톡, 2번 카톡. 몇 번을 열까요?" — at most three options, read out loud. */
    fun question(options: List<String>): String {
        val shown = options.take(3)
        if (shown.isEmpty()) return "다시 말해 주세요."
        if (shown.size == 1) return "${shown[0]}. 맞으면 예, 아니면 아니오라고 말해 주세요."
        val list = shown.mapIndexed { index, name -> "${index + 1}번 $name" }.joinToString(", ")
        return "$list. 번호로 말해 주세요."
    }

    fun parse(heard: String, optionCount: Int = 3): Result {
        val compact = SubtitleHud.compact(heard)
        if (compact.isEmpty()) return Result(Kind.NONE)

        // A spoken number usually carries 번/번째, or is the whole sentence.
        val byNumber = numberFrom(compact, optionCount)
        if (byNumber > 0) return Result(Kind.NUMBER, byNumber)

        if (yesWords.any { word -> matchesWord(compact, word) }) return Result(Kind.YES)
        if (noWords.any { word -> matchesWord(compact, word) }) return Result(Kind.NO)
        return Result(Kind.NONE)
    }

    private fun numberFrom(compact: String, optionCount: Int): Int {
        val digits = Regex("([1-5])\\s*번").find(compact)
        if (digits != null) {
            val n = digits.groupValues[1].toIntOrNull() ?: 0
            if (n in 1..optionCount || optionCount <= 0) return n
            return 0
        }
        val korean = Regex("(일|한|하나|첫|이|두|둘|삼|세|셋|사|넷|오|다섯)\\s*번").find(compact)
        if (korean != null) {
            val n = numberWords[korean.groupValues[1]] ?: 0
            if (n in 1..optionCount || optionCount <= 0) return n
            return 0
        }
        val exact = numberWords[compact] ?: 0
        if (exact > 0 && (exact in 1..optionCount || optionCount <= 0)) return exact
        return 0
    }

    /** Whole-word match that tolerates the usual polite endings ("네요", "맞아요"). */
    private fun matchesWord(compact: String, word: String): Boolean {
        val w = SubtitleHud.compact(word)
        if (w.isEmpty()) return false
        if (compact == w) return true
        if (compact == w + "요" || compact == w + "습니다") return true
        return compact.startsWith(w) && compact.length <= w.length + 3
    }

    /** Normalised text used by the tests and by the diagnostics log. */
    fun normalize(raw: String): String = raw.lowercase(Locale.ROOT).trim()
}
