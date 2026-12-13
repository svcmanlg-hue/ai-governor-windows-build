package com.technote.governor.step01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.0-integrated grammar and formatting. Every sentence the new features add
 * is fixed here before it is allowed near the phone:
 *
 *   · "노트에 저장" is a note hand-over, not a memory and not an app launch;
 *   · "파파고로 보내" is a translation hand-off, not a random app search;
 *   · "안경 모드" toggles the subtitle mirror;
 *   · a document is classified (명판 vs 일반 문서) by code, not by the model;
 *   · the glasses text is 18자 · 3줄 and never overflows;
 *   · Korean + Latin OCR results merge without duplicating lines;
 *   · the S26 app names (삼성 노트, 파파고 …) resolve to their real labels.
 */
class IntegratedV100Test {

    // ------------------------------------------------------------- note commands
    @Test
    fun noteSaveTakesTheContent() {
        val a = NoteCommandParser.parse("노트 저장 관리비 12월 20일") as NoteCommand.Save
        assertEquals("관리비 12월 20일", a.content)

        val b = NoteCommandParser.parse("삼성 노트 저장 냉장고 Er FF 팬 소음") as NoteCommand.Save
        assertEquals("냉장고 Er FF 팬 소음", b.content)

        val c = NoteCommandParser.parse("노트에 저장 3층 열쇠 관리실") as NoteCommand.Save
        assertEquals("3층 열쇠 관리실", c.content)
    }

    @Test
    fun noteSaveWithoutContentUsesTheLastAnswer() {
        assertEquals("", (NoteCommandParser.parse("노트에 저장") as NoteCommand.Save).content)
        assertEquals("", (NoteCommandParser.parse("노트로 보내") as NoteCommand.Save).content)
        assertEquals("", (NoteCommandParser.parse("삼성 노트 정리") as NoteCommand.Save).content)
        // The last thing said was a report: "보고서 노트에 저장" must not build a
        // report out of the words "노트에".
        assertEquals("", (NoteCommandParser.parse("보고서 노트에 저장") as NoteCommand.Save).content)
    }

    @Test
    fun notesAppLaunchAndQuestionsStayOut() {
        assertNull(NoteCommandParser.parse("노트 열어"))
        assertNull(NoteCommandParser.parse("삼성 노트 켜줘"))
        assertNull(NoteCommandParser.parse("노트북 사야 해"))
        assertNull(NoteCommandParser.parse("노트 정리 방법 알려줘"))
        // And the v0.9 assistant must not swallow a note sentence as a memory.
        assertNull(VoiceAssistant.parse("노트에 저장"))
    }

    @Test
    fun noteBodyFallsBackInOrder() {
        assertEquals("말한 내용", NoteText.bodyFor("말한 내용", "마지막 대답", "마지막 보고서"))
        assertEquals("마지막 대답", NoteText.bodyFor("", "마지막 대답", "마지막 보고서"))
        assertEquals("마지막 보고서", NoteText.bodyFor("", "", "마지막 보고서"))
    }

    @Test
    fun noteSpeechSaysWhatActuallyHappened() {
        val sent = NoteText.sentToSamsungNotesSpeech("[1. 모델] F4WV3008\n[2. 에러/증상] OE")
        assertTrue(sent.contains("삼성 노트로 넘겼습니다"))
        assertTrue(sent.contains("저장만 눌러"))
        val sheet = NoteText.sentToShareSheetSpeech("아무 내용")
        assertTrue(sheet.contains("공유 화면"))
        assertFalse(sheet.contains("저장했습니다"))
    }

    // --------------------------------------------------------- translate commands
    @Test
    fun translateTargetsAreNamed() {
        val papago = TranslateCommandParser.parse("파파고로 보내") as TranslateCommand.Send
        assertEquals(TranslateApp.PAPAGO, papago.app)
        assertEquals("", papago.content)

        val google = TranslateCommandParser.parse("구글 번역으로 보내") as TranslateCommand.Send
        assertEquals(TranslateApp.GOOGLE, google.app)

        val app = TranslateCommandParser.parse("번역 앱 열어") as TranslateCommand.Send
        assertEquals(TranslateApp.PAPAGO, app.app)
    }

    @Test
    fun translateKeepsDictatedText() {
        val cmd = TranslateCommandParser.parse("파파고로 보내 Good morning everyone") as TranslateCommand.Send
        assertEquals("Good morning everyone", cmd.content)
    }

    @Test
    fun plainAppLaunchesAreNotTranslations() {
        assertNull(TranslateCommandParser.parse("구글 열어"))
        assertNull(TranslateCommandParser.parse("유튜브 켜줘"))
        assertNull(TranslateCommandParser.parse("번역이 뭐야"))
    }

    // ------------------------------------------------------------- glasses mode
    @Test
    fun glassesModeToggleIsItsOwnSentence() {
        assertEquals(GlassesModeCommand.ON, GlassesFormatter.modeCommand("안경 모드 켜"))
        assertEquals(GlassesModeCommand.ON, GlassesFormatter.modeCommand("안경모드 켜줘"))
        assertEquals(GlassesModeCommand.OFF, GlassesFormatter.modeCommand("안경 모드 꺼"))
        assertEquals(GlassesModeCommand.OFF, GlassesFormatter.modeCommand("글라스 모드 해제"))
        assertEquals(GlassesModeCommand.STATUS, GlassesFormatter.modeCommand("안경 모드"))
        assertNull(GlassesFormatter.modeCommand("안경 앱 열어"))
        assertNull(GlassesFormatter.modeCommand("오늘 할 일"))
    }

    @Test
    fun glassesLinesNeverOverflow() {
        val text = "지금 할 일은 우면동 3층 관리비 확인 입니다. 끝났으면 완료라고 말해 주세요."
        val lines = GlassesFormatter.wrap(text)
        assertTrue(lines.isNotEmpty())
        lines.forEach { line ->
            assertTrue("line too long: $line (${line.length})", line.length <= GlassesFormatter.LINE_CHARS)
            assertTrue(line.isNotBlank())
        }
        // The words survive the wrap (nothing dropped but spaces).
        val joined = lines.joinToString("").filter { it.isLetterOrDigit() }
        val source = text.filter { it.isLetterOrDigit() }
        assertEquals(source, joined)
    }

    @Test
    fun glassesPagesHoldThreeLines() {
        val long = "첫 번째 문장입니다. 두 번째 문장입니다. 세 번째 문장입니다. 네 번째 문장입니다. " +
            "다섯 번째 문장입니다. 여섯 번째 문장입니다. 일곱 번째 문장입니다."
        val pages = GlassesFormatter.pages(long)
        assertTrue(pages.size >= 2)
        pages.forEach { page ->
            assertTrue(page.lines.size in 1..GlassesFormatter.PAGE_LINES)
            page.lines.forEach { assertTrue(it.length <= GlassesFormatter.LINE_CHARS) }
        }
        // Every page in order, nothing lost between pages.
        assertEquals(
            long.filter { it.isLetterOrDigit() },
            pages.joinToString("") { it.lines.joinToString("") }.filter { it.isLetterOrDigit() }
        )
        assertEquals("안경 자막 1/2", GlassesFormatter.label(0, 2))
        assertEquals("안경 자막", GlassesFormatter.label(0, 1))
    }

    @Test
    fun glassesWrapsTextWithoutSpaces() {
        // A recogniser sometimes returns one long run of Korean without spaces.
        val run = "가".repeat(50)
        val lines = GlassesFormatter.wrap(run)
        assertEquals(3, lines.size)
        assertTrue(lines.all { it.length <= GlassesFormatter.LINE_CHARS })
    }

    // ----------------------------------------------------------- document reader
    @Test
    fun fieldNameplateIsRecognised() {
        val nameplate = "LG 전자\n모델명 F4WV3008\n에러코드 OE\n배수가 안 됩니다"
        assertEquals(DocumentKind.FIELD_NAMEPLATE, DocumentReader.classify(nameplate))
        assertEquals(DocumentKind.FIELD_NAMEPLATE, DocumentReader.classify("냉장고 Er FF 소음"))
    }

    @Test
    fun ordinaryAndForeignDocumentsAreDocuments() {
        assertEquals(
            DocumentKind.DOCUMENT,
            DocumentReader.classify("이용 안내\n운영 시간은 오전 아홉 시부터 오후 여섯 시까지입니다.")
        )
        val english = "Please read this guide carefully before use.\nKeep the device dry at all times."
        assertEquals(DocumentKind.DOCUMENT, DocumentReader.classify(english))
        assertTrue(DocumentReader.isMostlyLatin(english))
        assertEquals(DocumentKind.DOCUMENT, DocumentReader.classify(""))
        // A model-like token on its own (ISO9001, USB3) is not a Korean appliance
        // nameplate: the manual must stay a document and get the 3-line summary.
        assertEquals(
            DocumentKind.DOCUMENT,
            DocumentReader.classify("ISO9001 certified. Connect the USB3 port to the adapter.")
        )
        assertEquals(
            DocumentKind.DOCUMENT,
            DocumentReader.classify("Meeting notes\nWe reviewed the Q3 budget and the A1 plan.")
        )
    }

    @Test
    fun summaryPromptUsesTheChatTemplate() {
        val prompt = DocumentReader.summaryPrompt("Please read this guide carefully.")
        assertTrue(prompt.contains("<|im_start|>system"))
        assertTrue(prompt.contains(DocumentReader.SYSTEM_PROMPT))
        assertTrue(prompt.contains("세 문장"))
        assertTrue(prompt.contains("Please read this guide carefully."))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun modelOutputIsCutToThreeLines() {
        val numbered = "1. 문을 꼭 닫아야 합니다.\n2. 물기를 닦아 주세요.\n3. 일주일에 한 번 청소하세요.\n4. 그 밖의 내용."
        val lines = DocumentReader.normalizeSummary(numbered)
        assertEquals(3, lines.size)
        assertFalse(lines[0].startsWith("1."))
        assertTrue(lines[2].contains("청소"))

        val oneSentence = "기기는 건조한 곳에 두고 물이 들어가지 않게 하며 사용 후에는 반드시 전원을 끄고 " +
            "덮개를 닫아 두어야 오래 쓸 수 있습니다."
        val split = DocumentReader.normalizeSummary(oneSentence)
        assertTrue(split.isNotEmpty())
        assertTrue(split.size <= 3)
        assertEquals("", DocumentReader.normalizeSummary("   ").joinToString(""))
    }

    @Test
    fun fallbackKeepsTheRealReading() {
        val source = "PLEASE KEEP DRY\nDO NOT DROP\nCLEAN WITH A SOFT CLOTH"
        val lines = DocumentReader.fallbackSummary(source)
        assertEquals(3, lines.size)
        assertTrue(lines[0].contains("PLEASE KEEP DRY"))
        val speech = DocumentReader.fallbackSpeech(lines)
        assertTrue(speech.contains("읽은 글을 그대로"))
    }

    @Test
    fun summaryBodyOffersTheNextSteps() {
        val body = DocumentReader.body(
            "Please keep dry", listOf("건조하게 두세요", "떨어뜨리지 마세요", "부드러운 천으로 닦으세요"),
            DocumentKind.DOCUMENT, fromModel = true
        )
        assertTrue(body.contains("외국어"))
        assertTrue(body.contains("노트에 저장"))
        assertTrue(body.contains("파파고로 보내"))
        assertTrue(body.contains("인터넷은 쓰지 않았습니다"))
    }

    // ---------------------------------------------------------------- OCR merge
    @Test
    fun mergeKeepsEachLineOnce() {
        val korean = "삼성 냉장고\nRF85T9011\nPlease keep dry"
        val latin = "Please keep dry\nDO NOT DROP\nSAMSUNG"
        val merged = OcrMerge.merge(korean, latin)
        val text = merged.text
        assertEquals(1, Regex("Please keep dry", RegexOption.IGNORE_CASE).findAll(text).count())
        assertTrue(text.contains("DO NOT DROP"))
        assertTrue(text.contains("RF85T9011"))
    }

    @Test
    fun mergeHandlesOneEmptySide() {
        assertEquals("가나다\n라마바", OcrMerge.merge("가나다\n라마바", "").text)
        assertEquals("ABC", OcrMerge.merge("", "ABC").text)
        assertTrue(OcrMerge.merge("", "").isEmpty)
        // A page the Korean pass hardly read is led by the Latin pass.
        val latinLeads = OcrMerge.merge("ㄱ", "Please read this guide before use")
        assertTrue(latinLeads.usedLatinFirst)
        assertTrue(latinLeads.text.startsWith("Please read this guide"))
    }

    // ------------------------------------------------------------- app aliases
    @Test
    fun s26AppNamesResolve() {
        fun score(query: String, label: String, pkg: String) =
            AppNameMatcher.score(AppNameMatcher.norm(query), AppNameMatcher.norm(label), AppNameMatcher.norm(pkg))

        assertTrue(score("삼성노트", "Samsung Notes", "com.samsung.android.app.notes") >= AppNameMatcher.SCORE_ALIAS)
        assertTrue(score("노트", "Samsung Notes", "com.samsung.android.app.notes") >= AppNameMatcher.SCORE_ALIAS)
        assertTrue(score("파파고", "Papago", "com.naver.labs.translator") >= AppNameMatcher.SCORE_ALIAS)
        assertTrue(score("번역", "번역", "com.google.android.apps.translate") >= AppNameMatcher.SCORE_ALIAS)
        assertTrue(score("글라스", "글라스", "com.example.glasses") >= AppNameMatcher.SCORE_ALIAS)
        assertTrue(score("이븐", "Even", "com.even.real") >= AppNameMatcher.SCORE_ALIAS)
        assertTrue(score("로키드", "Hi Rokid", "com.rokid.app") >= AppNameMatcher.SCORE_ALIAS)
        assertTrue(score("내파일", "내 파일", "com.sec.android.app.myfiles") >= AppNameMatcher.SCORE_ALIAS)
        assertTrue(score("캘린더", "캘린더", "com.samsung.android.calendar") >= AppNameMatcher.SCORE_ALIAS)
        assertTrue(score("카카오톡", "카카오톡", "com.kakao.talk") >= AppNameMatcher.SCORE_ALIAS)
    }

    @Test
    fun appIndexStillBlocksFinancialNames() {
        assertTrue(AppNameMatcher.isBlockedPackage("com.kakaobank.channel"))
        assertTrue(AppNameMatcher.isBlockedLabel("국민은행"))
        assertTrue(AppNameMatcher.blockedCommandKeyword("토스 열어") != null)
        // The new aliases must not accidentally block a note or a glasses app.
        assertFalse(AppNameMatcher.isBlockedPackage("com.samsung.android.app.notes"))
        assertFalse(AppNameMatcher.isBlockedLabel("삼성 노트"))
    }

    // ------------------------------------------------------ v0.9 still intact
    @Test
    fun v09AssistantGrammarSurvives() {
        assertEquals(AssistantCommand.NextTask, VoiceAssistant.parse("오늘 할 일"))
        assertEquals(AssistantCommand.Done(""), VoiceAssistant.parse("완료"))
        assertTrue(VoiceAssistant.parse("기억해 관리비 12월 20일") is AssistantCommand.Remember)
        assertNotNull(VoiceAssistant.parse("5줄 보고서 만들어줘"))
    }
}
