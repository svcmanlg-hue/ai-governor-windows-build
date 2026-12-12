package com.technote.governor.step01

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import java.util.Locale

/**
 * Governor decision: ALLOW / BLOCK / FAIL — decided in code, never by prompt.
 *
 * v0.2: every launchable app installed on the phone is discovered through
 * PackageManager, financial / banking / payment / stock apps are removed from
 * the index by a hard blocklist, and a spoken or typed app name (Korean or
 * English, with common abbreviations) is matched against that index.
 *
 * Name matching and the blocklists live in [AppNameMatcher] (pure Kotlin, also
 * covered by a JVM check), so the same rules are testable outside Android.
 */
enum class Verdict { ALLOW, BLOCK, FAIL }

data class Decision(
    val verdict: Verdict,
    val reason: String,
    val packageName: String = "",
    val label: String = "",
    val launchIntent: Intent? = null
)

data class LaunchableApp(
    val label: String,
    val packageName: String,
    val activityName: String,
    val score: Int = 0,
    val matchedBy: String = ""
)

class GovernorEngine(private val context: Context) {

    private val pm: PackageManager get() = context.packageManager

    private data class Target(
        val key: String,
        val labelKo: String,
        val keywords: List<String>,
        val probeIntent: Intent?
    )

    private data class Resolution(
        val packageName: String,
        val label: String,
        val launchIntent: Intent?
    )

    // ------------------------------------------------------------------ index
    private var appIndexCache: List<LaunchableApp>? = null
    private var blockedCache: List<String>? = null

    /** Force a re-scan (installed apps change, or the user taps "다시 검색"). */
    fun refreshIndex() {
        appIndexCache = null
        blockedCache = null
    }

    /** All launchable, non-financial apps on this device, sorted by label. */
    fun discoveredApps(): List<LaunchableApp> {
        ensureCaches()
        return appIndexCache.orEmpty()
    }

    fun allowedAppCount(): Int {
        ensureCaches()
        return appIndexCache.orEmpty().size
    }

    fun blockedApps(): List<String> {
        ensureCaches()
        return blockedCache.orEmpty()
    }

    fun blockedAppCount(): Int = blockedApps().size

    private fun launchableResolveInfos(): List<ResolveInfo> = try {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(query, 0)
    } catch (e: Exception) {
        emptyList()
    }

    /** One PackageManager scan builds both the allowed index and the blocked list. */
    private fun ensureCaches() {
        if (appIndexCache != null && blockedCache != null) return
        val allowed = LinkedHashMap<String, LaunchableApp>()
        val blocked = mutableListOf<String>()
        for (info in launchableResolveInfos()) {
            val pkg = info.activityInfo.packageName
            if (pkg == context.packageName) continue
            val label = info.loadLabel(pm).toString().ifBlank { pkg }
            if (isBlockedPackage(pkg) || isBlockedLabel(label)) {
                blocked.add("$label ($pkg)")
                continue
            }
            allowed.putIfAbsent(pkg, LaunchableApp(label, pkg, info.activityInfo.name))
        }
        appIndexCache = allowed.values.sortedBy { it.label.lowercase(Locale.ROOT) }
        blockedCache = blocked.distinct().sorted()
    }

    private fun index(): List<LaunchableApp> {
        ensureCaches()
        return appIndexCache.orEmpty()
    }

    // ---------------------------------------------------------------- decision
    fun decide(rawCommand: String): Decision {
        val command = rawCommand.trim()
        if (command.isEmpty()) return Decision(Verdict.FAIL, "명령이 비어 있습니다.")

        val blockHit = AppNameMatcher.blockedCommandKeyword(command)
        if (blockHit != null) {
            return Decision(Verdict.BLOCK, "금융/결제 관련 명령 차단 (키워드: \"$blockHit\")")
        }

        val query = AppNameMatcher.extractQuery(command)
        if (query.length < 2) {
            return Decision(Verdict.FAIL, "앱 이름을 찾지 못했습니다: \"$command\"")
        }

        val matches = matchApp(query)
        if (matches.isNotEmpty()) {
            val top = matches.first()
            val ties = matches.filter { it.score == top.score && it.packageName != top.packageName }
            if (ties.isNotEmpty() && top.score < AppNameMatcher.SCORE_EXACT) {
                val names = (listOf(top) + ties).map { it.label }.distinct().take(4)
                return Decision(
                    Verdict.FAIL,
                    "여러 앱이 일치합니다: ${names.joinToString(", ")} — 앱 이름을 더 정확히 말해 주세요."
                )
            }
            if (isBlockedPackage(top.packageName) || isBlockedLabel(top.label)) {
                return Decision(Verdict.BLOCK, "차단 목록 앱: ${top.label} (${top.packageName})")
            }
            return Decision(
                Verdict.ALLOW,
                "설치 앱 목록에서 일치: ${top.label} (${top.matchedBy}, 점수 ${top.score})",
                top.packageName,
                top.label,
                launchIntentFor(top)
            )
        }

        // No launcher app matched — try the small set of intent probes (alarm,
        // camera, dialer, ...) that work even when no launcher label matches.
        val fallback = resolveFallback(query)
            ?: return Decision(Verdict.FAIL, "\"$command\"에 해당하는 설치 앱을 찾지 못했습니다.")

        if (isBlockedPackage(fallback.packageName)) {
            return Decision(Verdict.BLOCK, "차단 목록 패키지: ${fallback.packageName}")
        }
        return Decision(
            Verdict.ALLOW,
            "기본 인텐트로 실행: ${fallback.label}",
            fallback.packageName,
            fallback.label,
            fallback.launchIntent
        )
    }

    fun isBlockedPackage(packageName: String): Boolean = AppNameMatcher.isBlockedPackage(packageName)

    fun isBlockedLabel(label: String): Boolean = AppNameMatcher.isBlockedLabel(label)

    /**
     * v0.8 hands-free: the best name matches as real app objects, so the voice
     * screen can read "1번 카카오톡, 2번 카카오페이…" and act on the answer.
     * Empty when nothing matches.
     */
    fun appCandidates(rawCommand: String, limit: Int = 3): List<LaunchableApp> {
        val query = AppNameMatcher.extractQuery(rawCommand)
        if (query.length < 2) return emptyList()
        val matches = matchApp(query)
        if (matches.isEmpty()) return emptyList()
        val topScore = matches.first().score
        return matches
            .filter { it.score == topScore }
            .filterNot { isBlockedPackage(it.packageName) || isBlockedLabel(it.label) }
            .distinctBy { it.packageName }
            .take(limit.coerceAtLeast(1))
    }

    fun launchIntentFor(app: LaunchableApp): Intent =
        Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(app.packageName, app.activityName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    // ------------------------------------------------------------ app matching
    private fun matchApp(query: String): List<LaunchableApp> {
        val scored = mutableListOf<LaunchableApp>()
        for (app in index()) {
            val s = AppNameMatcher.score(query, AppNameMatcher.norm(app.label), AppNameMatcher.norm(app.packageName))
            if (s >= AppNameMatcher.MIN_SCORE) {
                scored.add(app.copy(score = s, matchedBy = AppNameMatcher.matchKind(s)))
            }
        }
        return scored.sortedWith(
            compareByDescending<LaunchableApp> { it.score }
                .thenBy { it.label.length }
                .thenBy { it.label }
        )
    }

    // ------------------------------------------------------------ intent probe
    /** Small fallback set for actions that are not an app label (e.g. "알람"). */
    private val fallbackTargets: List<Target> = listOf(
        Target("settings", "설정", listOf("설정", "세팅", "환경설정", "settings"), Intent(Settings.ACTION_SETTINGS)),
        Target(
            "clock", "시계/알람",
            listOf("알람", "시계", "타이머", "스톱워치", "clock", "alarm", "timer"),
            Intent(AlarmClock.ACTION_SHOW_ALARMS)
        ),
        Target(
            "camera", "카메라", listOf("카메라", "camera"),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        ),
        Target("dialer", "전화", listOf("전화", "다이얼", "통화", "dial", "phone"), Intent(Intent.ACTION_DIAL)),
        Target(
            "contacts", "연락처", listOf("연락처", "주소록", "contacts"),
            Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
        ),
        Target(
            "calendar", "캘린더", listOf("캘린더", "달력", "calendar"),
            Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI)
        )
    )

    private fun resolveFallback(query: String): Resolution? {
        val target = fallbackTargets
            .mapNotNull { t ->
                val longest = t.keywords.map { AppNameMatcher.norm(it) }
                    .filter { it.isNotEmpty() && (query.contains(it) || it.contains(query)) }
                    .maxByOrNull { it.length }
                if (longest == null) null else t to longest.length
            }
            .maxByOrNull { it.second }
            ?.first ?: return null

        val probe = target.probeIntent ?: return null
        val resolvers = try {
            pm.queryIntentActivities(Intent(probe), 0)
        } catch (e: Exception) {
            emptyList<ResolveInfo>()
        }
        for (info in resolvers) {
            val pkg = info.activityInfo.packageName
            if (pkg == context.packageName || isBlockedPackage(pkg)) continue
            val intent = Intent(probe).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            return Resolution(pkg, info.loadLabel(pm).toString(), intent)
        }
        return null
    }

    // ------------------------------------------------------------------ summaries
    fun appIndexSummary(): String =
        "실행 가능 앱 ${allowedAppCount()}개 · 금융 앱 ${blockedAppCount()}개 차단"

    fun blockedAppSummary(): String {
        val blocked = blockedApps()
        return if (blocked.isEmpty()) {
            "이 기기에서 감지된 금융 앱 없음"
        } else {
            "금융 앱 ${blocked.size}개 차단: " + blocked.take(8).joinToString(", ") +
                (if (blocked.size > 8) " 외 ${blocked.size - 8}개" else "")
        }
    }

    fun appListText(): String = buildString {
        val apps = discoveredApps()
        append("설치된 실행 가능 앱 ${apps.size}개 (금융 앱 제외)\n\n")
        apps.forEach { append("· ").append(it.label).append("  (").append(it.packageName).append(")\n") }
        val blocked = blockedApps()
        append("\n차단된 금융 앱 ${blocked.size}개\n")
        if (blocked.isEmpty()) append("· 없음\n") else blocked.forEach { append("· ").append(it).append("\n") }
    }

    fun technologyNote(): String =
        "판정 규칙: PackageManager 동적 발견 + 코드 내 금융 차단목록 · 이름 일치(한/영·줄임말·유사 철자) · 실행 직전 재검증"
}
