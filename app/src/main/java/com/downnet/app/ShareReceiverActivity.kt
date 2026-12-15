package com.downnet.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.downnet.app.data.prefs.SettingsStore
import com.downnet.app.data.prefs.UserSettings
import com.downnet.app.engine.DownloadWorker
import com.downnet.app.engine.MediaExtractor
import com.downnet.app.shortcuts.DirectShareManager
import com.downnet.app.ui.components.ExtractionUiState
import com.downnet.app.ui.components.FormatSelectorSheetContent
import com.downnet.app.ui.theme.DownNetTheme
import com.downnet.app.util.UrlUtils
import kotlinx.coroutines.launch

/**
 * Translucent overlay activity invoked from Android's Share Sheet (Instagram, YouTube, X, etc.).
 * Floats a sleek bottom sheet directly over the source app—or triggers 1-tap background download
 * when invoked via Direct Share shortcuts, 1-Tap Share mode, or Morphe YouTube's external downloader.
 */
class ShareReceiverActivity : ComponentActivity() {
    private val extractor = MediaExtractor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sharedText = intent?.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent?.dataString
        val url = UrlUtils.extractFirstUrl(sharedText)

        if (url == null) {
            Toast.makeText(this, "No valid link found", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // Direct Share shortcut ID (top row of Share Sheet)
        val shortcutId = intent?.getStringExtra(Intent.EXTRA_SHORTCUT_ID)
            ?: intent?.getStringExtra(EXTRA_SHORTCUT_MODE)

        // Morphe / ReVanced External Downloader contract support
        val externalType = intent?.getStringExtra("TYPE") // "audio" or "video"
        val externalBackground = intent?.getBooleanExtra("BACKGROUND", false) == true
        val externalQuality = intent?.getIntExtra("VIDEO_QUALITY", 0) ?: 0

        if (!shortcutId.isNullOrBlank()) {
            DirectShareManager.reportShortcutUsed(this, shortcutId)
        }

        val settingsStore = SettingsStore(this)

        lifecycleScope.launch {
            val prefs = settingsStore.current()
            val isQuickShortcut = shortcutId == DirectShareManager.SHORTCUT_QUICK_DOWNLOAD
            val isAudioShortcut = shortcutId == DirectShareManager.SHORTCUT_AUDIO_ONLY
            val shouldBackground = isQuickShortcut || isAudioShortcut || externalBackground || prefs.oneTapShareMode || prefs.autoDownloadMode

            if (shouldBackground) {
                val audioOnly = isAudioShortcut || externalType.equals("audio", ignoreCase = true)
                val maxHeight = if (externalQuality > 0) externalQuality else prefs.defaultQuality
                DownloadWorker.enqueueQuick(
                    context = applicationContext,
                    sourceUrl = url,
                    audioOnly = audioOnly,
                    maxHeight = maxHeight
                )
                val msg = if (audioOnly) {
                    "DownNet: Grabbing audio in background..."
                } else {
                    "DownNet: Auto-downloading (${prefs.qualityLabel}) in background..."
                }
                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }

            showOverlaySheet(url, settingsStore, prefs)
        }
    }

    private fun showOverlaySheet(
        initialUrl: String,
        settingsStore: SettingsStore,
        initialSettings: UserSettings
    ) {
        setContent {
            val settings by settingsStore.settingsFlow.collectAsState(initial = initialSettings)
            var state by remember { mutableStateOf<ExtractionUiState>(ExtractionUiState.Loading(initialUrl)) }
            val scope = rememberCoroutineScope()

            fun runExtraction(targetUrl: String) {
                state = ExtractionUiState.Loading(targetUrl)
                scope.launch {
                    val result = extractor.extract(applicationContext, targetUrl, settings.useCookies)
                    state = result.fold(
                        onSuccess = { ExtractionUiState.Ready(it) },
                        onFailure = { err ->
                            ExtractionUiState.Error(
                                url = targetUrl,
                                message = com.downnet.app.engine.YtDlpExtractor.describeError(err)
                            )
                        }
                    )
                }
            }

            LaunchedEffect(initialUrl) {
                runExtraction(initialUrl)
            }

            DownNetTheme(
                dynamicColor = settings.dynamicColor,
                transparentSystemBars = true
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { finish() }
                        ),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            ),
                        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 8.dp
                    ) {
                        FormatSelectorSheetContent(
                            state = state,
                            defaultQualityHeight = settings.defaultQuality,
                            onDownloadFormat = { info, fmt ->
                                scope.launch {
                                    DownloadWorker.enqueue(applicationContext, info, format = fmt)
                                    Toast.makeText(applicationContext, "Downloading ${fmt.label}...", Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                            },
                            onDownloadCarousel = { info, items ->
                                scope.launch {
                                    DownloadWorker.enqueue(applicationContext, info, carouselItems = items)
                                    Toast.makeText(applicationContext, "Downloading ${items.size} photo(s)...", Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                            },
                            onRetry = { runExtraction(it) },
                            onDismiss = { finish() },
                            modifier = Modifier.padding(top = 14.dp)
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_SHORTCUT_MODE = "downnet_shortcut_mode"
    }
}
