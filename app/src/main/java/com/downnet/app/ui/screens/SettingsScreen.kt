package com.downnet.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.downnet.app.BuildConfig
import com.downnet.app.data.prefs.UserSettings

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    hasCookies: Boolean,
    isUpdatingEngine: Boolean,
    isCheckingUpdate: Boolean,
    onSetDefaultQuality: (Int) -> Unit,
    onSetAutoDownloadMode: (Boolean) -> Unit,
    onSetOneTapShare: (Boolean) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetReduceBlur: (Boolean) -> Unit,
    onSetUseCookies: (Boolean) -> Unit,
    onSetIncludePrereleases: (Boolean) -> Unit,
    onSetGithubRepo: (String, String) -> Unit,
    onOpenCookieLogin: () -> Unit,
    onClearCookies: () -> Unit,
    onHotUpdateEngine: () -> Unit,
    onCheckAppUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showRepoDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        // Downloads & Share
        item {
            SettingsCard(title = "Downloads & Share") {
                Text(
                    text = "Default Preferred Quality",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        UserSettings.QUALITY_BEST to "Best",
                        2160 to "4K",
                        1080 to "1080p",
                        720 to "720p",
                        480 to "480p"
                    ).forEach { (h, label) ->
                        FilterChip(
                            selected = settings.defaultQuality == h,
                            onClick = { onSetDefaultQuality(h) },
                            label = { Text(label) }
                        )
                    }
                }

                SettingsSwitchRow(
                    title = "Auto Mode (In-App)",
                    subtitle = "Paste a link and leave immediately — DownNet fetches & downloads in the background.",
                    checked = settings.autoDownloadMode,
                    onCheckedChange = onSetAutoDownloadMode
                )

                SettingsSwitchRow(
                    title = "1-Tap Share Mode",
                    subtitle = "Start downloading immediately when you share a link—no confirmation sheet.",
                    checked = settings.oneTapShareMode,
                    onCheckedChange = onSetOneTapShare
                )
            }
        }

        // Appearance
        item {
            SettingsCard(title = "Appearance") {
                SettingsSwitchRow(
                    title = "Material You Dynamic Color",
                    subtitle = "Match accent colors to your wallpaper on Android 12+.",
                    checked = settings.dynamicColor,
                    onCheckedChange = onSetDynamicColor
                )
                SettingsSwitchRow(
                    title = "Reduce Frosted Blur",
                    subtitle = "Use solid surfaces instead of real-time glass blur.",
                    checked = settings.reduceBlur,
                    onCheckedChange = onSetReduceBlur
                )
            }
        }

        // Local Session / Private Links
        item {
            SettingsCard(title = "Private & Login-Walled Links") {
                SettingsSwitchRow(
                    title = "Use Local Session Cookies",
                    subtitle = if (hasCookies) "Cookies saved locally on this device." else "Optional: sign in for private Instagram/X posts or stories.",
                    checked = settings.useCookies,
                    onCheckedChange = onSetUseCookies
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenCookieLogin,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Cookie, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sign In Locally")
                    }
                    if (hasCookies) {
                        OutlinedButton(
                            onClick = onClearCookies,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Engine & App Self-Updater
        item {
            SettingsCard(title = "Updates & Engine") {
                // Independent yt-dlp hot-updater
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(enabled = !isUpdatingEngine, onClick = onHotUpdateEngine)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Extractor Engine (yt-dlp)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Version: ${settings.ytDlpVersion} • Tap to hot-update without reinstalling APK",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isUpdatingEngine) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    } else {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }

                // App Self-Updater (GitHub Releases)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(enabled = !isCheckingUpdate, onClick = onCheckAppUpdate)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Check for App Updates",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Installed: v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    } else {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable { showRepoDialog = true }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GitHub Release Source",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val repoLabel = if (settings.githubOwner.isNotBlank()) {
                            "${settings.githubOwner}/${settings.githubRepo}"
                        } else {
                            "Not configured yet — Tap to set owner/repo"
                        }
                        Text(
                            text = repoLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                SettingsSwitchRow(
                    title = "Include Pre-releases",
                    subtitle = "Receive beta/test APKs from GitHub Releases.",
                    checked = settings.includePrereleases,
                    onCheckedChange = onSetIncludePrereleases
                )
            }
        }
    }

    if (showRepoDialog) {
        var owner by remember { mutableStateOf(settings.githubOwner) }
        var repo by remember { mutableStateOf(settings.githubRepo) }
        AlertDialog(
            onDismissRequest = { showRepoDialog = false },
            title = { Text("GitHub Releases Repo") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Point DownNet to your GitHub repository so friends automatically receive in-app updates.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = owner,
                        onValueChange = { owner = it },
                        label = { Text("GitHub Username / Org") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = repo,
                        onValueChange = { repo = it },
                        label = { Text("Repository Name") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetGithubRepo(owner, repo)
                    showRepoDialog = false
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRepoDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        content()
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
