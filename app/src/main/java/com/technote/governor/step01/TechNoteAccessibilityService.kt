package com.technote.governor.step01

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * v0.4: reads the live screen and performs taps / scrolls / back / home for a
 * spoken command.
 *
 * Safety rules enforced here, not in a prompt:
 *  - the foreground package is checked with the same [AppNameMatcher] blocklist
 *    the launcher uses; for a financial / payment / stock app every read and
 *    every action returns an empty result (nothing is read, nothing is pressed)
 *  - a click target that contains a financial keyword is refused as well
 *  - nothing leaves the device: no INTERNET permission is requested by the app
 *
 * All public methods are called on the main thread from MainActivity.
 */
class TechNoteAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var current: TechNoteAccessibilityService? = null

        fun instance(): TechNoteAccessibilityService? = current

        fun isRunning(): Boolean = current != null
    }

    private var lastPackage: String = ""

    /** v0.6: STOP sets this; no further screen action runs until the next command. */
    @Volatile
    private var halted: Boolean = false

    fun halt(reason: String = "STOP") {
        halted = true
    }

    fun resume() {
        halted = false
    }

    fun isHalted(): Boolean = halted

    private fun haltedResult(): ControlResult = ControlResult(
        false,
        "STOP — 화면 동작 취소",
        "STOP으로 화면 읽기·누르기·넘기기가 취소되었습니다. 다시 하려면 명령을 새로 내려 주세요.",
        "STOP으로 화면 동작을 취소했습니다.",
        "BLOCK",
        stage = "CONTROL"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        current = this
        lastPackage = ""
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotEmpty()) lastPackage = pkg
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ public
    fun readScreen(): ControlResult {
        if (halted) return haltedResult()
        val snap = snapshot()
        if (snap == null) return ControlResult.noScreen()
        if (snap.blocked) return blockedResult(snap)
        val summary = ScreenTextSummary.summarize(snap.nodes.map { it.label }, snap.label)
        val body = buildString {
            append("앱: ").append(snap.label).append("\n")
            append("패키지: ").append(snap.pkg).append("\n\n")
            if (summary.empty) {
                append(summary.spoken)
            } else {
                summary.lines.forEach { append("· ").append(it).append("\n") }
                if (summary.lineCount > summary.lines.size) {
                    append("· 외 ").append(summary.lineCount - summary.lines.size).append("개\n")
                }
            }
            if (snap.pkg == packageName) {
                append("\n※ 지금은 이 앱 화면입니다. 다른 앱을 읽으려면 \"앱 이름 열어 그리고 화면 읽어줘\"처럼 연속으로 말하세요.")
            }
        }
        return ControlResult(
            summary.empty.not(),
            if (summary.empty) "화면 글자 없음" else "${snap.label} 화면 — 글자 ${summary.lineCount}개",
            body,
            summary.spoken,
            stage = "SCREEN",
            packageName = snap.pkg
        )
    }

    fun click(target: String): ControlResult {
        if (halted) return haltedResult()
        val keyword = AppNameMatcher.blockedCommandKeyword(target)
        if (keyword != null) {
            return ControlResult(
                false,
                "차단 — 금융·결제 관련 버튼",
                "누르려는 대상에 금융·결제 단어가 있습니다: \"$keyword\"\n\n대상: \"$target\"\n" +
                    "금융·결제 관련 버튼은 대신 누르지 않습니다.",
                "금융 결제 관련 버튼은 누르지 않습니다.",
                "BLOCK"
            )
        }
        val snap = snapshot()
        if (snap == null) return ControlResult.noScreen()
        if (snap.blocked) return blockedResult(snap)

        val match = UiNodeMatcher.find(target, snap.nodes)
            ?: return ControlResult(
                false,
                "버튼을 찾지 못했습니다",
                "지금 ${snap.label} 화면에서 \"$target\"을(를) 찾지 못했습니다.\n\n" +
                    "\"화면 읽어줘\"로 화면에 있는 글자를 먼저 확인해 보세요.",
                "화면에서 $target 을 찾지 못했습니다.",
                "FAIL",
                packageName = snap.pkg
            )
        if (match.ambiguous) {
            return ControlResult(
                false,
                "여러 버튼이 비슷합니다",
                "\"$target\"과 비슷한 항목이 여러 개 있습니다: ${match.candidates.joinToString(", ")}\n\n" +
                    "더 정확한 이름으로 말해 주세요.",
                "비슷한 항목이 여러 개라 누르지 않았습니다. 더 정확히 말해 주세요.",
                "FAIL",
                packageName = snap.pkg
            )
        }

        val node = snap.raw[match.index]
        val label = snap.nodes[match.index].label
        val clickNode = clickableAncestor(node)
        var clicked = false
        if (clickNode != null) {
            clicked = try {
                clickNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } catch (e: Exception) {
                false
            }
        }
        if (!clicked) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (!rect.isEmpty) clicked = tap(rect)
        }
        return if (clicked) {
            ControlResult(
                true,
                "눌렀습니다 — $label",
                "앱: ${snap.label}\n누른 항목: \"$label\"\n방식: " +
                    (if (clickNode != null) "접근성 클릭" else "화면 좌표 터치"),
                "$label 눌렀습니다.",
                packageName = snap.pkg
            )
        } else {
            ControlResult(
                false,
                "누르지 못했습니다",
                "\"$label\" 항목은 찾았지만 누를 수 없었습니다(앱이 터치를 막았거나 화면 밖에 있습니다).",
                "$label 을 누르지 못했습니다.",
                "FAIL",
                packageName = snap.pkg
            )
        }
    }

    fun scroll(down: Boolean): ControlResult {
        if (halted) return haltedResult()
        val snap = snapshot()
        if (snap == null) return ControlResult.noScreen()
        if (snap.blocked) return blockedResult(snap)

        val scrollable = findScrollable(snap)
        var scrolled = false
        if (scrollable != null) {
            scrolled = try {
                scrollable.performAction(
                    if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                )
            } catch (e: Exception) {
                false
            }
        }
        if (!scrolled) scrolled = swipe(down)

        val direction = if (down) "아래" else "위"
        return if (scrolled) {
            ControlResult(
                true,
                "화면을 $direction 로 넘겼습니다",
                "앱: ${snap.label}\n방향: $direction\n방식: " +
                    (if (scrollable != null) "접근성 스크롤" else "화면 쓸기"),
                "화면을 $direction 로 넘겼습니다.",
                packageName = snap.pkg
            )
        } else {
            ControlResult(
                false,
                "화면을 넘기지 못했습니다",
                "${snap.label} 화면에서 더 $direction 로 넘길 내용이 없거나 이 앱이 스크롤을 막았습니다.",
                "화면을 $direction 로 넘기지 못했습니다.",
                "FAIL",
                packageName = snap.pkg
            )
        }
    }

    fun back(): ControlResult {
        if (halted) return haltedResult()
        val snap = snapshot()
        if (snap != null && snap.blocked) return blockedResult(snap)
        val ok = performGlobalAction(GLOBAL_ACTION_BACK)
        val label = snap?.label.orEmpty()
        return ControlResult(
            ok,
            if (ok) "뒤로 갔습니다" else "뒤로 가지 못했습니다",
            (if (label.isNotBlank()) "앱: $label\n" else "") + "동작: 이전 화면(뒤로 가기)",
            if (ok) "뒤로 갔습니다." else "뒤로 가지 못했습니다.",
            packageName = snap?.pkg.orEmpty()
        )
    }

    fun home(): ControlResult {
        if (halted) return haltedResult()
        val snap = snapshot()
        if (snap != null && snap.blocked) return blockedResult(snap)
        val ok = performGlobalAction(GLOBAL_ACTION_HOME)
        return ControlResult(
            ok,
            if (ok) "홈 화면으로 갔습니다" else "홈으로 가지 못했습니다",
            "동작: 홈 화면으로 이동",
            if (ok) "홈 화면으로 갔습니다." else "홈으로 가지 못했습니다."
        )
    }

    // ------------------------------------------------------------------ screen
    private data class Snapshot(
        val pkg: String,
        val label: String,
        val nodes: List<UiNode>,
        val raw: List<AccessibilityNodeInfo>,
        val scrollables: List<AccessibilityNodeInfo>,
        val blocked: Boolean
    )

    private fun snapshot(): Snapshot? {
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        } ?: return null
        val pkg = root.packageName?.toString().orEmpty().ifBlank { lastPackage }
        if (pkg.isBlank()) return null
        val label = appLabel(pkg)
        val kind = ControlPolicy.foregroundKind(pkg, packageName, label)
        if (ControlPolicy.isBlocked(ControlAction.READ_SCREEN, kind)) {
            return Snapshot(pkg, label, emptyList(), emptyList(), emptyList(), true)
        }
        val nodes = mutableListOf<UiNode>()
        val raw = mutableListOf<AccessibilityNodeInfo>()
        val scrollables = mutableListOf<AccessibilityNodeInfo>()
        collect(root, nodes, raw, scrollables)
        return Snapshot(pkg, label, nodes, raw, scrollables, false)
    }

    /** Breadth-first walk with hard caps: no infinite trees, no giant screens. */
    private fun collect(
        root: AccessibilityNodeInfo,
        out: MutableList<UiNode>,
        raw: MutableList<AccessibilityNodeInfo>,
        scrollables: MutableList<AccessibilityNodeInfo>
    ) {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var guard = 0
        while (queue.isNotEmpty() && guard++ < 500) {
            val (node, depth) = queue.removeFirst()
            val visible = try {
                node.isVisibleToUser
            } catch (e: Exception) {
                false
            }
            if (visible) {
                // Scroll containers usually carry no text, so they are tracked
                // separately from the labelled nodes the matcher sees.
                if (runCatching { node.isScrollable }.getOrDefault(false)) scrollables.add(node)
            }
            if (visible && out.size < 200) {
                val text = nodeText(node)
                val desc = try {
                    node.contentDescription?.toString().orEmpty()
                } catch (e: Exception) {
                    ""
                }
                if (text.isNotBlank() || desc.isNotBlank()) {
                    out.add(
                        UiNode(
                            text = text,
                            description = desc,
                            className = node.className?.toString().orEmpty(),
                            clickable = runCatching { node.isClickable }.getOrDefault(false),
                            order = out.size
                        )
                    )
                    raw.add(node)
                }
            }
            if (depth >= 25) continue
            val count = try {
                node.childCount
            } catch (e: Exception) {
                0
            }
            for (i in 0 until count) {
                val child = try {
                    node.getChild(i)
                } catch (e: Exception) {
                    null
                }
                if (child != null) queue.add(child to depth + 1)
            }
        }
    }

    private fun nodeText(node: AccessibilityNodeInfo): String {
        val text = try {
            node.text?.toString().orEmpty()
        } catch (e: Exception) {
            ""
        }
        if (text.isNotBlank()) return text
        // EditTexts often carry only a hint until something is typed.
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                node.hintText?.toString().orEmpty()
            } catch (e: Exception) {
                ""
            }
        } else {
            ""
        }
    }

    private fun clickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var n = node
        var guard = 0
        while (n != null && guard++ < 8) {
            val usable = try {
                n.isClickable && n.isEnabled
            } catch (e: Exception) {
                false
            }
            if (usable) return n
            n = try {
                n.parent
            } catch (e: Exception) {
                null
            }
        }
        return null
    }

    private fun findScrollable(snap: Snapshot): AccessibilityNodeInfo? = snap.scrollables.firstOrNull()

    private fun tap(rect: Rect): Boolean {
        if (halted) return false
        return try {
            val path = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
                .build()
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            false
        }
    }

    private fun swipe(down: Boolean): Boolean {
        if (halted) return false
        return try {
            val dm = resources.displayMetrics
            val x = dm.widthPixels / 2f
            val fromY = if (down) dm.heightPixels * 0.72f else dm.heightPixels * 0.30f
            val toY = if (down) dm.heightPixels * 0.28f else dm.heightPixels * 0.74f
            val path = Path().apply {
                moveTo(x, fromY)
                lineTo(x, toY)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 260))
                .build()
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            false
        }
    }

    private fun blockedResult(snap: Snapshot): ControlResult = ControlResult(
        false,
        "차단 — 금융 앱 화면",
        ControlPolicy.blockMessage(ForegroundKind.FINANCIAL, snap.pkg) +
            "\n\n앱: ${snap.label} (${snap.pkg})\n" +
            "화면 읽기·누르기·넘기기·뒤로·홈을 모두 하지 않았습니다.",
        "금융 앱 화면이라 아무것도 하지 않았습니다.",
        "BLOCK",
        stage = "CONTROL",
        packageName = snap.pkg
    )

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString().ifBlank { pkg }
    } catch (e: Exception) {
        pkg
    }
}
