package com.downnet.update

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.downnet.R

/** Notifications on the updater's own "updates" channel, so users can mute them separately. */
object UpdateNotifications {

    const val CHANNEL = "updates"

    private const val ID_AVAILABLE = 7_001
    private const val ID_CONFIRM = 7_002
    private const val ID_UPDATED = 7_003

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.update_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.update_channel_desc) },
        )
    }

    fun showAvailable(context: Context, release: UpdateManifest) {
        post(
            context, ID_AVAILABLE,
            builder(context)
                .setContentTitle(context.getString(R.string.update_notif_available_title))
                .setContentText(
                    context.getString(R.string.update_notif_available_text, appName(context), release.displayVersion),
                )
                .setContentIntent(UpdateLauncher.pendingIntent(context))
                .build(),
        )
    }

    fun cancelAvailable(context: Context) = cancel(context, ID_AVAILABLE)

    /** Carries the system's install confirmation for when it arrived while DownNet was in the background. */
    fun showConfirmation(context: Context, confirm: Intent) {
        val tap = PendingIntent.getActivity(
            context, ID_CONFIRM, confirm,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        post(
            context, ID_CONFIRM,
            builder(context)
                .setContentTitle(context.getString(R.string.update_notif_confirm_title))
                .setContentText(context.getString(R.string.update_notif_confirm_text, appName(context)))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(tap)
                .build(),
        )
    }

    fun cancelConfirmation(context: Context) = cancel(context, ID_CONFIRM)

    fun showUpdated(context: Context, versionName: String) {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        val tap = PendingIntent.getActivity(
            context, ID_UPDATED, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        post(
            context, ID_UPDATED,
            builder(context)
                .setContentTitle(context.getString(R.string.update_notif_updated_title, versionName))
                .setContentText(context.getString(R.string.update_notif_updated_text))
                .setContentIntent(tap)
                .build(),
        )
    }

    fun cancelUpdated(context: Context) = cancel(context, ID_UPDATED)

    private fun builder(context: Context) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_system_update)
        .setAutoCancel(true)

    private fun appName(context: Context): String = context.getString(R.string.app_name)

    // Posting without POST_NOTIFICATIONS (13+) or with notifications off is
    // a silent no-op by design: the in-app banner still shows the update.
    @SuppressLint("MissingPermission")
    private fun post(context: Context, id: Int, notification: Notification) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        runCatching { manager.notify(id, notification) }
    }

    private fun cancel(context: Context, id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }
}
