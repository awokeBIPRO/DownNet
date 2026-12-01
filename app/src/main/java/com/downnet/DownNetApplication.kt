package com.downnet

import android.app.Application
import com.downnet.core.AppContainer
import com.downnet.download.Notifications
import com.downnet.share.SharingShortcuts

class DownNetApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        // ===== share init =====
        // First-launch publication of the sharing shortcut. The direct-share
        // chip cannot exist before the app has run at least once, so this is
        // the earliest moment it can appear in anyone's share sheet.
        SharingShortcuts.publish(this)
        // ===== end share init =====

        // ===== download engine init =====
        Notifications.ensureChannels(this)
        // ===== end download engine init =====

        // ===== updater init =====
        // Updates channel, foreground hooks (permission resume, 6 h check)
        // and the daily background check that follows the setting.
        container.updater.start(this, container.settings)
        // ===== end updater init =====

        // ===== accounts / extractor init =====
        // ===== end accounts / extractor init =====
    }
}
