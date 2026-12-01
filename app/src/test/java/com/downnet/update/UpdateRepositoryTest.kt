package com.downnet.update

import com.downnet.update.UpdateFailure.Kind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val apkBytes = "the next DownNet build".toByteArray()
    private val key = "11".repeat(32)

    private fun release(code: Long = 20, sha: String = Sha256.of(apkBytes)) = UpdateManifest(
        channel = "dev",
        versionName = "0.2.0-dev.$code",
        versionCode = code,
        minSdk = 29,
        apk = UpdateManifest.Apk(url = "https://example.com/downnet-dev-$code.apk", size = apkBytes.size.toLong(), sha256 = sha),
        changelog = "- something new",
    )

    private class FakeEnv : UpdateEnvironment {
        override val channel = "dev"
        override val sdkInt = 34
        var installed = 19L
        var metered = false
        var canInstall = true
        override fun installedVersionCode() = installed
        override fun isNetworkMetered() = metered
        override fun canRequestPackageInstalls() = canInstall
    }

    private class FakeSource : ManifestSource {
        var result: ManifestFetch = ManifestFetch.NotFound
        var calls = 0
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun fetch(): ManifestFetch {
            calls++
            gate?.await()
            return result
        }
    }

    private inner class FakeFetcher : ApkFetcher {
        var calls = 0
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun download(url: String, target: File, expectedSize: Long?, onProgress: (DownloadProgress) -> Unit) {
            calls++
            onProgress(DownloadProgress(0, expectedSize))
            gate?.await()
            target.parentFile?.mkdirs()
            target.writeBytes(apkBytes)
            onProgress(DownloadProgress(apkBytes.size.toLong(), expectedSize))
        }
    }

    private class FakeInstaller : ApkInstaller {
        var outcome: InstallOutcome = InstallOutcome.Cancelled
        val installed = mutableListOf<File>()
        override suspend fun install(apk: File): InstallOutcome {
            installed += apk
            return outcome
        }
    }

    private inner class FakeInspector : PackageInspector {
        override fun installed() = PackageSnapshot("com.downnet.debug", env.installed, setOf(key), setOf(key))
        override fun archive(apk: File) = PackageSnapshot("com.downnet.debug", 20, setOf(key), setOf(key))
    }

    private class MemoryStore : UpdateStore {
        override var skippedVersionCode: Long? = null
        override var lastCheckAt: Long = 0
        override var lastNotifiedVersionCode: Long? = null
        override var cachedRelease: UpdateManifest? = null
        override var pendingPermission: UpdateManifest? = null
        override var installingRelease: UpdateManifest? = null
        override var whatsNew: WhatsNew? = null
    }

    private val env = FakeEnv()
    private val source = FakeSource()
    private val fetcher = FakeFetcher()
    private val installer = FakeInstaller()
    private val store = MemoryStore()
    private var now = 1_000_000L

    private fun TestScope.repository(): UpdateRepository {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return UpdateRepository(
            env = env,
            source = source,
            fetcher = fetcher,
            verifier = ApkVerifier(FakeInspector(), dispatcher),
            installer = installer,
            store = store,
            stagingDir = File(tmp.root, "updater"),
            clock = { now },
            dispatcher = dispatcher,
            io = dispatcher,
        ).also { advanceUntilIdle() }
    }

    /** A repository that has already found [release] (state = Available). */
    private fun TestScope.offering(release: UpdateManifest = release()): UpdateRepository {
        source.result = ManifestFetch.Found(release)
        val repo = repository()
        repo.refresh()
        advanceUntilIdle()
        return repo
    }

    @Test
    fun `a newer release is offered, the installed one is up to date`() = runTest {
        source.result = ManifestFetch.Found(release(20))
        val repo = repository()
        assertEquals(CheckOutcome.UpdateAvailable(release(20), skipped = false), repo.check())
        assertEquals(UpdateState.Available(release(20)), repo.state.value)
        assertEquals(release(20), store.cachedRelease)

        now += UpdatePolicy.RESULT_REUSE_MS
        env.installed = 20
        assertEquals(CheckOutcome.UpToDate(now), repo.check())
        assertEquals(UpdateState.UpToDate(now), repo.state.value)
        assertEquals(null, store.cachedRelease)
    }

    @Test
    fun `no releases and a failed check stay distinct from up to date`() = runTest {
        val repo = repository()
        assertEquals(CheckOutcome.NoReleases, repo.check())
        assertEquals(UpdateState.NoReleases, repo.state.value)

        now += UpdatePolicy.RESULT_REUSE_MS
        val failure = UpdateFailure(Kind.NETWORK, "timeout")
        source.result = ManifestFetch.Failed(failure)
        assertEquals(CheckOutcome.Failed(failure), repo.check())
        assertEquals(UpdateState.Failed(failure), repo.state.value)
    }

    @Test
    fun `a manifest from the other channel is never offered`() = runTest {
        source.result = ManifestFetch.Found(release().copy(channel = "stable"))
        val repo = repository()
        assertEquals(Kind.BAD_MANIFEST, (repo.check() as CheckOutcome.Failed).failure.kind)
    }

    @Test
    fun `simultaneous checks share one request`() = runTest {
        source.result = ManifestFetch.Found(release())
        source.gate = CompletableDeferred()
        val repo = repository()
        val first = async { repo.check() }
        val second = async { repo.check() }
        runCurrent()
        source.gate!!.complete(Unit)
        assertEquals(first.await(), second.await())
        assertEquals(1, source.calls)
    }

    @Test
    fun `a fresh result is reused for 15 s`() = runTest {
        source.result = ManifestFetch.Found(release())
        val repo = repository()
        repo.check()
        now += UpdatePolicy.RESULT_REUSE_MS - 1
        repo.check()
        assertEquals(1, source.calls)
        now += 1
        repo.check()
        assertEquals(2, source.calls)
    }

    @Test
    fun `a failed check is never reused`() = runTest {
        source.result = ManifestFetch.Failed(UpdateFailure(Kind.SERVER))
        val repo = repository()
        repo.check()
        repo.check()
        assertEquals(2, source.calls)
    }

    @Test
    fun `skipping persists the version and only quiets that version`() = runTest {
        val repo = offering()
        repo.skipRelease()
        advanceUntilIdle()
        assertEquals(20L, store.skippedVersionCode)
        assertEquals(UpdateState.Available(release(), skipped = true), repo.state.value)

        now += UpdatePolicy.RESULT_REUSE_MS
        assertEquals(CheckOutcome.UpdateAvailable(release(), skipped = true), repo.check())
        source.result = ManifestFetch.Found(release(21))
        now += UpdatePolicy.RESULT_REUSE_MS
        assertEquals(CheckOutcome.UpdateAvailable(release(21), skipped = false), repo.check())
    }

    @Test
    fun `download, verify and install, and a dismissed dialog keeps the verified APK`() = runTest {
        val repo = offering()
        repo.startUpdate()
        advanceUntilIdle()
        assertEquals(1, fetcher.calls)
        assertEquals(1, installer.installed.size)
        assertEquals(UpdateState.ReadyToInstall(release()), repo.state.value)
        assertEquals(null, store.installingRelease)

        installer.outcome = InstallOutcome.Success
        repo.startUpdate()
        advanceUntilIdle()
        assertEquals(1, fetcher.calls)
        assertEquals(2, installer.installed.size)
        // Left for the new version to read back for its what's-new sheet.
        assertEquals(release(), store.installingRelease)
        assertTrue(repo.state.value is UpdateState.UpToDate)
    }

    @Test
    fun `missing install permission waits, survives process death and resumes on return`() = runTest {
        env.canInstall = false
        val repo = offering()
        repo.startUpdate()
        advanceUntilIdle()
        assertEquals(UpdateState.NeedsInstallPermission(release()), repo.state.value)
        assertEquals(release(), store.pendingPermission)
        assertEquals(0, fetcher.calls)

        // Android 11 kills the process on grant: a new repository restores the wait.
        val restarted = repository()
        assertEquals(UpdateState.NeedsInstallPermission(release()), restarted.state.value)

        restarted.onAppForeground()
        advanceUntilIdle()
        assertTrue(restarted.state.value is UpdateState.NeedsInstallPermission)

        env.canInstall = true
        restarted.onAppForeground()
        advanceUntilIdle()
        assertEquals(1, installer.installed.size)
        assertEquals(null, store.pendingPermission)
    }

    @Test
    fun `restored state is dropped once that release is installed`() = runTest {
        store.pendingPermission = release()
        store.cachedRelease = release()
        env.installed = 20
        val repo = repository()
        assertEquals(UpdateState.Idle, repo.state.value)
        assertEquals(null, store.pendingPermission)
        assertEquals(null, store.cachedRelease)
    }

    @Test
    fun `a metered network asks before downloading`() = runTest {
        env.metered = true
        val repo = offering()
        repo.startUpdate()
        advanceUntilIdle()
        assertEquals(UpdateState.Available(release(), confirmMetered = true), repo.state.value)
        assertEquals(0, fetcher.calls)

        repo.startUpdate(allowMetered = true)
        advanceUntilIdle()
        assertEquals(1, fetcher.calls)
    }

    @Test
    fun `a checksum mismatch fails closed and discards the download`() = runTest {
        val repo = offering(release(sha = "0".repeat(64)))
        repo.startUpdate()
        advanceUntilIdle()
        val state = repo.state.value as UpdateState.InstallFailed
        assertEquals(Kind.CHECKSUM_MISMATCH, state.failure.kind)
        assertTrue(installer.installed.isEmpty())
        assertFalse(File(tmp.root, "updater/downnet-20.apk").exists())
    }

    @Test
    fun `checks never interrupt a download, and cancelling offers the release again`() = runTest {
        val repo = offering()
        fetcher.gate = CompletableDeferred()
        repo.startUpdate()
        advanceUntilIdle()
        assertTrue(repo.state.value is UpdateState.Downloading)

        source.result = ManifestFetch.NotFound
        now += UpdatePolicy.RESULT_REUSE_MS
        repo.check()
        assertTrue(repo.state.value is UpdateState.Downloading)

        repo.cancelDownload()
        advanceUntilIdle()
        assertEquals(UpdateState.Available(release()), repo.state.value)
        assertTrue(installer.installed.isEmpty())
    }
}
