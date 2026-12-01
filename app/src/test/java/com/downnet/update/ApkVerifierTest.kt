package com.downnet.update

import com.downnet.update.UpdateFailure.Kind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ApkVerifierTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val payload = "pretend this is an APK".toByteArray()
    private val key = "11".repeat(32)
    private val installed = PackageSnapshot("com.downnet.debug", 19, setOf(key), setOf(key))

    private class FakeInspector(
        private val installedSnapshot: PackageSnapshot?,
        private val archiveSnapshot: PackageSnapshot?,
    ) : PackageInspector {
        override fun installed() = installedSnapshot
        override fun archive(apk: File) = archiveSnapshot
    }

    private fun release(sha: String = Sha256.of(payload)) = UpdateManifest(
        versionCode = 20,
        apk = UpdateManifest.Apk(url = "https://example.com/a.apk", sha256 = sha),
    )

    private fun apk(): File = File(tmp.root, "update.apk").apply { writeBytes(payload) }

    private fun verify(archive: PackageSnapshot?, release: UpdateManifest = release(), installed: PackageSnapshot? = this.installed) =
        runBlocking { ApkVerifier(FakeInspector(installed, archive), Dispatchers.Unconfined).verify(apk(), release) }

    private fun update(code: Long = 20, pkg: String = "com.downnet.debug", signers: Set<String> = setOf(key), lineage: Set<String> = signers) =
        PackageSnapshot(pkg, code, signers, lineage)

    @Test
    fun `sha256 of a file matches the known digest`() {
        val file = tmp.newFile("abc.bin").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.of(file))
    }

    @Test
    fun `a matching APK passes`() {
        assertNull(verify(update()))
    }

    @Test
    fun `checksum is compared case-insensitively and mismatches fail`() {
        assertNull(verify(update(), release(Sha256.of(payload).uppercase())))
        assertEquals(Kind.CHECKSUM_MISMATCH, verify(update(), release("0".repeat(64)))?.kind)
    }

    @Test
    fun `fail closed when anything is unreadable`() {
        assertEquals(Kind.UNREADABLE_APK, verify(archive = null)?.kind)
        assertEquals(Kind.SIGNATURE_MISMATCH, verify(update(), installed = null)?.kind)
        assertEquals(Kind.SIGNATURE_MISMATCH, verify(update(signers = emptySet()))?.kind)
    }

    @Test
    fun `wrong package, other signer or no newer version are rejected`() {
        assertEquals(Kind.WRONG_PACKAGE, verify(update(pkg = "com.evil"))?.kind)
        assertEquals(Kind.SIGNATURE_MISMATCH, verify(update(signers = setOf("22".repeat(32))))?.kind)
        assertEquals(Kind.NOT_NEWER, verify(update(code = 19))?.kind)
    }

    @Test
    fun `a missing file is reported as such`() {
        val missing = File(tmp.root, "gone.apk")
        val result = runBlocking {
            ApkVerifier(FakeInspector(installed, update()), Dispatchers.Unconfined).verify(missing, release())
        }
        assertEquals(Kind.APK_MISSING, result?.kind)
    }

    @Test
    fun `a rotated key is accepted when the old key is in the lineage`() {
        val newKey = "33".repeat(32)
        val rotated = update(signers = setOf(newKey), lineage = setOf(key, newKey))
        assertTrue(ApkVerifier.signersMatch(installed, rotated))
        assertFalse(ApkVerifier.signersMatch(installed, update(signers = setOf(newKey))))
    }
}
