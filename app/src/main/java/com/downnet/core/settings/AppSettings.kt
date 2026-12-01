package com.downnet.core.settings

import kotlinx.serialization.Serializable

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** ASK shows the quality sheet; QUICK downloads with the remembered defaults. */
enum class DownloadMode { ASK, QUICK }

/** Upper bound for the auto-picked video height; BEST = no cap. */
enum class VideoQuality(val maxHeight: Int, val label: String) {
    BEST(Int.MAX_VALUE, "Best available"),
    P2160(2160, "2160p (4K)"),
    P1440(1440, "1440p"),
    P1080(1080, "1080p"),
    P720(720, "720p"),
    P480(480, "480p"),
    P360(360, "360p"),
}

enum class CodecPreference(val label: String, val description: String) {
    COMPATIBLE("Most compatible", "H.264 + AAC in MP4. Plays everywhere."),
    BEST("Best quality", "Any codec (VP9, AV1). MKV when needed."),
}

/** What an "audio" download ends up as. ORIGINAL = the source stream untouched. */
enum class AudioFormat(val label: String, val ext: String?) {
    ORIGINAL("Original (no conversion)", null),
    M4A("M4A (AAC)", "m4a"),
    MP3("MP3", "mp3"),
}

enum class FilenameTemplate(val label: String, val example: String) {
    TITLE("Title", "Video title.mp4"),
    TITLE_UPLOADER("Title - Uploader", "Video title - Channel.mp4"),
    UPLOADER_TITLE("Uploader - Title", "Channel - Video title.mp4"),
    TITLE_ID("Title [id]", "Video title [dQw4w9WgXcQ].mp4"),
    DATE_TITLE("Date - Title", "2026-12-01 - Video title.mp4"),
}

/** Per-platform default used by Quick mode and preselected by the sheet. */
@Serializable
data class PlatformDefault(
    val audioOnly: Boolean = false,
    val quality: VideoQuality? = null,   // null = the global videoQuality
)

data class AppSettings(
    // Appearance
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val pureBlack: Boolean = false,
    // Downloading
    val downloadMode: DownloadMode = DownloadMode.ASK,
    val videoQuality: VideoQuality = VideoQuality.P1080,
    val codecPreference: CodecPreference = CodecPreference.COMPATIBLE,
    val audioFormat: AudioFormat = AudioFormat.ORIGINAL,
    val maxConcurrentDownloads: Int = 2,
    val connectionsPerDownload: Int = 4,
    val wifiOnly: Boolean = false,
    val embedMetadata: Boolean = true,
    /** Keyed by UrlNormalizer.Platform.name, so new platforms need no migration. */
    val platformDefaults: Map<String, PlatformDefault> = emptyMap(),
    // Saving
    val filenameTemplate: FilenameTemplate = FilenameTemplate.TITLE,
    val organizeByPlatform: Boolean = false,
    /** SAF tree URI; null = the gallery (MediaStore) collections. */
    val customFolderUri: String? = null,
    // Behaviour
    val notifyOnComplete: Boolean = true,
    val clipboardSuggestions: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val ytdlpNightly: Boolean = false,
    // Internal state
    val onboardingDone: Boolean = false,
    /** Hash of the last clipboard link offered, so it isn't offered twice. */
    val lastOfferedClip: String? = null,
) {
    fun defaultFor(platformName: String): PlatformDefault =
        platformDefaults[platformName] ?: PlatformDefault()

    companion object {
        const val MIN_CONCURRENT = 1
        const val MAX_CONCURRENT = 4
        const val MIN_CONNECTIONS = 1
        const val MAX_CONNECTIONS = 8
    }
}
