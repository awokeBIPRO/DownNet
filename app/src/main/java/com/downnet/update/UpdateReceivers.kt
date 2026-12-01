package com.downnet.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.downnet.DownNetApplication

/** Receives PackageInstaller session status through the PendingIntent [SessionInstaller] creates. */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? DownNetApplication ?: return
        app.container.updater.installer.onStatus(intent)
    }
}

/**
 * Runs in the new version right after a self-update replaced the old one
 * (whose process died mid-install), so it is where "Updated to …" is posted
 * and the one-time what's-new sheet is armed.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as? DownNetApplication ?: return
        val pending = goAsync()
        app.container.updater.onPackageReplaced { pending.finish() }
    }
}
