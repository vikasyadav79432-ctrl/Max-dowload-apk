package com.example.data.download

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.local.DownloadDao
import com.example.data.local.DownloadEntity
import com.example.data.local.toDomain
import com.example.domain.model.DownloadEngineType
import com.example.domain.model.DownloadFolderOption
import com.example.domain.model.DownloadStatus
import com.example.domain.model.InspectedVideoInfo
import com.example.domain.model.UserPreferences
import com.example.domain.model.VideoFormatOption
import com.example.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class VideoDownloadCoordinator(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {

    companion object {
        private const val USER_AGENT = "VideoMaxDownloader/1.0 (Android)"
        private const val NOTIFICATION_CHANNEL_ID = "videomax_downloads_channel"
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val pausedRequestIds = ConcurrentHashMap.newKeySet<Long>()
    private val cancelledRequestIds = ConcurrentHashMap.newKeySet<Long>()

    private var dmPollerJob: Job? = null

    private val systemDownloadManager: DownloadManager? by lazy {
        appContext.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
    }

    init {
        ensureNotificationChannel()
        startDownloadManagerPollerIfNeeded()
    }

    suspend fun startDownload(
        videoInfo: InspectedVideoInfo,
        format: VideoFormatOption,
        preferences: UserPreferences
    ): Result<Long> {
        if (!format.downloadUrl.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Only secure HTTPS downloads are permitted."))
        }
        if (!format.isDirectDownloadable) {
            return Result.failure(IllegalStateException("This format is stream-only and cannot be saved directly."))
        }

        val ext = format.container.lowercase().ifBlank { if (format.isAudioOnly) "m4a" else "mp4" }
        val fileName = Formatters.sanitizeFileName("${videoInfo.title}_${format.resolutionLabel}", ext)

        val useSystemDm = preferences.useSystemDownloadManager &&
            preferences.downloadFolder != DownloadFolderOption.CUSTOM_SAF &&
            systemDownloadManager != null

        return if (useSystemDm) {
            enqueueSystemDownloadManager(videoInfo, format, fileName, preferences)
        } else {
            enqueueResumableHttpDownload(videoInfo, format, fileName, preferences)
        }
    }

    private suspend fun enqueueSystemDownloadManager(
        videoInfo: InspectedVideoInfo,
        format: VideoFormatOption,
        fileName: String,
        preferences: UserPreferences
    ): Result<Long> {
        val dm = systemDownloadManager
            ?: return Result.failure(IllegalStateException("Android DownloadManager is unavailable on this device."))

        return try {
            val request = DownloadManager.Request(Uri.parse(format.downloadUrl)).apply {
                setTitle(videoInfo.title)
                setDescription("${format.label} • VideoMax Downloader")
                setMimeType(format.mimeType)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setAllowedOverMetered(!preferences.wifiOnlyDownloads)
                setAllowedOverRoaming(!preferences.wifiOnlyDownloads)
                addRequestHeader("User-Agent", USER_AGENT)

                when (preferences.downloadFolder) {
                    DownloadFolderOption.MOVIES_VIDEOMAX ->
                        setDestinationInExternalPublicDir(Environment.DIRECTORY_MOVIES, "VideoMax/$fileName")
                    DownloadFolderOption.DOWNLOADS_ROOT ->
                        setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                    else ->
                        setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "VideoMax/$fileName")
                }
            }

            val dmId = dm.enqueue(request)
            val entity = DownloadEntity(
                downloadManagerId = dmId,
                engineType = DownloadEngineType.ANDROID_DOWNLOAD_MANAGER.name,
                title = videoInfo.title,
                fileName = fileName,
                sourceUrl = videoInfo.sourceUrl,
                downloadUrl = format.downloadUrl,
                thumbnailUrl = videoInfo.thumbnailUrl,
                formatLabel = format.label,
                mimeType = format.mimeType,
                totalBytes = format.fileSizeBytes ?: -1L,
                downloadedBytes = 0L,
                status = DownloadStatus.QUEUED.name,
                folderLabel = preferences.resolvedFolderDisplayName(),
                supportsRangeResume = false
            )
            val recordId = downloadDao.insert(entity)
            startDownloadManagerPollerIfNeeded()
            Result.success(recordId)
        } catch (e: SecurityException) {
            Result.failure(
                SecurityException("Storage permission is required for public folder DownloadManager on this Android version.")
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun enqueueResumableHttpDownload(
        videoInfo: InspectedVideoInfo,
        format: VideoFormatOption,
        fileName: String,
        preferences: UserPreferences
    ): Result<Long> {
        val stagingDir = File(
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir,
            "staging"
        ).apply { mkdirs() }

        val stagingFile = File(stagingDir, "${System.currentTimeMillis()}_$fileName.part")

        val entity = DownloadEntity(
            downloadManagerId = null,
            engineType = DownloadEngineType.RESUMABLE_HTTP.name,
            title = videoInfo.title,
            fileName = fileName,
            sourceUrl = videoInfo.sourceUrl,
            downloadUrl = format.downloadUrl,
            thumbnailUrl = videoInfo.thumbnailUrl,
            formatLabel = format.label,
            mimeType = format.mimeType,
            totalBytes = format.fileSizeBytes ?: -1L,
            downloadedBytes = 0L,
            status = DownloadStatus.QUEUED.name,
            stagingPath = stagingFile.absolutePath,
            folderLabel = preferences.resolvedFolderDisplayName(),
            supportsRangeResume = format.supportsResume
        )

        val recordId = downloadDao.insert(entity)
        launchResumableJob(recordId, preferences)
        return Result.success(recordId)
    }

    fun pauseDownload(recordId: Long) {
        scope.launch {
            val record = downloadDao.getById(recordId) ?: return@launch
            if (record.engineType != DownloadEngineType.RESUMABLE_HTTP.name || !record.supportsRangeResume) {
                return@launch
            }
            pausedRequestIds.add(recordId)
            activeJobs.remove(recordId)?.cancel()
            val stagedBytes = record.stagingPath?.let { File(it).takeIf(File::exists)?.length() }
                ?: record.downloadedBytes
            downloadDao.updateProgress(
                id = recordId,
                downloadedBytes = stagedBytes,
                totalBytes = record.totalBytes,
                status = DownloadStatus.PAUSED.name
            )
        }
    }

    fun resumeDownload(recordId: Long, preferences: UserPreferences) {
        scope.launch {
            val record = downloadDao.getById(recordId) ?: return@launch
            if (record.engineType != DownloadEngineType.RESUMABLE_HTTP.name) return@launch
            pausedRequestIds.remove(recordId)
            cancelledRequestIds.remove(recordId)
            downloadDao.updateStatus(recordId, DownloadStatus.QUEUED.name, null, null)
            launchResumableJob(recordId, preferences)
        }
    }

    fun retryDownload(recordId: Long, preferences: UserPreferences) {
        scope.launch {
            val record = downloadDao.getById(recordId) ?: return@launch
            cancelledRequestIds.remove(recordId)
            pausedRequestIds.remove(recordId)

            if (record.engineType == DownloadEngineType.ANDROID_DOWNLOAD_MANAGER.name) {
                val info = InspectedVideoInfo(
                    title = record.title,
                    sourceUrl = record.sourceUrl,
                    host = Uri.parse(record.sourceUrl).host.orEmpty(),
                    provider = com.example.domain.model.SourceProvider.DIRECT_MEDIA,
                    thumbnailUrl = record.thumbnailUrl,
                    formats = emptyList()
                )
                val fmt = VideoFormatOption(
                    id = "retry",
                    label = record.formatLabel,
                    resolutionLabel = record.formatLabel.substringBefore(' '),
                    container = record.fileName.substringAfterLast('.', "mp4").uppercase(),
                    mimeType = record.mimeType,
                    downloadUrl = record.downloadUrl,
                    fileSizeBytes = record.totalBytes.takeIf { it > 0L },
                    supportsResume = record.supportsRangeResume,
                    isDirectDownloadable = true
                )
                downloadDao.deleteById(recordId)
                startDownload(info, fmt, preferences)
            } else {
                val stagingDir = File(
                    appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir,
                    "staging"
                ).apply { mkdirs() }
                val stagingPath = record.stagingPath ?: File(
                    stagingDir,
                    "${System.currentTimeMillis()}_${record.fileName}.part"
                ).absolutePath
                downloadDao.update(
                    record.copy(
                        status = DownloadStatus.QUEUED.name,
                        errorMessage = null,
                        stagingPath = stagingPath,
                        completedAtMillis = null
                    )
                )
                launchResumableJob(recordId, preferences)
            }
        }
    }

    fun cancelDownload(recordId: Long) {
        scope.launch {
            val record = downloadDao.getById(recordId) ?: return@launch
            cancelledRequestIds.add(recordId)
            pausedRequestIds.remove(recordId)
            activeJobs.remove(recordId)?.cancel()

            record.downloadManagerId?.let { dmId ->
                runCatching { systemDownloadManager?.remove(dmId) }
            }
            record.stagingPath?.let { path ->
                runCatching { File(path).delete() }
            }

            downloadDao.updateStatus(
                id = recordId,
                status = DownloadStatus.CANCELLED.name,
                errorMessage = "Cancelled by user",
                completedAtMillis = System.currentTimeMillis()
            )
        }
    }

    private fun launchResumableJob(recordId: Long, preferences: UserPreferences) {
        activeJobs[recordId]?.cancel()
        val job = scope.launch {
            val entity = downloadDao.getById(recordId) ?: return@launch
            val stagingFile = File(
                entity.stagingPath ?: File(
                    appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir,
                    "staging/${System.currentTimeMillis()}_${entity.fileName}.part"
                ).absolutePath
            )
            stagingFile.parentFile?.mkdirs()

            try {
                val existingBytes = if (stagingFile.exists() && entity.supportsRangeResume) {
                    stagingFile.length()
                } else {
                    0L
                }

                val requestBuilder = Request.Builder()
                    .url(entity.downloadUrl)
                    .header("User-Agent", USER_AGENT)

                if (existingBytes > 0L) {
                    requestBuilder.header("Range", "bytes=$existingBytes-")
                }

                downloadDao.updateProgress(
                    id = recordId,
                    downloadedBytes = existingBytes,
                    totalBytes = entity.totalBytes,
                    status = DownloadStatus.DOWNLOADING.name
                )

                val call = httpClient.newCall(requestBuilder.build())
                call.execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        throw IOException("Server responded with HTTP ${response.code}")
                    }

                    val body = response.body ?: throw IOException("Empty response body from server")
                    val appendMode = response.code == 206 && existingBytes > 0L
                    val startOffset = if (appendMode) existingBytes else 0L
                    val bodyLength = body.contentLength()
                    val totalBytes = when {
                        appendMode && bodyLength > 0L -> startOffset + bodyLength
                        bodyLength > 0L -> bodyLength
                        entity.totalBytes > 0L -> entity.totalBytes
                        else -> -1L
                    }

                    val supportsRangeNow = entity.supportsRangeResume ||
                        response.code == 206 ||
                        response.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true

                    if (supportsRangeNow != entity.supportsRangeResume) {
                        downloadDao.update(
                            entity.copy(
                                supportsRangeResume = supportsRangeNow,
                                totalBytes = totalBytes,
                                downloadedBytes = startOffset,
                                status = DownloadStatus.DOWNLOADING.name
                            )
                        )
                    }

                    var downloaded = startOffset
                    var lastReportTime = System.currentTimeMillis()

                    body.byteStream().use { input ->
                        FileOutputStream(stagingFile, appendMode).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read

                                val now = System.currentTimeMillis()
                                if (now - lastReportTime >= 250L) {
                                    lastReportTime = now
                                    downloadDao.updateProgress(
                                        id = recordId,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        status = DownloadStatus.DOWNLOADING.name
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    // Check if cancelled or paused cleanly
                    if (!isActive) {
                        if (pausedRequestIds.contains(recordId)) {
                            downloadDao.updateProgress(
                                id = recordId,
                                downloadedBytes = stagingFile.length(),
                                totalBytes = totalBytes,
                                status = DownloadStatus.PAUSED.name
                            )
                        }
                        return@launch
                    }

                    // Verify real file was actually downloaded with non-zero bytes
                    val verifiedBytes = stagingFile.length()
                    if (!stagingFile.exists() || verifiedBytes <= 0L) {
                        throw IOException("Downloaded file is empty (0 bytes).")
                    }
                    if (totalBytes > 0L && verifiedBytes < totalBytes) {
                        throw IOException("Download ended prematurely ($verifiedBytes of $totalBytes bytes).")
                    }

                    // Commit staging file to user's selected storage location
                    val savedUri = commitStagingFileToDestination(
                        stagingFile = stagingFile,
                        fileName = entity.fileName,
                        mimeType = entity.mimeType,
                        preferences = preferences
                    ) ?: throw IOException("Failed to write file to destination folder.")

                    runCatching { stagingFile.delete() }

                    downloadDao.markCompleted(
                        id = recordId,
                        localUri = savedUri.toString(),
                        finalBytes = verifiedBytes,
                        completedAtMillis = System.currentTimeMillis()
                    )
                    postCompletionNotification(entity.title, entity.fileName, recordId.toInt())
                }
            } catch (ce: CancellationException) {
                if (pausedRequestIds.contains(recordId)) {
                    downloadDao.updateProgress(
                        id = recordId,
                        downloadedBytes = stagingFile.takeIf(File::exists)?.length() ?: entity.downloadedBytes,
                        totalBytes = entity.totalBytes,
                        status = DownloadStatus.PAUSED.name
                    )
                } else if (cancelledRequestIds.contains(recordId)) {
                    runCatching { stagingFile.delete() }
                }
            } catch (e: Exception) {
                if (!pausedRequestIds.contains(recordId) && !cancelledRequestIds.contains(recordId)) {
                    downloadDao.updateStatus(
                        id = recordId,
                        status = DownloadStatus.FAILED.name,
                        errorMessage = e.localizedMessage ?: "Download failed unexpectedly.",
                        completedAtMillis = System.currentTimeMillis()
                    )
                }
            } finally {
                activeJobs.remove(recordId)
            }
        }
        activeJobs[recordId] = job
    }

    private fun commitStagingFileToDestination(
        stagingFile: File,
        fileName: String,
        mimeType: String,
        preferences: UserPreferences
    ): Uri? {
        // 1. Custom SAF folder (user-selected via OpenDocumentTree)
        if (preferences.downloadFolder == DownloadFolderOption.CUSTOM_SAF &&
            !preferences.customFolderUri.isNullOrBlank()
        ) {
            val treeUri = Uri.parse(preferences.customFolderUri)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val createdUri = DocumentsContract.createDocument(
                appContext.contentResolver,
                parentDocUri,
                mimeType,
                fileName
            ) ?: return null

            appContext.contentResolver.openOutputStream(createdUri)?.use { out ->
                FileInputStream(stagingFile).use { input -> input.copyTo(out) }
            } ?: return null

            return createdUri
        }

        // 2. Android 10+ (API 29+) Scoped Storage via MediaStore (zero storage permissions!)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val isMoviesFolder = preferences.downloadFolder == DownloadFolderOption.MOVIES_VIDEOMAX &&
                mimeType.startsWith("video/")
            val collectionUri = if (isMoviesFolder) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }

            val relativePath = when {
                isMoviesFolder -> "${Environment.DIRECTORY_MOVIES}/VideoMax"
                preferences.downloadFolder == DownloadFolderOption.DOWNLOADS_ROOT -> Environment.DIRECTORY_DOWNLOADS
                else -> "${Environment.DIRECTORY_DOWNLOADS}/VideoMax"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val itemUri = appContext.contentResolver.insert(collectionUri, values) ?: return null
            try {
                appContext.contentResolver.openOutputStream(itemUri)?.use { out ->
                    FileInputStream(stagingFile).use { input -> input.copyTo(out) }
                } ?: return null

                val finishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                appContext.contentResolver.update(itemUri, finishValues, null, null)
                return itemUri
            } catch (e: Exception) {
                runCatching { appContext.contentResolver.delete(itemUri, null, null) }
                throw e
            }
        }

        // 3. Android 8.0–9 (API 24–28) Public Downloads/Movies or fallback to app-specific external Downloads
        val hasLegacyWrite = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED

        val targetDir = if (hasLegacyWrite) {
            @Suppress("DEPRECATION")
            when (preferences.downloadFolder) {
                DownloadFolderOption.MOVIES_VIDEOMAX ->
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "VideoMax")
                DownloadFolderOption.DOWNLOADS_ROOT ->
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                else ->
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VideoMax")
            }
        } else {
            File(appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir, "VideoMax")
        }
        targetDir.mkdirs()

        val destFile = uniqueFile(targetDir, fileName)
        FileInputStream(stagingFile).use { input ->
            FileOutputStream(destFile).use { output -> input.copyTo(output) }
        }
        if (!destFile.exists() || destFile.length() <= 0L) return null

        return FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            destFile
        )
    }

    private fun uniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val namePart = fileName.substringBeforeLast('.')
        val extPart = fileName.substringAfterLast('.', "")
        var index = 1
        while (candidate.exists()) {
            candidate = if (extPart.isNotBlank()) {
                File(dir, "${namePart}_($index).$extPart")
            } else {
                File(dir, "${namePart}_($index)")
            }
            index++
        }
        return candidate
    }

    private fun startDownloadManagerPollerIfNeeded() {
        if (dmPollerJob?.isActive == true) return
        dmPollerJob = scope.launch {
            while (isActive) {
                val activeDmItems = downloadDao.getActiveDownloadManagerRecords()
                if (activeDmItems.isEmpty()) {
                    delay(1500L)
                    continue
                }

                val dm = systemDownloadManager
                if (dm == null) {
                    delay(2000L)
                    continue
                }

                for (item in activeDmItems) {
                    val dmId = item.downloadManagerId ?: continue
                    val query = DownloadManager.Query().setFilterById(dmId)
                    dm.query(query)?.use { cursor ->
                        if (!cursor.moveToFirst()) {
                            downloadDao.updateStatus(
                                id = item.id,
                                status = DownloadStatus.CANCELLED.name,
                                errorMessage = "Removed from Android DownloadManager",
                                completedAtMillis = System.currentTimeMillis()
                            )
                            return@use
                        }

                        val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                        val bytesIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                        val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        val reasonIdx = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)

                        val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else DownloadManager.STATUS_FAILED
                        val downloaded = if (bytesIdx >= 0) cursor.getLong(bytesIdx) else item.downloadedBytes
                        val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else item.totalBytes
                        val reason = if (reasonIdx >= 0) cursor.getInt(reasonIdx) else 0

                        when (status) {
                            DownloadManager.STATUS_PENDING -> {
                                downloadDao.updateProgress(item.id, downloaded, total, DownloadStatus.QUEUED.name)
                            }
                            DownloadManager.STATUS_RUNNING -> {
                                downloadDao.updateProgress(item.id, downloaded, total, DownloadStatus.DOWNLOADING.name)
                            }
                            DownloadManager.STATUS_PAUSED -> {
                                downloadDao.updateProgress(item.id, downloaded, total, DownloadStatus.PAUSED.name)
                            }
                            DownloadManager.STATUS_SUCCESSFUL -> {
                                val fileUri = dm.getUriForDownloadedFile(dmId)
                                val finalBytes = if (downloaded > 0L) downloaded else total
                                if (fileUri != null && finalBytes > 0L) {
                                    downloadDao.markCompleted(
                                        id = item.id,
                                        localUri = fileUri.toString(),
                                        finalBytes = finalBytes,
                                        completedAtMillis = System.currentTimeMillis()
                                    )
                                } else {
                                    downloadDao.updateStatus(
                                        id = item.id,
                                        status = DownloadStatus.FAILED.name,
                                        errorMessage = "DownloadManager finished without creating a readable file.",
                                        completedAtMillis = System.currentTimeMillis()
                                    )
                                }
                            }
                            DownloadManager.STATUS_FAILED -> {
                                downloadDao.updateStatus(
                                    id = item.id,
                                    status = DownloadStatus.FAILED.name,
                                    errorMessage = mapDownloadManagerReason(reason),
                                    completedAtMillis = System.currentTimeMillis()
                                )
                            }
                        }
                    }
                }
                delay(750L)
            }
        }
    }

    private fun mapDownloadManagerReason(reason: Int): String {
        return when (reason) {
            DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough device storage space."
            DownloadManager.ERROR_HTTP_DATA_ERROR -> "HTTP data transfer error."
            DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Server returned an error response."
            DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Too many HTTP redirects."
            DownloadManager.ERROR_CANNOT_RESUME -> "Server does not allow resuming this transfer."
            DownloadManager.ERROR_FILE_ERROR -> "Storage write error."
            else -> "Download failed (code $reason)."
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "VideoMax Downloads",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications when VideoMax Downloader finishes saving a file"
            }
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    private fun postCompletionNotification(title: String, fileName: String, notificationId: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notification = NotificationCompat.Builder(appContext, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Download Complete")
            .setContentText("$title ($fileName)")
            .setAutoCancel(true)
            .build()

        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(notificationId, notification)
    }
}
