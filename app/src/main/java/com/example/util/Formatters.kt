package com.example.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

object Formatters {

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes < 0L) return "Unknown size"
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceAtMost(units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return if (digitGroups <= 1) {
            String.format(Locale.US, "%.0f %s", value, units[digitGroups])
        } else {
            String.format(Locale.US, "%.1f %s", value, units[digitGroups])
        }
    }

    fun formatDuration(durationMillis: Long?): String? {
        if (durationMillis == null || durationMillis <= 0L) return null
        val totalSeconds = durationMillis / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatTimestamp(epochMillis: Long): String {
        val formatter = SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault())
        return formatter.format(Date(epochMillis))
    }

    fun sanitizeFileName(rawName: String, extension: String): String {
        val cleanExt = extension.lowercase(Locale.US).removePrefix(".").ifBlank { "mp4" }
        val baseName = rawName
            .substringBeforeLast('.')
            .replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_')
            .take(64)
            .ifBlank { "videomax_media_${System.currentTimeMillis() / 1000}" }
        return "$baseName.$cleanExt"
    }

    fun inferResolutionBucket(height: Int): String {
        return when {
            height >= 2000 -> "2160p"
            height >= 1350 -> "1440p"
            height >= 1000 -> "1080p"
            height >= 680 -> "720p"
            height >= 450 -> "480p"
            height >= 320 -> "360p"
            height > 0 -> "${height}p"
            else -> "Original"
        }
    }
}
