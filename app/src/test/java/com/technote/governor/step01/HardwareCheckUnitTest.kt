package com.technote.governor.step01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.5 JVM unit tests (`./gradlew testDebugUnitTest`).
 *
 * They run the exact pure-Kotlin report code that is compiled into the APK:
 * status aggregation, group lines, the plain-text report, the
 * `technote-hwcheck/1` JSON document and its SHA-256 self-check, plus the
 * spoken trigger. The Android measurement itself ([HardwareScanner]) can only
 * run on a phone; these tests make sure nothing in the formatting path can turn
 * a FAIL/NEEDS_PERMISSION/UNAVAILABLE into a PASS.
 */
class HardwareCheckUnitTest {

    private fun sample(): HardwareReport = HardwareReport(
        appVersion = "0.5.0-hwcheck",
        versionCode = 5,
        packageName = "com.technote.governor.step01",
        deviceLabel = "LGE LG-V500N",
        androidLabel = "Android 11 (API 30)",
        exportedAt = "2026-12-10 23:55:01",
        items = listOf(
            HardwareItem("device", "model", "기기 모델", CheckStatus.PASS, "LGE LG-V500N", "device=flashlm"),
            HardwareItem("device", "os", "OS 버전", CheckStatus.PASS, "Android 11 (API 30)"),
            HardwareItem("memory", "ram", "RAM", CheckStatus.PASS, "총 3584MB · 가용 1200MB · lowMemory=false"),
            HardwareItem("memory", "storage", "내부 저장공간", CheckStatus.PASS, "전체 116GB · 여유 42GB"),
            HardwareItem("memory", "battery", "배터리", CheckStatus.PASS, "87% · 방전 중 · 31.0℃"),
            HardwareItem("network", "state", "네트워크 상태", CheckStatus.PASS, "오프라인"),
            HardwareItem("audio", "devices", "오디오 입출력 장치", CheckStatus.PASS, "입력 3개 · 출력 4개"),
            HardwareItem(
                "audio", "mic_permission", "RECORD_AUDIO 권한",
                CheckStatus.NEEDS_PERMISSION, "미허용", "설정에서 마이크를 허용해야 합니다"
            ),
            HardwareItem("audio", "mic_capture", "마이크 실제 캡처", CheckStatus.NEEDS_PERMISSION, "권한이 없어 캡처하지 않음"),
            HardwareItem("audio", "tts", "TTS 초기화·한국어", CheckStatus.PASS, "초기화 성공 · ko-KR 지원 (code=1)"),
            HardwareItem("bluetooth", "adapter", "Bluetooth 활성", CheckStatus.PASS, "켜짐"),
            HardwareItem("bluetooth", "paired", "페어링된 기기", CheckStatus.PASS, "2대", "· E12 — CLASSIC"),
            HardwareItem("bluetooth", "sco", "SCO(헤드셋 통화 경로)", CheckStatus.PASS, "isBluetoothScoAvailableOffCall=true"),
            HardwareItem("camera", "feature", "카메라 하드웨어", CheckStatus.PASS, "FEATURE_CAMERA_ANY 있음"),
            HardwareItem("camera", "camera_ids", "카메라 목록", CheckStatus.PASS, "2대", "id=0(후면), id=1(전면)"),
            HardwareItem("camera", "ocr", "한국어 OCR(ML Kit)", CheckStatus.PASS, "클라이언트 생성 성공 · 번들 모델 확인"),
            HardwareItem("sensor", "count", "센서 개수", CheckStatus.PASS, "23개"),
            HardwareItem("sensor", "sensor_1", "가속도 센서", CheckStatus.PASS, "LSM6DSO Accelerometer"),
            HardwareItem("sensor", "sensor_5", "조도 센서", CheckStatus.UNAVAILABLE, "미탑재"),
            HardwareItem("apps", "index", "실행 가능 앱", CheckStatus.PASS, "실행 가능 47개 · 금융 앱 3개 차단"),
            HardwareItem("apps", "accessibility", "접근성 서비스", CheckStatus.FAIL, "꺼짐")
        )
    )

    // ------------------------------------------------------------- aggregation
    @Test
    fun countsEveryStatus() {
        val summary = sample().summary
        assertEquals(17, summary.pass)
        assertEquals(1, summary.fail)
        assertEquals(2, summary.needsPermission)
        assertEquals(1, summary.unavailable)
        assertEquals(21, summary.total)
        assertEquals(
            "PASS 17 · FAIL 1 · NEEDS_PERMISSION 2 · UNAVAILABLE 1 (총 21)",
            summary.line()
        )
        assertTrue(summary.verdict().startsWith("확인 필요"))
    }

    @Test
    fun allPassIsNormal() {
        val report = HardwareReport(
            "0.5.0-hwcheck", 5, "com.technote.governor.step01",
            "LGE LG-V500N", "Android 11 (API 30)", "2026-12-10 23:55:01",
            listOf(HardwareItem("device", "model", "기기 모델", CheckStatus.PASS, "LG-V500N"))
        )
        assertEquals("정상 (1/1 PASS)", report.summary.verdict())
        assertEquals("PASS 1/1", report.groupLine("device"))
    }

    @Test
    fun groupLineNamesEachNonPassStatus() {
        val report = sample()
        assertEquals("PASS 2 · NEEDS_PERMISSION 2 / 4", report.groupLine("audio"))
        assertEquals("PASS 2 · UNAVAILABLE 1 / 3", report.groupLine("sensor"))
        assertEquals("PASS 1 · FAIL 1 / 2", report.groupLine("apps"))
        assertEquals("항목 없음", report.groupLine("does-not-exist"))
    }

    @Test
    fun itemsKeepScannerOrder() {
        val ids = sample().itemsOf("audio").map { it.id }
        assertEquals(listOf("devices", "mic_permission", "mic_capture", "tts"), ids)
    }

    // ------------------------------------------------------------ text report
    @Test
    fun textReportListsEveryItemAndValue() {
        val text = sample().toText()
        assertTrue(text.contains("하드웨어 자가점검"))
        assertTrue(text.contains("LGE LG-V500N · Android 11 (API 30)"))
        assertTrue(text.contains("[기기·OS] PASS 2/2"))
        assertTrue(text.contains("[오디오·마이크·TTS] PASS 2 · NEEDS_PERMISSION 2 / 4"))
        sample().items.forEach { item ->
            assertTrue("누락: ${item.name}", text.contains(item.name))
            assertTrue("누락: ${item.value}", text.contains(item.value))
        }
        assertTrue(text.contains("  [NEEDS_PERMISSION] RECORD_AUDIO 권한 — 미허용"))
        assertTrue(text.contains("  [UNAVAILABLE] 조도 센서 — 미탑재"))
        assertTrue(text.contains("  [FAIL] 접근성 서비스 — 꺼짐"))
        assertTrue(text.contains("PASS=정상 · FAIL=문제"))
    }

    @Test
    fun spokenSummaryNeverDropsProblems() {
        val spoken = sample().spokenSummary()
        assertTrue(spoken.contains("정상 17건"))
        assertTrue(spoken.contains("문제 1건"))
        assertTrue(spoken.contains("권한 필요 2건"))
        assertTrue(spoken.contains("측정 불가 1건"))
    }

    // ------------------------------------------------------------------- JSON
    @Test
    fun jsonIsTechnoteHwcheckV1WithEveryItem() {
        val json = sample().toJson()
        assertTrue(json.startsWith("{\n  \"schema\": \"technote-hwcheck/1\","))
        assertTrue(json.contains("\"app_version\": \"0.5.0-hwcheck\""))
        assertTrue(json.contains("\"version_code\": 5"))
        assertTrue(json.contains("\"counts\": {\"pass\": 17, \"fail\": 1, \"needs_permission\": 2, \"unavailable\": 1, \"total\": 21}"))
        assertEquals(21, Regex("\"group\":").findAll(json).count())
        assertTrue(json.contains("\"status\": \"NEEDS_PERMISSION\""))
        assertTrue(json.contains("\"status\": \"UNAVAILABLE\""))
        assertTrue(json.contains("\"status\": \"FAIL\""))
        assertTrue(json.trimEnd().endsWith("}"))
        // one item per line, trailing comma only between items
        assertFalse(json.contains(",\n  ],"))
        assertNotNull(HardwareReport.storedHash(json))
        assertEquals(64, HardwareReport.storedHash(json)!!.length)
    }

    @Test
    fun jsonIntegrityVerifiesAndDetectsTampering() {
        val json = sample().toJson()
        assertTrue(HardwareReport.verify(json))

        val tamperedStatus = json.replace(
            "\"status\": \"UNAVAILABLE\"",
            "\"status\": \"PASS\""
        )
        assertFalse("PASS로 바꾼 파일이 검증을 통과하면 안 됩니다", HardwareReport.verify(tamperedStatus))

        val tamperedValue = json.replace("87% · 방전 중", "100% · 충전 중")
        assertFalse(HardwareReport.verify(tamperedValue))
        assertFalse(HardwareReport.verify("{}"))
    }

    @Test
    fun jsonEscapesQuotesNewlinesAndBackslashes() {
        val report = HardwareReport(
            "0.5.0-hwcheck", 5, "com.technote.governor.step01",
            "이름 \"따옴표\" \\ 역슬래시", "Android 11 (API 30)", "2026-12-10 23:55:01",
            listOf(
                HardwareItem(
                    "apps", "detail", "줄바꿈", CheckStatus.PASS,
                    "첫 줄\n둘째 줄\t탭", "경로 C:\\users\\test"
                )
            )
        )
        val json = report.toJson()
        assertTrue(json.contains("이름 \\\"따옴표\\\" \\\\ 역슬래시"))
        assertTrue(json.contains("첫 줄\\n둘째 줄\\t탭"))
        assertTrue(json.contains("C:\\\\users\\\\test"))
        // the raw control characters must not appear inside string values
        assertEquals(1, json.split("\n").count { it.contains("\"status\"") })
        assertTrue(HardwareReport.verify(json))
    }

    @Test
    fun writesSampleFileForExternalJsonParsing() {
        val file = File("build/test-hwcheck-sample.json")
        file.parentFile?.mkdirs()
        file.writeText(sample().toJson(), Charsets.UTF_8)
        assertTrue(file.exists())
        assertTrue(file.length() > 1000)
    }

    // --------------------------------------------------------------- hashing
    @Test
    fun sha256MatchesKnownVectorsAndBackupJson() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            HardwareReport.sha256Hex("")
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            HardwareReport.sha256Hex("abc")
        )
        val sampleText = sample().toJson()
        assertEquals(BackupJson.sha256Hex(sampleText), HardwareReport.sha256Hex(sampleText))
    }

    @Test
    fun suggestsFileNameFromExportStamp() {
        assertEquals(
            "TechNoteHwCheck_20261210_235501.json",
            HardwareReport.suggestedFileName("2026-12-10 23:55:01")
        )
        assertEquals("TechNoteHwCheck_hwcheck.json", HardwareReport.suggestedFileName("언젠가"))
    }

    // -------------------------------------------------------------- statuses
    @Test
    fun statusTagRoundTrip() {
        CheckStatus.values().forEach { status ->
            assertEquals(status, CheckStatus.fromTag(status.tag))
        }
        assertEquals(CheckStatus.NEEDS_PERMISSION, CheckStatus.fromTag(" needs_permission "))
        assertNull(CheckStatus.fromTag("OK"))
        // an unknown tag must never become PASS
        assertNull(CheckStatus.fromTag("PASSING"))
    }

    // --------------------------------------------------------------- command
    @Test
    fun spokenHardwareCheckIsRecognised() {
        assertTrue(HardwareCommand.matches("하드웨어 점검"))
        assertTrue(HardwareCommand.matches("하드웨어점검해줘"))
        assertTrue(HardwareCommand.matches("기기 점검해줘"))
        assertTrue(HardwareCommand.matches("하드웨어 진단"))
        assertTrue(HardwareCommand.matches("자가진단 해줘"))
        assertTrue(HardwareCommand.matches("HWCHECK"))
    }

    @Test
    fun spokenHardwareCheckDoesNotStealOtherCommands() {
        listOf(
            "사진 읽어줘", "사진 글자 읽기", "화면 읽어줘", "지금 화면 읽어줘",
            "할 일 추가 우유 사기", "할 일 목록", "기억 찾아줘 관리비", "오늘 요약",
            "유튜브 켜줘", "확인 눌러줘", "아래로 내려줘", "뒤로 가기", "홈으로",
            "백업", "점검", ""
        ).forEach { command ->
            assertFalse("가로채면 안 됨: $command", HardwareCommand.matches(command))
        }
    }
}
