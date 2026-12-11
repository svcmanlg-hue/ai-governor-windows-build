package com.technote.governor.step01

import java.security.MessageDigest
import java.util.Locale

/**
 * One portable backup file: tasks + memories + evidence log, in UTF-8 JSON.
 *
 * The file is written so it can be verified later (or on another phone) without
 * this app: `integrity.sha256` is the SHA-256 of the same JSON with the hash
 * value replaced by the literal `PENDING`. [verify] does exactly that.
 *
 * Pure Kotlin (only java.security), so tools/OcrBackupCheck.kt can run it on a
 * desktop JVM and the output can be parsed by any JSON parser.
 */
data class BackupTask(
    val id: Long,
    val content: String,
    val createdMs: Long,
    val done: Boolean,
    val doneMs: Long?
)

data class BackupMemory(
    val id: Long,
    val content: String,
    val kind: String,
    val createdMs: Long
)

data class BackupEvidence(
    val id: Long,
    val ts: String,
    val stage: String,
    val command: String,
    val decision: String,
    val targetPackage: String,
    val result: String,
    val sha256: String,
    val device: String,
    val prevSha256: String = ""
)

object BackupJson {

    const val SCHEMA = "technote-backup/1"
    const val PENDING_HASH = "PENDING"
    const val SCOPE = "payload-with-integrity.sha256-PENDING"

    fun build(
        appVersion: String,
        versionCode: Long,
        packageName: String,
        device: String,
        exportedAt: String,
        tasks: List<BackupTask>,
        memories: List<BackupMemory>,
        evidence: List<BackupEvidence>,
        routines: List<BackupRoutine> = emptyList()
    ): String {
        val pending = compose(
            appVersion, versionCode, packageName, device, exportedAt,
            tasks, memories, evidence, routines, PENDING_HASH
        )
        val hash = sha256Hex(pending)
        return compose(
            appVersion, versionCode, packageName, device, exportedAt,
            tasks, memories, evidence, routines, hash
        )
    }

    private fun compose(
        appVersion: String,
        versionCode: Long,
        packageName: String,
        device: String,
        exportedAt: String,
        tasks: List<BackupTask>,
        memories: List<BackupMemory>,
        evidence: List<BackupEvidence>,
        routines: List<BackupRoutine>,
        hash: String
    ): String = buildString {
        append("{\n")
        append("  \"schema\": ").append(str(SCHEMA)).append(",\n")
        append("  \"app_version\": ").append(str(appVersion)).append(",\n")
        append("  \"version_code\": ").append(versionCode).append(",\n")
        append("  \"package\": ").append(str(packageName)).append(",\n")
        append("  \"device\": ").append(str(device)).append(",\n")
        append("  \"exported_at\": ").append(str(exportedAt)).append(",\n")

        append("  \"counts\": {\n")
        append("    \"tasks\": ").append(tasks.size).append(",\n")
        append("    \"tasks_pending\": ").append(tasks.count { !it.done }).append(",\n")
        append("    \"tasks_done\": ").append(tasks.count { it.done }).append(",\n")
        append("    \"memories\": ").append(memories.size).append(",\n")
        append("    \"routines\": ").append(routines.size).append(",\n")
        append("    \"evidence\": ").append(evidence.size).append("\n")
        append("  },\n")

        append("  \"tasks\": [")
        tasks.forEachIndexed { i, t ->
            if (i > 0) append(",")
            append("\n    {")
            append("\"id\": ").append(t.id).append(", ")
            append("\"content\": ").append(str(t.content)).append(", ")
            append("\"created_ms\": ").append(t.createdMs).append(", ")
            append("\"done\": ").append(t.done).append(", ")
            append("\"done_ms\": ").append(t.doneMs?.toString() ?: "null")
            append("}")
        }
        if (tasks.isNotEmpty()) append("\n  ")
        append("],\n")

        append("  \"memories\": [")
        memories.forEachIndexed { i, m ->
            if (i > 0) append(",")
            append("\n    {")
            append("\"id\": ").append(m.id).append(", ")
            append("\"content\": ").append(str(m.content)).append(", ")
            append("\"kind\": ").append(str(m.kind)).append(", ")
            append("\"created_ms\": ").append(m.createdMs)
            append("}")
        }
        if (memories.isNotEmpty()) append("\n  ")
        append("],\n")

        append("  \"routines\": [")
        routines.forEachIndexed { i, r ->
            if (i > 0) append(",")
            append("\n    {")
            append("\"id\": ").append(r.id).append(", ")
            append("\"name\": ").append(str(r.name)).append(", ")
            append("\"items\": ").append(str(r.items)).append(", ")
            append("\"created_ms\": ").append(r.createdMs).append(", ")
            append("\"last_done_ms\": ").append(r.lastDoneMs?.toString() ?: "null").append(", ")
            append("\"last_done_day\": ").append(str(r.lastDoneDay))
            append("}")
        }
        if (routines.isNotEmpty()) append("\n  ")
        append("],\n")

        append("  \"evidence\": [")
        evidence.forEachIndexed { i, e ->
            if (i > 0) append(",")
            append("\n    {")
            append("\"id\": ").append(e.id).append(", ")
            append("\"ts\": ").append(str(e.ts)).append(", ")
            append("\"stage\": ").append(str(e.stage)).append(", ")
            append("\"command\": ").append(str(e.command)).append(", ")
            append("\"decision\": ").append(str(e.decision)).append(", ")
            append("\"target_package\": ").append(str(e.targetPackage)).append(", ")
            append("\"result\": ").append(str(e.result)).append(", ")
            append("\"sha256\": ").append(str(e.sha256)).append(", ")
            append("\"prev_sha256\": ").append(str(e.prevSha256)).append(", ")
            append("\"device\": ").append(str(e.device))
            append("}")
        }
        if (evidence.isNotEmpty()) append("\n  ")
        append("],\n")

        append("  \"integrity\": {\"sha256\": ").append(str(hash))
        append(", \"scope\": ").append(str(SCOPE)).append("}\n")
        append("}\n")
    }

    /** Recomputes the file hash and compares it with the stored one. */
    fun verify(json: String): Boolean {
        val hash = storedHash(json) ?: return false
        val withoutHash = json.replaceFirst(
            "\"integrity\": {\"sha256\": \"" + hash + "\"",
            "\"integrity\": {\"sha256\": \"" + PENDING_HASH + "\""
        )
        if (withoutHash == json) return false
        return sha256Hex(withoutHash).equals(hash, ignoreCase = true)
    }

    fun storedHash(json: String): String? {
        val m = Regex("\"integrity\":\\s*\\{\\s*\"sha256\"\\s*:\\s*\"([0-9a-fA-F]{64})\"")
            .find(json) ?: return null
        return m.groupValues[1].lowercase(Locale.ROOT)
    }

    fun suggestedFileName(exportedAt: String): String {
        val m = Regex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})").find(exportedAt)
        val stamp = if (m == null) {
            "backup"
        } else {
            m.groupValues[1] + m.groupValues[2] + m.groupValues[3] + "_" +
                m.groupValues[4] + m.groupValues[5] + m.groupValues[6]
        }
        return "TechNoteBackup_$stamp.json"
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
