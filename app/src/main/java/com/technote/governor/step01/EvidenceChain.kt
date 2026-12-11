package com.technote.governor.step01

import java.security.MessageDigest
import java.util.Locale

/**
 * v0.6 tamper-evident evidence chain (SHA-256 hash chain).
 *
 * Every record stores
 *  - `prev_sha256` : the SHA-256 of the record written before it (or [GENESIS]),
 *  - `sha256`      : SHA-256 over (prev_sha256 + the record's own fields).
 *
 * Changing one character of any record breaks its own hash *and* the `prev`
 * link of the next record, so [verify] reports exactly where the chain broke.
 * Records written by v0.5 (no prev value) are verified with the old per-record
 * hash, which keeps an upgraded install readable without pretending the old
 * rows were chained.
 *
 * Pure Kotlin (only java.security), so the JVM unit tests can build a chain,
 * tamper with it, and check detection without a phone.
 */
data class EvidenceLink(
    val id: Long,
    val timestamp: String,
    val stage: String,
    val command: String,
    val decision: String,
    val targetPackage: String,
    val result: String,
    val device: String,
    val prevSha256: String,
    val sha256: String
)

data class ChainVerifyResult(
    val checked: Int,
    val chained: Int,
    val legacy: Int,
    val broken: Int,
    val firstBrokenId: Long?,
    val detail: String
) {
    val ok: Boolean get() = broken == 0
}

object EvidenceChain {

    /** The previous hash of the very first chained record. */
    const val GENESIS = "0000000000000000000000000000000000000000000000000000000000000000"

    private const val SEP = "\u001F"

    fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format(Locale.US, "%02x", b))
        return sb.toString()
    }

    /** v0.5 per-record hash (no previous link). Kept for rows written before v0.6. */
    fun legacyHash(
        timestamp: String,
        stage: String,
        command: String,
        decision: String,
        targetPackage: String,
        result: String,
        device: String
    ): String = sha256(
        listOf(timestamp, stage, command, decision, targetPackage, result, device).joinToString(SEP)
    )

    /** v0.6 chained hash: the previous record's SHA-256 is part of the input. */
    fun chainHash(
        prevSha256: String,
        timestamp: String,
        stage: String,
        command: String,
        decision: String,
        targetPackage: String,
        result: String,
        device: String
    ): String = sha256(
        listOf(
            prevSha256, timestamp, stage, command, decision, targetPackage, result, device
        ).joinToString(SEP)
    )

    /**
     * Verifies a chain given the records oldest-first.
     *
     * For a chained record both conditions must hold: `prev_sha256` equals the
     * previous record's `sha256`, and recomputing the hash from its fields
     * equals `sha256`. For a legacy record only its own v0.5 hash is checked.
     */
    fun verify(links: List<EvidenceLink>): ChainVerifyResult {
        var previous: String? = null
        var chained = 0
        var legacy = 0
        var broken = 0
        var firstBroken: Long? = null
        val problems = mutableListOf<String>()

        for (link in links) {
            if (link.prevSha256.isBlank()) {
                // v0.5 row: no chain link existed when it was written.
                legacy++
                val fresh = legacyHash(
                    link.timestamp, link.stage, link.command,
                    link.decision, link.targetPackage, link.result, link.device
                )
                if (!fresh.equals(link.sha256, ignoreCase = true)) {
                    broken++
                    if (firstBroken == null) firstBroken = link.id
                    if (problems.size < 5) problems.add("#${link.id} 자체 해시 불일치")
                }
                previous = link.sha256
                continue
            }

            chained++
            val expectedPrev = previous ?: GENESIS
            val prevOk = link.prevSha256.equals(expectedPrev, ignoreCase = true)
            val fresh = chainHash(
                link.prevSha256, link.timestamp, link.stage, link.command,
                link.decision, link.targetPackage, link.result, link.device
            )
            val hashOk = fresh.equals(link.sha256, ignoreCase = true)
            if (!prevOk || !hashOk) {
                broken++
                if (firstBroken == null) firstBroken = link.id
                if (problems.size < 5) {
                    problems.add(
                        "#${link.id} " + (if (!prevOk) "이전 해시 연결 끊김" else "해시 불일치")
                    )
                }
            }
            previous = link.sha256
        }

        val detail = buildString {
            append("검사 ").append(links.size).append("건")
            append(" (체인 ").append(chained).append(" · v0.5 이전 ").append(legacy).append(")\n")
            append(
                if (broken == 0) {
                    "모든 기록이 이전 기록의 SHA-256과 이어져 있고, 다시 계산한 해시도 일치합니다."
                } else {
                    "변조 흔적 ${broken}건 — 첫 지점: #$firstBroken\n" + problems.joinToString("\n")
                }
            )
        }

        return ChainVerifyResult(links.size, chained, legacy, broken, firstBroken, detail)
    }
}
