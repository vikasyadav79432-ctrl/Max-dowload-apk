package com.example.data.download

import android.os.Environment
import android.os.StatFs
import com.example.data.local.DownloadDao
import com.example.domain.model.StorageSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class StorageInspector(private val downloadDao: DownloadDao) {

    suspend fun getStorageSummary(): StorageSummary = withContext(Dispatchers.IO) {
        val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val totalBytes = stat?.totalBytes ?: 0L
        val availableBytes = stat?.availableBytes ?: 0L

        val completed = downloadDao.getCompletedDownloads()
        val trackedBytes = completed.sumOf { record ->
            when {
                record.downloadedBytes > 0L -> record.downloadedBytes
                record.totalBytes > 0L -> record.totalBytes
                else -> 0L
            }
        }

        StorageSummary(
            totalDeviceBytes = totalBytes,
            availableDeviceBytes = availableBytes,
            appDownloadsBytes = trackedBytes,
            completedFilesCount = completed.size
        )
    }
}
