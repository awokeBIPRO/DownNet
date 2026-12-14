package com.downnet.app.engine

import android.content.Context
import com.downnet.app.data.model.MediaFormatOption
import com.downnet.app.data.model.MediaInfo
import com.downnet.app.data.model.MediaKind
import com.downnet.app.util.UrlUtils
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object YtDlpExtractor {
    private val initMutex = Mutex()
    @Volatile
    private var initialized = false

    suspend fun ensureInitialized(context: Context) = withContext(Dispatchers.IO) {
        if (initialized) return@withContext
        initMutex.withLock {
            if (initialized) return@withContext
            val appCtx = context.applicationContext
            YoutubeDL.getInstance().init(appCtx)
            runCatching { FFmpeg.getInstance().init(appCtx) }
            runCatching { Aria2c.getInstance().init(appCtx) }
            initialized = true
        }
    }

    suspend fun extract(context: Context, url: String, useCookies: Boolean): MediaInfo =
        withContext(Dispatchers.IO) {
            ensureInitialized(context)

            val request = YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--no-warnings")
                if (useCookies) {
                    val cookieFile = CookieManagerBridge.exportCookiesToNetscapeFile(context)
                    if (cookieFile != null && cookieFile.exists()) {
                        addOption("--cookies", cookieFile.absolutePath)
                    }
                }
            }

            val info = YoutubeDL.getInstance().getInfo(request)
            val platform = UrlUtils.detectPlatform(url)
            val formats = info.formats.orEmpty()

            // Find best audio stream for muxing/audio-only
            val bestAudio = formats
                .filter { f ->
                    val vcodec = f.vcodec.orEmpty()
                    val acodec = f.acodec.orEmpty()
                    (vcodec == "none" || vcodec.isBlank()) && acodec != "none" && acodec.isNotBlank() && !f.url.isNullOrBlank()
                }
                .maxByOrNull { f ->
                    val extBonus = if (f.ext == "m4a") 50 else 0
                    (f.abr) + extBonus
                }

            val options = mutableListOf<MediaFormatOption>()

            // Group video formats by height bucket (2160, 1440, 1080, 720, 480, 360)
            val videoCandidates = formats.filter { f ->
                val vcodec = f.vcodec.orEmpty()
                vcodec != "none" && vcodec.isNotBlank() && f.height > 0 && !f.url.isNullOrBlank()
            }

            val byHeight = videoCandidates
                .groupBy { normalizeHeight(it.height) }
                .toSortedMap(compareByDescending { it })

            for ((height, group) in byHeight) {
                // Prefer MP4/H264 or progressive MP4 for fast hardware MediaMuxer compatibility
                val preferred = group.maxByOrNull { f ->
                    var score = 0
                    if (f.ext == "mp4") score += 100
                    if (f.vcodec.orEmpty().startsWith("avc")) score += 60
                    if (f.acodec.orEmpty() != "none" && f.acodec.orEmpty().isNotBlank()) score += 40
                    score += (f.tbr).coerceAtMost(50)
                    score
                } ?: continue

                val hasAudio = preferred.acodec.orEmpty().let { it.isNotBlank() && it != "none" }
                val videoBytes = preferred.fileSize.takeIf { it > 0 } ?: preferred.fileSizeApproximate
                val audioBytes = if (!hasAudio) (bestAudio?.fileSize?.takeIf { it > 0 } ?: bestAudio?.fileSizeApproximate ?: 0L) else 0L

                val isDirectHttp = isDirectHttpStream(preferred.url) && (hasAudio || isDirectHttpStream(bestAudio?.url))
                val label = when {
                    height >= 2160 -> "4K (2160p)"
                    height >= 1440 -> "2K (1440p)"
                    else -> "${height}p"
                }

                options += MediaFormatOption(
                    id = "yt_${height}_${preferred.formatId}",
                    label = label,
                    ext = "mp4",
                    kind = MediaKind.VIDEO,
                    height = height,
                    estimatedBytes = videoBytes + audioBytes,
                    directUrl = if (isDirectHttp) preferred.url else null,
                    audioDirectUrl = if (isDirectHttp && !hasAudio) bestAudio?.url else null,
                    formatSelector = if (hasAudio) {
                        preferred.formatId ?: "best[height<=$height]/best"
                    } else {
                        "bestvideo[height<=$height][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=$height]+bestaudio/best[height<=$height]"
                    }
                )
            }

            // Fallback "Best Quality" option if site didn't report heights cleanly
            if (options.isEmpty()) {
                options += MediaFormatOption(
                    id = "yt_best",
                    label = "Best Quality",
                    ext = "mp4",
                    kind = MediaKind.VIDEO,
                    height = 1080,
                    formatSelector = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best"
                )
            }

            // Add Audio options (M4A native + MP3)
            val audioSize = bestAudio?.fileSize?.takeIf { it > 0 } ?: bestAudio?.fileSizeApproximate ?: 0L
            options += MediaFormatOption(
                id = "yt_audio_m4a",
                label = "Audio (M4A)",
                ext = "m4a",
                kind = MediaKind.AUDIO,
                bitrateKbps = bestAudio?.abr ?: 128,
                estimatedBytes = audioSize,
                directUrl = if (bestAudio?.ext == "m4a" && isDirectHttpStream(bestAudio.url)) bestAudio.url else null,
                formatSelector = "bestaudio[ext=m4a]/bestaudio"
            )
            options += MediaFormatOption(
                id = "yt_audio_mp3",
                label = "Audio (MP3)",
                ext = "mp3",
                kind = MediaKind.AUDIO,
                bitrateKbps = 192,
                estimatedBytes = audioSize,
                formatSelector = "bestaudio/best"
            )

            MediaInfo(
                sourceUrl = url,
                title = info.title?.takeIf { it.isNotBlank() } ?: "Untitled Media",
                author = info.uploader.orEmpty(),
                thumbnailUrl = info.thumbnail,
                durationSeconds = info.duration.toLong().coerceAtLeast(0L),
                platform = platform,
                extractorUsed = "yt-dlp (On-Device)",
                formats = options
            )
        }

    suspend fun hotUpdateEngine(context: Context): String = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val status = YoutubeDL.getInstance().updateYoutubeDL(
            context.applicationContext,
            YoutubeDL.UpdateChannel.NIGHTLY
        )
        val version = runCatching { YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull()
        when (status) {
            YoutubeDL.UpdateStatus.DONE -> version ?: "Updated"
            YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> version ?: "Up to date"
            else -> version ?: "Bundled"
        }
    }

    suspend fun currentVersion(context: Context): String = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        runCatching { YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull() ?: "Bundled"
    }

    private fun normalizeHeight(h: Int): Int = when {
        h >= 2100 -> 2160
        h >= 1400 -> 1440
        h >= 1000 -> 1080
        h >= 700 -> 720
        h >= 460 -> 480
        else -> 360
    }

    private fun isDirectHttpStream(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()
        if (lower.contains(".m3u8") || lower.contains("manifest") || lower.contains(".mpd")) return false
        return lower.startsWith("http://") || lower.startsWith("https://")
    }
}
