package com.downnet.update

/**
 * Why a step failed: a [Kind] the UI turns into a sentence, plus the
 * system's or server's own words when there are any (shown as details).
 */
data class UpdateFailure(val kind: Kind, val detail: String? = null) {
    enum class Kind {
        // Checking and downloading
        NETWORK,
        SERVER,
        RATE_LIMITED,
        BAD_MANIFEST,
        STORAGE,
        DOWNLOAD_INCOMPLETE,

        // Verification — every one of these discards the download
        CHECKSUM_MISMATCH,
        UNREADABLE_APK,
        WRONG_PACKAGE,
        SIGNATURE_MISMATCH,
        NOT_NEWER,
        APK_MISSING,

        // PackageInstaller
        INSTALL_BLOCKED,
        INSTALL_CONFLICT,
        INSTALL_INCOMPATIBLE,
        INSTALL_INVALID,
        INSTALL_STORAGE,
        INSTALL_TIMEOUT,
        INSTALL_FAILED,

        UNEXPECTED,
    }
}

/** Everything the update UI renders, from one [UpdateRepository.state]. */
sealed interface UpdateState {

    data object Idle : UpdateState

    data object Checking : UpdateState

    data class UpToDate(val checkedAt: Long) : UpdateState

    /** The channel has nothing published yet (manifest 404), e.g. before the first stable tag. */
    data object NoReleases : UpdateState

    /** The check itself failed — kept apart from [UpToDate] so the UI never claims "up to date" offline. */
    data class Failed(val failure: UpdateFailure) : UpdateState

    /** A state about one particular release. */
    sealed interface WithRelease : UpdateState {
        val release: UpdateManifest
    }

    /**
     * @property skipped the user chose "Skip this version"; the banner and
     *   notifications stay quiet, the update screen still offers it.
     * @property confirmMetered the user asked to download while on a metered
     *   network; the UI asks before anything is fetched.
     */
    data class Available(
        override val release: UpdateManifest,
        val skipped: Boolean = false,
        val confirmMetered: Boolean = false,
    ) : WithRelease

    data class Downloading(
        override val release: UpdateManifest,
        val bytes: Long,
        val total: Long?,
    ) : WithRelease {
        /** Null while the size is unknown — the UI shows an indeterminate bar then. */
        val progress: Float? get() = total?.takeIf { it > 0 }?.let { (bytes.toFloat() / it).coerceIn(0f, 1f) }
    }

    data class Verifying(override val release: UpdateManifest) : WithRelease

    /** Downloaded and verified; installing needs one more go (e.g. the user dismissed the system dialog). */
    data class ReadyToInstall(override val release: UpdateManifest) : WithRelease

    data class Installing(override val release: UpdateManifest) : WithRelease

    /** Waiting for "Install unknown apps"; the install resumes by itself once it is granted. */
    data class NeedsInstallPermission(override val release: UpdateManifest) : WithRelease

    data class InstallFailed(
        override val release: UpdateManifest,
        val failure: UpdateFailure,
    ) : WithRelease

    /** A flow the user started is underway; a background check must not replace it. */
    val isBusy: Boolean
        get() = this is Downloading || this is Verifying || this is Installing ||
            this is ReadyToInstall || this is NeedsInstallPermission
}

/** What one manifest check resolved to. */
sealed interface CheckOutcome {
    data class UpdateAvailable(val release: UpdateManifest, val skipped: Boolean) : CheckOutcome
    data class UpToDate(val checkedAt: Long) : CheckOutcome
    data object NoReleases : CheckOutcome
    data class Failed(val failure: UpdateFailure) : CheckOutcome
}

/** How a PackageInstaller session ended, as far as a still-running process can tell. */
sealed interface InstallOutcome {
    data object Success : InstallOutcome

    /** The user dismissed the system dialog, or the session ended without saying why. */
    data object Cancelled : InstallOutcome

    data class Failed(val failure: UpdateFailure) : InstallOutcome
}
