package com.downnet.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.downnet.app.ui.components.DownNetTab
import com.downnet.app.ui.components.ExtractionUiState
import com.downnet.app.ui.components.FloatingNavBar
import com.downnet.app.ui.components.FormatSelectorSheetContent
import com.downnet.app.ui.components.UpdateAvailableDialog
import com.downnet.app.ui.screens.CookieLoginDialog
import com.downnet.app.ui.screens.HomeScreen
import com.downnet.app.ui.screens.LibraryScreen
import com.downnet.app.ui.screens.SettingsScreen
import com.downnet.app.ui.theme.DownNetTheme
import com.downnet.app.ui.viewmodel.DownNetViewModel
import com.downnet.app.updater.AppUpdater
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

class MainActivity : ComponentActivity() {
    private val viewModel: DownNetViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        val openedFromUpdateNotif = intent?.getBooleanExtra(EXTRA_OPEN_UPDATE_DIALOG, false) == true

        setContent {
            val settings by viewModel.settings.collectAsState()
            val allDownloads by viewModel.allDownloads.collectAsState()
            val activeDownloads by viewModel.activeDownloads.collectAsState()
            val completedDownloads by viewModel.completedDownloads.collectAsState()
            val extractionState by viewModel.extractionState.collectAsState()
            val clipboardUrl by viewModel.clipboardUrl.collectAsState()
            val statusBanner by viewModel.statusBanner.collectAsState()
            val availableUpdate by viewModel.availableUpdate.collectAsState()
            val updateDownloadState by viewModel.updateDownloadState.collectAsState()
            val isCheckingUpdate by viewModel.isCheckingUpdate.collectAsState()
            val isUpdatingEngine by viewModel.isUpdatingEngine.collectAsState()
            val hasCookies by viewModel.hasCookies.collectAsState()

            var selectedTab by rememberSaveable { mutableStateOf(DownNetTab.HOME) }
            var showUpdateDialog by rememberSaveable { mutableStateOf(openedFromUpdateNotif) }
            var autoPromptedUpdate by rememberSaveable { mutableStateOf(false) }
            var showCookieLogin by remember { mutableStateOf(false) }

            val hazeState = remember { HazeState() }
            val snackbarHostState = remember { SnackbarHostState() }

            LaunchedEffect(Unit) {
                viewModel.checkAppUpdate(manual = false)
            }

            LaunchedEffect(availableUpdate) {
                if (availableUpdate != null && !autoPromptedUpdate) {
                    autoPromptedUpdate = true
                    showUpdateDialog = true
                }
            }

            LaunchedEffect(statusBanner) {
                val msg = statusBanner ?: return@LaunchedEffect
                snackbarHostState.showSnackbar(msg)
                viewModel.clearStatusBanner()
            }

            DownNetTheme(dynamicColor = settings.dynamicColor) {
                androidx.compose.material3.Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground
                ) {
                Box(
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .hazeSource(state = hazeState)
                    ) {
                        AnimatedContent(targetState = selectedTab, label = "mainTabs") { tab ->
                            when (tab) {
                                DownNetTab.HOME -> HomeScreen(
                                    clipboardUrl = clipboardUrl,
                                    allDownloads = allDownloads,
                                    availableUpdate = availableUpdate,
                                    autoModeEnabled = settings.autoDownloadMode,
                                    preferredQualityLabel = settings.qualityLabel,
                                    onToggleAutoMode = viewModel::setAutoDownloadMode,
                                    onExtractUrl = viewModel::extractUrl,
                                    onAutoGrabUrl = viewModel::autoGrabUrl,
                                    onDismissClipboard = viewModel::dismissClipboardBanner,
                                    onCancelDownload = viewModel::cancelDownload,
                                    onClearFailed = viewModel::clearFailedDownloads,
                                    onOpenUpdateDialog = { showUpdateDialog = true }
                                )

                                DownNetTab.LIBRARY -> LibraryScreen(
                                    downloads = completedDownloads,
                                    onDelete = { viewModel.deleteDownload(it, deleteFile = true) }
                                )

                                DownNetTab.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    hasCookies = hasCookies,
                                    isUpdatingEngine = isUpdatingEngine,
                                    isCheckingUpdate = isCheckingUpdate,
                                    onSetDefaultQuality = viewModel::setDefaultQuality,
                                    onSetAutoDownloadMode = viewModel::setAutoDownloadMode,
                                    onSetOneTapShare = viewModel::setOneTapShareMode,
                                    onSetDynamicColor = viewModel::setDynamicColor,
                                    onSetReduceBlur = viewModel::setReduceBlur,
                                    onSetUseCookies = viewModel::setUseCookies,
                                    onSetIncludePrereleases = viewModel::setIncludePrereleases,
                                    onSetGithubRepo = viewModel::setGithubRepo,
                                    onOpenCookieLogin = { showCookieLogin = true },
                                    onClearCookies = viewModel::clearCookies,
                                    onHotUpdateEngine = viewModel::hotUpdateYtDlp,
                                    onCheckAppUpdate = {
                                        viewModel.checkAppUpdate(manual = true)
                                        if (availableUpdate != null) showUpdateDialog = true
                                    }
                                )
                            }
                        }
                    }

                    // Floating Frosted Bottom Navigation
                    FloatingNavBar(
                        selectedTab = selectedTab,
                        activeDownloadCount = activeDownloads.size,
                        hazeState = hazeState,
                        reduceBlur = settings.reduceBlur,
                        onSelect = { selectedTab = it },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 96.dp, start = 16.dp, end = 16.dp)
                    )

                    // Format Selector Bottom Sheet (manual paste / clipboard grab)
                    if (extractionState !is ExtractionUiState.Idle) {
                        ModalBottomSheet(
                            onDismissRequest = viewModel::dismissExtractionSheet,
                            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            FormatSelectorSheetContent(
                                state = extractionState,
                                defaultQualityHeight = settings.defaultQuality,
                                onDownloadFormat = viewModel::startFormatDownload,
                                onDownloadCarousel = viewModel::startCarouselDownload,
                                onRetry = viewModel::extractUrl,
                                onDismiss = viewModel::dismissExtractionSheet
                            )
                        }
                    }

                    // In-App Frosted Glass Update Dialog
                    val update = availableUpdate
                    if (showUpdateDialog && update != null) {
                        UpdateAvailableDialog(
                            update = update,
                            downloadState = updateDownloadState,
                            hazeState = hazeState,
                            reduceBlur = settings.reduceBlur,
                            onDownload = { viewModel.downloadAppUpdate(update) },
                            onCancelDownload = viewModel::cancelAppUpdateDownload,
                            onInstallNow = viewModel::installDownloadedUpdate,
                            onIgnoreVersion = {
                                viewModel.ignoreUpdateVersion(update.version)
                                showUpdateDialog = false
                            },
                            onDismiss = { showUpdateDialog = false }
                        )
                    }

                    if (showCookieLogin) {
                        CookieLoginDialog(
                            onSaveAndClose = {
                                viewModel.saveWebViewCookies()
                                showCookieLogin = false
                            },
                            onDismiss = { showCookieLogin = false }
                        )
                    }
                }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AppUpdater.resumePendingInstallIfPermitted(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            viewModel.refreshClipboard()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_UPDATE_DIALOG = "open_update_dialog"
    }
}
