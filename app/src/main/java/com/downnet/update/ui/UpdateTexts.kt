package com.downnet.update.ui

import android.content.Context
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.downnet.R
import com.downnet.update.UpdateFailure
import com.downnet.update.UpdateFailure.Kind
import java.util.Date

@StringRes
internal fun Kind.messageRes(): Int = when (this) {
    Kind.NETWORK -> R.string.update_error_network
    Kind.SERVER -> R.string.update_error_server
    Kind.RATE_LIMITED -> R.string.update_error_rate_limited
    Kind.BAD_MANIFEST -> R.string.update_error_bad_manifest
    Kind.STORAGE -> R.string.update_error_storage
    Kind.DOWNLOAD_INCOMPLETE -> R.string.update_error_incomplete
    Kind.CHECKSUM_MISMATCH -> R.string.update_error_checksum
    Kind.UNREADABLE_APK -> R.string.update_error_unreadable
    Kind.WRONG_PACKAGE -> R.string.update_error_wrong_package
    Kind.SIGNATURE_MISMATCH -> R.string.update_error_signature
    Kind.NOT_NEWER -> R.string.update_error_not_newer
    Kind.APK_MISSING -> R.string.update_error_apk_missing
    Kind.INSTALL_BLOCKED -> R.string.update_error_install_blocked
    Kind.INSTALL_CONFLICT -> R.string.update_error_install_conflict
    Kind.INSTALL_INCOMPATIBLE -> R.string.update_error_install_incompatible
    Kind.INSTALL_INVALID -> R.string.update_error_install_invalid
    Kind.INSTALL_STORAGE -> R.string.update_error_install_storage
    Kind.INSTALL_TIMEOUT -> R.string.update_error_install_timeout
    Kind.INSTALL_FAILED -> R.string.update_error_install_failed
    Kind.UNEXPECTED -> R.string.update_error_unexpected
}

@Composable
internal fun failureMessage(failure: UpdateFailure): String = stringResource(failure.kind.messageRes())

@Composable
internal fun channelLabel(channel: String): String = stringResource(
    if (channel == "dev") R.string.update_channel_dev else R.string.update_channel_stable,
)

internal fun formatSize(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

@Composable
internal fun sizeText(bytes: Long?): String? {
    val context = LocalContext.current
    return bytes?.let { formatSize(context, it) }
}

internal fun formatDate(context: Context, millis: Long): String =
    DateFormat.getMediumDateFormat(context).format(Date(millis))
