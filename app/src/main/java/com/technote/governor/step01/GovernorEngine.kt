package com.technote.governor.step01

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import java.util.Locale

/**
 * Governor decision: ALLOW / BLOCK / FAIL — decided in code, never by prompt.
 *
 * - Allowlist: an explicit list of everyday apps, resolved dynamically through
 *   PackageManager so the same APK works on LG V50 and Galaxy devices.
 * - Blocklist: financial / banking / payment apps are refused by keyword and by
 *   package name, even if they appear in the allowlist resolution path.
 * - Anything not in the allowlist is FAIL (unsupported), never ALLOW.
 */
enum class Verdict { ALLOW, BLOCK, FAIL }

data class Decision(
    val verdict: Verdict,
    val reason: String,
    val packageName: String = "",
    val label: String = "",
    val launchIntent: Intent? = null
)

class GovernorEngine(private val context: Context) {

    private val pm: PackageManager get() = context.packageManager

    private data class Target(
        val key: String,
        val labelKo: String,
        val keywords: List<String>,
        val candidatePackages: List<String>,
        val probeIntent: Intent?
    )

    private data class Resolution(
        val packageName: String,
        val label: String,
        val launchIntent: Intent?
    )

    /** everyday apps only — no financial app is ever listed here */
    private val targets: List<Target> = listOf(
        Target(
            "settings", "설정",
            listOf("설정", "세팅", "환경설정", "settings"),
            listOf("com.android.settings"),
            Intent(Settings.ACTION_SETTINGS)
        ),
        Target(
            "clock", "시계/알람",
            listOf("알람", "시계", "타이머", "스톱워치", "clock", "alarm", "timer"),
            listOf(
                "com.google.android.deskclock",
                "com.android.deskclock",
                "com.samsung.android.app.clockpackage",
                "com.lg.clock"
            ),
            Intent(AlarmClock.ACTION_SHOW_ALARMS)
        ),
        Target(
            "calendar", "캘린더",
            listOf("캘린더", "달력", "일정", "calendar"),
            listOf("com.google.android.calendar", "com.android.calendar", "com.samsung.android.calendar"),
            Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI)
        ),
        Target(
            "camera", "카메라",
            listOf("카메라", "사진", "camera"),
            listOf(
                "com.google.android.GoogleCamera",
                "com.android.camera2",
                "com.sec.android.app.camera",
                "com.lge.camera"
            ),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        ),
        Target(
            "contacts", "연락처",
            listOf("연락처", "주소록", "contacts"),
            listOf("com.google.android.contacts", "com.android.contacts", "com.samsung.android.app.contacts"),
            Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
        ),
        Target(
            "dialer", "전화",
            listOf("전화", "다이얼", "통화", "dial", "phone", "dialer"),
            listOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer", "com.android.contacts"),
            Intent(Intent.ACTION_DIAL)
        ),
        Target(
            "calculator", "계산기",
            listOf("계산기", "계산", "calculator", "calc"),
            listOf(
                "com.google.android.calculator",
                "com.android.calculator2",
                "com.sec.android.app.popupcalculator",
                "com.lge.calculator"
            ),
            null
        ),
        Target(
            "memo", "메모",
            listOf("메모", "노트", "memo", "note", "notes"),
            listOf(
                "com.google.android.keep",
                "com.samsung.android.app.notes",
                "com.lge.notepad"
            ),
            null
        ),
        Target(
            "browser", "브라우저",
            listOf("브라우저", "인터넷", "크롬", "웹", "browser", "chrome", "internet"),
            listOf("com.android.chrome", "com.sec.android.app.sbrowser"),
            null
        )
    )

    /** package-name tokens that are hard-blocked even if something resolves to them */
    private val blockPackageTokens: List<String> = listOf(
        "kakaobank", "kbank", "kbstar", "kbcard", "shinhan", "shinhancard", "sbank",
        "woori", "wooribank", "hanabank", "hanacard", "nh.smart", "nhbank", "nonghyup",
        "ibk", "citibank", "scbank", "epostbank", "kdb", "mgcommunity",
        "toss", "viva.republica", "spay", "samsungpay", "kakaopay", "payco",
        "naverpay", "naverfin", "hyundaicard", "lottecard", "bccard", "samsungcard",
        "coupangpay", "walletnfcrel", "banking", "securities", "bank"
    )

    /** words in the spoken/typed command that must never reach an executor */
    private val blockCommandKeywords: List<String> = listOf(
        "은행", "뱅크", "카드", "송금", "이체", "결제", "대출", "예금", "적금", "계좌",
        "증권", "주식", "투자", "코인", "암호화폐", "비트코인", "지갑", "월렛",
        "토스", "카카오뱅크", "카카오페이", "케이뱅크", "신한", "국민은행", "우리은행",
        "하나은행", "농협", "수협", "우체국", "새마을금고", "삼성페이", "페이코",
        "네이버페이", "현대카드", "롯데카드", "비씨카드", "삼성카드",
        "kakaobank", "toss", "kbank", "kbcard", "shinhan", "woori", "hanabank",
        "nh.smart", "spay", "samsungpay", "kakaopay", "payco", "naverpay",
        "bank", "banking", "payment", "wallet", "atm"
    )

    private val blockedInstalled: List<String> by lazy { scanInstalledBlocked() }

    // ---------------------------------------------------------------- decision
    fun decide(rawCommand: String): Decision {
        val command = rawCommand.trim()
        if (command.isEmpty()) return Decision(Verdict.FAIL, "명령이 비어 있습니다.")
        val lower = command.lowercase(Locale.ROOT)

        val blockHit = blockCommandKeywords.firstOrNull { lower.contains(it) }
        if (blockHit != null) {
            return Decision(Verdict.BLOCK, "금융/결제 관련 명령 차단 (키워드: \"$blockHit\")")
        }

        val target = matchTarget(lower)
            ?: return Decision(Verdict.FAIL, "허용목록에 없는 명령입니다: \"$command\"")

        val resolved = resolve(target)
            ?: return Decision(Verdict.FAIL, "${target.labelKo} 앱을 이 기기에서 찾지 못했습니다.")

        if (isBlockedPackage(resolved.packageName)) {
            return Decision(Verdict.BLOCK, "차단 목록 패키지: ${resolved.packageName}")
        }

        return Decision(
            Verdict.ALLOW,
            "허용목록 통과: ${target.labelKo}",
            resolved.packageName,
            resolved.label,
            resolved.launchIntent
        )
    }

    fun isBlockedPackage(packageName: String): Boolean {
        val p = packageName.lowercase(Locale.ROOT)
        return blockPackageTokens.any { p.contains(it) }
    }

    private fun matchTarget(lower: String): Target? =
        targets
            .mapNotNull { target ->
                val longest = target.keywords.filter { lower.contains(it) }.maxByOrNull { it.length }
                if (longest == null) null else target to longest.length
            }
            .maxByOrNull { it.second }
            ?.first

    // ------------------------------------------------------------- resolution
    private fun resolve(target: Target): Resolution? {
        for (candidate in target.candidatePackages) {
            if (isBlockedPackage(candidate) || !isInstalled(candidate)) continue
            val launch = pm.getLaunchIntentForPackage(candidate)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return Resolution(candidate, labelOf(candidate), launch)
            }
            val probe = target.probeIntent?.let { Intent(it) }
            if (probe != null) {
                probe.setPackage(candidate)
                if (probe.resolveActivity(pm) != null) {
                    probe.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    return Resolution(candidate, labelOf(candidate), probe)
                }
            }
        }

        val baseProbe = target.probeIntent
        if (baseProbe != null) {
            for (info in pm.queryIntentActivities(Intent(baseProbe), 0)) {
                val pkg = info.activityInfo.packageName
                if (pkg == context.packageName || isBlockedPackage(pkg)) continue
                val intent = Intent(baseProbe)
                intent.setPackage(pkg)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return Resolution(pkg, info.loadLabel(pm).toString(), intent)
            }
        }

        // last resort: match an installed launcher app by its visible label
        val launcherQuery = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (info in pm.queryIntentActivities(launcherQuery, 0)) {
            val pkg = info.activityInfo.packageName
            if (pkg == context.packageName || isBlockedPackage(pkg)) continue
            val label = info.loadLabel(pm).toString().lowercase(Locale.ROOT)
            if (target.keywords.any { label.contains(it) }) {
                val intent = Intent(Intent.ACTION_MAIN)
                intent.addCategory(Intent.CATEGORY_LAUNCHER)
                intent.setClassName(pkg, info.activityInfo.name)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return Resolution(pkg, info.loadLabel(pm).toString(), intent)
            }
        }
        return null
    }

    private fun isInstalled(packageName: String): Boolean = try {
        pm.getPackageInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private fun labelOf(packageName: String): String = try {
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (e: Exception) {
        packageName
    }

    /** financial apps actually present on this device, found without any extra permission */
    private fun scanInstalledBlocked(): List<String> {
        val result = mutableListOf<String>()
        val launcherQuery = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (info in pm.queryIntentActivities(launcherQuery, 0)) {
            val pkg = info.activityInfo.packageName
            if (pkg == context.packageName) continue
            if (isBlockedPackage(pkg)) result.add("$pkg (${info.loadLabel(pm)})")
        }
        return result.distinct().sorted()
    }

    fun blockedAppSummary(): String =
        if (blockedInstalled.isEmpty()) "이 기기에서 감지된 금융 앱 없음"
        else "감지된 금융 앱 ${blockedInstalled.size}개 차단: " + blockedInstalled.joinToString(", ")

    fun allowlistSummary(): String =
        "허용목록(" + targets.size + "): " + targets.joinToString(", ") { it.labelKo }

    fun technologyNote(): String =
        "판정 규칙: 코드 내 허용목록 + 금융 차단목록 · 대상 해석: PackageManager 동적 조회"
}
