package com.downnet.update.ui

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.downnet.R
import com.downnet.update.UpdateFailure
import com.downnet.update.UpdateState

@DrawableRes
internal fun heroIcon(state: UpdateState, failure: UpdateFailure?): Int = when {
    failure?.kind == UpdateFailure.Kind.NETWORK -> R.drawable.ic_wifi_off
    failure != null -> R.drawable.ic_error
    else -> when (state) {
        UpdateState.Idle, UpdateState.Checking -> R.drawable.ic_sync
        is UpdateState.UpToDate -> R.drawable.ic_check_circle
        UpdateState.NoReleases -> R.drawable.ic_new_releases
        is UpdateState.Downloading -> R.drawable.ic_download
        is UpdateState.Verifying -> R.drawable.ic_shield
        is UpdateState.ReadyToInstall -> R.drawable.ic_verified
        is UpdateState.NeedsInstallPermission -> R.drawable.ic_lock
        is UpdateState.Available, is UpdateState.Installing,
        is UpdateState.Failed, is UpdateState.InstallFailed -> R.drawable.ic_system_update
    }
}

@Composable
internal fun heroHeadline(state: UpdateState): String = stringResource(
    when (state) {
        UpdateState.Idle, UpdateState.Checking -> R.string.update_hero_checking
        is UpdateState.UpToDate -> R.string.update_hero_up_to_date
        UpdateState.NoReleases -> R.string.update_hero_no_releases
        is UpdateState.Failed -> R.string.update_hero_failed
        is UpdateState.Available -> R.string.update_hero_available
        is UpdateState.Downloading -> R.string.update_hero_downloading
        is UpdateState.Verifying -> R.string.update_hero_verifying
        is UpdateState.ReadyToInstall -> R.string.update_hero_ready
        is UpdateState.Installing -> R.string.update_hero_installing
        is UpdateState.NeedsInstallPermission -> R.string.update_hero_permission
        is UpdateState.InstallFailed -> R.string.update_hero_install_failed
    },
)

@Composable
internal fun heroBody(state: UpdateState, installedVersion: String, channel: String): String {
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    return when (state) {
        UpdateState.Idle, UpdateState.Checking -> stringResource(R.string.update_hero_checking_body, channelLabel(channel))
        is UpdateState.UpToDate -> stringResource(R.string.update_hero_up_to_date_body, installedVersion, channelLabel(channel))
        UpdateState.NoReleases -> stringResource(R.string.update_hero_no_releases_body, channelLabel(channel))
        is UpdateState.Failed -> failureMessage(state.failure)
        is UpdateState.Available ->
            if (state.skipped) stringResource(R.string.update_hero_skipped_body)
            else stringResource(R.string.update_hero_available_body, state.release.displayVersion)
        is UpdateState.Downloading -> {
            val done = formatSize(context, state.bytes)
            val total = state.total
            if (total != null) stringResource(R.string.update_hero_downloading_body, done, formatSize(context, total))
            else stringResource(R.string.update_hero_downloading_body_unknown, done)
        }
        is UpdateState.Verifying -> stringResource(R.string.update_hero_verifying_body)
        is UpdateState.ReadyToInstall -> stringResource(R.string.update_hero_ready_body)
        is UpdateState.Installing -> stringResource(R.string.update_hero_installing_body, appName)
        is UpdateState.NeedsInstallPermission -> stringResource(R.string.update_hero_permission_body, appName)
        is UpdateState.InstallFailed -> failureMessage(state.failure)
    }
}

/** The small line under the hero: when the last check ran, or the system's own words for a failure. */
@Composable
internal fun heroCaption(state: UpdateState, failure: UpdateFailure?): String? {
    failure?.detail?.let { return stringResource(R.string.update_error_detail, it) }
    if (state !is UpdateState.UpToDate) return null
    val now = System.currentTimeMillis()
    if (now - state.checkedAt < DateUtils.MINUTE_IN_MILLIS) return stringResource(R.string.update_checked_just_now)
    val relative = DateUtils.getRelativeTimeSpanString(state.checkedAt, now, DateUtils.MINUTE_IN_MILLIS).toString()
    return stringResource(R.string.update_checked_at, relative)
}
