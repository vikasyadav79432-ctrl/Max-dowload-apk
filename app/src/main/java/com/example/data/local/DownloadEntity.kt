package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.DownloadEngineType
import com.example.domain.model.DownloadRecord
import com.example.domain.model.DownloadStatus

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val downloadManagerId: Long? = null,
    val engineType: String = DownloadEngineType.RESUMABLE_HTTP.name,
    val title: String,
    val fileName: String,
    val sourceUrl: String,
    val downloadUrl: String,
    val thumbnailUrl: String? = null,
    val formatLabel: String,
    val mimeType: String,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val status: String = DownloadStatus.QUEUED.name,
    val localUri: String? = null,
    val stagingPath: String? = null,
    val folderLabel: String = "Downloads/VideoMax",
    val supportsRangeResume: Boolean = false,
    val errorMessage: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val completedAtMillis: Long? = null
)

fun DownloadEntity.toDomain(): DownloadRecord {
    return DownloadRecord(
        id = id,
        downloadManagerId = downloadManagerId,
        engineType = runCatching { DownloadEngineType.valueOf(engineType) }
            .getOrDefault(DownloadEngineType.RESUMABLE_HTTP),
        title = title,
        fileName = fileName,
        sourceUrl = sourceUrl,
        downloadUrl = downloadUrl,
        thumbnailUrl = thumbnailUrl,
        formatLabel = formatLabel,
        mimeType = mimeType,
        totalBytes = totalBytes,
        downloadedBytes = downloadedBytes,
        status = runCatching { DownloadStatus.valueOf(status) }
            .getOrDefault(DownloadStatus.FAILED),
        localUri = localUri,
        stagingPath = stagingPath,
        folderLabel = folderLabel,
        supportsRangeResume = supportsRangeResume,
        errorMessage = errorMessage,
        createdAtMillis = createdAtMillis,
        completedAtMillis = completedAtMillis
    )
}

fun DownloadRecord.toEntity(): DownloadEntity {
    return DownloadEntity(
        id = id,
        downloadManagerId = downloadManagerId,
        engineType = engineType.name,
        title = title,
        fileName = fileName,
        sourceUrl = sourceUrl,
        downloadUrl = downloadUrl,
        thumbnailUrl = thumbnailUrl,
        formatLabel = formatLabel,
        mimeType = mimeType,
        totalBytes = totalBytes,
        downloadedBytes = downloadedBytes,
        status = status.name,
        localUri = localUri,
        stagingPath = stagingPath,
        folderLabel = folderLabel,
        supportsRangeResume = supportsRangeResume,
        errorMessage = errorMessage,
        createdAtMillis = createdAtMillis,
        completedAtMillis = completedAtMillis
    )
}
