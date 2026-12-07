package com.technote.governor.step01

import android.content.Context
import android.content.Intent

/**
 * The only place in the app that launches another package.
 * It refuses anything without a package name or a resolvable intent, and it
 * never launches a blocked package — the Governor check is repeated here so a
 * future UI mistake cannot open a financial app.
 */
class AppController(private val context: Context) {

    data class LaunchResult(val ok: Boolean, val message: String)

    private val governor = GovernorEngine(context)

    /** v0.3: launch an app the user tapped in the discovered list (blocklist re-checked). */
    fun launchApp(app: LaunchableApp): LaunchResult {
        if (governor.isBlockedPackage(app.packageName) || governor.isBlockedLabel(app.label)) {
            return LaunchResult(false, "차단 목록 앱: ${app.label} (${app.packageName})")
        }
        return try {
            context.startActivity(governor.launchIntentFor(app))
            LaunchResult(true, "${app.label} 실행 요청 완료 (package=${app.packageName})")
        } catch (e: Exception) {
            LaunchResult(false, "실행 실패: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
        }
    }

    fun launch(command: String, decision: Decision): LaunchResult {
        if (decision.verdict != Verdict.ALLOW) {
            return LaunchResult(false, "허용되지 않은 요청(${decision.verdict}): ${decision.reason}")
        }
        val pkg = decision.packageName
        if (pkg.isBlank()) return LaunchResult(false, "대상 패키지가 비어 있습니다.")
        if (governor.isBlockedPackage(pkg)) {
            return LaunchResult(false, "차단 목록 패키지 실행 거부: $pkg")
        }

        // Re-resolve the decision against the live command: a stale decision is not trusted.
        val fresh = governor.decide(command)
        if (fresh.verdict != Verdict.ALLOW) {
            return LaunchResult(false, "실행 직전 재검증 실패(${fresh.verdict}): ${fresh.reason}")
        }
        if (fresh.packageName != pkg) {
            return LaunchResult(false, "실행 직전 재검증 불일치: ${fresh.packageName} / $pkg")
        }

        val intent = fresh.launchIntent
            ?: context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return LaunchResult(false, "$pkg 실행 인텐트를 찾지 못했습니다.")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(intent)
            LaunchResult(true, "${fresh.label.ifBlank { pkg }} 실행 요청 완료 (package=$pkg)")
        } catch (e: Exception) {
            LaunchResult(false, "실행 실패: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
        }
    }
}
