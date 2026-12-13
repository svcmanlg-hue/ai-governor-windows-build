package com.technote.governor.step01

import java.util.Date
import java.util.Locale

/**
 * v1.0.0-integrated — camera text → the right kind of help.
 *
 * v0.9 treated every photo as a nameplate and always built a 5-line LG field
 * report. v1.0 first decides what was photographed, in code:
 *
 *   · 현장 명판/표시부 (LG 모델명·에러코드·증상이 보인다) → 5줄 보고서 (v0.6 사전)
 *   · 일반 문서·외국어 안내문                          → 온디바이스 LLM 3줄 쉬운 정리
 *
 * The classification and every sentence that is read out are pure Kotlin
 * (IntegratedV100Test). The model is only asked to turn text into three easy
 * Korean sentences; it never decides what kind of document this is.
 */
enum class DocumentKind { FIELD_NAMEPLATE, DOCUMENT }

object DocumentReader {

    /** How much of the OCR text goes into the prompt (0.5B model, 2048 tokens). */
    const val MAX_SOURCE = 900

    /** The persona for document reading: three short, easy Korean lines. */
    const val SYSTEM_PROMPT: String =
        "너는 이성문님의 휴대폰 안에서 인터넷 없이 돌아가는 도우미다. " +
            "아래 글은 휴대폰 카메라가 사진에서 읽은 글자다. " +
            "이 글을 읽기 어려운 사람에게 소리로 들려줄 아주 쉬운 한국어 세 문장으로 정리한다. " +
            "어려운 한자어와 영어는 쉬운 말로 바꾸고, 숫자와 이름은 그대로 둔다. " +
            "글에 없는 내용은 만들지 않는다. 목록 기호는 쓰지 않고 세 문장만 쓴다."

    /** Field nameplate (LG appliance) or an ordinary document? */
    fun classify(text: String): DocumentKind {
        val body = text.trim()
        if (body.isEmpty()) return DocumentKind.DOCUMENT
        val extract = TechNoteFieldEngine.extract(body)

        // An LG error code is specific enough on its own (OE, IE, dE, CH01, Er FF).
        if (extract.codes.isNotEmpty()) return DocumentKind.FIELD_NAMEPLATE

        // A model-like token (ISO9001, USB3 …) appears in ordinary manuals too,
        // so it only counts when the page also talks about the appliance itself.
        val compact = SubtitleHud.compact(body).lowercase(Locale.ROOT)
        val fieldContext = FIELD_WORDS.any { compact.contains(it) }
        if (!fieldContext) return DocumentKind.DOCUMENT
        if (extract.models.isNotEmpty() || extract.symptoms.isNotEmpty()) {
            return DocumentKind.FIELD_NAMEPLATE
        }
        return DocumentKind.DOCUMENT
    }

    /** Words that only a service/nameplate page carries in this app's world. */
    private val FIELD_WORDS = listOf(
        "lg", "엘지", "모델", "model", "기종", "에러", "오류", "고장", "진단", "점검",
        "세탁기", "건조기", "워시타워", "냉장고", "에어컨", "정수기", "washer", "dryer",
        "refrigerator", "fridge", "aircon", "airconditioner", "error", "fault"
    )

    /** True when the text is mostly Latin letters (an English/European document). */
    fun isMostlyLatin(text: String): Boolean {
        val letters = text.count { it.isLetter() }
        if (letters < 8) return false
        val latin = text.count { it in 'a'..'z' || it in 'A'..'Z' }
        return latin.toDouble() / letters >= 0.5
    }

    /** What the model is asked, around the OCR text. */
    fun summaryUserMessage(text: String): String {
        val clipped = text.trim().take(MAX_SOURCE)
        return "다음 글을 아주 쉬운 한국어 세 문장으로 정리해 줘.\n\n" + clipped
    }

    /** Full ChatML prompt for the on-device model (same template as every turn). */
    fun summaryPrompt(text: String, now: Date? = null): String =
        LlmText.buildPrompt(summaryUserMessage(text), SYSTEM_PROMPT, now)

    /**
     * Model output → at most three clean lines. A model that answers in one long
     * sentence is split at its clauses so the screen still gets three lines.
     */
    fun normalizeSummary(raw: String): List<String> {
        val cleaned = LlmText.clean(raw, maxSentences = 8, maxChars = 500)
        if (cleaned.isBlank()) return emptyList()
        val sentences = LlmText.splitSentences(cleaned)
            .map { stripLead(it) }
            .filter { it.isNotBlank() }
        var lines = sentences
        if (lines.size < 3) {
            val clauses = mutableListOf<String>()
            for (sentence in sentences) {
                clauses.addAll(
                    sentence.split(Regex("(?<=[,;:])\\s+|(?<=[·•])\\s*"))
                        .map { stripLead(it) }
                        .filter { it.isNotBlank() }
                )
            }
            if (clauses.size > lines.size) lines = clauses
        }
        return lines.take(3).map { SubtitleHud.clip(it, 90) }
    }

    private fun stripLead(text: String): String = text
        .trim()
        .trim('-', '•', '·', '*', '"', '\'')
        .replace(Regex("^\\s*\\d+\\s*[.)]\\s*"), "")
        .replace(Regex("^\\s*[①-⑳]\\s*"), "")
        .trim()

    /**
     * When the small model cannot answer (not ready, empty output), the screen
     * still shows what was actually read — never an invented summary.
     */
    fun fallbackSummary(text: String): List<String> {
        val lines = text.replace("\r\n", "\n")
            .split('\n')
            .map { SubtitleHud.clean(it) }
            .filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        if (lines.size >= 3) return lines.take(3).map { SubtitleHud.clip(it, 70) }
        val joined = lines.joinToString(" ")
        return LlmText.splitSentences(joined)
            .map { SubtitleHud.clip(it, 70) }
            .filter { it.isNotBlank() }
            .take(3)
            .ifEmpty { listOf(SubtitleHud.clip(joined, 70)) }
    }

    fun summarySpeech(lines: List<String>): String {
        val clean = lines.map { SubtitleHud.clean(it) }.filter { it.isNotBlank() }.take(3)
        if (clean.isEmpty()) return "글자를 읽지 못했습니다. 다시 찍어 주세요."
        return buildString {
            append("쉬운 말로 ")
            append(clean.size)
            append("줄입니다. ")
            clean.forEachIndexed { index, line ->
                if (clean.size > 1) append(index + 1).append("째, ")
                append(SubtitleHud.clip(line, 70)).append(". ")
            }
        }.trim()
    }

    fun fallbackSpeech(lines: List<String>): String =
        "로컬 AI가 정리를 만들지 못해 사진에서 읽은 글을 그대로 보여 드립니다. " +
            summarySpeech(lines)

    fun emptySpeech(): String =
        "사진에서 글자를 찾지 못했습니다. 밝은 곳에서 글자를 화면 가운데 두고 다시 찍어 주세요."

    fun body(source: String, lines: List<String>, kind: DocumentKind, fromModel: Boolean): String {
        val read = source.replace("\r\n", "\n").split('\n').count { it.isNotBlank() }
        val foreign = isMostlyLatin(source)
        return buildString {
            append("● ")
            if (kind == DocumentKind.FIELD_NAMEPLATE) append("현장 명판") else append("문서 읽기")
            if (foreign) append(" (외국어)")
            append("\n\n")
            lines.forEachIndexed { index, line -> append(index + 1).append(". ").append(line).append('\n') }
            append("\n사진에서 읽은 글자 ").append(read).append("줄 · ")
            append(if (fromModel) "폰 안 AI가 쉬운 말로 정리" else "폰 안 AI 없이 읽은 글 그대로")
            append("\n기기 안에서만 처리했고 인터넷은 쓰지 않았습니다.")
            append("\n\n노트로 보내려면: \"노트에 저장\"")
            append("\n정확한 번역은: \"파파고로 보내\"")
        }
    }

    /** Diagnostics line for the evidence log: which path was taken and why. */
    fun decisionLine(kind: DocumentKind, source: String): String {
        val ratio = if (source.isEmpty()) 0 else {
            val latin = source.count { it in 'a'..'z' || it in 'A'..'Z' }
            (latin * 100 / source.length.coerceAtLeast(1))
        }
        val name = if (kind == DocumentKind.FIELD_NAMEPLATE) "명판→5줄보고서" else "문서→3줄정리"
        return "$name · 라틴문자 ${ratio}% · ${source.length}자"
    }

    /** Locale-independent lower-case used by tests and logs. */
    fun normalize(text: String): String = text.trim().lowercase(Locale.ROOT)
}
