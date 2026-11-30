package com.example.domain.model

enum class DownloadStatus(val label: String) {
    QUEUED("Queued"),
    DOWNLOADING("Downloading"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    val isActive: Boolean
        get() = this == QUEUED || this == DOWNLOADING || this == PAUSED

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED
}

enum class DownloadEngineType(val label: String) {
    RESUMABLE_HTTP("Resumable"),
    ANDROID_DOWNLOAD_MANAGER("DownloadManager")
}

data class DownloadRecord(
    val id: Long = 0L,
    val downloadManagerId: Long? = null,
    val engineType: DownloadEngineType = DownloadEngineType.RESUMABLE_HTTP,
    val title: String,
    val fileName: String,
    val sourceUrl: String,
    val downloadUrl: String,
    val thumbnailUrl: String? = null,
    val formatLabel: String,
    val mimeType: String,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val localUri: String? = null,
    val stagingPath: String? = null,
    val folderLabel: String = "Downloads/VideoMax",
    val supportsRangeResume: Boolean = false,
    val errorMessage: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val completedAtMillis: Long? = null
) {
    val progressFraction: Float
        get() = when {
            status == DownloadStatus.COMPLETED -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> -1f
        }

    val progressPercent: Int?
        get() = if (progressFraction >= 0f) (progressFraction * 100f).toInt().coerceIn(0, 100) else null

    val canPauseOrResume: Boolean
        get() = engineType == DownloadEngineType.RESUMABLE_HTTP && supportsRangeResume
}
