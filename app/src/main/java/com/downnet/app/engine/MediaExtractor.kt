package com.downnet.app.engine

import android.content.Context
import com.downnet.app.data.model.MediaInfo

class MediaExtractor(
    private val fastPath: FastPathExtractor = FastPathExtractor()
) {
    suspend fun extract(context: Context, url: String, useCookies: Boolean): Result<MediaInfo> {
        // 1. Try ultra-fast native Kotlin extractor first (<400ms, zero Python)
        val fastResult = fastPath.tryExtract(url)
        if (fastResult != null) {
            return Result.success(fastResult)
        }

        // 2. Fall back to on-device yt-dlp engine (1000+ sites)
        return runCatching {
            YtDlpExtractor.extract(context, url, useCookies)
        }
    }
}
