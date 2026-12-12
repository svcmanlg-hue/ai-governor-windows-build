package com.technote.governor.step01

import android.content.Context
import android.content.Intent
import java.io.File

/**
 * The "AI glasses" channel.
 *
 * The hands-free screen is already one huge, high-contrast line of text. This
 * object publishes that same text in two places that a future glasses or
 * monitor companion can read without the phone being touched:
 *
 *  1. a file: files/hud/current.txt (and last-answer.txt) — readable with
 *     `adb shell run-as …` or by a companion app that shares the folder;
 *  2. a broadcast: com.technote.governor.HUD_UPDATE with the state, what was
 *     heard and the answer text.
 *
 * The phone screen and the mirrored copy are therefore always the same string.
 * What is NOT done: no glasses are paired and nothing was tested on one — the
 * v0.8 report says so plainly.
 */
object HudMirror {

    const val ACTION = "com.technote.governor.HUD_UPDATE"
    const val EXTRA_STATE = "state"
    const val EXTRA_HEARD = "heard"
    const val EXTRA_TEXT = "text"
    const val EXTRA_TS = "ts"

    private fun hudDir(context: Context): File = File(context.filesDir, "hud").apply { mkdirs() }

    fun publish(context: Context, state: String, heard: String, text: String) {
        val now = System.currentTimeMillis()
        val payload = "$state\n" + (if (heard.isBlank()) "" else "들은 말: $heard\n") + text
        try {
            val dir = hudDir(context)
            File(dir, "current.txt").writeText(payload)
            if (text.isNotBlank()) File(dir, "last-answer.txt").writeText(text)
        } catch (e: Exception) {
            // storage full / permission: the screen still shows the text
        }
        try {
            val intent = Intent(ACTION)
                .putExtra(EXTRA_STATE, state)
                .putExtra(EXTRA_HEARD, heard)
                .putExtra(EXTRA_TEXT, text)
                .putExtra(EXTRA_TS, now)
            context.sendBroadcast(intent)
        } catch (e: Exception) {
            // no receiver is fine
        }
    }
}
