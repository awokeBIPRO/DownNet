package com.downnet.app.engine

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.downnet.app.DownNetApp
import com.downnet.app.MainActivity
import com.downnet.app.R
import com.downnet.app.data.db.DownNetDatabase
import com.downnet.app.data.db.DownloadEntity
import com.downnet.app.data.db.DownloadStatus
import com.downnet.app.data.model.CarouselItem
import com.downnet.app.data.model.MediaFormatOption
import com.downnet.app.data.model.MediaInfo
import com.downnet.app.data.model.MediaKind
import com.downnet.app.data.prefs.SettingsStore
import com.downnet.app.data.prefs.UserSettings
import com.downnet.app.util.FormatUtils
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val dao = DownNetDatabase.getInstance(appContext).downloadDao()
    private val settings = SettingsStore(appContext)
    private val downloader = ChunkedDownloader()
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun doWork(): Result {
        val downloadId = inputData.getString(KEY_DOWNLOAD_ID) ?: return Result.failure()
        val sourceUrl = inputData.getString(KEY_SOURCE_URL) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Media"
        val formatJson = inputData.getString(KEY_FORMAT_JSON)
        val carouselJson = inputData.getString(KEY_CAROUSEL_JSON)
        val quickAudioOnly = inputData.getBoolean(KEY_QUICK_AUDIO, false)
        val quickMaxHeight = inputData.getInt(KEY_QUICK_HEIGHT, UserSettings.QUALITY_BEST)

        val workDir = File(applicationContext.cacheDir, "downloads/$downloadId").apply { mkdirs() }
        val notifId = downloadId.hashCode() and 0x7FFFFFFF

        setForeground(createForegroundInfo(notifId, title, "Preparing download...", 0, true))

        return try {
            val userSettings = settings.current()
            var chosenFormat = formatJson?.let { runCatching { json.decodeFromString<MediaFormatOption>(it) }.getOrNull() }
            var carousel = carouselJson?.let { runCatching { json.decodeFromString<List<CarouselItem>>(it) }.getOrNull() }.orEmpty()
            var finalTitle = title

            // Auto / Quick-download mode: resolve metadata & pick best/preferred format right inside the background worker
            if (chosenFormat == null && carousel.isEmpty()) {
                dao.updateProgress(downloadId, DownloadStatus.EXTRACTING.name, 0.05f, 0, 0, 0, 0)
                setForeground(createForegroundInfo(notifId, finalTitle, "Fetching media info...", 5, true))
                val extracted = MediaExtractor().extract(applicationContext, sourceUrl, userSettings.useCookies).getOrThrow()
                finalTitle = extracted.title
                if (extracted.carouselItems.isNotEmpty() && !quickAudioOnly) {
                    carousel = extracted.carouselItems
                } else {
                    chosenFormat = pickQuickFormat(extracted, quickAudioOnly, quickMaxHeight)
                }
                val resolvedQuality = chosenFormat?.label
                    ?: if (carousel.isNotEmpty()) "${carousel.size} Photos" else "Best"
                val resolvedKind = chosenFormat?.kind
                    ?: carousel.firstOrNull()?.kind
                    ?: if (quickAudioOnly) MediaKind.AUDIO else MediaKind.VIDEO

                dao.upsert(
                    (dao.getById(downloadId) ?: DownloadEntity(id = downloadId, sourceUrl = sourceUrl, title = finalTitle)).copy(
                        title = extracted.title,
                        author = extracted.author,
                        thumbnailUrl = extracted.thumbnailUrl,
                        platform = extracted.platform.name,
                        kind = resolvedKind.name,
                        qualityLabel = resolvedQuality
                    )
                )
            }

            if (carousel.isNotEmpty()) {
                executeCarouselDownload(downloadId, notifId, finalTitle, carousel, workDir)
                postCompletionNotification(notifId, finalTitle, "${carousel.size} photo(s) saved to Gallery")
            } else if (chosenFormat != null) {
                executeSingleFormatDownload(downloadId, notifId, sourceUrl, finalTitle, chosenFormat, userSettings.useCookies, workDir)
                postCompletionNotification(notifId, finalTitle, "${chosenFormat.label} saved to Gallery")
            } else {
                throw IllegalStateException("No downloadable media format found")
            }

            Result.success()
        } catch (ce: CancellationException) {
            dao.markTerminal(downloadId, DownloadStatus.CANCELLED.name, "Cancelled")
            throw ce
        } catch (e: Throwable) {
            dao.markTerminal(downloadId, DownloadStatus.FAILED.name, YtDlpExtractor.describeError(e))
            Result.failure()
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private suspend fun executeCarouselDownload(
        downloadId: String,
        notifId: Int,
        title: String,
        items: List<CarouselItem>,
        workDir: File
    ) {
        var lastSaved: SavedMediaResult? = null
        val safeBase = FormatUtils.sanitizeFileName(title)
        items.forEachIndexed { idx, item ->
            val tempFile = File(workDir, "item_$idx.${item.ext}")
            downloader.download(item.url, tempFile, item.headers, connections = 2) { p ->
                val overall = (idx + p.fraction) / items.size.toFloat()
                dao.updateProgress(
                    id = downloadId,
                    status = DownloadStatus.DOWNLOADING.name,
                    progress = overall,
                    downloadedBytes = p.downloadedBytes,
                    totalBytes = p.totalBytes,
                    speedBytesPerSec = p.speedBytesPerSec,
                    etaSeconds = p.etaSeconds
                )
                setForeground(
                    createForegroundInfo(
                        notifId,
                        title,
                        "Photo ${idx + 1}/${items.size} • ${FormatUtils.percentText(overall)}",
                        (overall * 100).toInt(),
                        false
                    )
                )
            }
            val displayName = if (items.size > 1) "${safeBase}_${idx + 1}" else safeBase
            lastSaved = MediaSaver.saveToMediaStore(applicationContext, tempFile, displayName, item.ext, item.kind)
        }
        val saved = lastSaved ?: throw IllegalStateException("No items saved")
        dao.markCompleted(downloadId, saved.uri.toString(), saved.fileName, saved.mimeType, saved.sizeBytes)
    }

    private suspend fun executeSingleFormatDownload(
        downloadId: String,
        notifId: Int,
        sourceUrl: String,
        title: String,
        format: MediaFormatOption,
        useCookies: Boolean,
        workDir: File
    ) {
        val safeName = FormatUtils.sanitizeFileName(title)
        val canDirectChunk = !format.directUrl.isNullOrBlank() && format.ext != "mp3"

        if (canDirectChunk) {
            val directSuccess = runCatching {
                val directUrl = format.directUrl!!
                val audioUrl = format.audioDirectUrl

                val finalTemp = if (audioUrl.isNullOrBlank()) {
                    val file = File(workDir, "$safeName.${format.ext}")
                    downloader.download(directUrl, file, format.headers) { p ->
                        dao.updateProgress(
                            downloadId,
                            DownloadStatus.DOWNLOADING.name,
                            p.fraction,
                            p.downloadedBytes,
                            p.totalBytes,
                            p.speedBytesPerSec,
                            p.etaSeconds
                        )
                        val detail = buildString {
                            append(FormatUtils.percentText(p.fraction))
                            val spd = FormatUtils.formatSpeed(p.speedBytesPerSec)
                            if (spd.isNotEmpty()) append(" • $spd")
                        }
                        setForeground(createForegroundInfo(notifId, title, detail, (p.fraction * 100).toInt(), false))
                    }
                    file
                } else {
                    val videoTemp = File(workDir, "video.mp4")
                    val audioTemp = File(workDir, "audio.m4a")
                    downloader.download(directUrl, videoTemp, format.headers) { p ->
                        val scaled = p.fraction * 0.80f
                        dao.updateProgress(downloadId, DownloadStatus.DOWNLOADING.name, scaled, p.downloadedBytes, p.totalBytes, p.speedBytesPerSec, p.etaSeconds)
                        setForeground(createForegroundInfo(notifId, title, "Video • ${FormatUtils.percentText(scaled)}", (scaled * 100).toInt(), false))
                    }
                    downloader.download(audioUrl, audioTemp, format.headers, connections = 2) { p ->
                        val scaled = 0.80f + (p.fraction * 0.15f)
                        dao.updateProgress(downloadId, DownloadStatus.DOWNLOADING.name, scaled, p.downloadedBytes, p.totalBytes, p.speedBytesPerSec, p.etaSeconds)
                        setForeground(createForegroundInfo(notifId, title, "Audio • ${FormatUtils.percentText(scaled)}", (scaled * 100).toInt(), false))
                    }
                    dao.updateProgress(downloadId, DownloadStatus.MERGING.name, 0.96f, 0, 0, 0, 0)
                    setForeground(createForegroundInfo(notifId, title, "Merging video & audio...", 96, true))
                    val merged = File(workDir, "$safeName.mp4")
                    val muxed = MediaSaver.muxVideoAndAudio(videoTemp, audioTemp, merged)
                    if (!muxed) throw IllegalStateException("MediaMuxer fallback needed")
                    merged
                }

                val saved = MediaSaver.saveToMediaStore(applicationContext, finalTemp, safeName, format.ext, format.kind)
                dao.markCompleted(downloadId, saved.uri.toString(), saved.fileName, saved.mimeType, saved.sizeBytes)
                true
            }.getOrDefault(false)

            if (directSuccess) return
        }

        // Universal yt-dlp + FFmpeg fallback (handles HLS/DASH/MP3 transcode/WebM remux)
        downloadViaYtDlp(downloadId, notifId, sourceUrl, safeName, title, format, useCookies, workDir)
    }

    private suspend fun downloadViaYtDlp(
        downloadId: String,
        notifId: Int,
        sourceUrl: String,
        safeName: String,
        title: String,
        format: MediaFormatOption,
        useCookies: Boolean,
        workDir: File
    ) = withContext(Dispatchers.IO) {
        YtDlpExtractor.ensureInitialized(applicationContext)

        val request = YoutubeDLRequest(sourceUrl).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("-o", File(workDir, "$safeName.%(ext)s").absolutePath)
            if (format.kind == MediaKind.AUDIO) {
                addOption("-x")
                addOption("--audio-format", format.ext)
                if (format.ext == "mp3") addOption("--audio-quality", "0")
            } else {
                addOption("-f", format.formatSelector ?: "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best")
                addOption("--merge-output-format", "mp4")
            }
            if (useCookies) {
                val cookieFile = CookieManagerBridge.exportCookiesToNetscapeFile(applicationContext)
                if (cookieFile != null && cookieFile.exists()) {
                    addOption("--cookies", cookieFile.absolutePath)
                }
            }
        }

        var lastUpdate = 0L
        YoutubeDL.getInstance().execute(request, downloadId) { progress, etaInSeconds, _ ->
            val now = System.currentTimeMillis()
            if (now - lastUpdate >= 300L) {
                lastUpdate = now
                val frac = (progress / 100f).coerceIn(0f, 0.99f)
                // Fire-and-forget update via runBlocking-free helper not needed inside blocking execute
                kotlinx.coroutines.runBlocking {
                    dao.updateProgress(downloadId, DownloadStatus.DOWNLOADING.name, frac, 0L, 0L, 0L, etaInSeconds.coerceAtLeast(0L))
                    setForeground(createForegroundInfo(notifId, title, "Downloading • ${progress.toInt()}%", progress.toInt(), progress < 0f))
                }
            }
        }

        val produced = workDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("No output file produced by yt-dlp")

        val finalExt = produced.extension.ifBlank { format.ext }
        val saved = MediaSaver.saveToMediaStore(applicationContext, produced, safeName, finalExt, format.kind)
        dao.markCompleted(downloadId, saved.uri.toString(), saved.fileName, saved.mimeType, saved.sizeBytes)
    }

    private fun pickQuickFormat(info: MediaInfo, audioOnly: Boolean, maxHeight: Int): MediaFormatOption? {
        if (audioOnly) {
            return info.formats.firstOrNull { it.kind == MediaKind.AUDIO }
        }
        val videos = info.formats.filter { it.kind == MediaKind.VIDEO }
        if (maxHeight <= UserSettings.QUALITY_BEST) {
            return videos.maxWithOrNull(compareBy<MediaFormatOption> { it.height }.thenBy { it.bitrateKbps })
                ?: info.formats.firstOrNull()
        }
        return videos.filter { it.height in 1..maxHeight }.maxByOrNull { it.height }
            ?: videos.maxWithOrNull(compareBy<MediaFormatOption> { it.height }.thenBy { it.bitrateKbps })
            ?: info.formats.firstOrNull()
    }

    private fun postCompletionNotification(notifId: Int, title: String, detail: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val openIntent = PendingIntent.getActivity(
            applicationContext,
            notifId + 1,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, DownNetApp.CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_shortcut_download)
            .setContentTitle("Downloaded: $title")
            .setContentText(detail)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(notifId xor 0x55AA55, notification)
        }
    }

    private fun createForegroundInfo(
        notifId: Int,
        title: String,
        content: String,
        progress: Int,
        indeterminate: Boolean
    ): ForegroundInfo {
        val openIntent = PendingIntent.getActivity(
            applicationContext,
            notifId,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)

        val notification: Notification = NotificationCompat.Builder(applicationContext, DownNetApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_shortcut_download)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), indeterminate)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
        const val KEY_SOURCE_URL = "source_url"
        const val KEY_TITLE = "title"
        const val KEY_FORMAT_JSON = "format_json"
        const val KEY_CAROUSEL_JSON = "carousel_json"
        const val KEY_QUICK_AUDIO = "quick_audio"
        const val KEY_QUICK_HEIGHT = "quick_height"

        private val json = Json { ignoreUnknownKeys = true }

        suspend fun enqueue(
            context: Context,
            mediaInfo: MediaInfo,
            format: MediaFormatOption? = null,
            carouselItems: List<CarouselItem> = emptyList()
        ): String {
            val id = UUID.randomUUID().toString()
            val dao = DownNetDatabase.getInstance(context).downloadDao()
            val kind = format?.kind ?: carouselItems.firstOrNull()?.kind ?: MediaKind.VIDEO
            val qualityLabel = format?.label ?: if (carouselItems.isNotEmpty()) "${carouselItems.size} Photos" else "Best"

            dao.upsert(
                DownloadEntity(
                    id = id,
                    sourceUrl = mediaInfo.sourceUrl,
                    title = mediaInfo.title,
                    author = mediaInfo.author,
                    thumbnailUrl = mediaInfo.thumbnailUrl,
                    platform = mediaInfo.platform.name,
                    kind = kind.name,
                    qualityLabel = qualityLabel,
                    status = DownloadStatus.QUEUED.name
                )
            )

            val data = Data.Builder()
                .putString(KEY_DOWNLOAD_ID, id)
                .putString(KEY_SOURCE_URL, mediaInfo.sourceUrl)
                .putString(KEY_TITLE, mediaInfo.title)
                .apply {
                    if (format != null) putString(KEY_FORMAT_JSON, json.encodeToString(format))
                    if (carouselItems.isNotEmpty()) putString(KEY_CAROUSEL_JSON, json.encodeToString(carouselItems))
                }
                .build()

            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(data)
                .addTag(id)
                .build()

            WorkManager.getInstance(context).enqueue(request)
            return id
        }

        suspend fun enqueueQuick(
            context: Context,
            sourceUrl: String,
            audioOnly: Boolean,
            maxHeight: Int = UserSettings.QUALITY_BEST
        ): String {
            val id = UUID.randomUUID().toString()
            val dao = DownNetDatabase.getInstance(context).downloadDao()
            val platform = com.downnet.app.util.UrlUtils.detectPlatform(sourceUrl)
            val label = when {
                audioOnly -> "Audio"
                maxHeight <= UserSettings.QUALITY_BEST -> "Best"
                maxHeight >= 2160 -> "4K"
                else -> "${maxHeight}p"
            }

            dao.upsert(
                DownloadEntity(
                    id = id,
                    sourceUrl = sourceUrl,
                    title = "Fetching ${platform.displayName} link...",
                    platform = platform.name,
                    kind = if (audioOnly) MediaKind.AUDIO.name else MediaKind.VIDEO.name,
                    qualityLabel = label,
                    status = DownloadStatus.EXTRACTING.name
                )
            )

            val data = Data.Builder()
                .putString(KEY_DOWNLOAD_ID, id)
                .putString(KEY_SOURCE_URL, sourceUrl)
                .putString(KEY_TITLE, "Downloading from ${platform.displayName}")
                .putBoolean(KEY_QUICK_AUDIO, audioOnly)
                .putInt(KEY_QUICK_HEIGHT, maxHeight)
                .build()

            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(data)
                .addTag(id)
                .build()

            WorkManager.getInstance(context).enqueue(request)
            return id
        }

        fun cancel(context: Context, downloadId: String) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(downloadId) }
            WorkManager.getInstance(context).cancelAllWorkByTag(downloadId)
        }
    }
}
