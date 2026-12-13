package com.technote.governor.step01

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * v0.9.0-assistant — the way back from another app without using the hands.
 *
 * "카카오톡 열어" leaves the person inside another app while the voice screen is
 * paused. On Android 12+ a background app cannot keep the microphone, so the
 * assistant cannot hear "피클 돌아가" from there. What it CAN do is leave one
 * ongoing notification: tapping it (or its action) brings the voice screen back
 * to the front, and the screen starts listening again by itself (onResume).
 *
 * Everything here is honest about the limit: no microphone is held in the
 * background, and nothing is read from the other app.
 */
class AssistantNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "assistant_return"
        const val NOTI_ID = 9001
        const val EXTRA_COMMAND = "assistant_command"
        const val COMMAND_NEXT_TASK = "next_task"
        const val COMMAND_LISTEN = "listen"
    }

    private val manager = NotificationManagerCompat.from(context)

    fun canNotify(): Boolean {
        if (manager.areNotificationsEnabled().not()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "음성 비서 복귀",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "다른 앱을 쓰다가 음성 비서로 돌아올 때 쓰는 알림입니다."
            setShowBadge(false)
        }
        val system = context.getSystemService(NotificationManager::class.java)
        system?.createNotificationChannel(channel)
    }

    /** Shown while the voice screen is in the background; one tap comes back. */
    fun show(): Boolean {
        // Checked right here as well, so the notify() call is guarded in place.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        if (!manager.areNotificationsEnabled()) return false
        ensureChannel()
        val open = intentFor(COMMAND_LISTEN, requestCode = 11)
        val nextTask = intentFor(COMMAND_NEXT_TASK, requestCode = 12)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("음성 비서가 쉬고 있습니다")
            .setContentText("탭하면 바로 듣기 시작합니다")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .addAction(0, "다음 할 일", nextTask)
            .build()
        return try {
            manager.notify(NOTI_ID, notification)
            true
        } catch (t: SecurityException) {
            false
        } catch (t: Throwable) {
            false
        }
    }

    fun hide() {
        try {
            manager.cancel(NOTI_ID)
        } catch (t: Throwable) {
            // nothing to cancel
        }
    }

    private fun intentFor(command: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, SimpleVoiceActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_COMMAND, command)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, requestCode, intent, flags)
    }
}
