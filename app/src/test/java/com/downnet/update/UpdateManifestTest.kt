package com.downnet.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class UpdateManifestTest {

    // Verbatim shape of the live dev manifest (make-manifest.py, schema 1).
    private val live = """
        {
          "schema": 1,
          "channel": "dev",
          "versionName": "0.2.0-dev.19",
          "versionCode": 19,
          "minSdk": 29,
          "apk": {
            "name": "downnet-dev-19.apk",
            "url": "https://github.com/awokeBIPRO/DownNet/releases/download/dev/downnet-dev-19.apk",
            "size": 74809318,
            "sha256": "E67ADBFF6EA0AFDC7F276F378E856C6CF57305B56C795304840FCEF138D434AA"
          },
          "signerSha256": "C4:64:B4:3C",
          "commit": "ec45587599d2f18fcb54599d3f411f9b47b9f0ae",
          "publishedAt": "2026-12-01T11:27:38Z",
          "releaseUrl": "https://github.com/awokeBIPRO/DownNet/releases/tag/dev",
          "changelog": "- refactor: section markers in shared files for parallel module work\n"
        }
    """.trimIndent()

    @Test
    fun `parses the published schema and normalizes it`() {
        val m = UpdateManifest.parse(live)
        assertEquals("dev", m.channel)
        assertEquals(19L, m.versionCode)
        assertEquals("0.2.0-dev.19", m.displayVersion)
        assertEquals(29, m.minSdk)
        assertEquals(74_809_318L, m.sizeBytes)
        assertEquals("e67adbff6ea0afdc7f276f378e856c6cf57305b56c795304840fcef138d434aa", m.apk.sha256)
        assertEquals("c464b43c", m.signerSha256)
        assertEquals("ec45587", m.shortCommit)
        assertEquals(1_796_124_458_000L, m.publishedAtMillis)
        assertEquals("- refactor: section markers in shared files for parallel module work", m.changelog)
    }

    @Test
    fun `unknown keys are ignored`() {
        val withExtras = live.replace(
            "\"schema\": 1,",
            "\"schema\": 2, \"extractor\": {\"url\": \"https://x\", \"sha256\": \"ab\"}, \"rollout\": 0.5,",
        )
        assertEquals(19L, UpdateManifest.parse(withExtras).versionCode)
    }

    @Test
    fun `optional fields may be missing`() {
        val minimal = """
            {"versionCode": 7, "apk": {"url": "https://example.com/a.apk",
             "sha256": "${"a".repeat(64)}"}}
        """.trimIndent()
        val m = UpdateManifest.parse(minimal)
        assertEquals(7L, m.versionCode)
        assertEquals("7", m.displayVersion)
        assertNull(m.channel)
        assertNull(m.sizeBytes)
        assertNull(m.publishedAtMillis)
        assertNull(m.shortCommit)
        assertEquals("", m.changelog)
        assertEquals(1, m.minSdk)
    }

    @Test
    fun `a manifest that could not be verified is rejected`() {
        val sha = "a".repeat(64)
        listOf(
            "not json",
            """{"apk": {"url": "https://e.com/a.apk", "sha256": "$sha"}}""",
            """{"versionCode": 0, "apk": {"url": "https://e.com/a.apk", "sha256": "$sha"}}""",
            """{"versionCode": 3, "apk": {"url": "ftp://e.com/a.apk", "sha256": "$sha"}}""",
            """{"versionCode": 3, "apk": {"url": "https://e.com/a.apk", "sha256": "abc"}}""",
            """{"versionCode": 3}""",
        ).forEach { text ->
            assertThrows(text, InvalidManifestException::class.java) { UpdateManifest.parse(text) }
        }
    }

    @Test
    fun `encode round-trips through parse`() {
        val m = UpdateManifest.parse(live)
        assertEquals(m, UpdateManifest.parse(UpdateManifest.encode(m)))
    }
}
