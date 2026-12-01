package com.downnet.update

import com.downnet.update.UpdateFailure.Kind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

data class DownloadProgress(val bytes: Long, val total: Long?)

fun interface ApkFetcher {
    /**
     * Downloads [url] into [target]. On any failure — cancellation included —
     * nothing is left at [target] or beside it.
     *
     * @throws DownloadException with a user-meaningful [UpdateFailure].
     */
    suspend fun download(url: String, target: File, expectedSize: Long?, onProgress: (DownloadProgress) -> Unit)
}

class DownloadException(val failure: UpdateFailure, cause: Throwable? = null) :
    Exception(failure.detail ?: failure.kind.name, cause)

/**
 * Single-connection APK download (morphe-manager's `streamTo`, without the
 * parallel-chunk machinery an ~75 MB file doesn't need). Bytes go to a
 * `.part` file that only becomes [target] once complete, so a crash
 * mid-download never leaves something that looks installable.
 */
class ApkDownloader(
    private val client: OkHttpClient,
    private val userAgent: String,
    private val retry: RetryAfterPolicy = RetryAfterPolicy(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ApkFetcher {

    override suspend fun download(
        url: String,
        target: File,
        expectedSize: Long?,
        onProgress: (DownloadProgress) -> Unit,
    ) {
        val dir = target.absoluteFile.parentFile ?: throw DownloadException(UpdateFailure(Kind.STORAGE, "no staging directory"))
        val part = File(dir, target.name + ".part")
        try {
            if (!dir.isDirectory && !dir.mkdirs()) {
                throw DownloadException(UpdateFailure(Kind.STORAGE, "cannot create ${dir.name}"))
            }
            part.delete()
            target.delete()
            // usableSpace is 0 when the platform can't tell; only a real shortfall blocks.
            val free = dir.usableSpace
            if (expectedSize != null && free > 0 && free < expectedSize + FREE_SPACE_MARGIN) {
                throw DownloadException(UpdateFailure(Kind.STORAGE))
            }
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "*/*")
                .build()
            client.executeHonoringRetryAfter(request, retry, io) { response ->
                if (!response.isSuccessful) {
                    throw DownloadException(UpdateFailure(Kind.SERVER, "HTTP ${response.code}"))
                }
                val body = response.body ?: throw DownloadException(UpdateFailure(Kind.SERVER, "empty response"))
                val total = body.contentLength().takeIf { it > 0 } ?: expectedSize
                write(body, part, total, onProgress)
            }
            val size = part.length()
            if (expectedSize != null && size != expectedSize) {
                throw DownloadException(UpdateFailure(Kind.DOWNLOAD_INCOMPLETE, "$size of $expectedSize bytes"))
            }
            if (!part.renameTo(target)) {
                throw DownloadException(UpdateFailure(Kind.STORAGE, "could not stage the download"))
            }
        } catch (e: Throwable) {
            part.delete()
            target.delete()
            throw when (e) {
                is CancellationException, is DownloadException -> e
                is RateLimitedException -> DownloadException(UpdateFailure(Kind.RATE_LIMITED), e)
                is IOException -> {
                    // Cancelling closes the socket, which surfaces here as an IOException.
                    currentCoroutineContext().ensureActive()
                    DownloadException(UpdateFailure(Kind.NETWORK, e.message ?: e.javaClass.simpleName), e)
                }
                else -> e
            }
        }
    }

    private fun write(body: ResponseBody, part: File, total: Long?, onProgress: (DownloadProgress) -> Unit) {
        var done = 0L
        var lastEmit = System.nanoTime()
        onProgress(DownloadProgress(0, total))
        body.byteStream().use { input ->
            FileOutputStream(part).use { out ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    done += read
                    val now = System.nanoTime()
                    if (now - lastEmit >= PROGRESS_INTERVAL_NS) {
                        lastEmit = now
                        onProgress(DownloadProgress(done, total))
                    }
                }
                // Hashed and handed to the installer next: make sure it's really on disk.
                out.fd.sync()
            }
        }
        onProgress(DownloadProgress(done, total))
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
        const val PROGRESS_INTERVAL_NS = 200_000_000L
        /** PackageInstaller copies the APK into its session, so the install needs about as much again. */
        const val FREE_SPACE_MARGIN = 16L * 1024 * 1024
    }
}
