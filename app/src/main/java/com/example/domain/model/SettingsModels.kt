package com.example.domain.model

enum class AppThemeMode(val displayName: String, val subtitle: String) {
    MIDNIGHT_NAVY("Midnight Navy", "Signature deep navy with violet-blue accents"),
    AMOLED_DARK("AMOLED Pitch", "Pure black surfaces for OLED power saving"),
    LIGHT("Daylight Clean", "Crisp cool slate surfaces for bright lighting"),
    SYSTEM("System Default", "Follows your Android device appearance")
}

enum class DownloadFolderOption(val displayName: String, val relativePath: String) {
    DOWNLOADS_VIDEOMAX("Downloads / VideoMax", "Download/VideoMax"),
    MOVIES_VIDEOMAX("Movies / VideoMax", "Movies/VideoMax"),
    DOWNLOADS_ROOT("Downloads (Root)", "Download"),
    CUSTOM_SAF("Custom Folder", "Custom Folder")
}

data class UserPreferences(
    val themeMode: AppThemeMode = AppThemeMode.MIDNIGHT_NAVY,
    val downloadFolder: DownloadFolderOption = DownloadFolderOption.DOWNLOADS_VIDEOMAX,
    val customFolderUri: String? = null,
    val customFolderLabel: String? = null,
    val wifiOnlyDownloads: Boolean = false,
    val useSystemDownloadManager: Boolean = false
) {
    fun resolvedFolderDisplayName(): String {
        return if (downloadFolder == DownloadFolderOption.CUSTOM_SAF && !customFolderLabel.isNullOrBlank()) {
            customFolderLabel
        } else {
            downloadFolder.displayName
        }
    }
}

data class StorageSummary(
    val totalDeviceBytes: Long = 0L,
    val availableDeviceBytes: Long = 0L,
    val appDownloadsBytes: Long = 0L,
    val completedFilesCount: Int = 0
) {
    val usedDeviceBytes: Long
        get() = (totalDeviceBytes - availableDeviceBytes).coerceAtLeast(0L)

    val usedFraction: Float
        get() = if (totalDeviceBytes > 0L) {
            (usedDeviceBytes.toFloat() / totalDeviceBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}
