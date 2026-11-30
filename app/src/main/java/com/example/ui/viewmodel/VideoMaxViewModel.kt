package com.example.ui.viewmodel

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.download.StorageInspector
import com.example.data.download.VideoDownloadCoordinator
import com.example.data.local.PreferencesRepository
import com.example.data.local.VideoMaxDatabase
import com.example.data.network.NetworkMonitor
import com.example.data.network.NetworkState
import com.example.data.network.VideoSourceInspector
import com.example.data.repository.DownloadRepository
import com.example.domain.model.AppThemeMode
import com.example.domain.model.DownloadFolderOption
import com.example.domain.model.DownloadRecord
import com.example.domain.model.DownloadStatus
import com.example.domain.model.InspectedVideoInfo
import com.example.domain.model.StorageSummary
import com.example.domain.model.UserPreferences
import com.example.domain.model.VideoFormatOption
import com.example.domain.model.VideoInspectionResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HistoryFilter(val label: String) {
    ALL("All"),
    COMPLETED("Completed"),
    FAILED("Failed")
}

data class PendingDownloadRequest(
    val videoInfo: InspectedVideoInfo,
    val format: VideoFormatOption
)

class VideoMaxViewModel(application: Application) : AndroidViewModel(application) {

    private val database = VideoMaxDatabase.getInstance(application)
    private val downloadDao = database.downloadDao()
    private val preferencesRepository = PreferencesRepository(application)
    private val sourceInspector = VideoSourceInspector()
    private val downloadCoordinator = VideoDownloadCoordinator(application, downloadDao)
    private val storageInspector = StorageInspector(downloadDao)
    private val networkMonitor = NetworkMonitor(application)

    private val repository = DownloadRepository(
        downloadDao = downloadDao,
        sourceInspector = sourceInspector,
        downloadCoordinator = downloadCoordinator,
        preferencesRepository = preferencesRepository,
        storageInspector = storageInspector
    )

    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _inspectionResult = MutableStateFlow<VideoInspectionResult>(VideoInspectionResult.Idle)
    val inspectionResult: StateFlow<VideoInspectionResult> = _inspectionResult.asStateFlow()

    private val _selectedFormatId = MutableStateFlow<String?>(null)
    val selectedFormatId: StateFlow<String?> = _selectedFormatId.asStateFlow()

    private val _historyFilter = MutableStateFlow(HistoryFilter.ALL)
    val historyFilter: StateFlow<HistoryFilter> = _historyFilter.asStateFlow()

    private val _storageSummary = MutableStateFlow(StorageSummary())
    val storageSummary: StateFlow<StorageSummary> = _storageSummary.asStateFlow()

    private val _pendingPermissionDownload = MutableStateFlow<PendingDownloadRequest?>(null)
    val pendingPermissionDownload: StateFlow<PendingDownloadRequest?> =
        _pendingPermissionDownload.asStateFlow()

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    val networkState: StateFlow<NetworkState> = networkMonitor.networkState

    val preferences: StateFlow<UserPreferences> = repository.userPreferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UserPreferences()
    )

    val activeDownloads: StateFlow<List<DownloadRecord>> = repository.activeDownloads.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val allHistoryDownloads: StateFlow<List<DownloadRecord>> = repository.historyDownloads.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val filteredHistoryDownloads: StateFlow<List<DownloadRecord>> = combine(
        repository.historyDownloads,
        _historyFilter
    ) { items, filter ->
        when (filter) {
            HistoryFilter.ALL -> items
            HistoryFilter.COMPLETED -> items.filter { it.status == DownloadStatus.COMPLETED }
            HistoryFilter.FAILED -> items.filter {
                it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    init {
        networkMonitor.start()
        refreshStorageSummary()
        viewModelScope.launch {
            repository.historyDownloads.collect {
                refreshStorageSummary()
            }
        }
    }

    override fun onCleared() {
        networkMonitor.stop()
        super.onCleared()
    }

    fun onUrlInputChange(newValue: String) {
        _urlInput.value = newValue
    }

    fun clearUrlInput() {
        _urlInput.value = ""
        _inspectionResult.value = VideoInspectionResult.Idle
        _selectedFormatId.value = null
    }

    fun applySampleOrSharedUrl(url: String, autoValidate: Boolean = true) {
        _urlInput.value = url
        if (autoValidate) {
            validateCurrentUrl()
        }
    }

    fun validateCurrentUrl() {
        val currentUrl = _urlInput.value.trim()
        if (currentUrl.isBlank()) {
            _inspectionResult.value = VideoInspectionResult.Error("Please enter or paste an HTTPS video URL.")
            return
        }

        val net = networkMonitor.currentState()
        if (!net.isConnected) {
            _inspectionResult.value = VideoInspectionResult.Error(
                message = "No internet connection. Connect to Wi-Fi or mobile data and try again.",
                isNetworkError = true
            )
            return
        }

        viewModelScope.launch {
            _inspectionResult.value = VideoInspectionResult.Loading
            _selectedFormatId.value = null

            val result = repository.inspectUrl(currentUrl)
            _inspectionResult.value = result
            if (result is VideoInspectionResult.Downloadable) {
                _selectedFormatId.value = result.info.formats.firstOrNull { it.isDirectDownloadable }?.id
            }
        }
    }

    fun selectFormat(formatId: String) {
        _selectedFormatId.value = formatId
    }

    fun requiresLegacyStoragePermission(): Boolean {
        val prefs = preferences.value
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            prefs.downloadFolder != DownloadFolderOption.CUSTOM_SAF
    }

    fun stageDownloadForPermission(videoInfo: InspectedVideoInfo, format: VideoFormatOption) {
        _pendingPermissionDownload.value = PendingDownloadRequest(videoInfo, format)
    }

    fun clearPendingPermissionDownload() {
        _pendingPermissionDownload.value = null
    }

    fun executeStagedDownload() {
        val staged = _pendingPermissionDownload.value ?: return
        _pendingPermissionDownload.value = null
        startDownload(staged.videoInfo, staged.format)
    }

    fun startDownload(
        videoInfo: InspectedVideoInfo,
        format: VideoFormatOption,
        onStarted: () -> Unit = {}
    ) {
        val net = networkMonitor.currentState()
        val prefs = preferences.value

        if (!net.isConnected) {
            emitMessage("No internet connection. Please connect to Wi-Fi or mobile data.")
            return
        }
        if (prefs.wifiOnlyDownloads && !net.isWifi) {
            emitMessage("Wi-Fi Only mode is enabled in Settings. Connect to Wi-Fi or turn it off.")
            return
        }

        viewModelScope.launch {
            val result = repository.startDownload(videoInfo, format, prefs)
            result.onSuccess {
                emitMessage("Downloading ${videoInfo.title} (${format.label})")
                onStarted()
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: "Unable to start download.")
            }
        }
    }

    fun pauseDownload(recordId: Long) {
        repository.pauseDownload(recordId)
    }

    fun resumeDownload(recordId: Long) {
        val net = networkMonitor.currentState()
        val prefs = preferences.value
        if (!net.isConnected) {
            emitMessage("Reconnect to the internet to resume this download.")
            return
        }
        if (prefs.wifiOnlyDownloads && !net.isWifi) {
            emitMessage("Wi-Fi Only mode is enabled. Connect to Wi-Fi to resume.")
            return
        }
        repository.resumeDownload(recordId, prefs)
    }

    fun retryDownload(recordId: Long) {
        val net = networkMonitor.currentState()
        if (!net.isConnected) {
            emitMessage("No internet connection available to retry.")
            return
        }
        repository.retryDownload(recordId, preferences.value)
        emitMessage("Retrying download…")
    }

    fun cancelDownload(recordId: Long) {
        repository.cancelDownload(recordId)
        emitMessage("Download cancelled")
    }

    fun setHistoryFilter(filter: HistoryFilter) {
        _historyFilter.value = filter
    }

    fun deleteHistoryItem(recordId: Long) {
        viewModelScope.launch {
            repository.deleteHistoryItem(recordId)
            refreshStorageSummary()
            emitMessage("Removed from history")
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            refreshStorageSummary()
            emitMessage("Download history cleared")
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            repository.setThemeMode(mode)
        }
    }

    fun setDownloadFolder(option: DownloadFolderOption) {
        viewModelScope.launch {
            repository.setDownloadFolder(option)
            emitMessage("Download folder set to ${option.displayName}")
        }
    }

    fun setCustomFolder(uri: String, label: String) {
        viewModelScope.launch {
            repository.setCustomFolder(uri, label)
            emitMessage("Custom folder selected: $label")
        }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            repository.setWifiOnly(enabled)
        }
    }

    fun setUseSystemDownloadManager(enabled: Boolean) {
        viewModelScope.launch {
            repository.setUseSystemDownloadManager(enabled)
        }
    }

    fun refreshStorageSummary() {
        viewModelScope.launch {
            _storageSummary.value = repository.loadStorageSummary()
        }
    }

    fun emitMessage(message: String) {
        _uiMessages.tryEmit(message)
    }
}
