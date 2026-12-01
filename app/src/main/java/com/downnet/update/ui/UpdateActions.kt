package com.downnet.update.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.downnet.R
import com.downnet.update.UpdateManifest
import com.downnet.update.UpdateState

/** Pinned to the bottom: the primary action that follows the state, plus the secondary ones. */
@Composable
internal fun ActionPanel(state: UpdateState, onAction: (UpdateAction) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        ) {
            PrimaryAction(state, onAction)
            SecondaryActions(state, onAction)
        }
    }
}

@Composable
private fun PrimaryAction(state: UpdateState, onAction: (UpdateAction) -> Unit) {
    when (state) {
        is UpdateState.Downloading -> {
            val fraction = state.progress
            ProgressPill(
                fraction,
                if (fraction != null) stringResource(R.string.update_action_downloading, (fraction * 100).toInt())
                else stringResource(R.string.update_action_downloading_unknown),
            )
        }
        UpdateState.Idle, UpdateState.Checking -> BusyButton(stringResource(R.string.update_action_checking))
        is UpdateState.Verifying -> BusyButton(stringResource(R.string.update_action_verifying))
        is UpdateState.Installing -> BusyButton(stringResource(R.string.update_action_installing))
        is UpdateState.UpToDate, UpdateState.NoReleases ->
            ActionButton(stringResource(R.string.update_action_check), R.drawable.ic_refresh) { onAction(UpdateAction.CHECK) }
        is UpdateState.Failed ->
            ActionButton(stringResource(R.string.update_action_retry_check), R.drawable.ic_refresh) { onAction(UpdateAction.CHECK) }
        is UpdateState.Available -> {
            val size = sizeText(state.release.sizeBytes)
            val label = if (size != null) stringResource(R.string.update_action_download_size, size)
            else stringResource(R.string.update_action_download)
            ActionButton(label, R.drawable.ic_download) { onAction(UpdateAction.START) }
        }
        is UpdateState.ReadyToInstall ->
            ActionButton(stringResource(R.string.update_action_install), R.drawable.ic_system_update) { onAction(UpdateAction.START) }
        is UpdateState.NeedsInstallPermission ->
            ActionButton(stringResource(R.string.update_action_open_settings), R.drawable.ic_open_in_new) {
                onAction(UpdateAction.OPEN_PERMISSION_SETTINGS)
            }
        is UpdateState.InstallFailed ->
            ActionButton(stringResource(R.string.update_action_retry), R.drawable.ic_replay) { onAction(UpdateAction.START) }
    }
}

private val ButtonHeight = 56.dp

@Composable
private fun ActionButton(label: String, @DrawableRes icon: Int, onClick: () -> Unit) {
    Button(onClick = onClick, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(ButtonHeight)) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun BusyButton(label: String) {
    Button(onClick = {}, enabled = false, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(ButtonHeight)) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** The primary button turned into a progress bar: a tint fills it as bytes arrive, the label stays readable on top. */
@Composable
private fun ProgressPill(fraction: Float?, label: String) {
    val animated by animateFloatAsState(fraction ?: 0f, spring(stiffness = Spring.StiffnessLow), label = "pill-progress")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(ButtonHeight)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
    ) {
        if (fraction != null) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .fillMaxWidth(animated)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
            )
        } else {
            LinearProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.Transparent,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            )
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
private fun SecondaryActions(state: UpdateState, onAction: (UpdateAction) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        when (state) {
            is UpdateState.Downloading -> TextAction(R.string.update_action_cancel_download, R.drawable.ic_close) {
                onAction(UpdateAction.CANCEL_DOWNLOAD)
            }
            is UpdateState.NeedsInstallPermission -> TextAction(R.string.update_action_not_now, null) {
                onAction(UpdateAction.DISMISS_PERMISSION)
            }
            is UpdateState.Available -> if (!state.skipped) {
                TextAction(R.string.update_action_skip, R.drawable.ic_block) { onAction(UpdateAction.SKIP) }
            }
            is UpdateState.InstallFailed -> TextAction(R.string.update_action_skip, R.drawable.ic_block) {
                onAction(UpdateAction.SKIP)
            }
            else -> Unit
        }
        if (state !is UpdateState.Installing) {
            TextAction(R.string.update_action_view_github, R.drawable.ic_brand_github) { onAction(UpdateAction.VIEW_RELEASE) }
        }
    }
}

@Composable
private fun TextAction(label: Int, @DrawableRes icon: Int?, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(stringResource(label))
    }
}

/** Asked before a download starts on a metered network; dismissing waits for a better connection. */
@Composable
internal fun MeteredDialog(release: UpdateManifest, onAction: (UpdateAction) -> Unit) {
    val size = sizeText(release.sizeBytes)
    AlertDialog(
        onDismissRequest = { onAction(UpdateAction.DISMISS_METERED) },
        icon = { Icon(painterResource(R.drawable.ic_data_usage), contentDescription = null) },
        title = { Text(stringResource(R.string.update_metered_title)) },
        text = {
            Text(
                if (size != null) stringResource(R.string.update_metered_body, size)
                else stringResource(R.string.update_metered_body_unknown),
            )
        },
        confirmButton = {
            TextButton(onClick = { onAction(UpdateAction.START_ON_METERED) }) {
                Text(stringResource(R.string.update_metered_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = { onAction(UpdateAction.DISMISS_METERED) }) {
                Text(stringResource(R.string.update_metered_cancel))
            }
        },
    )
}