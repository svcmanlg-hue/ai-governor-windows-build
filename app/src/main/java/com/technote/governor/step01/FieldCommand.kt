package com.technote.governor.step01

import java.util.Locale

/**
 * v0.3 field commands that are not "brain text" and not "app launch":
 *  - photo / camera text reading (OCR)
 *  - whole backup export
 *
 * Pure Kotlin on purpose: compiled into the APK and also run by a desktop JVM
 * check (tools/OcrBackupCheck.kt), so the spoken forms are verified without a phone.
 */
enum class PhotoSource { GALLERY, CAMERA, ASK }

sealed class FieldAction {
    data class Photo(val source: PhotoSource) : FieldAction()
    object Backup : FieldAction()
}

object FieldCommandParser {

    private val READ_WORDS = listOf("읽기", "읽어", "읽고", "읽은", "인식", "분석", "ocr")
    private val PHOTO_WORDS = listOf("사진", "글자", "카메라", "갤러리", "앨범", "이미지")
    private val LAUNCH_TAILS = listOf("열어", "켜줘", "실행", "보여줘", "열어줘")
    private val BRAIN_PREFIXES =
        listOf("할일추가", "할일", "기억해", "기억찾", "메모해", "메모", "완료", "다했어")

    fun parse(raw: String): FieldAction? {
        val compact = raw.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), "")
        if (compact.isEmpty() || compact.length > 30) return null

        // "카메라 열어" / "사진 보여줘" are app launches, not text reading.
        if (LAUNCH_TAILS.any { compact.endsWith(it) }) return null

        // "할 일 추가 사진 읽기" / "기억해 ..." belong to the local brain.
        if (BRAIN_PREFIXES.any { compact.startsWith(it) }) return null

        if (compact == "ocr" || compact == "글자인식") return FieldAction.Photo(PhotoSource.ASK)

        if (compact == "백업" || compact == "백업해줘" || compact == "백업해" ||
            compact == "전체백업" || compact == "전체백업내보내기" || compact == "내보내기"
        ) {
            return FieldAction.Backup
        }

        val wantsRead = READ_WORDS.any { compact.contains(it) }
        val mentionsPhoto = PHOTO_WORDS.any { compact.contains(it) }
        if (!wantsRead || !mentionsPhoto) return null

        val source = when {
            compact.contains("카메라") || compact.contains("찍어") || compact.contains("촬영") ->
                PhotoSource.CAMERA
            compact.contains("갤러리") || compact.contains("앨범") ||
                compact.contains("저장된") || compact.contains("이미지") ->
                PhotoSource.GALLERY
            else -> PhotoSource.ASK
        }
        return FieldAction.Photo(source)
    }
}

/** What to show and speak after an offline OCR pass. Pure Kotlin, JVM-checked. */
object OcrText {

    data class Summary(
        val lineCount: Int,
        val charCount: Int,
        val headline: String,
        val spoken: String,
        val empty: Boolean
    )

    fun summarize(raw: String): Summary {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val lines = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val chars = text.count { !it.isWhitespace() }
        val headline = lines.firstOrNull()?.take(48).orEmpty()
        if (lines.isEmpty()) {
            return Summary(
                0, 0, "",
                "사진에서 글자를 찾지 못했습니다. 밝은 곳에서 글자를 화면 가운데에 두고 다시 찍어 주세요.",
                true
            )
        }
        val spoken = buildString {
            append("글자 ").append(lines.size).append("줄, ").append(chars).append("자를 읽었습니다. ")
            if (headline.isNotEmpty()) append("첫 줄은 ").append(headline.take(60)).append(" 입니다.")
            append(" 기억에 저장하려면 화면의 기억 저장 버튼을 누르세요.")
        }
        return Summary(lines.size, chars, headline, spoken, false)
    }

    /** Text stored in assistant.db: line structure kept, runaway length capped. */
    fun forMemory(raw: String, maxChars: Int = 4000): String {
        val collapsed = raw.replace("\r\n", "\n")
            .replace(Regex("[\\t\\u000B\\u000C]"), " ")
            .replace(Regex(" *\n *"), "\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return if (collapsed.length <= maxChars) collapsed else collapsed.take(maxChars) + " …(생략)"
    }
}
