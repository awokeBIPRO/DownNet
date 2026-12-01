package com.downnet.update

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.downnet.BuildConfig
import com.downnet.core.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File

/**
 * The updater's object graph (one per process, owned by AppContainer).
 * Creating it wipes the staging directory, which is why it lives exactly as
 * long as the process.
 */
class UpdaterModule(context: Context, sharedClient: OkHttpClient) {

    private val app: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val store: UpdateStore = PrefsUpdateStore(app)
    val foreground = ForegroundTracker()
    val installer = SessionInstaller(app, foreground)

    val repository: UpdateRepository = run {
        val client = UpdateHttp.client(sharedClient)
        val userAgent = "DownNet/${BuildConfig.VERSION_NAME} (updater; ${BuildConfig.UPDATE_CHANNEL})"
        UpdateRepository(
            env = AndroidUpdateEnvironment(app),
            source = HttpManifestSource(client, BuildConfig.UPDATE_MANIFEST_URL, userAgent),
            fetcher = ApkDownloader(client, userAgent),
            verifier = ApkVerifier(PackageManagerInspector(app)),
            installer = installer,
            store = store,
            stagingDir = File(app.cacheDir, "updater"),
        )
    }

    private val _whatsNew = MutableStateFlow<WhatsNew?>(null)

    /** The changelog to show once after a self-update; null when there is nothing to show. */
    val whatsNew: StateFlow<WhatsNew?> = _whatsNew.asStateFlow()

    init {
        scope.launch { _whatsNew.value = store.whatsNew }
    }

    /**
     * The running code is the installed APK, so its name is exact for display;
     * version comparisons go through PackageInfo (see AndroidUpdateEnvironment).
     */
    val installedVersionName: String get() = BuildConfig.VERSION_NAME

    val channel: String get() = BuildConfig.UPDATE_CHANNEL

    fun dismissWhatsNew() {
        _whatsNew.value = null
        scope.launch {
            store.whatsNew = null
            UpdateNotifications.cancelUpdated(app)
        }
    }

    /** Background-check result → at most one notification per version, never while the app is open. */
    fun notifyAvailable(outcome: CheckOutcome.UpdateAvailable) {
        if (outcome.skipped || foreground.isResumed) return
        if (store.lastNotifiedVersionCode == outcome.release.versionCode) return
        UpdateNotifications.showAvailable(app, outcome.release)
        store.lastNotifiedVersionCode = outcome.release.versionCode
    }

    /** MY_PACKAGE_REPLACED: record what was installed, arm what's-new, say so. */
    internal fun onPackageReplaced(done: () -> Unit) {
        scope.launch {
            try {
                val installed = InstalledPackage.read(app) ?: return@launch
                val release = store.installingRelease
                store.installingRelease = null
                store.pendingPermission = null
                store.cachedRelease = store.cachedRelease?.takeIf { it.versionCode > installed.versionCode }
                // Only our own install knows the changelog; a manual reinstall gets the notification alone.
                if (release != null && release.versionCode == installed.versionCode && release.changelog.isNotBlank()) {
                    val whatsNew = WhatsNew(installed.versionCode, installed.versionName, release.changelog)
                    store.whatsNew = whatsNew
                    _whatsNew.value = whatsNew
                }
                UpdateNotifications.cancelAvailable(app)
                UpdateNotifications.showUpdated(app, installed.versionName)
            } finally {
                done()
            }
        }
    }

    /**
     * Process start, from DownNetApplication's "updater init" section: the
     * notification channel, foreground hooks, and the periodic check
     * following the "check automatically" setting.
     */
    fun start(application: Application, settings: SettingsRepository) {
        UpdateNotifications.ensureChannel(application)
        application.registerActivityLifecycleCallbacks(foreground)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                if (settings.current.autoCheckUpdates) repository.checkIfDue()
            }

            override fun onResume(owner: LifecycleOwner) {
                repository.onAppForeground()
            }
        })
        scope.launch {
            settings.settings
                .map { it.autoCheckUpdates }
                .distinctUntilChanged()
                .collect { enabled -> UpdateScheduler.apply(app, enabled) }
        }
    }
}
