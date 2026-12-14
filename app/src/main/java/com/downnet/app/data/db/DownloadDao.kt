package com.downnet.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'EXTRACTING', 'DOWNLOADING', 'MERGING') ORDER BY createdAt DESC")
    fun observeActive(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' ORDER BY completedAt DESC, createdAt DESC")
    fun observeCompleted(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadEntity)

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            progress = :progress,
            downloadedBytes = :downloadedBytes,
            totalBytes = :totalBytes,
            speedBytesPerSec = :speedBytesPerSec,
            etaSeconds = :etaSeconds
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: String,
        status: String,
        progress: Float,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        etaSeconds: Long
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'COMPLETED',
            progress = 1.0,
            outputUri = :outputUri,
            outputFileName = :outputFileName,
            mimeType = :mimeType,
            totalBytes = CASE WHEN :finalBytes > 0 THEN :finalBytes ELSE totalBytes END,
            downloadedBytes = CASE WHEN :finalBytes > 0 THEN :finalBytes ELSE downloadedBytes END,
            speedBytesPerSec = 0,
            etaSeconds = 0,
            errorMessage = NULL,
            completedAt = :completedAt
        WHERE id = :id
        """
    )
    suspend fun markCompleted(
        id: String,
        outputUri: String,
        outputFileName: String,
        mimeType: String,
        finalBytes: Long,
        completedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            errorMessage = :errorMessage,
            speedBytesPerSec = 0,
            etaSeconds = 0
        WHERE id = :id
        """
    )
    suspend fun markTerminal(id: String, status: String, errorMessage: String? = null)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM downloads WHERE status IN ('FAILED', 'CANCELLED')")
    suspend fun clearFailed()
}
