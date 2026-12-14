package com.downnet.app.engine

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.downnet.app.data.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class SavedMediaResult(
    val uri: Uri,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long
)

object MediaSaver {
    /**
     * Hardware-friendly MP4 + M4A remuxing via Android's native MediaMuxer (no re-encoding).
     * Returns true if muxing succeeded, false if caller should fall back to yt-dlp/FFmpeg.
     */
    suspend fun muxVideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val videoExtractor = MediaExtractor()
            val audioExtractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            try {
                videoExtractor.setDataSource(videoFile.absolutePath)
                audioExtractor.setDataSource(audioFile.absolutePath)

                val videoTrackIdx = (0 until videoExtractor.trackCount).firstOrNull {
                    videoExtractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)
                        ?.startsWith("video/") == true
                } ?: return@runCatching false

                val audioTrackIdx = (0 until audioExtractor.trackCount).firstOrNull {
                    audioExtractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)
                        ?.startsWith("audio/") == true
                } ?: return@runCatching false

                videoExtractor.selectTrack(videoTrackIdx)
                audioExtractor.selectTrack(audioTrackIdx)

                muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val outVideoTrack = muxer.addTrack(videoExtractor.getTrackFormat(videoTrackIdx))
                val outAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(audioTrackIdx))
                muxer.start()

                val buffer = ByteBuffer.allocate(1024 * 1024)
                val info = MediaCodec.BufferInfo()

                fun copyTrack(extractor: MediaExtractor, outTrack: Int) {
                    while (true) {
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = extractor.sampleTime
                        info.flags = extractor.sampleFlags
                        muxer.writeSampleData(outTrack, buffer, info)
                        extractor.advance()
                    }
                }

                copyTrack(videoExtractor, outVideoTrack)
                copyTrack(audioExtractor, outAudioTrack)
                muxer.stop()
                true
            } finally {
                runCatching { muxer?.release() }
                runCatching { videoExtractor.release() }
                runCatching { audioExtractor.release() }
            }
        }.getOrDefault(false)
    }

    suspend fun saveToMediaStore(
        context: Context,
        sourceFile: File,
        displayName: String,
        ext: String,
        kind: MediaKind
    ): SavedMediaResult = withContext(Dispatchers.IO) {
        val cleanExt = ext.lowercase().trimStart('.')
        val mime = mimeTypeFor(cleanExt, kind)
        val fileName = if (displayName.lowercase().endsWith(".$cleanExt")) {
            displayName
        } else {
            "$displayName.$cleanExt"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val (collection, relativePath) = when (kind) {
                MediaKind.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "${Environment.DIRECTORY_MOVIES}/DownNet"
                MediaKind.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "${Environment.DIRECTORY_MUSIC}/DownNet"
                MediaKind.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "${Environment.DIRECTORY_PICTURES}/DownNet"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Failed to create MediaStore entry")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
                } ?: throw IllegalStateException("Failed to open MediaStore output stream")

                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }

            SavedMediaResult(uri, fileName, mime, sourceFile.length())
        } else {
            val baseDir = when (kind) {
                MediaKind.VIDEO -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                MediaKind.AUDIO -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                MediaKind.IMAGE -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            }
            val targetDir = File(baseDir, "DownNet").apply { mkdirs() }
            val dest = uniqueFile(targetDir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
            SavedMediaResult(Uri.fromFile(dest), dest.name, mime, dest.length())
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, if (ext.isNotEmpty()) "${base}_$idx.$ext" else "${base}_$idx")
            idx++
        }
        return candidate
    }

    fun mimeTypeFor(ext: String, kind: MediaKind): String = when (ext.lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> if (kind == MediaKind.AUDIO) "audio/webm" else "video/webm"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus" -> "audio/opus"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> when (kind) {
            MediaKind.VIDEO -> "video/mp4"
            MediaKind.AUDIO -> "audio/mp4"
            MediaKind.IMAGE -> "image/jpeg"
        }
    }
}
