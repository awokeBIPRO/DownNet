package com.downnet.update

import com.downnet.update.UpdateFailure.Kind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** What the repository needs from the device, behind an interface so the state machine runs on the JVM. */
interface UpdateEnvironment {
    val channel: String
    val sdkInt: Int

    /** From PackageInfo, not BuildConfig: what is actually installed is what an update must beat. */
    fun installedVersionCode(): Long
    fun isNetworkMetered(): Boolean
    fun canRequestPackageInstalls(): Boolean
}

fun interface ApkInstaller {
    suspend fun install(apk: File): InstallOutcome
}

/**
 * Single source of truth for self-updates: one [state] every surface (banner,
 * update screen, background worker) reads, so all of them talk about the same
 * release. Structure follows morphe-manager's ManagerUpdateRepository:
 * simultaneous checks share one request through a [Mutex] + shared
 * [Deferred], a result younger than [UpdatePolicy.RESULT_REUSE_MS] is reused,
 * and work runs in the repository's own scope so a download keeps going when
 * the screen that started it goes away.
 */
class UpdateRepository(
    private val env: UpdateEnvironment,
    private val source: ManifestSource,
    private val fetcher: ApkFetcher,
    private val verifier: ApkVerifier,
    private val installer: ApkInstaller,
    private val store: UpdateStore,
    private val stagingDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    // One lane for every state transition, so transitions never race each
    // other; long work suspends on [io] instead of holding the lane.
    private val scope = CoroutineScope(SupervisorJob() + dispatcher.limitedParallelism(1))

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val checkMutex = Mutex()
    private var inFlight: Deferred<CheckOutcome>? = null
    private var lastOutcome: CheckOutcome? = null
    private var lastResolvedAt = 0L

    private var transfer: Job? = null
    private var verified: VerifiedApk? = null

    private class VerifiedApk(val file: File, val versionCode: Long)

    // Process start: nothing can be mid-download yet, so the whole staging
    // directory goes; then the state a previous process left behind returns.
    private val startup: Job = scope.launch {
        withContext(io) {
            stagingDir.deleteRecursively()
            stagingDir.mkdirs()
        }
        restore()
    }

    /** Checks now (sharing an in-flight or fresh result) and returns what it resolved to. */
    suspend fun check(): CheckOutcome {
        val pending = checkMutex.withLock {
            val last = lastOutcome
            if (last != null && clock() - lastResolvedAt in 0 until UpdatePolicy.RESULT_REUSE_MS) return last
            inFlight ?: scope.async {
                var outcome: CheckOutcome? = null
                try {
                    fetch().also { outcome = it }
                } finally {
                    checkMutex.withLock {
                        inFlight = null
                        // A failure is never reused: "Try again" must really try again.
                        outcome?.takeIf { it !is CheckOutcome.Failed }?.let {
                            lastOutcome = it
                            lastResolvedAt = clock()
                        }
                    }
                }
            }.also { inFlight = it }
        }
        return pending.await()
    }

    /** Fire-and-forget [check] for UI events; the result lands in [state]. */
    fun refresh() {
        scope.launch { check() }
    }

    /** The foreground check: runs only when the last one is older than [interval]. */
    fun checkIfDue(interval: Long = UpdatePolicy.FOREGROUND_INTERVAL_MS) {
        scope.launch {
            startup.join()
            if (UpdatePolicy.isDue(store.lastCheckAt, clock(), interval)) check()
        }
    }

    /**
     * The primary action for every release state: download, verify and
     * install — or just install when a verified APK is already staged.
     * Missing install permission and metered networks pause the flow in a
     * state the UI answers ([UpdateState.NeedsInstallPermission],
     * [UpdateState.Available.confirmMetered]).
     */
    fun startUpdate(allowMetered: Boolean = false) {
        scope.launch {
            startup.join()
            val current = _state.value as? UpdateState.WithRelease ?: return@launch
            if (transfer?.isActive == true) return@launch
            val release = current.release
            if (!env.canRequestPackageInstalls()) {
                awaitPermission(release)
                return@launch
            }
            val staged = verified?.takeIf { it.versionCode == release.versionCode && it.file.isFile }
            if (staged == null && !allowMetered && env.isNetworkMetered()) {
                _state.value = UpdateState.Available(release, isSkipped(release), confirmMetered = true)
                return@launch
            }
            transfer = scope.launch {
                try {
                    if (staged != null) install(release, staged.file) else downloadAndInstall(release)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _state.value = UpdateState.InstallFailed(
                        release,
                        UpdateFailure(Kind.UNEXPECTED, e.message ?: e.javaClass.simpleName),
                    )
                }
            }
        }
    }

    /** Stops a running download; the partial file is deleted and the release offered again. */
    fun cancelDownload() {
        scope.launch {
            val downloading = _state.value as? UpdateState.Downloading ?: return@launch
            transfer?.cancelAndJoin()
            _state.value = UpdateState.Available(downloading.release, isSkipped(downloading.release))
        }
    }

    fun skipRelease() {
        scope.launch {
            val release = when (val current = _state.value) {
                is UpdateState.Available -> current.release
                is UpdateState.InstallFailed -> current.release
                else -> return@launch
            }
            store.skippedVersionCode = release.versionCode
            _state.value = UpdateState.Available(release, skipped = true)
        }
    }

    fun dismissMeteredWarning() {
        scope.launch {
            val current = _state.value as? UpdateState.Available ?: return@launch
            _state.value = current.copy(confirmMetered = false)
        }
    }

    /** The user declined to open settings; the release stays offered. */
    fun dismissPermissionRequest() {
        scope.launch {
            val waiting = _state.value as? UpdateState.NeedsInstallPermission ?: return@launch
            store.pendingPermission = null
            _state.value = UpdateState.Available(waiting.release, isSkipped(waiting.release))
        }
    }

    /**
     * Called whenever a DownNet screen resumes: if an install was waiting for
     * "Install unknown apps" and the grant is now there, it continues by
     * itself (MicroG's resume-on-return pattern).
     */
    fun onAppForeground() {
        scope.launch {
            startup.join()
            val waiting = _state.value as? UpdateState.NeedsInstallPermission ?: return@launch
            if (!env.canRequestPackageInstalls()) return@launch
            store.pendingPermission = null
            _state.value = UpdateState.Available(waiting.release, isSkipped(waiting.release))
            startUpdate()
        }
    }

    private suspend fun fetch(): CheckOutcome {
        startup.join()
        val before = _state.value
        if (!before.isBusy && before !is UpdateState.WithRelease) _state.value = UpdateState.Checking
        val outcome = try {
            when (val result = source.fetch()) {
                ManifestFetch.NotFound -> CheckOutcome.NoReleases
                is ManifestFetch.Failed -> CheckOutcome.Failed(result.failure)
                is ManifestFetch.Found -> evaluate(result.manifest)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CheckOutcome.Failed(UpdateFailure(Kind.UNEXPECTED, e.message ?: e.javaClass.simpleName))
        }
        record(outcome)
        publish(outcome)
        return outcome
    }

    private fun evaluate(manifest: UpdateManifest): CheckOutcome {
        // Each channel only ever updates itself; a stable feed must never reach a dev build.
        if (manifest.channel != null && manifest.channel != env.channel) {
            return CheckOutcome.Failed(UpdateFailure(Kind.BAD_MANIFEST, "manifest is for the ${manifest.channel} channel"))
        }
        return if (UpdatePolicy.isOffered(manifest, env.installedVersionCode(), env.sdkInt)) {
            CheckOutcome.UpdateAvailable(manifest, isSkipped(manifest))
        } else {
            CheckOutcome.UpToDate(clock())
        }
    }

    private fun record(outcome: CheckOutcome) {
        when (outcome) {
            is CheckOutcome.UpdateAvailable -> {
                store.cachedRelease = outcome.release
                store.lastCheckAt = clock()
            }
            is CheckOutcome.UpToDate, CheckOutcome.NoReleases -> {
                store.cachedRelease = null
                store.lastCheckAt = clock()
            }
            is CheckOutcome.Failed -> Unit
        }
    }

    private fun publish(outcome: CheckOutcome) {
        val current = _state.value
        if (current.isBusy) return
        _state.value = when (outcome) {
            is CheckOutcome.UpdateAvailable -> when {
                current is UpdateState.Available && current.release.versionCode == outcome.release.versionCode ->
                    current.copy(release = outcome.release, skipped = outcome.skipped)
                // Keep a failure for this same release on screen until the user retries.
                current is UpdateState.InstallFailed && current.release.versionCode == outcome.release.versionCode -> current
                else -> UpdateState.Available(outcome.release, outcome.skipped)
            }
            is CheckOutcome.UpToDate -> UpdateState.UpToDate(outcome.checkedAt)
            CheckOutcome.NoReleases -> UpdateState.NoReleases
            // A failed re-check says nothing new about a release already known.
            is CheckOutcome.Failed -> if (current is UpdateState.WithRelease) current else UpdateState.Failed(outcome.failure)
        }
    }

    private suspend fun downloadAndInstall(release: UpdateManifest) {
        verified = null
        val target = File(stagingDir, "downnet-${release.versionCode}.apk")
        _state.value = UpdateState.Downloading(release, 0, release.sizeBytes)
        try {
            fetcher.download(release.apk.url, target, release.sizeBytes) { progress ->
                _state.update { s ->
                    if (s is UpdateState.Downloading && s.release.versionCode == release.versionCode) {
                        s.copy(bytes = progress.bytes, total = progress.total ?: s.total)
                    } else {
                        s
                    }
                }
            }
        } catch (e: DownloadException) {
            _state.value = UpdateState.InstallFailed(release, e.failure)
            return
        }

        _state.value = UpdateState.Verifying(release)
        val problem = verifier.verify(target, release)
        if (problem != null) {
            withContext(io) { target.delete() }
            _state.value = UpdateState.InstallFailed(release, problem)
            return
        }
        verified = VerifiedApk(target, release.versionCode)
        install(release, target)
    }

    private suspend fun install(release: UpdateManifest, apk: File) {
        // The grant can be revoked between download and install.
        if (!env.canRequestPackageInstalls()) {
            awaitPermission(release)
            return
        }
        _state.value = UpdateState.Installing(release)
        // Written before the session commits: a successful self-update kills
        // this process, and the new version reads this to show what's new.
        store.installingRelease = release
        val outcome = installer.install(apk)
        if (outcome !is InstallOutcome.Success) store.installingRelease = null
        _state.value = when (outcome) {
            InstallOutcome.Success -> {
                verified = null
                UpdateState.UpToDate(clock())
            }
            InstallOutcome.Cancelled -> UpdateState.ReadyToInstall(release)
            is InstallOutcome.Failed -> UpdateState.InstallFailed(release, outcome.failure)
        }
    }

    private fun awaitPermission(release: UpdateManifest) {
        store.pendingPermission = release
        _state.value = UpdateState.NeedsInstallPermission(release)
    }

    private fun restore() {
        val installed = env.installedVersionCode()
        store.pendingPermission?.let { pending ->
            if (UpdatePolicy.isOffered(pending, installed, env.sdkInt)) {
                _state.value = UpdateState.NeedsInstallPermission(pending)
                return
            }
            store.pendingPermission = null
        }
        store.cachedRelease?.let { cached ->
            if (UpdatePolicy.isOffered(cached, installed, env.sdkInt)) {
                _state.value = UpdateState.Available(cached, isSkipped(cached))
            } else {
                store.cachedRelease = null
            }
        }
    }

    private fun isSkipped(release: UpdateManifest): Boolean =
        UpdatePolicy.isSkipped(release, store.skippedVersionCode)
}
