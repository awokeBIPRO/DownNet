package com.downnet.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.downnet.app.data.model.MediaKind
import com.downnet.app.data.model.Platform

enum class DownloadStatus {
    QUEUED,
    EXTRACTING,
    DOWNLOADING,
    MERGING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey
    val id: String,
    val sourceUrl: String,
    val title: String,
    val author: String = "",
    val thumbnailUrl: String? = null,
    val platform: String = Platform.OTHER.name,
    val kind: String = MediaKind.VIDEO.name,
    val qualityLabel: String = "Best",
    val status: String = DownloadStatus.QUEUED.name,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = 0L,
    val outputUri: String? = null,
    val outputFileName: String? = null,
    val mimeType: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
) {
    val downloadStatus: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.QUEUED)

    val mediaKind: MediaKind
        get() = runCatching { MediaKind.valueOf(kind) }.getOrDefault(MediaKind.VIDEO)

    val platformEnum: Platform
        get() = runCatching { Platform.valueOf(platform) }.getOrDefault(Platform.OTHER)
}
