package com.technote.governor.step01

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EvidenceRecord(
    val id: Long,
    val timestamp: String,
    val stage: String,
    val command: String,
    val decision: String,
    val targetPackage: String,
    val result: String,
    val sha256: String,
    val device: String
)

/**
 * Evidence log: every Governor decision is written twice —
 *  1) SQLite table `evidence` (in-app list) and
 *  2) append-only `files/evidence_log.jsonl` (portable, hash-verifiable).
 *
 * Each record carries a SHA-256 over (timestamp, stage, command, decision,
 * target package, result, device), so a single line can be re-hashed to prove
 * it was not edited after the fact.
 */
class EvidenceLogger(context: Context) {

    private val appContext: Context = context.applicationContext
    private val helper = DbHelper(appContext)
    private val jsonlFile: File = File(appContext.filesDir, "evidence_log.jsonl")

    private class DbHelper(ctx: Context) : SQLiteOpenHelper(ctx, "evidence.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE evidence (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "ts TEXT NOT NULL," +
                    "stage TEXT NOT NULL," +
                    "command TEXT NOT NULL," +
                    "decision TEXT NOT NULL," +
                    "target_package TEXT NOT NULL," +
                    "result TEXT NOT NULL," +
                    "sha256 TEXT NOT NULL," +
                    "device TEXT NOT NULL)"
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS evidence")
            onCreate(db)
        }
    }

    fun record(
        stage: String,
        command: String,
        decision: String,
        targetPackage: String,
        result: String
    ): EvidenceRecord {
        val ts = timestamp()
        val device = deviceLabel()
        val hash = sha256(listOf(ts, stage, command, decision, targetPackage, result, device).joinToString(SEP))
        val values = ContentValues().apply {
            put("ts", ts)
            put("stage", stage)
            put("command", command)
            put("decision", decision)
            put("target_package", targetPackage)
            put("result", result)
            put("sha256", hash)
            put("device", device)
        }
        val id = try {
            helper.writableDatabase.insert("evidence", null, values)
        } catch (e: Exception) {
            -1L
        }
        val rec = EvidenceRecord(id, ts, stage, command, decision, targetPackage, result, hash, device)
        appendJsonl(rec)
        return rec
    }

    private fun appendJsonl(rec: EvidenceRecord) {
        try {
            val obj = JSONObject()
            obj.put("id", rec.id)
            obj.put("ts", rec.timestamp)
            obj.put("stage", rec.stage)
            obj.put("command", rec.command)
            obj.put("decision", rec.decision)
            obj.put("target_package", rec.targetPackage)
            obj.put("result", rec.result)
            obj.put("sha256", rec.sha256)
            obj.put("device", rec.device)
            jsonlFile.appendText(obj.toString() + "\n")
        } catch (e: Exception) {
            // the SQLite row is still the primary record
        }
    }

    fun recent(limit: Int = 50): List<EvidenceRecord> {
        val out = mutableListOf<EvidenceRecord>()
        try {
            helper.readableDatabase.query(
                "evidence", null, null, null, null, null, "id DESC", limit.toString()
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        EvidenceRecord(
                            c.getLong(c.getColumnIndexOrThrow("id")),
                            c.getString(c.getColumnIndexOrThrow("ts")),
                            c.getString(c.getColumnIndexOrThrow("stage")),
                            c.getString(c.getColumnIndexOrThrow("command")),
                            c.getString(c.getColumnIndexOrThrow("decision")),
                            c.getString(c.getColumnIndexOrThrow("target_package")),
                            c.getString(c.getColumnIndexOrThrow("result")),
                            c.getString(c.getColumnIndexOrThrow("sha256")),
                            c.getString(c.getColumnIndexOrThrow("device"))
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // return what we have
        }
        return out
    }

    fun count(): Int = try {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM evidence", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    } catch (e: Exception) {
        0
    }

    fun clear(): Boolean = try {
        helper.writableDatabase.delete("evidence", null, null)
        jsonlFile.delete()
        true
    } catch (e: Exception) {
        false
    }

    fun jsonlPath(): String = jsonlFile.absolutePath

    fun exportText(limit: Int = 200): String {
        val sb = StringBuilder()
        sb.append("AI_GOVERNOR_STEP01_EVIDENCE\n")
        sb.append("device=").append(deviceLabel()).append("\n")
        sb.append("jsonl=").append(jsonlPath()).append("\n")
        sb.append("records=").append(count()).append("\n\n")
        for (r in recent(limit)) {
            sb.append(line(r)).append("\n")
        }
        return sb.toString()
    }

    /** v0.3: recompute every record hash and report how many still match. */
    fun verifyAll(limit: Int = 500): Pair<Int, Int> {
        var ok = 0
        var bad = 0
        for (r in recent(limit)) {
            val fresh = sha256(
                listOf(r.timestamp, r.stage, r.command, r.decision, r.targetPackage, r.result, r.device)
                    .joinToString(SEP)
            )
            if (fresh == r.sha256) ok++ else bad++
        }
        return ok to bad
    }

    fun line(r: EvidenceRecord): String {
        return "#${r.id} ${r.timestamp} [${r.decision}] ${r.stage}\n" +
            "  명령: \"${r.command}\"\n" +
            "  대상: ${r.targetPackage.ifBlank { "-" }}\n" +
            "  결과: ${r.result}\n" +
            "  sha256: ${r.sha256}"
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date())

    private fun deviceLabel(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    companion object {
        private const val SEP = "\u001F"

        fun sha256(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(text.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) sb.append(String.format(Locale.US, "%02x", b))
            return sb.toString()
        }
    }
}
