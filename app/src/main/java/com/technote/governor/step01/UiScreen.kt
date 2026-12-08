package com.technote.governor.step01

import java.util.Locale

/**
 * One piece of text found on the live screen by the accessibility service.
 * Pure data (no AccessibilityNodeInfo) so the matching and summary rules can be
 * executed on a desktop JVM with the same inputs the phone produces.
 */
data class UiNode(
    val text: String = "",
    val description: String = "",
    val className: String = "",
    val clickable: Boolean = false,
    val order: Int = 0
) {
    val label: String get() = text.trim().ifBlank { description.trim() }
}

data class UiMatch(
    val index: Int,
    val score: Int,
    val ambiguous: Boolean,
    val candidates: List<String>
)

/**
 * "확인 눌러줘" is matched against what is actually on screen.
 * Exact text beats a description, a description beats a partial hit, and a
 * loose similarity is the last resort. Two different labels sharing the top
 * score are reported as ambiguous — the service then presses nothing.
 */
object UiNodeMatcher {

    const val SCORE_TEXT_EXACT = 1000
    const val SCORE_DESC_EXACT = 950
    const val SCORE_TEXT_START = 880
    const val SCORE_TEXT_CONTAINS = 830
    const val SCORE_DESC_CONTAINS = 800
    const val SCORE_SUBSEQUENCE = 700
    const val SCORE_SIMILAR = 620
    const val MIN_SCORE = 600

    fun norm(text: String): String =
        text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    fun score(rawQuery: String, node: UiNode): Int {
        val q = norm(rawQuery)
        if (q.isEmpty()) return 0
        val t = norm(node.text)
        val d = norm(node.description)
        if (t.isNotEmpty() && t == q) return SCORE_TEXT_EXACT
        if (d.isNotEmpty() && d == q) return SCORE_DESC_EXACT
        if (q.length >= 2 && t.startsWith(q)) return SCORE_TEXT_START
        if (q.length >= 2 && t.contains(q)) return SCORE_TEXT_CONTAINS
        if (q.length >= 2 && d.contains(q)) return SCORE_DESC_CONTAINS
        if (q.length >= 2 && t.isNotEmpty() && t.length <= 40 && isSubsequence(q, t)) {
            return SCORE_SUBSEQUENCE
        }
        val sim = similarity(q, t)
        if (sim >= 0.7) return SCORE_SIMILAR + (sim * 60).toInt()
        return 0
    }

    fun find(rawQuery: String, nodes: List<UiNode>): UiMatch? {
        if (nodes.isEmpty()) return null
        if (norm(rawQuery).isEmpty()) return null
        val scored = nodes.mapIndexed { index, node -> index to score(rawQuery, node) }
            .filter { it.second >= MIN_SCORE }
        if (scored.isEmpty()) return null
        val top = scored.maxOf { it.second }
        var best = scored.filter { it.second == top }.map { it.first }
        // A clickable node with the same label wins over a plain text label.
        val clickable = best.filter { nodes[it].clickable }
        if (clickable.isNotEmpty()) best = clickable
        val labels = best.map { nodes[it].label }.filter { it.isNotBlank() }.distinct()
        return UiMatch(best.first(), top, labels.size > 1, labels.take(3))
    }

    fun isSubsequence(query: String, label: String): Boolean {
        var i = 0
        for (c in label) {
            if (i < query.length && c == query[i]) i++
        }
        return i == query.length
    }

    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]
            d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return 1.0 - d[b.length].toDouble() / maxOf(a.length, b.length).toDouble()
    }
}

/** What the app shows and says after reading the live screen. */
data class ScreenSummary(
    val lineCount: Int,
    val lines: List<String>,
    val spoken: String,
    val empty: Boolean
)

object ScreenTextSummary {

    fun summarize(labels: List<String>, appLabel: String, maxLines: Int = 12): ScreenSummary {
        val unique = LinkedHashSet<String>()
        for (raw in labels) {
            val text = raw.replace(Regex("[\\r\\n\\t]+"), " ")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
            if (text.isEmpty()) continue
            unique.add(if (text.length > 90) text.take(90) + "…" else text)
        }
        val all = unique.toList()
        if (all.isEmpty()) {
            return ScreenSummary(
                0,
                emptyList(),
                "화면에서 읽을 글자를 찾지 못했습니다. 글자가 있는 화면에서 다시 시도해 주세요.",
                true
            )
        }
        val head = all.take(maxLines)
        val spoken = buildString {
            append(appLabel.ifBlank { "지금" })
            append(" 화면에 글자 ").append(all.size).append("개가 보입니다. ")
            append(head.take(6).joinToString(". "))
            append(".")
        }.take(320)
        return ScreenSummary(all.size, head, spoken, false)
    }
}

enum class ControlAction { READ_SCREEN, CLICK, SCROLL_DOWN, SCROLL_UP, BACK, HOME }

enum class ForegroundKind { FINANCIAL, OWN_APP, NONE, OTHER }

/**
 * The financial rule, kept pure so it is tested exactly as it ships:
 * while a bank / card / payment / stock app is in front, nothing is read from
 * the screen and nothing is pressed, scrolled, or navigated by voice.
 */
object ControlPolicy {

    fun foregroundKind(
        packageName: String?,
        ownPackage: String,
        appLabel: String = ""
    ): ForegroundKind {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return ForegroundKind.NONE
        if (AppNameMatcher.isBlockedPackage(pkg)) return ForegroundKind.FINANCIAL
        if (appLabel.isNotBlank() && AppNameMatcher.isBlockedLabel(appLabel)) return ForegroundKind.FINANCIAL
        if (pkg == ownPackage) return ForegroundKind.OWN_APP
        return ForegroundKind.OTHER
    }

    // Every action is refused while a financial app is in front — reading,
    // pressing, scrolling, and also back/home, so the app never touches it.
    @Suppress("UNUSED_PARAMETER")
    fun isBlocked(action: ControlAction, kind: ForegroundKind): Boolean =
        kind == ForegroundKind.FINANCIAL

    fun blockMessage(kind: ForegroundKind, packageName: String): String = when (kind) {
        ForegroundKind.FINANCIAL ->
            "금융·결제 앱 화면($packageName)에서는 접근성 읽기와 조작을 하지 않습니다. " +
                "금융 앱은 읽지도, 누르지도, 넘기지도 않습니다."
        else -> ""
    }
}
