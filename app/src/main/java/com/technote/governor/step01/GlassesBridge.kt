package com.technote.governor.step01

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.io.File

/**
 * v1.0.0-integrated — the AI-glasses side of one answer.
 *
 * What the apps on this phone can actually receive (Hi Rokid, Even, 글라스) is a
 * notification they mirror onto the glasses. So every answer, while glasses mode
 * is on, is also published as one quiet notification whose text is already cut to
 * glasses shape by [GlassesFormatter] (18자 · 3줄 · 검은 배경 · 고대비):
 *
 *   · 알림 제목 "안경 자막 1/3"  +  본문 3줄
 *   · files/glasses/current.txt, pages/p1.txt … (a companion app or adb can read)
 *   · broadcast com.technote.governor.GLASSES_UPDATE (state, page, pages, text)
 *
 * Honest limits (the v1.0 report repeats them): no Rokid/Even hardware was in
 * this environment, so nothing here was seen on real glasses, and whether a
 * given glasses app really mirrors a low-importance notification is UNVERIFIED.
 * The files are not what those apps read — notification mirroring is.
 */
class GlassesBridge(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "glasses_subtitle"
        const val NOTI_ID = 9101
        const val ACTION = "com.technote.governor.GLASSES_UPDATE"
        const val EXTRA_STATE = "state"
        const val EXTRA_PAGE = "page"
        const val EXTRA_PAGES = "pages"
        const val EXTRA_TEXT = "text"
        const val EXTRA_TS = "ts"

        private const val PREFS = "glasses_mode"
        private const val KEY_ENABLED = "enabled"
    }

    private val manager = NotificationManagerCompat.from(context)

    // ------------------------------------------------------------------ toggle
    fun isEnabled(): Boolean = prefs().getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs().edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) hide()
    }

    private fun prefs() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // -------------------------------------------------------------- publishing
    /** Publishes one answer. Returns false when glasses mode is off. */
    fun publish(state: String, text: String): Boolean {
        if (!isEnabled()) return false
        val pages = GlassesFormatter.pages(text)
        if (pages.isEmpty()) return false
        writeFiles(pages)
        showNotification(pages.first(), 0, pages.size)
        broadcast(state, pages.first(), 0, pages.size)
        return true
    }

    /** Shows a specific page (1-based external index handled by the caller). */
    fun publishPage(state: String, pages: List<GlassesPage>, index: Int) {
        if (!isEnabled() || pages.isEmpty()) return
        val safe = index.coerceIn(0, pages.lastIndex)
        showNotification(pages[safe], safe, pages.size)
        broadcast(state, pages[safe], safe, pages.size)
    }

    fun hide() {
        try {
            manager.cancel(NOTI_ID)
        } catch (t: Throwable) {
            // nothing to cancel
        }
    }

    // --------------------------------------------------------------- internals
    private fun writeFiles(pages: List<GlassesPage>) {
        try {
            val dir = File(context.filesDir, "glasses").apply { mkdirs() }
            val pageDir = File(dir, "pages").apply { mkdirs() }
            pageDir.listFiles()?.forEach { it.delete() }
            val now = System.currentTimeMillis()
            File(dir, "current.txt").writeText(
                buildString {
                    append("# technote-glasses/1\n")
                    append("ts=").append(now).append('\n')
                    append("page=1/").append(pages.size).append('\n')
                    pages.first().lines.forEach { append(it).append('\n') }
                }
            )
            pages.forEachIndexed { index, page ->
                File(pageDir, "p${index + 1}.txt").writeText(page.text + "\n")
            }
        } catch (t: Throwable) {
            // Storage is a bonus path; the notification is the real one.
        }
    }

    private fun showNotification(page: GlassesPage, index: Int, total: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!manager.areNotificationsEnabled()) return
        ensureChannel()
        val body = page.lines.joinToString("\n")
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(GlassesFormatter.label(index, total))
            .setContentText(page.lines.firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            manager.notify(NOTI_ID, notification)
        } catch (t: SecurityException) {
            // permission pulled between the check and the call
        } catch (t: Throwable) {
            // a notification must never break a spoken turn
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "안경 자막",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "안경 앱이 그대로 비출 수 있게 대답을 세 줄 자막으로 보냅니다."
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun broadcast(state: String, page: GlassesPage, index: Int, total: Int) {
        try {
            context.sendBroadcast(
                Intent(ACTION)
                    .putExtra(EXTRA_STATE, state)
                    .putExtra(EXTRA_PAGE, index + 1)
                    .putExtra(EXTRA_PAGES, total)
                    .putExtra(EXTRA_TEXT, page.text)
                    .putExtra(EXTRA_TS, System.currentTimeMillis())
            )
        } catch (t: Throwable) {
            // no receiver is fine
        }
    }
}
