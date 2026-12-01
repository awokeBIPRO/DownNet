package com.downnet.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.ConnectivityManager
import android.os.Build
import com.downnet.BuildConfig
import java.io.File

/** The installed copy of this app as PackageManager reports it. */
internal data class InstalledPackage(val versionName: String, val versionCode: Long) {
    companion object {
        fun read(context: Context): InstalledPackage? = runCatching {
            val info = context.packageManager.packageInfoCompat(context.packageName, 0)
            InstalledPackage(info.versionName.orEmpty(), info.longVersionCode)
        }.getOrNull()
    }
}

internal class AndroidUpdateEnvironment(private val context: Context) : UpdateEnvironment {
    override val channel: String = BuildConfig.UPDATE_CHANNEL
    override val sdkInt: Int = Build.VERSION.SDK_INT

    // Unreadable means nothing can be proven newer, so nothing is offered.
    override fun installedVersionCode(): Long = InstalledPackage.read(context)?.versionCode ?: Long.MAX_VALUE

    override fun isNetworkMetered(): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: false

    override fun canRequestPackageInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()
}

/** Signing data via GET_SIGNING_CERTIFICATES; any platform error reads as "unknown" (null). */
internal class PackageManagerInspector(private val context: Context) : PackageInspector {

    override fun installed(): PackageSnapshot? = runCatching {
        snapshot(context.packageManager.packageInfoCompat(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES))
    }.getOrNull()

    override fun archive(apk: File): PackageSnapshot? = runCatching {
        context.packageManager.archiveInfoCompat(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)?.let(::snapshot)
    }.getOrNull()

    private fun snapshot(info: PackageInfo): PackageSnapshot? {
        val signing = info.signingInfo ?: return null
        val current = signing.apkContentsSigners.orEmpty().map(::certDigest).toSet()
        val lineage = if (signing.hasMultipleSigners()) {
            current
        } else {
            signing.signingCertificateHistory.orEmpty().map(::certDigest).toSet() + current
        }
        return PackageSnapshot(info.packageName, info.longVersionCode, current, lineage)
    }

    // Digest of the DER certificate — the same value apksigner prints and
    // the manifest's signerSha256 carries.
    private fun certDigest(signature: Signature): String = Sha256.of(signature.toByteArray())
}

@Suppress("DEPRECATION")
internal fun PackageManager.packageInfoCompat(packageName: String, flags: Int): PackageInfo =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
    } else {
        getPackageInfo(packageName, flags)
    }

@Suppress("DEPRECATION")
private fun PackageManager.archiveInfoCompat(path: String, flags: Int): PackageInfo? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
    } else {
        getPackageArchiveInfo(path, flags)
    }
