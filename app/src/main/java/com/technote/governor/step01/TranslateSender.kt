package com.technote.governor.step01

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager

/**
 * v1.0.0-integrated — hand the camera's text to Papago or Google 번역.
 *
 * The words stay on the phone until they are handed to the chosen app, and that
 * app does its own translating (with its own account and connection). The
 * preferred app is the one that was named; if it is not installed the other one
 * is used, and the spoken sentence names the app that really opened.
 */
class TranslateSender(private val activity: Activity) {

    private val pm: PackageManager get() = activity.packageManager

    fun isInstalled(app: TranslateApp): Boolean = try {
        pm.getPackageInfo(app.packageName, 0)
        true
    } catch (t: Throwable) {
        false
    }

    /** Returns the app that was opened, or null when neither is installed. */
    fun send(preferred: TranslateApp, text: String): TranslateApp? {
        val order = if (preferred == TranslateApp.PAPAGO) {
            listOf(TranslateApp.PAPAGO, TranslateApp.GOOGLE)
        } else {
            listOf(TranslateApp.GOOGLE, TranslateApp.PAPAGO)
        }
        for (app in order) {
            if (!isInstalled(app)) continue
            val opened = if (text.isBlank()) launchApp(app) else shareText(app, text)
            if (opened) return app
        }
        return null
    }

    private fun shareText(app: TranslateApp, text: String): Boolean = try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            setPackage(app.packageName)
        }
        activity.startActivity(intent)
        true
    } catch (t: Throwable) {
        false
    }

    private fun launchApp(app: TranslateApp): Boolean {
        val intent = pm.getLaunchIntentForPackage(app.packageName) ?: return false
        return try {
            activity.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }
}
