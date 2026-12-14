package com.downnet.app.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.downnet.app.BuildConfig
import com.downnet.app.data.prefs.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val version: String,
    val tagName: String,
    val releaseName: String,
    val changelog: String,
    val releaseUrl: String,
    val apkUrl: String?,
    val apkSizeBytes: Long,
    val isPrerelease: Boolean
)

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(val progress: Float, val downloadedBytes: Long, val totalBytes: Long) : UpdateDownloadState
    data class ReadyToInstall(val apkFile: File) : UpdateDownloadState
    data class NeedsPermission(val apkFile: File) : UpdateDownloadState
    data class Failed(val message: String) : UpdateDownloadState
}

@Serializable
private data class GhRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GhAsset> = emptyList()
)

@Serializable
private data class GhAsset(
    val name: String = "",
    val size: Long = 0L,
    val state: String = "uploaded",
    @SerialName("browser_download_url") val downloadUrl: String = ""
)

object AppUpdater {
    private val json = Json { ignoreUnknownKeys = true }
    private val checkMutex = Mutex()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _availableUpdate = MutableStateFlow<UpdateInfo?>(null)
    val availableUpdate: StateFlow<UpdateInfo?> = _availableUpdate.asStateFlow()

    private val _downloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val downloadState: StateFlow<UpdateDownloadState> = _downloadState.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    @Volatile
    private var downloadCancelled = false

    fun clearCache(context: Context) {
        val dir = File(context.cacheDir, "updates")
        if (dir.exists()) {
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
        if (_downloadState.value is UpdateDownloadState.ReadyToInstall) {
            _downloadState.value = UpdateDownloadState.Idle
        }
    }

    suspend fun checkForUpdate(
        context: Context,
        manual: Boolean = false
    ): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        checkMutex.withLock {
            _isChecking.value = true
            try {
                val store = SettingsStore(context)
                val prefs = store.current()
                val owner = prefs.githubOwner.trim()
                val repo = prefs.githubRepo.trim()

                if (owner.isBlank() || repo.isBlank()) {
                    return@withContext Result.success(null)
                }

                // Cooldown for automatic checks (6 hours)
                val now = System.currentTimeMillis()
                if (!manual && (now - prefs.lastUpdateCheckMs) < 6L * 3600_000L && _availableUpdate.value != null) {
                    return@withContext Result.success(_availableUpdate.value)
                }

                val release = fetchRelease(owner, repo, prefs.includePrereleases)
                    ?: return@withContext Result.success(null)

                store.setLastUpdateCheckMs(now)

                val remoteVersion = normalizeVersion(release.tagName)
                val currentVersion = normalizeVersion(BuildConfig.VERSION_NAME.removeSuffix("-debug"))

                if (!isNewerVersion(remoteVersion, currentVersion)) {
                    _availableUpdate.value = null
                    return@withContext Result.success(null)
                }

                if (!manual && prefs.ignoredUpdateVersion == remoteVersion) {
                    return@withContext Result.success(null)
                }

                val matchedAsset = pickApkAsset(release.assets)
                // Guard against upload race: verify asset URL is reachable
                val verifiedUrl = matchedAsset?.downloadUrl?.takeIf { isReachable(it) }

                val info = UpdateInfo(
                    version = remoteVersion,
                    tagName = release.tagName,
                    releaseName = release.name.ifBlank { "DownNet v$remoteVersion" },
                    changelog = release.body.ifBlank { "Bug fixes and performance improvements." },
                    releaseUrl = release.htmlUrl,
                    apkUrl = verifiedUrl,
                    apkSizeBytes = matchedAsset?.size ?: 0L,
                    isPrerelease = release.prerelease
                )
                _availableUpdate.value = info
                Result.success(info)
            } catch (e: Throwable) {
                Result.failure(e)
            } finally {
                _isChecking.value = false
            }
        }
    }

    suspend fun downloadUpdate(context: Context, info: UpdateInfo) = withContext(Dispatchers.IO) {
        val url = info.apkUrl
        if (url.isNullOrBlank()) {
            _downloadState.value = UpdateDownloadState.Failed("No compatible APK asset found in this release.")
            return@withContext
        }

        downloadCancelled = false
        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetFile = File(updateDir, "downnet-${info.version}.apk")
        if (targetFile.exists()) targetFile.delete()

        _downloadState.value = UpdateDownloadState.Downloading(0f, 0L, info.apkSizeBytes)

        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "DownNet/${BuildConfig.VERSION_NAME}")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Download failed (HTTP ${resp.code})")
                }
                val body = resp.body ?: throw IllegalStateException("Empty APK response")
                val total = body.contentLength().takeIf { it > 0L } ?: info.apkSizeBytes
                var downloaded = 0L
                var lastReport = 0L

                targetFile.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    val input = body.byteStream()
                    while (true) {
                        if (downloadCancelled) {
                            throw InterruptedException("Cancelled by user")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastReport >= 120L) {
                            lastReport = now
                            val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                            _downloadState.value = UpdateDownloadState.Downloading(frac, downloaded, total)
                        }
                    }
                }
            }

            // 1. Validate ZIP/APK magic header (50 4B 03 04)
            if (!hasZipHeader(targetFile)) {
                targetFile.delete()
                _downloadState.value = UpdateDownloadState.Failed("Downloaded file is not a valid APK archive.")
                return@withContext
            }

            // 2. Pre-install signing certificate match check (MicroG-RE pattern)
            val sigError = verifySignatureMatchesInstalled(context, targetFile)
            if (sigError != null) {
                targetFile.delete()
                _downloadState.value = UpdateDownloadState.Failed(sigError)
                return@withContext
            }

            _downloadState.value = UpdateDownloadState.ReadyToInstall(targetFile)
            withContext(Dispatchers.Main) {
                installApk(context, targetFile)
            }
        } catch (_: InterruptedException) {
            targetFile.delete()
            _downloadState.value = UpdateDownloadState.Idle
        } catch (e: Throwable) {
            targetFile.delete()
            _downloadState.value = UpdateDownloadState.Failed(e.message ?: "Download failed")
        }
    }

    fun cancelDownload() {
        downloadCancelled = true
    }

    fun installApk(context: Context, apkFile: File) {
        if (!apkFile.exists()) {
            _downloadState.value = UpdateDownloadState.Failed("APK file missing; please download again.")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            _downloadState.value = UpdateDownloadState.NeedsPermission(apkFile)
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settingsIntent) }
            return
        }

        _downloadState.value = UpdateDownloadState.ReadyToInstall(apkFile)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        }
        runCatching { context.startActivity(installIntent) }
            .onFailure { err ->
                _downloadState.value = UpdateDownloadState.Failed(err.message ?: "Unable to launch package installer")
            }
    }

    /** Called from MainActivity.onResume to auto-continue install after user grants Unknown Sources permission */
    fun resumePendingInstallIfPermitted(context: Context) {
        val state = _downloadState.value
        if (state is UpdateDownloadState.NeedsPermission) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()) {
                installApk(context, state.apkFile)
            }
        }
    }

    fun resetDownloadState() {
        _downloadState.value = UpdateDownloadState.Idle
    }

    suspend fun ignoreVersion(context: Context, version: String) {
        SettingsStore(context).setIgnoredUpdateVersion(version)
        _availableUpdate.value = null
    }

    private fun fetchRelease(owner: String, repo: String, includePrerelease: Boolean): GhRelease? {
        val url = if (includePrerelease) {
            "https://api.github.com/repos/$owner/$repo/releases?per_page=10"
        } else {
            "https://api.github.com/repos/$owner/$repo/releases/latest"
        }
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "DownNet/${BuildConfig.VERSION_NAME}")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                if (resp.code == 404) return null
                throw IllegalStateException("GitHub API error (HTTP ${resp.code})")
            }
            val body = resp.body?.string() ?: return null
            return if (includePrerelease) {
                json.decodeFromString<List<GhRelease>>(body)
                    .firstOrNull { !it.draft && it.assets.any { a -> a.name.endsWith(".apk", ignoreCase = true) } }
            } else {
                json.decodeFromString<GhRelease>(body).takeIf { !it.draft }
            }
        }
    }

    private fun pickApkAsset(assets: List<GhAsset>): GhAsset? {
        val apks = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) &&
                it.state.equals("uploaded", ignoreCase = true)
        }
        if (apks.isEmpty()) return null

        val preferredPrefix = BuildConfig.UPDATE_APK_PREFIX
        val prefixed = apks.filter { it.name.startsWith(preferredPrefix, ignoreCase = true) }.ifEmpty { apks }

        // 1. Prefer exact ABI split match (smaller download!)
        for (abi in Build.SUPPORTED_ABIS) {
            val match = prefixed.firstOrNull { it.name.contains("_$abi", ignoreCase = true) || it.name.contains("-$abi", ignoreCase = true) }
            if (match != null) return match
        }

        // 2. Fallback to universal APK (no ABI tag)
        val knownAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        return prefixed.firstOrNull { asset -> knownAbis.none { abi -> asset.name.contains(abi, ignoreCase = true) } }
            ?: prefixed.first()
    }

    private fun isReachable(url: String): Boolean = runCatching {
        val req = Request.Builder().url(url).head().build()
        client.newCall(req).execute().use { it.isSuccessful || it.code == 405 }
    }.getOrDefault(true)

    private fun hasZipHeader(file: File): Boolean = runCatching {
        if (file.length() < 4) return@runCatching false
        val header = ByteArray(4)
        file.inputStream().use { it.read(header) }
        header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun verifySignatureMatchesInstalled(context: Context, apkFile: File): String? = runCatching {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return null
        // Allow debug-suffixed dev builds to preview release updates without blocking
        if (archiveInfo.packageName != context.packageName) {
            return "APK package (${archiveInfo.packageName}) differs from installed app (${context.packageName})."
        }

        val installedInfo = pm.getPackageInfo(context.packageName, flags)
        val installedHashes = extractCertDigests(installedInfo)
        val archiveHashes = extractCertDigests(archiveInfo)

        if (installedHashes.isNotEmpty() && archiveHashes.isNotEmpty() && installedHashes.intersect(archiveHashes).isEmpty()) {
            return "Signing key mismatch: this release was signed with a different keystore than your installed build."
        }
        null
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun extractCertDigests(pkgInfo: android.content.pm.PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.signingInfo?.apkContentsSigners
        } else {
            pkgInfo.signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    internal fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    internal fun isNewerVersion(remote: String, current: String): Boolean {
        val (rBase, rPre) = splitVersion(remote)
        val (cBase, cPre) = splitVersion(current)

        val maxLen = maxOf(rBase.size, cBase.size)
        for (i in 0 until maxLen) {
            val rv = rBase.getOrElse(i) { 0 }
            val cv = cBase.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }

        // Same base version: stable > pre-release
        if (rPre == null && cPre != null) return true
        if (rPre != null && cPre == null) return false
        if (rPre == null && cPre == null) return false

        val rNum = rPre!!.substringAfterLast('.').toIntOrNull()
        val cNum = cPre!!.substringAfterLast('.').toIntOrNull()
        return if (rNum != null && cNum != null) rNum > cNum else rPre > cPre
    }

    private fun splitVersion(v: String): Pair<List<Int>, String?> {
        val clean = v.substringBefore('+')
        val dashIdx = clean.indexOf('-')
        val baseStr = if (dashIdx >= 0) clean.substring(0, dashIdx) else clean
        val pre = if (dashIdx >= 0) clean.substring(dashIdx + 1) else null
        val nums = baseStr.split('.').map { it.toIntOrNull() ?: 0 }
        return nums to pre
    }
}
