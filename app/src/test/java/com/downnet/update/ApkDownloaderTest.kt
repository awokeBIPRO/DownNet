package com.downnet.update

import com.downnet.update.UpdateFailure.Kind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class ApkDownloaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val waits = mutableListOf<Long>()
    private val downloader = ApkDownloader(
        OkHttpClient(),
        userAgent = "DownNet-test",
        retry = RetryAfterPolicy(sleep = { waits += it }),
    )

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    private val body = ByteArray(300_000) { (it % 251).toByte() }
    private val url get() = server.url("/downnet-20.apk").toString()
    private fun target() = File(tmp.root, "updater/downnet-20.apk")
    private fun partOf(target: File) = File(target.path + ".part")

    private fun download(expectedSize: Long? = body.size.toLong(), onProgress: (DownloadProgress) -> Unit = {}): File {
        val target = target()
        runBlocking { downloader.download(url, target, expectedSize, onProgress) }
        return target
    }

    private fun failureOf(expectedSize: Long? = body.size.toLong()): UpdateFailure {
        try {
            download(expectedSize)
        } catch (e: DownloadException) {
            assertFalse("target left behind", target().exists())
            assertFalse("partial left behind", partOf(target()).exists())
            return e.failure
        }
        fail("download should have failed")
        throw AssertionError()
    }

    @Test
    fun `streams the body into the target and reports progress`() {
        server.enqueue(MockResponse().setBody(Buffer().write(body)))
        val progress = mutableListOf<DownloadProgress>()
        val target = download { progress += it }
        assertArrayEquals(body, target.readBytes())
        assertFalse(partOf(target).exists())
        assertEquals(DownloadProgress(body.size.toLong(), body.size.toLong()), progress.last())
        assertEquals("DownNet-test", server.takeRequest().getHeader("User-Agent"))
    }

    @Test
    fun `waits out a 429 as Retry-After asks, then succeeds`() {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "2"))
        server.enqueue(MockResponse().setBody(Buffer().write(body)))
        assertArrayEquals(body, download().readBytes())
        assertEquals(listOf(2_000L), waits)
    }

    @Test
    fun `a Retry-After beyond the cap fails as rate limited without waiting`() {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "3600"))
        assertEquals(Kind.RATE_LIMITED, failureOf().kind)
        assertEquals(emptyList<Long>(), waits)
    }

    @Test
    fun `http errors fail and leave nothing behind`() {
        server.enqueue(MockResponse().setResponseCode(404))
        val failure = failureOf()
        assertEquals(Kind.SERVER, failure.kind)
        assertEquals("HTTP 404", failure.detail)
    }

    @Test
    fun `a dropped connection fails as a network error`() {
        server.enqueue(
            MockResponse().setBody(Buffer().write(body)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )
        assertEquals(Kind.NETWORK, failureOf().kind)
    }

    @Test
    fun `a body shorter than the manifest size is rejected`() {
        server.enqueue(MockResponse().setBody(Buffer().write(body)))
        assertEquals(Kind.DOWNLOAD_INCOMPLETE, failureOf(expectedSize = body.size + 1L).kind)
    }

    @Test
    fun `cancelling stops the transfer and deletes the partial`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(Buffer().write(ByteArray(2_000_000))).throttleBody(32_768, 100, TimeUnit.MILLISECONDS),
        )
        val target = target()
        val started = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            downloader.download(url, target, null) { if (it.bytes > 0) started.complete(Unit) }
        }
        started.await()
        job.cancelAndJoin()
        assertFalse(target.exists())
        assertFalse(partOf(target).exists())
    }
}
