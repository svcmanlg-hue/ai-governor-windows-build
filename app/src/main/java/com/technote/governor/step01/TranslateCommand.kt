package com.technote.governor.step01

/**
 * v1.0.0-integrated — "번역 앱 열어" / "파파고로 보내" / "구글 번역으로 보내".
 *
 * The camera already read the sign or the document on the phone (offline). For
 * an exact translation the person can hand that text to Papago or Google 번역
 * with one sentence. Deciding which app and which text is pure Kotlin here;
 * [TranslateSender] only starts the app with the text attached.
 *
 * What the app itself does NOT do: it never translates through the network. The
 * translation happens inside the app that receives the text, which has its own
 * account and its own connection.
 */
enum class TranslateApp(val label: String, val packageName: String) {
    PAPAGO("파파고", "com.naver.labs.translator"),
    GOOGLE("구글 번역", "com.google.android.apps.translate")
}

sealed class TranslateCommand {
    /** content = "" means "the text the camera just read". */
    data class Send(val app: TranslateApp, val content: String) : TranslateCommand()
}

object TranslateCommandParser {

    private val QUESTIONS = listOf("뭐야", "무슨", "어떻게", "알려줘", "방법", "왜", "어디")

    /**
     * Words that describe the request itself; whatever is left is the text the
     * person dictated on top of "send the photo text".
     */
    private val NOISE = setOf(
        "파파고로", "파파고", "파파고에", "구글번역으로", "구글번역", "구글로", "번역앱으로", "번역앱",
        "번역기로", "번역기", "번역으로", "번역해줘", "번역해", "번역", "번역해서", "번역좀",
        "보내줘", "보내", "보내서", "열어줘", "열어", "띄워줘", "띄워", "해줘", "해", "줘",
        "으로", "로", "에", "에서", "좀", "앱", "어플", "어플리케이션",
        "이거", "그거", "그것", "방금", "아까", "찍은", "읽은", "사진", "글자", "글", "텍스트",
        "문서", "내용", "요거", "이걸", "그걸"
    )

    fun parse(raw: String): TranslateCommand.Send? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val compact = SubtitleHud.compact(text)
        if (compact.isEmpty()) return null
        if (QUESTIONS.any { compact.endsWith(SubtitleHud.compact(it)) }) return null

        val namesPapago = compact.contains("파파고")
        val mentionsTranslate = compact.contains("번역")
        val namesGoogle = compact.contains("구글번역") || (compact.contains("구글") && mentionsTranslate)
        if (!namesPapago && !namesGoogle && !mentionsTranslate) return null

        val app = when {
            namesPapago -> TranslateApp.PAPAGO
            namesGoogle -> TranslateApp.GOOGLE
            // A bare "번역" defaults to Papago (Korean-first) and falls back to
            // Google 번역 at run time if Papago is not installed.
            else -> TranslateApp.PAPAGO
        }

        val tokens = text.split(Regex("\\s+"))
        val kept = tokens.filter { token ->
            val c = SubtitleHud.compact(token)
            c.isNotEmpty() && c !in NOISE
        }
        val content = kept.joinToString(" ").trim().trim('"', '\'').take(1000)
        return TranslateCommand.Send(app, content)
    }

    /** "번역 앱을 열었습니다." / "파파고로 보냈습니다. 읽은 글자를 바로 옮겼습니다." */
    fun sentSpeech(app: TranslateApp, hasText: Boolean): String = if (hasText) {
        app.label + "로 보냈습니다. 사진에서 읽은 글자가 번역 화면에 들어갔습니다."
    } else {
        app.label + "를 열었습니다. 사진을 먼저 찍으면 읽은 글자를 바로 보냅니다."
    }

    fun missingSpeech(): String =
        "번역 앱을 찾지 못했습니다. 파파고나 구글 번역을 설치한 뒤 다시 말해 주세요."
}
