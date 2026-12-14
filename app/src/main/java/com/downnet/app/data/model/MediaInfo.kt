package com.downnet.app.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class Platform(val displayName: String) {
    YOUTUBE("YouTube"),
    INSTAGRAM("Instagram"),
    X("X"),
    TIKTOK("TikTok"),
    REDDIT("Reddit"),
    FACEBOOK("Facebook"),
    DIRECT("Direct"),
    OTHER("Web")
}

@Serializable
enum class MediaKind {
    VIDEO,
    AUDIO,
    IMAGE
}

@Serializable
data class MediaFormatOption(
    val id: String,
    val label: String,
    val ext: String,
    val kind: MediaKind,
    val height: Int = 0,
    val bitrateKbps: Int = 0,
    val estimatedBytes: Long = 0L,
    val directUrl: String? = null,
    val audioDirectUrl: String? = null,
    val formatSelector: String? = null,
    val headers: Map<String, String> = emptyMap()
)

@Serializable
data class CarouselItem(
    val index: Int,
    val url: String,
    val thumbnailUrl: String? = null,
    val kind: MediaKind = MediaKind.IMAGE,
    val ext: String = "jpg",
    val headers: Map<String, String> = emptyMap()
)

@Serializable
data class MediaInfo(
    val sourceUrl: String,
    val title: String,
    val author: String = "",
    val thumbnailUrl: String? = null,
    val durationSeconds: Long = 0L,
    val platform: Platform = Platform.OTHER,
    val extractorUsed: String = "native",
    val formats: List<MediaFormatOption> = emptyList(),
    val carouselItems: List<CarouselItem> = emptyList()
) {
    val hasVideo: Boolean get() = formats.any { it.kind == MediaKind.VIDEO }
    val hasAudio: Boolean get() = formats.any { it.kind == MediaKind.AUDIO }
    val hasImages: Boolean get() = carouselItems.isNotEmpty() || formats.any { it.kind == MediaKind.IMAGE }
}
