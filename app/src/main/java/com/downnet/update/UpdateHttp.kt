package com.downnet.update

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** HTTP plumbing shared by the manifest check and the APK download. */
object UpdateHttp {

    /**
     * Derived from the app's shared client (same connection pool and DNS).
     * HTTP/1.1 only: GitHub's release CDN intermittently resets HTTP/2
     * streams mid-download (morphe-manager hit the same). No call timeout —
     * a big download on a slow link must not die while bytes still arrive;
     * the read timeout still ends a stalled one.
     */
    fun client(shared: OkHttpClient): OkHttpClient = shared.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    /** Retry-After as milliseconds from [now]: delta-seconds or an HTTP date; null when absent or unreadable. */
    fun retryAfterMillis(header: String?, now: Long): Long? {
        val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        value.toLongOrNull()?.let { return (it * 1000).coerceAtLeast(0) }
        return runCatching {
            ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now
        }.getOrNull()?.coerceAtLeast(0)
    }
}

/**
 * How 429 responses are waited out. A Retry-After longer than [maxWaitMs]
 * fails right away instead of tying the updater up for an hour.
 */
class RetryAfterPolicy(
    val maxAttempts: Int = 3,
    val defaultWaitMs: Long = 5_000,
    val maxWaitMs: Long = 60_000,
    val sleep: suspend (Long) -> Unit = { delay(it) },
)

class RateLimitedException(val retryAfterMs: Long?) : IOException("HTTP 429 Too Many Requests")

/**
 * Executes [request] on [io] and hands the response to [onResponse] (closed
 * afterwards). A blocked socket read ignores coroutine cancellation, so
 * cancellation cancels the OkHttp call — closing the socket — and a cancelled
 * download stops at once instead of finishing in the background.
 */
internal suspend fun <T> OkHttpClient.executeCancellable(
    request: Request,
    io: CoroutineDispatcher,
    onResponse: (Response) -> T,
): T = coroutineScope {
    val call = newCall(request)
    val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            call.cancel()
        }
    }
    try {
        withContext(io) { call.execute().use(onResponse) }
    } finally {
        canceller.cancel()
    }
}

private sealed interface Attempt<out T> {
    data class Done<T>(val value: T) : Attempt<T>
    data class Throttled(val retryAfterMs: Long?) : Attempt<Nothing>
}

/** [executeCancellable], waiting out 429 responses as Retry-After asks. @throws RateLimitedException */
internal suspend fun <T> OkHttpClient.executeHonoringRetryAfter(
    request: Request,
    policy: RetryAfterPolicy,
    io: CoroutineDispatcher,
    onResponse: (Response) -> T,
): T {
    var attempt = 1
    while (true) {
        val result: Attempt<T> = executeCancellable(request, io) { response ->
            if (response.code == 429) {
                Attempt.Throttled(UpdateHttp.retryAfterMillis(response.header("Retry-After"), System.currentTimeMillis()))
            } else {
                Attempt.Done(onResponse(response))
            }
        }
        when (result) {
            is Attempt.Done -> return result.value
            is Attempt.Throttled -> {
                val wait = result.retryAfterMs ?: (policy.defaultWaitMs * attempt)
                if (attempt >= policy.maxAttempts || wait > policy.maxWaitMs) {
                    throw RateLimitedException(result.retryAfterMs)
                }
                policy.sleep(wait)
                attempt++
            }
        }
    }
}
