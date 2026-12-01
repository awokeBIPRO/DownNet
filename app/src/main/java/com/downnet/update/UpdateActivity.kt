package com.downnet.update

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.downnet.BuildConfig
import com.downnet.DownNetApplication
import com.downnet.R
import com.downnet.update.ui.UpdateAction
import com.downnet.update.ui.UpdateScreen
import com.downnet.ui.theme.DownNetTheme

/**
 * The full-screen update page. Leaving it (back, home) never stops a
 * download: the work belongs to [UpdateRepository], this screen only shows it.
 */
class UpdateActivity : ComponentActivity() {

    private val updater: UpdaterModule by lazy { (application as DownNetApplication).container.updater }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as DownNetApplication).container
        // Opening the page answers the "update available" notification.
        UpdateNotifications.cancelAvailable(this)
        if (savedInstanceState == null) updater.repository.refresh()
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            DownNetTheme(settings) {
                val state by updater.repository.state.collectAsStateWithLifecycle()
                UpdateScreen(
                    state = state,
                    installedVersion = updater.installedVersionName,
                    channel = updater.channel,
                    onAction = { action -> handle(action, state) },
                    onBack = ::finish,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the "Install unknown apps" screen resumes a waiting install.
        updater.repository.onAppForeground()
    }

    private fun handle(action: UpdateAction, state: UpdateState) {
        val repository = updater.repository
        when (action) {
            UpdateAction.CHECK -> repository.refresh()
            UpdateAction.START -> repository.startUpdate()
            UpdateAction.START_ON_METERED -> repository.startUpdate(allowMetered = true)
            UpdateAction.CANCEL_DOWNLOAD -> repository.cancelDownload()
            UpdateAction.SKIP -> repository.skipRelease()
            UpdateAction.DISMISS_METERED -> repository.dismissMeteredWarning()
            UpdateAction.DISMISS_PERMISSION -> repository.dismissPermissionRequest()
            UpdateAction.OPEN_PERMISSION_SETTINGS ->
                if (!UpdateLauncher.openInstallPermissionSettings(this)) toast(R.string.update_permission_no_settings)
            UpdateAction.VIEW_RELEASE -> {
                val url = (state as? UpdateState.WithRelease)?.release?.releaseUrl
                    ?: "https://github.com/${BuildConfig.GITHUB_REPO}/releases"
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (e: ActivityNotFoundException) {
                    toast(R.string.update_no_browser)
                }
            }
        }
    }

    private fun toast(message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
