package com.downnet.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.downnet.app.data.model.CarouselItem
import com.downnet.app.data.model.MediaFormatOption
import com.downnet.app.data.model.MediaInfo
import com.downnet.app.data.model.MediaKind
import com.downnet.app.util.FormatUtils

sealed interface ExtractionUiState {
    data object Idle : ExtractionUiState
    data class Loading(val url: String) : ExtractionUiState
    data class Ready(val info: MediaInfo) : ExtractionUiState
    data class Error(val url: String, val message: String) : ExtractionUiState
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FormatSelectorSheetContent(
    state: ExtractionUiState,
    defaultQualityHeight: Int,
    onDownloadFormat: (MediaInfo, MediaFormatOption) -> Unit,
    onDownloadCarousel: (MediaInfo, List<CarouselItem>) -> Unit,
    onRetry: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
                Text(
                    text = "DownNet Grab",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AnimatedContent(targetState = state, label = "sheetState") { current ->
            when (current) {
                ExtractionUiState.Idle -> Unit

                is ExtractionUiState.Loading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MediaPreviewShimmer()
                        Text(
                            text = "Analyzing link & finding best streams...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is ExtractionUiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Couldn't extract media",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = current.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { onRetry(current.url) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Retry")
                        }
                    }
                }

                is ExtractionUiState.Ready -> {
                    val info = current.info
                    val availableTabs = remember(info) {
                        buildList {
                            if (info.hasVideo) add(MediaKind.VIDEO)
                            if (info.hasAudio) add(MediaKind.AUDIO)
                            if (info.hasImages) add(MediaKind.IMAGE)
                        }.ifEmpty { listOf(MediaKind.VIDEO) }
                    }

                    var selectedKind by remember(info) { mutableStateOf(availableTabs.first()) }
                    val formatsForTab = remember(info, selectedKind) {
                        val base = info.formats.filter { it.kind == selectedKind }
                        if (selectedKind == MediaKind.VIDEO && base.isNotEmpty()) {
                            val top = base.maxWithOrNull(compareBy<MediaFormatOption> { it.height }.thenBy { it.bitrateKbps })!!
                            val bestOption = top.copy(
                                id = "best_auto_${top.id}",
                                label = if (top.height > 0) "Best (${top.label})" else "Best Quality"
                            )
                            if (base.size > 1) listOf(bestOption) + base else listOf(bestOption)
                        } else {
                            base
                        }
                    }
                    fun pickDefaultFormat(): MediaFormatOption? = if (selectedKind == MediaKind.VIDEO) {
                        if (defaultQualityHeight <= com.downnet.app.data.prefs.UserSettings.QUALITY_BEST) {
                            formatsForTab.firstOrNull()
                        } else {
                            formatsForTab
                                .filter { !it.id.startsWith("best_auto_") && it.height in 1..defaultQualityHeight }
                                .maxByOrNull { it.height }
                                ?: formatsForTab.firstOrNull()
                        }
                    } else {
                        formatsForTab.firstOrNull()
                    }
                    var selectedFormat by remember(info, selectedKind) {
                        mutableStateOf(pickDefaultFormat())
                    }

                    LaunchedEffect(selectedKind, info) {
                        selectedFormat = pickDefaultFormat()
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        MediaPreviewCard(mediaInfo = info)

                        // Segmented tab row (Video / Audio / Photos)
                        if (availableTabs.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                availableTabs.forEach { tab ->
                                    val isSelected = tab == selectedKind
                                    val (label, icon) = when (tab) {
                                        MediaKind.VIDEO -> "Video" to Icons.Rounded.Videocam
                                        MediaKind.AUDIO -> "Audio" to Icons.Rounded.Audiotrack
                                        MediaKind.IMAGE -> "Photos" to Icons.Rounded.PhotoLibrary
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surfaceContainerHigh
                                            )
                                            .clickable {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                selectedKind = tab
                                            }
                                            .padding(vertical = 10.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        // Quality chips or Photo carousel preview
                        if (selectedKind == MediaKind.IMAGE && info.carouselItems.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "${info.carouselItems.size} photo(s) ready",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(end = 8.dp)
                                ) {
                                    items(info.carouselItems, key = { it.index }) { item ->
                                        AsyncImage(
                                            model = item.thumbnailUrl ?: item.url,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .height(86.dp)
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        )
                                    }
                                }
                            }
                        } else if (formatsForTab.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (selectedKind == MediaKind.VIDEO) "Quality" else "Format",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    formatsForTab.forEach { option ->
                                        val isChosen = option.id == selectedFormat?.id
                                        val sizeStr = FormatUtils.formatBytes(option.estimatedBytes)
                                        Column(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    if (isChosen) MaterialTheme.colorScheme.primaryContainer
                                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                                )
                                                .border(
                                                    width = if (isChosen) 1.5.dp else 1.dp,
                                                    color = if (isChosen) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                                    shape = RoundedCornerShape(14.dp)
                                                )
                                                .clickable {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    selectedFormat = option
                                                }
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                text = option.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (isChosen) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurface
                                            )
                                            if (sizeStr.isNotEmpty()) {
                                                Text(
                                                    text = sizeStr,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isChosen) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Primary Download Button
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (selectedKind == MediaKind.IMAGE && info.carouselItems.isNotEmpty()) {
                                    onDownloadCarousel(info, info.carouselItems)
                                } else {
                                    val fmt = selectedFormat ?: formatsForTab.firstOrNull() ?: return@Button
                                    onDownloadFormat(info, fmt)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            val btnText = when {
                                selectedKind == MediaKind.IMAGE && info.carouselItems.size > 1 ->
                                    "Download All (${info.carouselItems.size} Photos)"
                                selectedKind == MediaKind.IMAGE -> "Download Photo"
                                selectedFormat != null -> "Download ${selectedFormat!!.label}"
                                else -> "Download Now"
                            }
                            Text(text = btnText, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}
