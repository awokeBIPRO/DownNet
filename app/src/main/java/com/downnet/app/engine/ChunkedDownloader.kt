package com.downnet.app.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

class ChunkedDownloader(
    private val client: OkHttpClient = defaultClient()
) {
    suspend fun download(
        url: String,
        targetFile: File,
        headers: Map<String, String> = emptyMap(),
        connections: Int = 4,
        onProgress: suspend (DownloadProgress) -> Unit
    ) = withContext(Dispatchers.IO) {
        targetFile.parentFile?.mkdirs()

        val probe = probeServer(url, headers)
        val totalBytes = probe.contentLength
        val canChunk = probe.acceptsRanges && totalBytes >= MIN_CHUNKED_SIZE && connections > 1

        if (canChunk) {
            downloadChunked(url, targetFile, headers, totalBytes, connections, onProgress)
        } else {
            downloadSingleStream(url, targetFile, headers, totalBytes, onProgress)
        }
    }

    private data class ProbeResult(val contentLength: Long, val acceptsRanges: Boolean)

    private fun probeServer(url: String, headers: Map<String, String>): ProbeResult {
        val reqBuilder = Request.Builder().url(url).head()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        return runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val ranges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                ProbeResult(len, ranges)
            }
        }.getOrDefault(ProbeResult(-1L, false))
    }

    private suspend fun downloadChunked(
        url: String,
        targetFile: File,
        headers: Map<String, String>,
        totalBytes: Long,
        connections: Int,
        onProgress: suspend (DownloadProgress) -> Unit
    ) = coroutineScope {
        RandomAccessFile(targetFile, "rw").use { it.setLength(totalBytes) }

        val downloaded = AtomicLong(0L)
        val startTime = System.currentTimeMillis()
        val lastReportTime = AtomicLong(0L)
        val chunkSize = totalBytes / connections

        val jobs = (0 until connections).map { index ->
            val start = index * chunkSize
            val end = if (index == connections - 1) totalBytes - 1 else (start + chunkSize - 1)
            async(Dispatchers.IO) {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=$start-$end")
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }

                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code} on chunk $index")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty body on chunk $index")
                    RandomAccessFile(targetFile, "rw").use { raf ->
                        raf.seek(start)
                        val buffer = ByteArray(64 * 1024)
                        val input = body.byteStream()
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            raf.write(buffer, 0, read)
                            val totalRead = downloaded.addAndGet(read.toLong())
                            val now = System.currentTimeMillis()
                            val prev = lastReportTime.get()
                            if (now - prev >= 250L && lastReportTime.compareAndSet(prev, now)) {
                                val elapsedSec = ((now - startTime).coerceAtLeast(1L)) / 1000.0
                                val speed = (totalRead / elapsedSec).toLong()
                                val eta = if (speed > 0L) ((totalBytes - totalRead).coerceAtLeast(0L) / speed) else 0L
                                onProgress(DownloadProgress(totalRead, totalBytes, speed, eta))
                            }
                        }
                    }
                }
            }
        }
        jobs.awaitAll()
        onProgress(DownloadProgress(totalBytes, totalBytes, 0L, 0L))
    }

    private suspend fun downloadSingleStream(
        url: String,
        targetFile: File,
        headers: Map<String, String>,
        knownTotal: Long,
        onProgress: suspend (DownloadProgress) -> Unit
    ) {
        val reqBuilder = Request.Builder().url(url)
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} downloading media")
            }
            val body = resp.body ?: throw IllegalStateException("Empty response body")
            val totalBytes = body.contentLength().takeIf { it > 0L } ?: knownTotal
            val startTime = System.currentTimeMillis()
            var lastReport = 0L
            var downloaded = 0L

            targetFile.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                val input = body.byteStream()
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 250L) {
                        lastReport = now
                        val elapsedSec = ((now - startTime).coerceAtLeast(1L)) / 1000.0
                        val speed = (downloaded / elapsedSec).toLong()
                        val eta = if (speed > 0L && totalBytes > 0L) ((totalBytes - downloaded).coerceAtLeast(0L) / speed) else 0L
                        onProgress(DownloadProgress(downloaded, totalBytes.coerceAtLeast(0L), speed, eta))
                    }
                }
            }
            onProgress(DownloadProgress(downloaded, totalBytes.coerceAtLeast(downloaded), 0L, 0L))
        }
    }

    companion object {
        private const val MIN_CHUNKED_SIZE = 2L * 1024L * 1024L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
