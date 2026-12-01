package com.downnet.update

import com.downnet.update.UpdateFailure.Kind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** What the verifier needs to know about a package, installed or inside an APK file. */
data class PackageSnapshot(
    val packageName: String,
    val versionCode: Long,
    /** SHA-256 of each certificate signing the current contents. */
    val signers: Set<String>,
    /** SHA-256 of every certificate in the signing lineage (APK v3 key rotation); equals [signers] without rotation. */
    val lineage: Set<String>,
)

/** Reads [PackageSnapshot]s; null whenever the platform cannot tell (which verification treats as a mismatch). */
interface PackageInspector {
    fun installed(): PackageSnapshot?
    fun archive(apk: File): PackageSnapshot?
}

/**
 * Fail-closed integrity checks between "downloaded" and "handed to
 * PackageInstaller" — the step none of the reference updaters do. The
 * checksum proves the bytes are what CI published; the signer check proves
 * they came from whoever holds this app's key, so a tampered manifest can't
 * swap in another APK either.
 */
class ApkVerifier(
    private val inspector: PackageInspector,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** @return null when [apk] may be installed as [release], otherwise why not. */
    suspend fun verify(apk: File, release: UpdateManifest): UpdateFailure? = withContext(io) {
        if (!apk.isFile) return@withContext UpdateFailure(Kind.APK_MISSING)
        val digest = try {
            Sha256.of(apk)
        } catch (e: IOException) {
            return@withContext UpdateFailure(Kind.STORAGE, e.message)
        }
        if (!digest.equals(release.apk.sha256, ignoreCase = true)) {
            return@withContext UpdateFailure(Kind.CHECKSUM_MISMATCH, "got ${digest.take(12)}…")
        }
        val update = inspector.archive(apk) ?: return@withContext UpdateFailure(Kind.UNREADABLE_APK)
        val installed = inspector.installed()
            ?: return@withContext UpdateFailure(Kind.SIGNATURE_MISMATCH, "the installed app's signature is unreadable")
        when {
            update.packageName != installed.packageName ->
                UpdateFailure(Kind.WRONG_PACKAGE, update.packageName)
            !signersMatch(installed, update) -> UpdateFailure(Kind.SIGNATURE_MISMATCH)
            update.versionCode <= installed.versionCode ->
                UpdateFailure(Kind.NOT_NEWER, "${update.versionCode} ≤ ${installed.versionCode}")
            else -> null
        }
    }

    companion object {
        /**
         * Same signer set, or — for a single-signer app whose key was rotated
         * (v3 lineage) — the installed key appears in the update's lineage,
         * which is exactly what Android itself accepts. Empty sets never match.
         */
        fun signersMatch(installed: PackageSnapshot, update: PackageSnapshot): Boolean {
            if (installed.signers.isEmpty() || update.signers.isEmpty()) return false
            if (installed.signers == update.signers) return true
            return installed.signers.size == 1 && update.signers.size == 1 &&
                installed.signers.first() in update.lineage
        }
    }
}

object Sha256 {
    fun of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest().toHex()
    }

    fun of(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String {
        val hex = "0123456789abcdef"
        val out = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xff
            out.append(hex[v ushr 4]).append(hex[v and 0x0f])
        }
        return out.toString()
    }
}
