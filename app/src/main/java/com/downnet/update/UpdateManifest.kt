package com.downnet.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

/**
 * The manifest CI publishes beside every APK (schema 1, written by
 * `.github/scripts/make-manifest.py`). Only what the updater acts on is
 * required — the version code and the APK's URL and checksum; everything
 * else is display data. Unknown keys are ignored so a newer CI can add
 * fields without breaking copies already installed.
 */
@Serializable
data class UpdateManifest(
    val schema: Int = 1,
    val channel: String? = null,
    val versionName: String = "",
    val versionCode: Long,
    val minSdk: Int = 1,
    val apk: Apk,
    val signerSha256: String? = null,
    val commit: String? = null,
    val publishedAt: String? = null,
    val releaseUrl: String? = null,
    val changelog: String = "",
) {
    @Serializable
    data class Apk(
        val name: String? = null,
        val url: String,
        val size: Long? = null,
        val sha256: String,
    )

    /** Old or hand-written manifests may lack a name; the code still identifies the build. */
    val displayVersion: String get() = versionName.ifBlank { versionCode.toString() }

    val sizeBytes: Long? get() = apk.size?.takeIf { it > 0 }

    val publishedAtMillis: Long?
        get() = publishedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

    val shortCommit: String? get() = commit?.takeIf { it.isNotBlank() }?.take(7)

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
        }
        private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")

        /**
         * Parses and validates [text]. Everything needed to verify the
         * download is checked here, so a manifest that could not be verified
         * later is never offered in the first place.
         *
         * @throws InvalidManifestException when the text is not a usable manifest.
         */
        fun parse(text: String): UpdateManifest {
            val raw = try {
                json.decodeFromString(serializer(), text)
            } catch (e: IllegalArgumentException) {
                // SerializationException is an IllegalArgumentException.
                throw InvalidManifestException(e.message ?: "malformed manifest", e)
            }
            if (raw.versionCode <= 0) throw InvalidManifestException("versionCode ${raw.versionCode}")
            if (raw.apk.url.toHttpUrlOrNull() == null) throw InvalidManifestException("apk.url is not an http(s) URL")
            if (!SHA256_HEX.matches(raw.apk.sha256)) throw InvalidManifestException("apk.sha256 is not a SHA-256 digest")
            return raw.copy(
                channel = raw.channel?.trim()?.lowercase()?.ifEmpty { null },
                versionName = raw.versionName.trim(),
                minSdk = raw.minSdk.coerceAtLeast(1),
                apk = raw.apk.copy(sha256 = raw.apk.sha256.lowercase()),
                signerSha256 = raw.signerSha256?.lowercase()?.replace(":", "")?.ifBlank { null },
                changelog = raw.changelog.trim(),
            )
        }

        /** Round-trips through [parse]; used to persist a release across process death. */
        fun encode(manifest: UpdateManifest): String = json.encodeToString(serializer(), manifest)
    }
}

class InvalidManifestException(message: String, cause: Throwable? = null) : Exception(message, cause)
