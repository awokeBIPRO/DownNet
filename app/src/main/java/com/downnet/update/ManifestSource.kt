package com.downnet.update

import com.downnet.update.UpdateFailure.Kind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

sealed interface ManifestFetch {
    data class Found(val manifest: UpdateManifest) : ManifestFetch

    /** The channel has no manifest at all — not a failure, just nothing published yet. */
    data object NotFound : ManifestFetch

    data class Failed(val failure: UpdateFailure) : ManifestFetch
}

fun interface ManifestSource {
    suspend fun fetch(): ManifestFetch
}

/**
 * Reads the channel's manifest from its fixed GitHub Releases URL. The
 * `releases/latest/download/…` redirect only flips once a release (both
 * assets) is published, and the dev feed uploads the APK before the
 * manifest, so a manifest found here never points at a missing file.
 */
class HttpManifestSource(
    private val client: OkHttpClient,
    private val url: String,
    private val userAgent: String,
    private val retry: RetryAfterPolicy = RetryAfterPolicy(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ManifestSource {

    override suspend fun fetch(): ManifestFetch {
        val request = Request.Builder()
            .url(url)
            // Release-asset redirects are cached by intermediaries; a stale
            // answer would hide a fresh release for minutes.
            .header("Cache-Control", "no-cache")
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .build()
        return try {
            client.executeHonoringRetryAfter(request, retry, io) { response ->
                when {
                    response.code == 404 -> ManifestFetch.NotFound
                    !response.isSuccessful -> ManifestFetch.Failed(UpdateFailure(Kind.SERVER, "HTTP ${response.code}"))
                    else -> {
                        val text = response.body?.string().orEmpty()
                        ManifestFetch.Found(UpdateManifest.parse(text))
                    }
                }
            }
        } catch (e: RateLimitedException) {
            ManifestFetch.Failed(UpdateFailure(Kind.RATE_LIMITED, e.retryAfterMs?.let { "retry after ${it / 1000} s" }))
        } catch (e: InvalidManifestException) {
            ManifestFetch.Failed(UpdateFailure(Kind.BAD_MANIFEST, e.message))
        } catch (e: IOException) {
            // A cancelled check surfaces as a closed socket; report it as cancellation.
            currentCoroutineContext().ensureActive()
            ManifestFetch.Failed(UpdateFailure(Kind.NETWORK, e.message ?: e.javaClass.simpleName))
        }
    }
}
