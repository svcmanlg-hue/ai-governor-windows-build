package com.technote.governor.step01

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v0.3 backup: one JSON file with tasks + memories + evidence, written to
 * app-specific external storage (`/sdcard/Android/data/<pkg>/files/TechNoteBackup/`)
 * with no storage permission, plus a Share / "save to Documents" route so the
 * file can leave the phone before it is replaced.
 */
class BackupManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    data class BackupResult(val file: File, val json: String, val hash: String, val bytes: Long)

    fun folder(): File {
        val dir = context.getExternalFilesDir("TechNoteBackup")
            ?: File(context.filesDir, "TechNoteBackup")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun isoNow(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date())

    fun appInfo(): Pair<String, Long> = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
        (info.versionName ?: "0.0.0") to code
    } catch (e: Exception) {
        "0.0.0" to 0L
    }

    fun buildJson(
        brain: LocalBrain,
        evidence: EvidenceLogger,
        routines: List<BackupRoutine> = emptyList()
    ): Pair<String, String> {
        val exportedAt = isoNow()
        val (versionName, versionCode) = appInfo()
        val tasks = brain.allTasks().map {
            BackupTask(it.id, it.content, it.createdAt, it.done, null)
        }
        val memories = brain.allMemories().map {
            BackupMemory(it.id, it.content, it.kind, it.createdAt)
        }
        val records = evidence.recent(5000).map {
            BackupEvidence(
                it.id, it.timestamp, it.stage, it.command, it.decision,
                it.targetPackage, it.result, it.sha256, it.device, it.prevSha256
            )
        }
        val json = BackupJson.build(
            versionName, versionCode, context.packageName, deviceLabel(), exportedAt,
            tasks, memories, records, routines
        )
        return json to exportedAt
    }

    /** Writes the file next to the app and remembers its hash for later verification. */
    fun export(
        brain: LocalBrain,
        evidence: EvidenceLogger,
        routines: List<BackupRoutine> = emptyList()
    ): BackupResult? = try {
        val (json, exportedAt) = buildJson(brain, evidence, routines)
        val name = BackupJson.suggestedFileName(exportedAt)
        val file = File(folder(), name)
        file.writeText(json, Charsets.UTF_8)
        val hash = BackupJson.sha256Hex(json)
        File(folder(), "SHA256SUMS.txt").writeText("$hash  $name\n", Charsets.UTF_8)
        prefs.edit()
            .putString(KEY_NAME, name)
            .putString(KEY_HASH, hash)
            .putString(KEY_AT, exportedAt)
            .apply()
        BackupResult(file, json, hash, file.length())
    } catch (e: Exception) {
        null
    }

    fun lastFile(): File? {
        val name = prefs.getString(KEY_NAME, null) ?: return null
        val file = File(folder(), name)
        return if (file.exists()) file else null
    }

    fun lastHash(): String? = prefs.getString(KEY_HASH, null)

    fun lastExportedAt(): String? = prefs.getString(KEY_AT, null)

    /** Reads the last file back and re-hashes it exactly as [BackupJson.verify] documents. */
    fun verifyLast(): Triple<Boolean, String, String> {
        val file = lastFile()
            ?: return Triple(false, "", "백업 파일이 아직 없습니다. 먼저 내보내기를 눌러 주세요.")
        return try {
            val json = file.readText(Charsets.UTF_8)
            val stored = BackupJson.storedHash(json).orEmpty()
            val recomputed = BackupJson.sha256Hex(
                json.replaceFirst(
                    "\"integrity\": {\"sha256\": \"$stored\"",
                    "\"integrity\": {\"sha256\": \"${BackupJson.PENDING_HASH}\""
                )
            )
            val integrityOk = BackupJson.verify(json)
            val remembered = lastHash().orEmpty()
            val hashOk = stored.isNotEmpty() && stored == remembered
            val ok = integrityOk && hashOk
            val detail = buildString {
                append(if (ok) "검증 통과 — 파일이 만들어진 뒤 바뀌지 않았습니다." else "검증 실패")
                append("\n파일: ").append(file.name)
                append("\n저장된 해시: ").append(stored.ifEmpty { "-" })
                append("\n다시 계산한 해시: ").append(recomputed)
                append("\n내보낼 때 기억한 해시: ").append(remembered.ifEmpty { "-" })
            }
            Triple(ok, recomputed, detail)
        } catch (e: Exception) {
            Triple(false, "", "백업 파일을 읽지 못했습니다: ${e.javaClass.simpleName}")
        }
    }

    fun writeToUri(uri: Uri, json: String): Boolean = try {
        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            out.write(json.toByteArray(Charsets.UTF_8))
            out.flush()
        } != null
    } catch (e: Exception) {
        false
    }

    fun shareIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "통합 로컬 AI 백업 ${file.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun deviceLabel(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    companion object {
        private const val PREF = "backup_state"
        private const val KEY_NAME = "last_name"
        private const val KEY_HASH = "last_hash"
        private const val KEY_AT = "last_at"
    }
}
