package com.downnet.app.util

import com.downnet.app.data.model.Platform

object UrlUtils {
    private val URL_REGEX = Regex(
        """https?://[^\s<>"{}|\\^`\[\]]+""",
        RegexOption.IGNORE_CASE
    )

    fun extractFirstUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = URL_REGEX.find(rawText)?.value ?: return null
        return match.trimEnd('.', ',', ')', ']', '!', '?', ';', '"', '\'')
    }

    fun detectPlatform(url: String): Platform {
        val lower = url.lowercase()
        return when {
            lower.contains("youtube.com") || lower.contains("youtu.be") || lower.contains("music.youtube.com") -> Platform.YOUTUBE
            lower.contains("instagram.com") || lower.contains("instagr.am") -> Platform.INSTAGRAM
            lower.contains("twitter.com") || lower.contains("x.com") || lower.contains("t.co/") || lower.contains("fxtwitter.com") || lower.contains("vxtwitter.com") -> Platform.X
            lower.contains("tiktok.com") || lower.contains("vm.tiktok.com") -> Platform.TIKTOK
            lower.contains("reddit.com") || lower.contains("redd.it") -> Platform.REDDIT
            lower.contains("facebook.com") || lower.contains("fb.watch") || lower.contains("fb.com") -> Platform.FACEBOOK
            isDirectMediaUrl(lower) -> Platform.DIRECT
            else -> Platform.OTHER
        }
    }

    fun isDirectMediaUrl(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".mp4") || path.endsWith(".mkv") || path.endsWith(".webm") ||
            path.endsWith(".mov") || path.endsWith(".mp3") || path.endsWith(".m4a") ||
            path.endsWith(".opus") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
            path.endsWith(".png") || path.endsWith(".webp") || path.endsWith(".gif")
    }
}
