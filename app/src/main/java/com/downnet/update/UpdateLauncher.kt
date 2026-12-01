package com.downnet.update

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** Entry points into the update UI for other modules (Settings, notifications). */
object UpdateLauncher {

    private const val REQUEST_OPEN = 7_100

    fun open(context: Context) {
        context.startActivity(intent(context))
    }

    fun intent(context: Context): Intent = Intent(context, UpdateActivity::class.java).apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    internal fun pendingIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_OPEN,
        Intent(context, UpdateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * Opens this app's "Install unknown apps" switch; some OEM builds lack
     * that per-app screen, so app info is the fallback.
     * @return false when neither screen exists.
     */
    fun openInstallPermissionSettings(context: Context): Boolean {
        val pkg = Uri.parse("package:${context.packageName}")
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg),
        )
        for (candidate in candidates) {
            if (context !is Activity) candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(candidate)
                return true
            } catch (e: ActivityNotFoundException) {
                // try the next screen
            }
        }
        return false
    }
}
