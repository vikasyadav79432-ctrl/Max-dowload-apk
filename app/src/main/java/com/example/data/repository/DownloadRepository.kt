package com.example.data.repository

import com.example.data.download.StorageInspector
import com.example.data.download.VideoDownloadCoordinator
import com.example.data.local.DownloadDao
import com.example.data.local.PreferencesRepository
import com.example.data.local.toDomain
import com.example.data.network.VideoSourceInspector
import com.example.domain.model.AppThemeMode
import com.example.domain.model.DownloadFolderOption
import com.example.domain.model.DownloadRecord
import com.example.domain.model.InspectedVideoInfo
import com.example.domain.model.StorageSummary
import com.example.domain.model.UserPreferences
import com.example.domain.model.VideoFormatOption
import com.example.domain.model.VideoInspectionResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class DownloadRepository(
    private val downloadDao: DownloadDao,
    private val sourceInspector: VideoSourceInspector,
    private val downloadCoordinator: VideoDownloadCoordinator,
    private val preferencesRepository: PreferencesRepository,
    private val storageInspector: StorageInspector
) {

    val activeDownloads: Flow<List<DownloadRecord>> =
        downloadDao.observeActiveDownloads().map { list -> list.map { it.toDomain() } }

    val historyDownloads: Flow<List<DownloadRecord>> =
        downloadDao.observeHistoryDownloads().map { list -> list.map { it.toDomain() } }

    val userPreferences: Flow<UserPreferences> = preferencesRepository.preferencesFlow

    suspend fun inspectUrl(url: String): VideoInspectionResult {
        return sourceInspector.inspect(url)
    }

    suspend fun startDownload(
        videoInfo: InspectedVideoInfo,
        format: VideoFormatOption,
        preferences: UserPreferences
    ): Result<Long> {
        return downloadCoordinator.startDownload(videoInfo, format, preferences)
    }

    fun pauseDownload(recordId: Long) {
        downloadCoordinator.pauseDownload(recordId)
    }

    fun resumeDownload(recordId: Long, preferences: UserPreferences) {
        downloadCoordinator.resumeDownload(recordId, preferences)
    }

    fun retryDownload(recordId: Long, preferences: UserPreferences) {
        downloadCoordinator.retryDownload(recordId, preferences)
    }

    fun cancelDownload(recordId: Long) {
        downloadCoordinator.cancelDownload(recordId)
    }

    suspend fun deleteHistoryItem(recordId: Long) {
        downloadDao.deleteById(recordId)
    }

    suspend fun clearHistory() {
        downloadDao.clearHistory()
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        preferencesRepository.setThemeMode(mode)
    }

    suspend fun setDownloadFolder(option: DownloadFolderOption) {
        preferencesRepository.setDownloadFolder(option)
    }

    suspend fun setCustomFolder(uri: String, label: String) {
        preferencesRepository.setCustomFolder(uri, label)
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        preferencesRepository.setWifiOnly(enabled)
    }

    suspend fun setUseSystemDownloadManager(enabled: Boolean) {
        preferencesRepository.setUseSystemDownloadManager(enabled)
    }

    suspend fun loadStorageSummary(): StorageSummary {
        return storageInspector.getStorageSummary()
    }
}
