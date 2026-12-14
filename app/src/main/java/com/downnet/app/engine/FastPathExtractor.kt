package com.downnet.app.engine

import com.downnet.app.data.model.CarouselItem
import com.downnet.app.data.model.MediaFormatOption
import com.downnet.app.data.model.MediaInfo
import com.downnet.app.data.model.MediaKind
import com.downnet.app.data.model.Platform
import com.downnet.app.util.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class FastPathExtractor(
    private val client: OkHttpClient = defaultClient()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun tryExtract(url: String): MediaInfo? = withContext(Dispatchers.IO) {
        val platform = UrlUtils.detectPlatform(url)
        runCatching {
            when (platform) {
                Platform.X -> extractX(url)
                Platform.DIRECT -> extractDirect(url)
                else -> null
            }
        }.getOrNull()
    }

    private fun extractX(url: String): MediaInfo? {
        val statusRegex = Regex("""(?:twitter\.com|x\.com|fxtwitter\.com|vxtwitter\.com)/([^/]+)/status/(\d+)""", RegexOption.IGNORE_CASE)
        val match = statusRegex.find(url) ?: return null
        val user = match.groupValues[1]
        val statusId = match.groupValues[2]

        val req = Request.Builder()
            .url("https://api.fxtwitter.com/$user/status/$statusId")
            .header("User-Agent", "DownNet/1.0")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val root = json.parseToJsonElement(body).jsonObject
            val tweet = root["tweet"]?.jsonObject ?: return null

            val text = tweet["text"]?.jsonPrimitive?.content.orEmpty().trim()
            val authorObj = tweet["author"]?.jsonObject
            val authorName = authorObj?.get("name")?.jsonPrimitive?.content.orEmpty()
            val screenName = authorObj?.get("screen_name")?.jsonPrimitive?.content.orEmpty()
            val author = if (screenName.isNotBlank()) "$authorName (@$screenName)" else authorName
            val title = text.ifBlank { "Post by $author" }.take(120)

            val mediaObj = tweet["media"]?.jsonObject ?: return null
            val formats = mutableListOf<MediaFormatOption>()
            val carousel = mutableListOf<CarouselItem>()
            var thumbnail: String? = null
            var durationSec = 0L

            val videos: JsonArray? = mediaObj["videos"]?.jsonArray
            if (!videos.isNullOrEmpty()) {
                val firstVideo = videos.first().jsonObject
                thumbnail = firstVideo["thumbnail_url"]?.jsonPrimitive?.content
                durationSec = firstVideo["duration"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: 0L

                val variants = firstVideo["variants"]?.jsonArray
                if (!variants.isNullOrEmpty()) {
                    val mp4s = variants.mapNotNull { el ->
                        val v = el.jsonObject
                        val contentType = v["content_type"]?.jsonPrimitive?.content.orEmpty()
                        val vUrl = v["url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        if (!contentType.contains("mp4", ignoreCase = true)) return@mapNotNull null
                        val bitrate = v["bitrate"]?.jsonPrimitive?.intOrNull ?: 0
                        val height = Regex("""/(\d+)x(\d+)/""").find(vUrl)?.let { m ->
                            minOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())
                        } ?: 0
                        Triple(vUrl, bitrate, height)
                    }.sortedByDescending { it.second }

                    mp4s.forEachIndexed { idx, (vUrl, bitrate, height) ->
                        val label = when {
                            height > 0 -> "${height}p"
                            idx == 0 -> "Best MP4"
                            else -> "${bitrate / 1000} kbps"
                        }
                        formats += MediaFormatOption(
                            id = "x_vid_$idx",
                            label = label,
                            ext = "mp4",
                            kind = MediaKind.VIDEO,
                            height = height,
                            bitrateKbps = bitrate / 1000,
                            directUrl = vUrl
                        )
                    }
                } else {
                    val vUrl = firstVideo["url"]?.jsonPrimitive?.content
                    if (!vUrl.isNullOrBlank()) {
                        formats += MediaFormatOption(
                            id = "x_vid_0",
                            label = "Best MP4",
                            ext = "mp4",
                            kind = MediaKind.VIDEO,
                            directUrl = vUrl
                        )
                    }
                }
            }

            val photos: JsonArray? = mediaObj["photos"]?.jsonArray
            if (!photos.isNullOrEmpty()) {
                photos.forEachIndexed { idx, el ->
                    val p = el.jsonObject
                    val pUrl = p["url"]?.jsonPrimitive?.content ?: return@forEachIndexed
                    if (thumbnail == null) thumbnail = pUrl
                    carousel += CarouselItem(
                        index = idx,
                        url = pUrl,
                        thumbnailUrl = pUrl,
                        kind = MediaKind.IMAGE,
                        ext = "jpg"
                    )
                }
            }

            if (formats.isEmpty() && carousel.isEmpty()) return null

            return MediaInfo(
                sourceUrl = url,
                title = title,
                author = author,
                thumbnailUrl = thumbnail,
                durationSeconds = durationSec,
                platform = Platform.X,
                extractorUsed = "Fast-Path (Native)",
                formats = formats.distinctBy { it.label },
                carouselItems = carousel
            )
        }
    }

    private fun extractDirect(url: String): MediaInfo? {
        val req = Request.Builder()
            .url(url)
            .head()
            .header("User-Agent", "DownNet/1.0")
            .build()

        val length = runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.header("Content-Length")?.toLongOrNull() ?: 0L else 0L
            }
        }.getOrDefault(0L)

        val cleanPath = url.substringBefore('?').substringBefore('#')
        val fileName = cleanPath.substringAfterLast('/').ifBlank { "media" }
        val ext = fileName.substringAfterLast('.', "mp4").lowercase()
        val kind = when (ext) {
            "mp3", "m4a", "opus", "wav", "flac" -> MediaKind.AUDIO
            "jpg", "jpeg", "png", "webp", "gif" -> MediaKind.IMAGE
            else -> MediaKind.VIDEO
        }

        return MediaInfo(
            sourceUrl = url,
            title = fileName,
            platform = Platform.DIRECT,
            extractorUsed = "Direct HTTP",
            formats = listOf(
                MediaFormatOption(
                    id = "direct_0",
                    label = ext.uppercase(),
                    ext = ext,
                    kind = kind,
                    estimatedBytes = length,
                    directUrl = url
                )
            )
        )
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
