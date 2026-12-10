package com.technote.governor.step01

import java.security.MessageDigest
import java.util.Locale

/**
 * v0.5 hardware self-check report.
 *
 * Pure Kotlin (only java.security / java.util), no Android import, so
 * `./gradlew testDebugUnitTest` and tools/HardwareCheck.kt exercise exactly the
 * code that builds the on-screen report and the exported `technote-hwcheck/1`
 * JSON file.
 *
 * The status of an item is never guessed: the Android side ([HardwareScanner])
 * calls the real API and passes what it measured. This file only formats and
 * counts, so a missing permission / missing hardware always stays visible as
 * NEEDS_PERMISSION / UNAVAILABLE instead of turning into PASS.
 */
enum class CheckStatus(val tag: String, val ko: String) {
    PASS("PASS", "정상"),
    FAIL("FAIL", "문제"),
    NEEDS_PERMISSION("NEEDS_PERMISSION", "권한 필요"),
    UNAVAILABLE("UNAVAILABLE", "미탑재·측정 불가");

    companion object {
        fun fromTag(tag: String): CheckStatus? =
            values().firstOrNull { it.tag.equals(tag.trim(), ignoreCase = true) }
    }
}

data class HardwareItem(
    val group: String,
    val id: String,
    val name: String,
    val status: CheckStatus,
    val value: String,
    val detail: String = ""
)

data class HardwareGroup(val id: String, val name: String)

object HardwareGroups {
    val ALL = listOf(
        HardwareGroup("device", "기기·OS"),
        HardwareGroup("memory", "메모리·저장공간·배터리"),
        HardwareGroup("network", "네트워크(오프라인 상태)"),
        HardwareGroup("audio", "오디오·마이크·TTS"),
        HardwareGroup("bluetooth", "블루투스(E12·Q36·Watch4)"),
        HardwareGroup("camera", "카메라·OCR"),
        HardwareGroup("sensor", "센서"),
        HardwareGroup("apps", "앱 제어·접근성 준비")
    )

    fun nameOf(id: String): String = ALL.firstOrNull { it.id == id }?.name ?: id
}

data class HardwareSummary(
    val pass: Int,
    val fail: Int,
    val needsPermission: Int,
    val unavailable: Int
) {
    val total: Int get() = pass + fail + needsPermission + unavailable

    fun line(): String =
        "PASS $pass · FAIL $fail · NEEDS_PERMISSION $needsPermission · UNAVAILABLE $unavailable (총 $total)"

    /** Practical verdict: cleaning every FAIL/NEEDS_PERMISSION is what makes the phone ready. */
    fun verdict(): String = when {
        total == 0 -> "점검 항목 없음"
        fail == 0 && needsPermission == 0 -> "정상 ($pass/$total PASS)"
        else -> "확인 필요 — FAIL $fail · NEEDS_PERMISSION $needsPermission"
    }
}

/**
 * One complete hardware report: measurement items plus the identity of the
 * build that produced them. [items] keeps the order the scanner added them.
 */
class HardwareReport(
    val appVersion: String,
    val versionCode: Long,
    val packageName: String,
    val deviceLabel: String,
    val androidLabel: String,
    val exportedAt: String,
    val items: List<HardwareItem>
) {

    val summary: HardwareSummary
        get() = HardwareSummary(
            pass = items.count { it.status == CheckStatus.PASS },
            fail = items.count { it.status == CheckStatus.FAIL },
            needsPermission = items.count { it.status == CheckStatus.NEEDS_PERMISSION },
            unavailable = items.count { it.status == CheckStatus.UNAVAILABLE }
        )

    fun itemsOf(groupId: String): List<HardwareItem> = items.filter { it.group == groupId }

    /** "PASS 3/3" or "PASS 2 · FAIL 1 · UNAVAILABLE 1" for one section heading. */
    fun groupLine(groupId: String): String {
        val groupItems = itemsOf(groupId)
        if (groupItems.isEmpty()) return "항목 없음"
        if (groupItems.all { it.status == CheckStatus.PASS }) return "PASS ${groupItems.size}/${groupItems.size}"
        val parts = mutableListOf<String>()
        parts.add("PASS ${groupItems.count { it.status == CheckStatus.PASS }}")
        CheckStatus.values().filter { it != CheckStatus.PASS }.forEach { status ->
            val n = groupItems.count { it.status == status }
            if (n > 0) parts.add("${status.tag} $n")
        }
        return parts.joinToString(" · ") + " / ${groupItems.size}"
    }

    /** Plain-text report: what the clipboard and the evidence log receive. */
    fun toText(): String = buildString {
        append("통합 로컬 AI ${appVersion} · 하드웨어 자가점검\n")
        append("기기: ").append(deviceLabel).append(" · ").append(androidLabel).append("\n")
        append("시각: ").append(exportedAt).append("\n")
        append("요약: ").append(summary.line()).append("\n")
        append("판정: ").append(summary.verdict()).append("\n")
        HardwareGroups.ALL.forEach { group ->
            val groupItems = itemsOf(group.id)
            if (groupItems.isEmpty()) return@forEach
            append("\n[").append(group.name).append("] ").append(groupLine(group.id)).append("\n")
            groupItems.forEach { item ->
                append("  [").append(item.status.tag).append("] ")
                append(item.name).append(" — ").append(item.value).append("\n")
                if (item.detail.isNotBlank()) {
                    append("      · ").append(item.detail).append("\n")
                }
            }
        }
        append("\nPASS=정상 · FAIL=문제 · NEEDS_PERMISSION=권한 필요 · UNAVAILABLE=미탑재·측정 불가\n")
    }

    /** Short sentence for TTS. */
    fun spokenSummary(): String {
        val s = summary
        return buildString {
            append("하드웨어 점검을 마쳤습니다. ")
            append("정상 ").append(s.pass).append("건")
            if (s.fail > 0) append(", 문제 ").append(s.fail).append("건")
            if (s.needsPermission > 0) append(", 권한 필요 ").append(s.needsPermission).append("건")
            if (s.unavailable > 0) append(", 측정 불가 ").append(s.unavailable).append("건")
            append("입니다.")
        }
    }

    /**
     * `technote-hwcheck/1` JSON. `integrity.sha256` is the SHA-256 of the same
     * document with the hash replaced by the literal PENDING, so the exported
     * file can be verified later without this app — the same rule as the v0.3
     * backup file. [verify] recomputes it.
     */
    fun toJson(): String {
        val pending = composeJson(PENDING_HASH)
        return composeJson(sha256Hex(pending))
    }

    private fun composeJson(hash: String): String = buildString {
        append("{\n")
        append("  \"schema\": ").append(str(SCHEMA)).append(",\n")
        append("  \"app_version\": ").append(str(appVersion)).append(",\n")
        append("  \"version_code\": ").append(versionCode).append(",\n")
        append("  \"package\": ").append(str(packageName)).append(",\n")
        append("  \"device\": ").append(str(deviceLabel)).append(",\n")
        append("  \"android\": ").append(str(androidLabel)).append(",\n")
        append("  \"exported_at\": ").append(str(exportedAt)).append(",\n")
        val s = summary
        append("  \"counts\": {")
        append("\"pass\": ").append(s.pass)
        append(", \"fail\": ").append(s.fail)
        append(", \"needs_permission\": ").append(s.needsPermission)
        append(", \"unavailable\": ").append(s.unavailable)
        append(", \"total\": ").append(s.total)
        append("},\n")
        append("  \"items\": [")
        items.forEachIndexed { index, item ->
            if (index > 0) append(",")
            append("\n    {")
            append("\"group\": ").append(str(item.group)).append(", ")
            append("\"id\": ").append(str(item.id)).append(", ")
            append("\"name\": ").append(str(item.name)).append(", ")
            append("\"status\": ").append(str(item.status.tag)).append(", ")
            append("\"value\": ").append(str(item.value)).append(", ")
            append("\"detail\": ").append(str(item.detail))
            append("}")
        }
        if (items.isNotEmpty()) append("\n  ")
        append("],\n")
        append("  \"integrity\": {\"sha256\": ").append(str(hash))
        append(", \"scope\": ").append(str(SCOPE)).append("}\n")
        append("}\n")
    }

    companion object {
        const val SCHEMA = "technote-hwcheck/1"
        const val PENDING_HASH = "PENDING"
        const val SCOPE = "payload-with-integrity.sha256-PENDING"

        /** Recomputes the file hash and compares it with the stored one. */
        fun verify(json: String): Boolean {
            val hash = storedHash(json) ?: return false
            val pending = json.replaceFirst(
                "\"integrity\": {\"sha256\": \"" + hash + "\"",
                "\"integrity\": {\"sha256\": \"" + PENDING_HASH + "\""
            )
            if (pending == json) return false
            return sha256Hex(pending).equals(hash, ignoreCase = true)
        }

        fun storedHash(json: String): String? {
            val match = Regex("\"integrity\":\\s*\\{\\s*\"sha256\"\\s*:\\s*\"([0-9a-fA-F]{64})\"")
                .find(json) ?: return null
            return match.groupValues[1].lowercase(Locale.ROOT)
        }

        fun suggestedFileName(exportedAt: String): String {
            val match = Regex("(\\d{4})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2}):(\\d{2})").find(exportedAt)
            val stamp = if (match == null) {
                "hwcheck"
            } else {
                match.groupValues[1] + match.groupValues[2] + match.groupValues[3] + "_" +
                    match.groupValues[4] + match.groupValues[5] + match.groupValues[6]
            }
            return "TechNoteHwCheck_$stamp.json"
        }

        fun sha256Hex(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(text.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) sb.append(String.format(Locale.US, "%02x", b))
            return sb.toString()
        }

        fun str(value: String): String {
            val sb = StringBuilder(value.length + 2)
            sb.append('"')
            for (c in value) {
                when (c) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    else -> if (c < ' ') {
                        sb.append(String.format(Locale.US, "\\u%04x", c.code))
                    } else {
                        sb.append(c)
                    }
                }
            }
            sb.append('"')
            return sb.toString()
        }
    }
}

/**
 * Spoken/typed trigger for the check. Kept next to the report so the same rule
 * is unit-tested and cannot drift from the button.
 *
 * Matches "하드웨어 점검", "기기 점검해줘", "하드웨어 진단", "자가진단" and
 * deliberately does not match anything else the app already routes
 * ("사진 읽어줘", "할 일 추가", "기억 찾아줘", "화면 읽어줘").
 */
object HardwareCommand {

    fun matches(raw: String): Boolean {
        val text = normalize(raw)
        if (text.isEmpty()) return false
        val subject = text.contains("하드웨어") || text.contains("기기") ||
            text.contains("자가") || text.contains("자체") || text.contains("hwcheck") ||
            text.contains("hardware")
        val action = text.contains("점검") || text.contains("진단") || text.contains("검사") ||
            text.contains("check")
        return subject && action
    }

    private fun normalize(raw: String): String =
        raw.replace(" ", "").replace("해줘", "").replace("해주세요", "")
            .lowercase(Locale.ROOT)
}
