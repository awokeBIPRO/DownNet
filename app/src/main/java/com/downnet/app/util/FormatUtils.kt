package com.downnet.app.util

import java.util.Locale
import kotlin.math.roundToInt

object FormatUtils {
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return ""
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L) return ""
        val m = seconds / 60
        val s = seconds % 60
        return when {
            m >= 60 -> "${m / 60}h ${m % 60}m"
            m > 0 -> "${m}m ${s}s"
            else -> "${s}s"
        }
    }

    fun sanitizeFileName(name: String, maxLength: Int = 80): String {
        val cleaned = name
            .replace(Regex("""[\\/:*?"<>|\r\n\t]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(maxLength)
            .trimEnd('.', ' ')
        return cleaned.ifBlank { "DownNet_${System.currentTimeMillis()}" }
    }

    fun percentText(progress: Float): String = "${(progress.coerceIn(0f, 1f) * 100f).roundToInt()}%"
}
