package com.technote.governor.step01

import java.io.File

/**
 * Desktop (JVM) check of v0.3 field logic compiled into the APK:
 *  - FieldCommandParser (spoken "사진 읽기" / "백업")
 *  - OcrText (summary text and what goes into assistant.db)
 *  - BackupJson (one backup file that can be hash-verified later)
 *
 * Run: java -cp out:<kotlin-stdlib>.jar com.technote.governor.step01.OcrBackupCheck [sample-out.json]
 */
object OcrBackupCheck {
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
        fun f(text: String) = FieldCommandParser.parse(text)
        val ask = FieldAction.Photo(PhotoSource.ASK)
        val camera = FieldAction.Photo(PhotoSource.CAMERA)
        val gallery = FieldAction.Photo(PhotoSource.GALLERY)

        println("== 사진 글자 읽기 명령 ==")
        check("'사진 읽기' → 선택창", f("사진 읽기") == ask, "${f("사진 읽기")}")
        check("'사진 글자 읽기' → 선택창", f("사진 글자 읽기") == ask, "${f("사진 글자 읽기")}")
        check("'글자 읽기' → 선택창", f("글자 읽기") == ask, "${f("글자 읽기")}")
        check("'사진읽기' → 선택창", f("사진읽기") == ask, "${f("사진읽기")}")
        check("'OCR' → 선택창", f("OCR") == ask, "${f("OCR")}")
        check("'카메라로 글자 읽기' → 카메라", f("카메라로 글자 읽기") == camera, "${f("카메라로 글자 읽기")}")
        check("'카메라 사진 읽기' → 카메라", f("카메라 사진 읽기") == camera, "${f("카메라 사진 읽기")}")
        check("'사진 찍어서 읽기' → 카메라", f("사진 찍어서 읽기") == camera, "${f("사진 찍어서 읽기")}")
        check("'갤러리에서 사진 읽기' → 갤러리", f("갤러리에서 사진 읽기") == gallery, "${f("갤러리에서 사진 읽기")}")
        check("'앨범 사진 읽기' → 갤러리", f("앨범 사진 읽기") == gallery, "${f("앨범 사진 읽기")}")

        println("== 사진 읽기로 오인하면 안 되는 명령 ==")
        check("'카메라 열어' → null", f("카메라 열어") == null, "${f("카메라 열어")}")
        check("'사진 보여줘' → null", f("사진 보여줘") == null, "${f("사진 보여줘")}")
        check("'사진 찾아줘' → null", f("사진 찾아줘") == null, "${f("사진 찾아줘")}")
        check("'유튜브 켜줘' → null", f("유튜브 켜줘") == null, "${f("유튜브 켜줘")}")
        check("'할 일 추가 사진 읽기' → null", f("할 일 추가 사진 읽기") == null, "${f("할 일 추가 사진 읽기")}")
        check("'기억해 사진 읽기' → null", f("기억해 사진 읽기") == null, "${f("기억해 사진 읽기")}")

        println("== 백업 명령 ==")
        check("'백업' → 백업", f("백업") == FieldAction.Backup, "${f("백업")}")
        check("'백업해줘' → 백업", f("백업해줘") == FieldAction.Backup, "${f("백업해줘")}")
        check("'전체 백업 내보내기' → 백업", f("전체 백업 내보내기") == FieldAction.Backup, "${f("전체 백업 내보내기")}")

        println("== 읽은 글자 요약 ==")
        val sample = "냉장고\n모델명 F873SW\n오류 코드 E3\n설치 2019년"
        val s = OcrText.summarize(sample)
        check("줄 수 4", s.lineCount == 4, "${s.lineCount}")
        check("첫 줄 = 냉장고", s.headline == "냉장고", s.headline)
        check("빈 글자 아님", !s.empty, "${s.empty}")
        check("글자 수 25", s.charCount == 25, "${s.charCount}")
        check("낭독문에 줄 수 포함", s.spoken.contains("4줄"), s.spoken)

        val empty = OcrText.summarize("   \n\n  ")
        check("빈 사진 → empty", empty.empty && empty.lineCount == 0, "${empty}")
        check("빈 사진 안내", empty.spoken.contains("찾지 못했습니다"), empty.spoken)

        val messy = "A\n\n\n\nB\tC  "
        check("빈 줄 정리", OcrText.forMemory(messy) == "A\n\nB C", OcrText.forMemory(messy).replace("\n", "\\n"))
        check("길이 제한", OcrText.forMemory("가".repeat(50), 10) == "가".repeat(10) + " …(생략)", "")

        println("== 백업 파일 ==")
        val exportedAt = "2026-12-07T23:58:12.345+0900"
        val tasks = listOf(
            BackupTask(1, "우면동 3층 관리비 확인", 1765100000000L, false, null),
            BackupTask(2, "냉장고 E3 부품 주문", 1765000000000L, true, 1765100000000L)
        )
        val memories = listOf(
            BackupMemory(1, "냉장고 모델명 F873SW · 오류 E3 · 도어 개스킷 확인", "사진OCR", 1765100000000L),
            BackupMemory(2, "관리비 12월 20일 납부 \"인용\" \\ 역슬래시", "기억", 1765000000000L)
        )
        val evidenceRows = listOf(
            BackupEvidence(
                1, "2026-12-07T23:00:00.000+0900", "OCR", "사진 읽기", "ALLOW", "",
                "줄 4 · 자 29", "ab".repeat(32), "LG V50 / Android 12 (API 31)"
            )
        )
        val json = BackupJson.build(
            "0.3.0-field", 3L, "com.technote.governor.step01",
            "LG V50 / Android 12 (API 31)", exportedAt, tasks, memories, evidenceRows
        )
        val hash = BackupJson.storedHash(json)
        check("해시 있음", hash != null && hash.length == 64, "$hash")
        check("검증 통과", BackupJson.verify(json), "verify=false")
        check("변조 감지", !BackupJson.verify(json.replace("F873SW", "F000XX")), "tamper not detected")
        check("파일 이름", BackupJson.suggestedFileName(exportedAt) == "TechNoteBackup_20261207_235812.json",
            BackupJson.suggestedFileName(exportedAt))
        check("내용 포함(할 일)", json.contains("\"content\": \"우면동 3층 관리비 확인\""), "")
        check("따옴표 이스케이프", json.contains("\\\"인용\\\""), "")
        check("개수 필드", json.contains("\"tasks_pending\": 1") && json.contains("\"tasks_done\": 1"), "")
        check("schema", json.contains("\"schema\": \"technote-backup/1\""), "")

        if (args.isNotEmpty()) {
            File(args[0]).writeText(json, Charsets.UTF_8)
            println("sample written: ${args[0]} (${json.toByteArray(Charsets.UTF_8).size} bytes)")
        }

        println()
        println("RESULT: passed=$passed failed=$failed")
        if (failed > 0) System.exit(1)
    }
}
