package com.technote.governor.step01

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Build
import org.json.JSONObject
import java.io.File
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
    val device: String,
    val prevSha256: String = ""
)

/**
 * Evidence log: every Governor decision is written twice —
 *  1) SQLite table `evidence` (in-app list) and
 *  2) append-only `files/evidence_log.jsonl` (portable, hash-verifiable).
 *
 * v0.6: each record carries
 *  - `prev_sha256` — the previous record's hash (or [EvidenceChain.GENESIS]),
 *  - `sha256`      — SHA-256 over (prev + fields), i.e. a hash chain.
 * [verifyChain] recomputes the whole chain and reports the first broken link.
 * Rows written by v0.5 (blank prev) are still verified with the old per-record
 * hash, so upgrading the APK keeps the existing DB readable.
 */
class EvidenceLogger(context: Context) {

    private val appContext: Context = context.applicationContext
    private val helper = DbHelper(appContext)
    private val jsonlFile: File = File(appContext.filesDir, "evidence_log.jsonl")

    private class DbHelper(ctx: Context) : SQLiteOpenHelper(ctx, "evidence.db", null, 2) {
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
                    "device TEXT NOT NULL," +
                    "prev_sha256 TEXT NOT NULL DEFAULT '')"
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                // Keep v0.5 rows: they simply have no chain link yet.
                db.execSQL("ALTER TABLE evidence ADD COLUMN prev_sha256 TEXT NOT NULL DEFAULT ''")
            }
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
        val prev = lastSha() ?: EvidenceChain.GENESIS
        val hash = EvidenceChain.chainHash(
            prev, ts, stage, command, decision, targetPackage, result, device
        )
        val values = ContentValues().apply {
            put("ts", ts)
            put("stage", stage)
            put("command", command)
            put("decision", decision)
            put("target_package", targetPackage)
            put("result", result)
            put("sha256", hash)
            put("device", device)
            put("prev_sha256", prev)
        }
        val id = try {
            helper.writableDatabase.insert("evidence", null, values)
        } catch (e: Exception) {
            -1L
        }
        val rec = EvidenceRecord(id, ts, stage, command, decision, targetPackage, result, hash, device, prev)
        appendJsonl(rec)
        return rec
    }

    private fun lastSha(): String? = try {
        helper.readableDatabase.rawQuery(
            "SELECT sha256 FROM evidence ORDER BY id DESC LIMIT 1", null
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        null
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
            obj.put("prev_sha256", rec.prevSha256)
            jsonlFile.appendText(obj.toString() + "\n")
        } catch (e: Exception) {
            // the SQLite row is still the primary record
        }
    }

    /** Newest first (screen list). */
    fun recent(limit: Int = 50): List<EvidenceRecord> {
        val out = mutableListOf<EvidenceRecord>()
        try {
            helper.readableDatabase.query(
                "evidence", null, null, null, null, null, "id DESC", limit.toString()
            ).use { c ->
                while (c.moveToNext()) out.add(read(c))
            }
        } catch (e: Exception) {
            // return what we have
        }
        return out
    }

    /** Oldest first — the order a hash chain must be verified in. */
    fun recentAscending(limit: Int = 5000): List<EvidenceRecord> {
        val out = mutableListOf<EvidenceRecord>()
        try {
            helper.readableDatabase.rawQuery(
                "SELECT * FROM (SELECT * FROM evidence ORDER BY id DESC LIMIT ?) ORDER BY id ASC",
                arrayOf(limit.toString())
            ).use { c ->
                while (c.moveToNext()) out.add(read(c))
            }
        } catch (e: Exception) {
            // return what we have
        }
        return out
    }

    private fun read(c: android.database.Cursor): EvidenceRecord = EvidenceRecord(
        c.getLong(c.getColumnIndexOrThrow("id")),
        c.getString(c.getColumnIndexOrThrow("ts")),
        c.getString(c.getColumnIndexOrThrow("stage")),
        c.getString(c.getColumnIndexOrThrow("command")),
        c.getString(c.getColumnIndexOrThrow("decision")),
        c.getString(c.getColumnIndexOrThrow("target_package")),
        c.getString(c.getColumnIndexOrThrow("result")),
        c.getString(c.getColumnIndexOrThrow("sha256")),
        c.getString(c.getColumnIndexOrThrow("device")),
        c.getString(c.getColumnIndexOrThrow("prev_sha256"))
    )

    fun count(): Int = try {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM evidence", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    } catch (e: Exception) {
        0
    }

    fun firstSha(): String? = try {
        helper.readableDatabase.rawQuery(
            "SELECT sha256 FROM evidence ORDER BY id ASC LIMIT 1", null
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        null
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
        val chain = verifyChain(5000)
        sb.append("AI_GOVERNOR_STEP01_EVIDENCE\n")
        sb.append("device=").append(deviceLabel()).append("\n")
        sb.append("jsonl=").append(jsonlPath()).append("\n")
        sb.append("records=").append(count()).append("\n")
        sb.append("chain=").append(if (chain.ok) "OK" else "BROKEN").append("\n\n")
        for (r in recent(limit)) {
            sb.append(line(r)).append("\n")
        }
        return sb.toString()
    }

    /** v0.6: full hash-chain verification (oldest first). */
    fun verifyChain(limit: Int = 5000): ChainVerifyResult {
        val links = recentAscending(limit).map {
            EvidenceLink(
                it.id, it.timestamp, it.stage, it.command, it.decision,
                it.targetPackage, it.result, it.device, it.prevSha256, it.sha256
            )
        }
        return EvidenceChain.verify(links)
    }

    /** Backwards-compatible summary: (matches, mismatches) over the same chain check. */
    fun verifyAll(limit: Int = 500): Pair<Int, Int> {
        val res = verifyChain(limit)
        return (res.checked - res.broken) to res.broken
    }

    fun line(r: EvidenceRecord): String {
        return "#${r.id} ${r.timestamp} [${r.decision}] ${r.stage}\n" +
            "  명령: \"${r.command}\"\n" +
            "  대상: ${r.targetPackage.ifBlank { "-" }}\n" +
            "  결과: ${r.result}\n" +
            "  sha256: ${r.sha256}\n" +
            "  prev:   ${r.prevSha256.ifBlank { "(v0.5 이전 기록)" }}"
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date())

    private fun deviceLabel(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    companion object {
        fun sha256(text: String): String = EvidenceChain.sha256(text)
    }
}
