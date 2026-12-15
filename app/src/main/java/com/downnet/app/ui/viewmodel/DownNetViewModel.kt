package com.downnet.app.ui.viewmodel

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.downnet.app.data.db.DownNetDatabase
import com.downnet.app.data.db.DownloadEntity
import com.downnet.app.data.model.CarouselItem
import com.downnet.app.data.model.MediaFormatOption
import com.downnet.app.data.model.MediaInfo
import com.downnet.app.data.prefs.SettingsStore
import com.downnet.app.data.prefs.UserSettings
import com.downnet.app.engine.CookieManagerBridge
import com.downnet.app.engine.DownloadWorker
import com.downnet.app.engine.MediaExtractor
import com.downnet.app.engine.YtDlpExtractor
import com.downnet.app.ui.components.ExtractionUiState
import com.downnet.app.updater.AppUpdater
import com.downnet.app.updater.UpdateDownloadState
import com.downnet.app.updater.UpdateInfo
import com.downnet.app.util.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DownNetViewModel(app: Application) : AndroidViewModel(app) {
    private val context: Context = app.applicationContext
    private val dao = DownNetDatabase.getInstance(context).downloadDao()
    private val settingsStore = SettingsStore(context)
    private val extractor = MediaExtractor()

    val settings: StateFlow<UserSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    val allDownloads: StateFlow<List<DownloadEntity>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeDownloads: StateFlow<List<DownloadEntity>> = dao.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val completedDownloads: StateFlow<List<DownloadEntity>> = dao.observeCompleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val availableUpdate: StateFlow<UpdateInfo?> = AppUpdater.availableUpdate
    val updateDownloadState: StateFlow<UpdateDownloadState> = AppUpdater.downloadState
    val isCheckingUpdate: StateFlow<Boolean> = AppUpdater.isChecking

    private val _extractionState = MutableStateFlow<ExtractionUiState>(ExtractionUiState.Idle)
    val extractionState: StateFlow<ExtractionUiState> = _extractionState.asStateFlow()

    private val _clipboardUrl = MutableStateFlow<String?>(null)
    val clipboardUrl: StateFlow<String?> = _clipboardUrl.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isUpdatingEngine = MutableStateFlow(false)
    val isUpdatingEngine: StateFlow<Boolean> = _isUpdatingEngine.asStateFlow()

    private val _hasCookies = MutableStateFlow(CookieManagerBridge.hasSavedCookies(context))
    val hasCookies: StateFlow<Boolean> = _hasCookies.asStateFlow()

    private var lastDismissedClipboard: String? = null

    fun refreshClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip ?: return
        if (clip.itemCount <= 0) return
        val text = clip.getItemAt(0).coerceToText(context)?.toString()
        val url = UrlUtils.extractFirstUrl(text)
        _clipboardUrl.value = if (url != null && url != lastDismissedClipboard) url else null
    }

    fun dismissClipboardBanner() {
        lastDismissedClipboard = _clipboardUrl.value
        _clipboardUrl.value = null
    }

    fun extractUrl(rawInput: String) {
        val cleanUrl = UrlUtils.extractFirstUrl(rawInput)
        if (cleanUrl == null) {
            _statusBanner.value = "Please paste a valid media link"
            return
        }
        _extractionState.value = ExtractionUiState.Loading(cleanUrl)
        viewModelScope.launch {
            val result = extractor.extract(context, cleanUrl, settings.value.useCookies)
            _extractionState.value = result.fold(
                onSuccess = { ExtractionUiState.Ready(it) },
                onFailure = { err ->
                    ExtractionUiState.Error(
                        url = cleanUrl,
                        message = YtDlpExtractor.describeError(err)
                    )
                }
            )
        }
    }

    fun autoGrabUrl(rawInput: String, audioOnly: Boolean = false) {
        val cleanUrl = UrlUtils.extractFirstUrl(rawInput)
        if (cleanUrl == null) {
            _statusBanner.value = "Please paste a valid media link"
            return
        }
        viewModelScope.launch {
            val quality = settings.value.defaultQuality
            DownloadWorker.enqueueQuick(
                context = context,
                sourceUrl = cleanUrl,
                audioOnly = audioOnly,
                maxHeight = quality
            )
            _statusBanner.value = "Queued in background (${settings.value.qualityLabel}) — you can leave the app"
        }
    }

    fun dismissExtractionSheet() {
        _extractionState.value = ExtractionUiState.Idle
    }

    fun startFormatDownload(info: MediaInfo, format: MediaFormatOption) {
        _extractionState.value = ExtractionUiState.Idle
        viewModelScope.launch {
            DownloadWorker.enqueue(context, info, format = format)
            _statusBanner.value = "Downloading ${info.title.take(36)}"
        }
    }

    fun startCarouselDownload(info: MediaInfo, items: List<CarouselItem>) {
        _extractionState.value = ExtractionUiState.Idle
        viewModelScope.launch {
            DownloadWorker.enqueue(context, info, carouselItems = items)
            _statusBanner.value = "Downloading ${items.size} photo(s)"
        }
    }

    fun cancelDownload(id: String) {
        DownloadWorker.cancel(context, id)
    }

    fun deleteDownload(entity: DownloadEntity, deleteFile: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            if (deleteFile && !entity.outputUri.isNullOrBlank()) {
                runCatching {
                    context.contentResolver.delete(Uri.parse(entity.outputUri), null, null)
                }
            }
            dao.deleteById(entity.id)
        }
    }

    fun clearFailedDownloads() {
        viewModelScope.launch { dao.clearFailed() }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    // Settings mutations
    fun setDefaultQuality(height: Int) = viewModelScope.launch { settingsStore.setDefaultQuality(height) }
    fun setAutoDownloadMode(enabled: Boolean) = viewModelScope.launch { settingsStore.setAutoDownloadMode(enabled) }
    fun setOneTapShareMode(enabled: Boolean) = viewModelScope.launch { settingsStore.setOneTapShareMode(enabled) }
    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { settingsStore.setDynamicColor(enabled) }
    fun setReduceBlur(enabled: Boolean) = viewModelScope.launch { settingsStore.setReduceBlur(enabled) }
    fun setUseCookies(enabled: Boolean) = viewModelScope.launch { settingsStore.setUseCookies(enabled) }
    fun setIncludePrereleases(enabled: Boolean) = viewModelScope.launch { settingsStore.setIncludePrereleases(enabled) }
    fun setGithubRepo(owner: String, repo: String) = viewModelScope.launch {
        settingsStore.setGithubRepo(owner, repo)
        _statusBanner.value = "Update source saved"
    }

    fun saveWebViewCookies() {
        viewModelScope.launch(Dispatchers.IO) {
            val file = CookieManagerBridge.exportCookiesToNetscapeFile(context)
            _hasCookies.value = file != null
            if (file != null) {
                settingsStore.setUseCookies(true)
                _statusBanner.value = "Session cookies saved locally"
            } else {
                _statusBanner.value = "No login cookies detected yet"
            }
        }
    }

    fun clearCookies() {
        viewModelScope.launch(Dispatchers.IO) {
            CookieManagerBridge.clearAllCookies(context)
            _hasCookies.value = false
            settingsStore.setUseCookies(false)
            _statusBanner.value = "Local cookies cleared"
        }
    }

    fun hotUpdateYtDlp() {
        if (_isUpdatingEngine.value) return
        _isUpdatingEngine.value = true
        viewModelScope.launch {
            runCatching { YtDlpExtractor.hotUpdateEngine(context) }
                .onSuccess { ver ->
                    settingsStore.setYtDlpVersion(ver)
                    _statusBanner.value = "Extractor engine ready ($ver)"
                }
                .onFailure { err ->
                    _statusBanner.value = "Engine update failed: ${err.message}"
                }
            _isUpdatingEngine.value = false
        }
    }

    // App Updater
    fun checkAppUpdate(manual: Boolean) {
        viewModelScope.launch {
            val res = AppUpdater.checkForUpdate(context, manual = manual)
            if (manual) {
                res.onSuccess { info ->
                    if (info == null) {
                        val owner = settings.value.githubOwner
                        _statusBanner.value = if (owner.isBlank()) {
                            "Set your GitHub repo in Settings to enable updates"
                        } else {
                            "You're on the latest version"
                        }
                    }
                }.onFailure { err ->
                    _statusBanner.value = err.message ?: "Update check failed"
                }
            }
        }
    }

    fun downloadAppUpdate(info: UpdateInfo) {
        viewModelScope.launch { AppUpdater.downloadUpdate(context, info) }
    }

    fun cancelAppUpdateDownload() = AppUpdater.cancelDownload()

    fun installDownloadedUpdate() {
        val state = updateDownloadState.value
        val file = when (state) {
            is UpdateDownloadState.ReadyToInstall -> state.apkFile
            is UpdateDownloadState.NeedsPermission -> state.apkFile
            else -> null
        } ?: return
        AppUpdater.installApk(context, file)
    }

    fun ignoreUpdateVersion(version: String) {
        viewModelScope.launch { AppUpdater.ignoreVersion(context, version) }
    }
}
