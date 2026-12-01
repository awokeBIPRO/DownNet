package com.downnet.update

import com.downnet.update.UpdateFailure.Kind
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HttpManifestSourceTest {

    private val server = MockWebServer()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    private fun fetch(): ManifestFetch = runBlocking {
        HttpManifestSource(
            OkHttpClient(),
            server.url("/downnet-dev.json").toString(),
            userAgent = "DownNet-test",
            retry = RetryAfterPolicy(sleep = {}),
        ).fetch()
    }

    private val manifest = """
        {"channel": "dev", "versionName": "0.2.0-dev.20", "versionCode": 20,
         "apk": {"url": "https://example.com/downnet-dev-20.apk", "size": 10, "sha256": "${"b".repeat(64)}"},
         "futureField": [1, 2, 3]}
    """.trimIndent()

    @Test
    fun `a published manifest is found, fetched without caches`() {
        server.enqueue(MockResponse().setBody(manifest))
        val result = fetch()
        assertTrue(result is ManifestFetch.Found)
        assertEquals(20L, (result as ManifestFetch.Found).manifest.versionCode)
        val request = server.takeRequest()
        assertEquals("no-cache", request.getHeader("Cache-Control"))
        assertEquals("DownNet-test", request.getHeader("User-Agent"))
    }

    @Test
    fun `404 means nothing is published yet, not a failure`() {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(ManifestFetch.NotFound, fetch())
    }

    @Test
    fun `server errors and garbage are failures`() {
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(Kind.SERVER, (fetch() as ManifestFetch.Failed).failure.kind)

        server.enqueue(MockResponse().setBody("<html>rate limit page</html>"))
        assertEquals(Kind.BAD_MANIFEST, (fetch() as ManifestFetch.Failed).failure.kind)
    }

    @Test
    fun `an unreachable host is a network failure`() {
        server.shutdown()
        assertEquals(Kind.NETWORK, (fetch() as ManifestFetch.Failed).failure.kind)
    }

    @Test
    fun `persistent 429 ends as rate limited`() {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "1")) }
        assertEquals(Kind.RATE_LIMITED, (fetch() as ManifestFetch.Failed).failure.kind)
        assertEquals(3, server.requestCount)
    }
}
