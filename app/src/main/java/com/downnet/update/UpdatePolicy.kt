package com.downnet.update

/** The rules deciding what gets offered and when to look, kept pure so they are unit-tested. */
object UpdatePolicy {

    /** Result reuse window: covers the checks one app launch fans out, short enough for a manual retry. */
    const val RESULT_REUSE_MS = 15_000L

    /** Minimum spacing of the check that runs when the app comes to the foreground. */
    const val FOREGROUND_INTERVAL_MS = 6 * 60 * 60 * 1000L

    /**
     * Offered = strictly newer than what is installed (versionCodes from
     * PackageInfo, never BuildConfig) and installable on this Android version.
     */
    fun isOffered(release: UpdateManifest, installedVersionCode: Long, sdkInt: Int): Boolean =
        release.versionCode > installedVersionCode && release.minSdk <= sdkInt

    /** A skip covers the skipped build and anything older, never a newer one. */
    fun isSkipped(release: UpdateManifest, skippedVersionCode: Long?): Boolean =
        skippedVersionCode != null && release.versionCode <= skippedVersionCode

    /** A clock that moved backwards (manual time change) counts as due rather than blocking checks. */
    fun isDue(lastCheckAt: Long, now: Long, interval: Long): Boolean =
        lastCheckAt <= 0 || now < lastCheckAt || now - lastCheckAt >= interval
}
