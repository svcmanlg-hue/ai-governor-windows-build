package com.technote.governor.step01

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager

/** Where the note text actually went. */
enum class NoteTarget { SAMSUNG_NOTES, NOTE_APP, SHARE_SHEET, FAIL }

/**
 * v1.0.0-integrated — hand one answer over to Samsung Notes without typing.
 *
 * Order of attempts (each one is a real Android intent, checked before it is
 * started, so the spoken sentence can say which one happened):
 *
 *  1. 삼성 노트 (com.samsung.android.app.notes) with ACTION_SEND text/plain —
 *     the note composer opens with the text already in it;
 *  2. the note API com.google.android.gms.actions.CREATE_NOTE, if a note app on
 *     this phone answers it;
 *  3. the normal share sheet (ACTION_SEND chooser), for a phone without Samsung
 *     Notes.
 *
 * The app cannot confirm that the note was saved: Samsung Notes opens its own
 * compose screen, and on Android one app cannot finish another app's save. The
 * spoken sentence therefore says what really happened ("넘겼습니다") and the
 * documentation keeps the save step as UNVERIFIED on the device.
 */
class NoteBridge(private val activity: Activity) {

    private val pm: PackageManager get() = activity.packageManager

    fun isSamsungNotesInstalled(): Boolean = try {
        pm.getPackageInfo(NoteText.SAMSUNG_NOTES_PACKAGE, 0)
        true
    } catch (t: Throwable) {
        false
    }

    fun send(text: String): NoteTarget {
        val body = text.trim()
        if (body.isEmpty()) return NoteTarget.FAIL

        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, body)
            putExtra(Intent.EXTRA_SUBJECT, NoteText.title(body, 40))
        }

        if (isSamsungNotesInstalled()) {
            val targeted = Intent(share).setPackage(NoteText.SAMSUNG_NOTES_PACKAGE)
            if (resolves(targeted) && start(targeted)) return NoteTarget.SAMSUNG_NOTES
        }

        val createNote = Intent(ACTION_CREATE_NOTE).apply {
            type = "text/plain"
            putExtra(EXTRA_NOTE_TEXT, body)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        if (resolves(createNote) && start(createNote)) return NoteTarget.NOTE_APP

        return try {
            activity.startActivity(Intent.createChooser(share, "노트에 저장"))
            NoteTarget.SHARE_SHEET
        } catch (t: ActivityNotFoundException) {
            NoteTarget.FAIL
        } catch (t: Throwable) {
            NoteTarget.FAIL
        }
    }

    private fun resolves(intent: Intent): Boolean = try {
        pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
    } catch (t: Throwable) {
        false
    }

    private fun start(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (t: Throwable) {
        false
    }

    companion object {
        const val ACTION_CREATE_NOTE = "com.google.android.gms.actions.CREATE_NOTE"
        const val EXTRA_NOTE_TEXT = "com.google.android.gms.actions.extra.TEXT"
    }
}
