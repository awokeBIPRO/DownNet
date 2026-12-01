package com.downnet.update.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.downnet.DownNetApplication
import com.downnet.R
import com.downnet.update.UpdateState

/**
 * Renders nothing unless an update is available or on its way in; then a
 * tappable card that follows the flow (available → downloading → install).
 * Reads the app's update repository itself, so it can be dropped anywhere.
 */
@Composable
fun UpdateBanner(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repository = remember(context) {
        (context.applicationContext as DownNetApplication).container.updater.repository
    }
    val state by repository.state.collectAsStateWithLifecycle()
    UpdateBanner(state, onOpen, modifier)
}

/** Stateless variant for previews and custom placements. */
@Composable
fun UpdateBanner(state: UpdateState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val shown = state.takeIf { it.showsBanner() } as? UpdateState.WithRelease
    AnimatedContent(
        targetState = shown,
        contentKey = { it != null },
        transitionSpec = {
            (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { it / 2 } + fadeOut()) using
                SizeTransform(clip = false)
        },
        label = "update-banner",
        modifier = modifier,
    ) { target ->
        if (target != null) BannerCard(target, onOpen)
    }
}

private fun UpdateState.showsBanner(): Boolean = when (this) {
    is UpdateState.Available -> !skipped
    is UpdateState.Downloading, is UpdateState.Verifying, is UpdateState.ReadyToInstall,
    is UpdateState.Installing, is UpdateState.NeedsInstallPermission, is UpdateState.InstallFailed -> true
    else -> false
}

@Composable
private fun BannerCard(state: UpdateState.WithRelease, onOpen: () -> Unit) {
    val failed = state is UpdateState.InstallFailed
    val container = if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val content = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.extraLarge,
        color = container,
        contentColor = content,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(content.copy(alpha = 0.12f)),
                ) {
                    Icon(
                        painterResource(if (failed) R.drawable.ic_error else R.drawable.ic_system_update),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        bannerTitle(state),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.update_banner_subtitle, stringResource(R.string.app_name), state.release.displayVersion),
                        style = MaterialTheme.typography.bodySmall,
                        color = content.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, modifier = Modifier.size(22.dp))
            }
            if (state is UpdateState.Downloading) {
                val target = state.progress
                if (target != null) {
                    val progress by animateFloatAsState(target, spring(stiffness = Spring.StiffnessLow), label = "banner-progress")
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun bannerTitle(state: UpdateState.WithRelease): String = when (state) {
    is UpdateState.Downloading -> state.progress?.let { stringResource(R.string.update_banner_downloading, (it * 100).toInt()) }
        ?: stringResource(R.string.update_banner_downloading_unknown)
    is UpdateState.Verifying -> stringResource(R.string.update_banner_verifying)
    is UpdateState.ReadyToInstall -> stringResource(R.string.update_banner_ready)
    is UpdateState.Installing -> stringResource(R.string.update_banner_installing)
    is UpdateState.NeedsInstallPermission -> stringResource(R.string.update_banner_permission)
    is UpdateState.InstallFailed -> stringResource(R.string.update_banner_failed)
    is UpdateState.Available -> stringResource(R.string.update_banner_available)
}