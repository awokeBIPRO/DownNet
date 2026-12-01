package com.downnet.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {

    private fun release(code: Long, minSdk: Int = 29) = UpdateManifest(
        versionCode = code,
        minSdk = minSdk,
        apk = UpdateManifest.Apk(url = "https://example.com/a.apk", sha256 = "a".repeat(64)),
    )

    @Test
    fun `only a strictly newer versionCode is offered`() {
        assertTrue(UpdatePolicy.isOffered(release(20), installedVersionCode = 19, sdkInt = 34))
        assertFalse(UpdatePolicy.isOffered(release(19), installedVersionCode = 19, sdkInt = 34))
        assertFalse(UpdatePolicy.isOffered(release(18), installedVersionCode = 19, sdkInt = 34))
    }

    @Test
    fun `a release needing a newer Android is not offered`() {
        assertFalse(UpdatePolicy.isOffered(release(20, minSdk = 35), installedVersionCode = 19, sdkInt = 34))
        assertTrue(UpdatePolicy.isOffered(release(20, minSdk = 34), installedVersionCode = 19, sdkInt = 34))
    }

    @Test
    fun `semver-derived stable codes compare numerically`() {
        // app/build.gradle.kts: major * 1_000_000 + minor * 1_000 + patch
        assertTrue(UpdatePolicy.isOffered(release(1_000_000), installedVersionCode = 999_999, sdkInt = 34))
        assertTrue(UpdatePolicy.isOffered(release(2_010_000), installedVersionCode = 2_009_999, sdkInt = 34))
    }

    @Test
    fun `a skip covers that build and older ones, never newer`() {
        assertTrue(UpdatePolicy.isSkipped(release(20), skippedVersionCode = 20))
        assertTrue(UpdatePolicy.isSkipped(release(19), skippedVersionCode = 20))
        assertFalse(UpdatePolicy.isSkipped(release(21), skippedVersionCode = 20))
        assertFalse(UpdatePolicy.isSkipped(release(21), skippedVersionCode = null))
    }

    @Test
    fun `foreground checks are throttled`() {
        val sixHours = UpdatePolicy.FOREGROUND_INTERVAL_MS
        assertTrue(UpdatePolicy.isDue(lastCheckAt = 0, now = 1_000, interval = sixHours))
        assertFalse(UpdatePolicy.isDue(lastCheckAt = 10_000, now = 10_000 + sixHours - 1, interval = sixHours))
        assertTrue(UpdatePolicy.isDue(lastCheckAt = 10_000, now = 10_000 + sixHours, interval = sixHours))
        // Clock set back: check rather than stay silent until the clock catches up.
        assertTrue(UpdatePolicy.isDue(lastCheckAt = 50_000, now = 40_000, interval = sixHours))
    }

    @Test
    fun `retry-after accepts seconds and HTTP dates`() {
        val now = 1_796_124_458_000L // Tue, 01 Dec 2026 11:27:38 GMT
        assertEquals(120_000L, UpdateHttp.retryAfterMillis("120", now))
        assertEquals(30_000L, UpdateHttp.retryAfterMillis("Tue, 01 Dec 2026 11:28:08 GMT", now))
        assertEquals(0L, UpdateHttp.retryAfterMillis("Tue, 01 Dec 2026 11:00:00 GMT", now))
        assertNull(UpdateHttp.retryAfterMillis(null, now))
        assertNull(UpdateHttp.retryAfterMillis("soon", now))
    }
}
