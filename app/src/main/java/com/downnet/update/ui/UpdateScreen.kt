package com.downnet.update.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.downnet.R
import com.downnet.update.UpdateState

/** What the screen's buttons ask for; [com.downnet.update.UpdateActivity] maps them onto the repository. */
enum class UpdateAction {
    CHECK, START, START_ON_METERED, CANCEL_DOWNLOAD, SKIP, DISMISS_METERED,
    OPEN_PERMISSION_SETTINGS, DISMISS_PERMISSION, VIEW_RELEASE,
}

/** The full-screen update page: where the user is, what's new, and one primary action that follows the state. */
@Composable
fun UpdateScreen(
    state: UpdateState,
    installedVersion: String,
    channel: String,
    onAction: (UpdateAction) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.update_screen_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.update_cd_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = { ActionPanel(state, onAction) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Hero(state, installedVersion, channel)
            VersionCard(state, installedVersion, channel)
            when (state) {
                is UpdateState.NeedsInstallPermission -> PermissionSteps()
                is UpdateState.ReadyToInstall, is UpdateState.Installing -> VerifiedNote()
                else -> Unit
            }
            if (state is UpdateState.WithRelease) ChangelogCard(state.release.changelog)
            Spacer(Modifier.height(8.dp))
        }
    }
    if (state is UpdateState.Available && state.confirmMetered) MeteredDialog(state.release, onAction)
}

@Composable
private fun Hero(state: UpdateState, installedVersion: String, channel: String) {
    val colors = MaterialTheme.colorScheme
    val failure = (state as? UpdateState.Failed)?.failure ?: (state as? UpdateState.InstallFailed)?.failure
    val container by animateColorAsState(
        when {
            failure != null -> colors.errorContainer
            state is UpdateState.UpToDate -> colors.secondaryContainer
            state is UpdateState.NoReleases || state is UpdateState.Checking || state is UpdateState.Idle -> colors.surfaceContainerHigh
            else -> colors.primaryContainer
        },
        label = "hero-container",
    )
    val onContainer = if (failure != null) colors.onErrorContainer else colors.onPrimaryContainer
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(112.dp).clip(CircleShape).background(container),
        ) {
            HeroRing(state)
            Icon(
                painterResource(heroIcon(state, failure)),
                contentDescription = null,
                tint = onContainer,
                modifier = Modifier.size(44.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            heroHeadline(state),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            heroBody(state, installedVersion, channel),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        heroCaption(state, failure)?.let { caption ->
            Spacer(Modifier.height(6.dp))
            Text(
                caption,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Download progress (spring-animated) or an indeterminate ring around the hero icon while work runs. */
@Composable
private fun HeroRing(state: UpdateState) {
    val ring = Modifier.size(112.dp)
    val color = MaterialTheme.colorScheme.primary
    when (state) {
        is UpdateState.Downloading -> {
            val target = state.progress
            if (target == null) {
                CircularProgressIndicator(modifier = ring, color = color, strokeWidth = 5.dp, trackColor = Color.Transparent)
            } else {
                val progress by animateFloatAsState(target, spring(stiffness = Spring.StiffnessLow), label = "hero-progress")
                CircularProgressIndicator(progress = { progress }, modifier = ring, color = color, strokeWidth = 5.dp, trackColor = Color.Transparent)
            }
        }
        UpdateState.Idle, UpdateState.Checking, is UpdateState.Verifying, is UpdateState.Installing ->
            CircularProgressIndicator(modifier = ring, color = color, strokeWidth = 5.dp, trackColor = Color.Transparent)
        else -> Unit
    }
}
