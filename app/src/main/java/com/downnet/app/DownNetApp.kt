package com.downnet.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.downnet.app.shortcuts.DirectShareManager
import com.downnet.app.updater.AppUpdater
import com.downnet.app.updater.UpdateCheckWorker

class DownNetApp : Application() {
    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        AppUpdater.clearCache(this)
        DirectShareManager.publishShortcuts(this)
        UpdateCheckWorker.schedule(this)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return

        val downloadsChannel = NotificationChannel(
            CHANNEL_DOWNLOADS,
            "Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Active media download progress"
            setShowBadge(false)
        }

        val updatesChannel = NotificationChannel(
            CHANNEL_UPDATES,
            "App Updates",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifications when a new DownNet release is available"
        }

        nm.createNotificationChannel(downloadsChannel)
        nm.createNotificationChannel(updatesChannel)
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "downnet_downloads"
        const val CHANNEL_UPDATES = "downnet_updates"
    }
}
