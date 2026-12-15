package com.downnet.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.downnet.app.engine.YtDlpExtractor
import com.downnet.app.shortcuts.DirectShareManager
import com.downnet.app.updater.AppUpdater
import com.downnet.app.updater.UpdateCheckWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DownNetApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        AppUpdater.clearCache(this)
        DirectShareManager.publishShortcuts(this)
        UpdateCheckWorker.schedule(this)

        // Warm-initialize yt-dlp and silently upgrade from bundled 2025.x binary on first run
        appScope.launch {
            runCatching {
                YtDlpExtractor.ensureInitialized(this@DownNetApp)
                val ver = YtDlpExtractor.currentVersion(this@DownNetApp)
                if (ver.startsWith("2025.") || ver == "Bundled") {
                    YtDlpExtractor.hotUpdateEngine(this@DownNetApp)
                }
            }
        }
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

        val completedChannel = NotificationChannel(
            CHANNEL_COMPLETE,
            "Completed Downloads",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifications when background downloads finish"
        }

        nm.createNotificationChannel(downloadsChannel)
        nm.createNotificationChannel(updatesChannel)
        nm.createNotificationChannel(completedChannel)
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "downnet_downloads"
        const val CHANNEL_UPDATES = "downnet_updates"
        const val CHANNEL_COMPLETE = "downnet_complete"
    }
}
